// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.os.Trace
import com.music.aurelis.data.innertube.InnertubeParser
import com.music.aurelis.data.model.LikeStatus
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Serializable
internal data class LearnedTrack(
    val artist: String,
    val album: String? = null,
    val plays: Int = 0,
    val skips: Int = 0,
    val rating: Int = 0,
    val last: Long = 0,
    val acoustic: AcousticSignature? = null,
    val title: String? = null,
    val lastPlayPeriod: Int? = null,
    val completed: Int = 0,
    val postMixSkips: Int = 0,
) {
    fun evidence() = TasteEvidence(artist, album, plays, rating == 1, skips, rating == -1)
}

internal data class IntelligenceSnapshot(
    val tracks: Map<String, LearnedTrack> = emptyMap(),
    val revision: Long = 0,
    val resetEpoch: Long = 0,
    val session: IntelligenceSession = IntelligenceSession(),
) {
    private val adaptive by lazy { AdaptiveTasteModel.fit(tracks.values.sortedByDescending { it.last }.map { it.evidence() }) }
    fun model() = adaptive
    /** A recommendation never fits the network. Before the worker publishes, use saved signals. */
    fun neural(limit: Int): NeuralPreferenceModel? = IntelligenceMemory.preparedProfile.value
        ?.takeIf { it.usableFor(this, limit) }?.neural
    fun acousticTaste(limit: Int): AcousticTasteProfile? = IntelligenceMemory.preparedProfile.value
        ?.takeIf { it.usableFor(this, limit) }?.acoustic
}

/** Prepared from immutable evidence. A reset/disable epoch can never reuse older weights. */
internal data class PreparedIntelligenceProfile(
    val epoch: Long,
    val revision: Long,
    val examplesBudget: Int,
    val neural: NeuralPreferenceModel?,
    val acoustic: AcousticTasteProfile?,
) {
    fun usableFor(snapshot: IntelligenceSnapshot, limit: Int): Boolean =
        limit >= 48 && examplesBudget in 48..limit && snapshot.tracks.isNotEmpty() &&
            epoch == snapshot.resetEpoch && revision <= snapshot.revision
}

internal data class IntelligenceActivity(val timestamp: Long, val home: Boolean, val candidates: Int)

internal data class IntelligenceDiagnostics(
    val homeRuns: Long = 0,
    val autoplayRuns: Long = 0,
    val lastCandidates: Int = 0,
    val lastRun: Long = 0,
    val storageError: Boolean = false,
    val neuralExamples: Int = 0,
    val neuralLoss: Double? = null,
    val activity: List<IntelligenceActivity> = emptyList(),
)

/** Separate, bounded, private memory. Never imports listening history after reset. */
internal object IntelligenceMemory {
    private const val MAX_TRACKS = 1_000
    private const val MAX_SYNCED_YT_LIKES = 150
    private const val MAX_SYNCED_YT_HISTORY = 80
    private var prefs: SharedPreferences? = null
    private var activeAccountKey: String? = null
    private var clearedForAccountKey: String? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableSnapshot = MutableStateFlow(IntelligenceSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private val mutablePreparedProfile = MutableStateFlow<PreparedIntelligenceProfile?>(null)
    val preparedProfile = mutablePreparedProfile.asStateFlow()
    private val mutableLearning = MutableStateFlow(false)
    val isLearning = mutableLearning.asStateFlow()
    private val mutableDiagnostics = MutableStateFlow(IntelligenceDiagnostics())
    val diagnostics = mutableDiagnostics.asStateFlow()

    private data class InitialMemory(
        val store: SharedPreferences?,
        val tracks: Map<String, LearnedTrack>,
        val damaged: Boolean,
    )

    private var initialRead: CompletableFuture<InitialMemory>? = null
    private var workerStarted = false

    /** Called after backup recovery. Reading this private store needs no account or settings. */
    @Synchronized
    fun preload(context: Context) {
        if (prefs != null || initialRead != null) return
        val app = context.applicationContext
        initialRead = CompletableFuture.supplyAsync({
            Trace.beginSection("Aurelis.IntelligenceMemory.load")
            try {
                val store = app.getSharedPreferences("aurelis_intelligence_memory_v1", Context.MODE_PRIVATE)
                val loaded = mutableMapOf<String, LearnedTrack>()
                var damaged = false
                for ((key, raw) in store.all) {
                    try {
                        if (raw is String) loaded[key] = json.decodeFromString<LearnedTrack>(raw)
                    } catch (_: Exception) { damaged = true }
                }
                val recent = loaded.entries.sortedByDescending { it.value.last }
                    .take(MAX_TRACKS).associate { it.toPair() }
                InitialMemory(store, recent, damaged)
            } catch (_: Exception) {
                // A failed read must not let early events overwrite an unread store.
                InitialMemory(null, emptyMap(), damaged = true)
            } finally {
                Trace.endSection()
            }
        }, Dispatchers.IO.asExecutor())
    }

    @Synchronized
    fun init(context: Context) {
        if (workerStarted) return
        preload(context)
        workerStarted = true
        // Only start learning after AppSettings.readAll. An already restored
        // backup has a store and a snapshot and must never be loaded over.
        initialRead?.thenRun { publishInitialMemory() }
        startProfileWorker(context.applicationContext)
    }

    /**
     * Normal startup never waits. A mutation or backup racing the first read
     * must see the persisted counts first. The reader never takes this monitor,
     * and exactly one caller publishes its result before applying any changes.
     */
    @Synchronized
    private fun publishInitialMemory() {
        val read = initialRead ?: return
        val loaded = read.join()
        initialRead = null
        prefs = loaded.store
        val previous = mutableSnapshot.value
        mutableSnapshot.value = previous.copy(tracks = loaded.tracks, revision = previous.revision + 1)
        mutableDiagnostics.value = mutableDiagnostics.value.copy(storageError = loaded.damaged)
    }

    private fun writableStore(): SharedPreferences? {
        if (initialRead != null) publishInitialMemory()
        return prefs
    }

    private fun startProfileWorker(context: Context) {
        val dispatcher = Executors.newSingleThreadExecutor { job ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                job.run()
            }, "Aurelis-PreferenceFit").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            combine(snapshot, AppSettings.intelligenceEnabled, AppSettings.intelligencePerformance, ::Triple)
                .collectLatest { (source, enabled, performance) ->
                    if (!enabled || source.tracks.isEmpty()) return@collectLatest
                    // Coalesce the several signals from one listen, and don't start more than
                    // one low-priority fit at a time. Nothing calls this from Play or the UI.
                    delay(3_000)
                    val prepared = withContext(dispatcher) {
                        val budget = IntelligenceBudget.resolve(context, performance)
                        if (budget.examples < 48) return@withContext null
                        var reserved = IntelligenceComputeBudget.reserveUpTo(1)
                        while (reserved == 0) {
                            delay(250)
                            reserved = IntelligenceComputeBudget.reserveUpTo(1)
                        }
                        mutableLearning.value = true
                        try {
                            val fittedNeural = NeuralPreferenceModel.fit(source.tracks.values, budget.examples) {
                                ensureActive()
                            }
                            ensureActive()
                            PreparedIntelligenceProfile(
                                source.resetEpoch,
                                source.revision,
                                budget.examples,
                                fittedNeural,
                                AcousticTasteProfile.fit(source.tracks.values, limit = budget.examples),
                            )
                        } finally {
                            mutableLearning.value = false
                            IntelligenceComputeBudget.release(reserved)
                        }
                    } ?: return@collectLatest
                    coroutineContext.ensureActive()
                    publishPreparedProfile(source, prepared, performance)
                }
        }
    }

    @Synchronized
    private fun publishPreparedProfile(
        source: IntelligenceSnapshot,
        prepared: PreparedIntelligenceProfile,
        performance: IntelligencePerformanceMode,
    ) {
        val current = mutableSnapshot.value
        if (AppSettings.intelligenceEnabled.value && AppSettings.intelligencePerformance.value == performance &&
            current.resetEpoch == source.resetEpoch && current.revision == source.revision
        ) {
            mutablePreparedProfile.value = prepared
            if (prepared.acoustic != null || prepared.neural != null) {
                AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.LEARNING)
            }
        }
    }

    fun play(song: Song, acoustic: AcousticSignature? = null, expectedEpoch: Long? = null) =
        update(song, played = true, expectedEpoch = expectedEpoch) {
            it.copy(plays = (it.plays + 1).coerceAtMost(10_000), acoustic = acoustic ?: it.acoustic)
        }
    @Synchronized
    fun enrichAcoustic(song: Song, acoustic: AcousticSignature, expectedEpoch: Long? = null) {
        publishInitialMemory()
        val key = song.localUri ?: song.videoId
        val existing = mutableSnapshot.value.tracks[key] ?: return
        if (existing.acoustic == acoustic) return
        update(song, expectedEpoch = expectedEpoch, refreshInteraction = false) { it.copy(acoustic = acoustic) }
    }
    fun complete(song: Song, expectedEpoch: Long) =
        update(song, expectedEpoch = expectedEpoch) { it.copy(completed = (it.completed + 1).coerceAtMost(10_000)) }

    fun skip(song: Song, expectedEpoch: Long? = null, justMixed: Boolean = false) =
        update(song, played = false, expectedEpoch = expectedEpoch) {
            it.copy(
                skips = (it.skips + 1).coerceAtMost(10_000),
                postMixSkips = (it.postMixSkips + if (justMixed) 1 else 0).coerceAtMost(64),
            )
        }
    fun rate(song: Song, rating: Int) = update(song) { it.copy(rating = rating.coerceIn(-1, 1)) }

    /**
     * Seeds bounded YouTube Music account tastes (Liked Music, recent account history,
     * and live session rating overrides) into on-device AI memory so signed-in Home and
     * Explore feeds are immediately personalized.
     *
     * Respects manual [clear] for the same account key (never re-importing cleared history
     * passively), while still recording fresh explicit rating overrides and allowing a new
     * account sign-in to sync. Call on IO.
     */
    @Synchronized
    fun syncYouTubeTaste(
        accountKey: String?,
        likedSongs: List<Song>,
        historySongs: List<Song>,
        ratingOverrides: Map<String, LikeStatus> = emptyMap(),
        recentlyLiked: Map<String, Song> = emptyMap(),
    ) {
        if (!AppSettings.intelligenceEnabled.value) return
        val store = writableStore() ?: return
        if (accountKey != activeAccountKey) {
            activeAccountKey = accountKey
            if (clearedForAccountKey != accountKey) {
                clearedForAccountKey = null
            }
        }
        val allowPassiveImport = accountKey == null || clearedForAccountKey != accountKey
        val old = mutableSnapshot.value
        val merged = mergeYouTubeTasteTracks(
            existing = old.tracks,
            likedSongs = if (allowPassiveImport) likedSongs else emptyList(),
            historySongs = if (allowPassiveImport) historySongs else emptyList(),
            ratingOverrides = ratingOverrides,
            recentlyLiked = recentlyLiked,
            nowMs = System.currentTimeMillis(),
            maxTracks = MAX_TRACKS,
        ) ?: return
        val editor = store.edit()
        val removedKeys = old.tracks.keys - merged.keys
        removedKeys.forEach(editor::remove)
        merged.forEach { (key, track) ->
            if (old.tracks[key] != track) {
                editor.putString(key, json.encodeToString(track))
            }
        }
        editor.apply()
        mutableSnapshot.value = IntelligenceSnapshot(merged, old.revision + 1, old.resetEpoch, old.session)
    }

    /**
     * Pure, deterministic merge of YouTube Music likes, recent history, and live rating
     * overrides into [existing]. Returns null when no track changed (strictly idempotent).
     */
    internal fun mergeYouTubeTasteTracks(
        existing: Map<String, LearnedTrack>,
        likedSongs: List<Song>,
        historySongs: List<Song>,
        ratingOverrides: Map<String, LikeStatus> = emptyMap(),
        recentlyLiked: Map<String, Song> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        maxTracks: Int = MAX_TRACKS,
    ): Map<String, LearnedTrack>? {
        val rows = existing.toMutableMap()
        var changed = false
        val songMetadata = LinkedHashMap<String, Song>()
        likedSongs.forEach { if (it.videoId.isNotBlank()) songMetadata[it.videoId] = it }
        historySongs.forEach { if (it.videoId.isNotBlank()) songMetadata.putIfAbsent(it.videoId, it) }
        recentlyLiked.forEach { (id, song) -> if (id.isNotBlank()) songMetadata[id] = song }

        likedSongs.asSequence()
            .filter {
                it.localUri.isNullOrBlank() &&
                    it.videoId.isNotBlank() &&
                    !InnertubeParser.isNoiseArtistToken(it.artist)
            }
            .distinctBy(Song::videoId)
            .take(MAX_SYNCED_YT_LIKES)
            .forEachIndexed { idx, song ->
                val key = song.videoId
                val override = ratingOverrides[key]
                if (override == LikeStatus.DISLIKE || override == LikeStatus.INDIFFERENT) return@forEachIndexed
                val current = rows[key]
                if (current == null) {
                    rows[key] = LearnedTrack(
                        artist = song.artist,
                        album = song.albumName,
                        plays = 0,
                        skips = 0,
                        rating = 1,
                        last = (nowMs - idx).coerceAtLeast(1L),
                        title = song.title.takeIf { it.isNotBlank() },
                    )
                    changed = true
                } else if (current.rating == 0 || InnertubeParser.isNoiseArtistToken(current.artist)) {
                    rows[key] = current.copy(
                        artist = song.artist.takeUnless(InnertubeParser::isNoiseArtistToken) ?: current.artist,
                        album = song.albumName ?: current.album,
                        rating = if (current.rating == 0) 1 else current.rating,
                        title = song.title.takeIf { it.isNotBlank() } ?: current.title,
                    )
                    changed = true
                }
            }

        historySongs.asSequence()
            .filter {
                it.localUri.isNullOrBlank() &&
                    it.videoId.isNotBlank() &&
                    !InnertubeParser.isNoiseArtistToken(it.artist)
            }
            .distinctBy(Song::videoId)
            .take(MAX_SYNCED_YT_HISTORY)
            .forEachIndexed { idx, song ->
                val key = song.videoId
                if (ratingOverrides[key] == LikeStatus.DISLIKE) return@forEachIndexed
                val current = rows[key]
                if (current == null) {
                    rows[key] = LearnedTrack(
                        artist = song.artist,
                        album = song.albumName,
                        plays = 2,
                        skips = 0,
                        rating = 0,
                        last = (nowMs - MAX_SYNCED_YT_LIKES - idx).coerceAtLeast(1L),
                        title = song.title.takeIf { it.isNotBlank() },
                    )
                    changed = true
                } else if (
                    (current.plays == 0 && current.rating == 0 && current.skips == 0) ||
                    InnertubeParser.isNoiseArtistToken(current.artist)
                ) {
                    rows[key] = current.copy(
                        artist = song.artist.takeUnless(InnertubeParser::isNoiseArtistToken) ?: current.artist,
                        album = song.albumName ?: current.album,
                        plays = if (current.plays == 0 && current.rating == 0 && current.skips == 0) 2 else current.plays,
                        title = song.title.takeIf { it.isNotBlank() } ?: current.title,
                    )
                    changed = true
                }
            }

        ratingOverrides.forEach { (videoId, status) ->
            if (videoId.isBlank()) return@forEach
            val targetRating = when (status) {
                LikeStatus.LIKE -> 1
                LikeStatus.DISLIKE -> -1
                LikeStatus.INDIFFERENT -> 0
            }
            val current = rows[videoId]
            val meta = songMetadata[videoId]
            when {
                current != null && current.rating != targetRating -> {
                    val updated = current.copy(
                        artist = meta?.artist?.takeIf { it.isNotBlank() } ?: current.artist,
                        album = meta?.albumName ?: current.album,
                        rating = targetRating,
                        title = meta?.title?.takeIf { it.isNotBlank() } ?: current.title,
                        last = nowMs,
                    )
                    if (updated.plays == 0 && updated.skips == 0 && updated.rating == 0) {
                        rows.remove(videoId)
                    } else {
                        rows[videoId] = updated
                    }
                    changed = true
                }
                current == null && targetRating != 0 && meta != null && meta.artist.isNotBlank() -> {
                    rows[videoId] = LearnedTrack(
                        artist = meta.artist,
                        album = meta.albumName,
                        plays = 0,
                        skips = 0,
                        rating = targetRating,
                        last = nowMs,
                        title = meta.title.takeIf { it.isNotBlank() },
                    )
                    changed = true
                }
            }
        }

        if (!changed) return null
        return if (rows.size > maxTracks) {
            rows.entries.sortedByDescending { it.value.last }.take(maxTracks).associate { it.toPair() }
        } else {
            rows.toMap()
        }
    }

    @Synchronized
    private fun update(
        song: Song,
        played: Boolean? = null,
        expectedEpoch: Long? = null,
        refreshInteraction: Boolean = true,
        change: (LearnedTrack) -> LearnedTrack,
    ) {
        if (!AppSettings.intelligenceEnabled.value) return
        val store = writableStore() ?: return
        val key = (song.localUri ?: song.videoId).takeIf { it.isNotBlank() } ?: return
        val old = mutableSnapshot.value
        if (expectedEpoch != null && expectedEpoch != old.resetEpoch) return
        val rows = old.tracks.toMutableMap()
        val before = rows[key] ?: LearnedTrack(song.artist, song.albumName)
        val updated = change(before).copy(
            artist = song.artist, album = song.albumName ?: before.album,
            title = song.title.takeIf { it.isNotBlank() } ?: before.title,
            last = if (refreshInteraction) System.currentTimeMillis() else before.last,
            lastPlayPeriod = if (played == true) {
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) / 6
            } else before.lastPlayPeriod,
        )
        val editor = store.edit()
        if (updated.plays == 0 && updated.skips == 0 && updated.rating == 0) {
            rows.remove(key)
            editor.remove(key)
        } else {
            rows[key] = updated
            editor.putString(key, json.encodeToString(updated))
        }
        if (rows.size > MAX_TRACKS) {
            rows.entries.minByOrNull { it.value.last }?.key?.let {
                rows.remove(it)
                editor.remove(it)
            }
        }
        editor.apply()
        val session = if (played == null) old.session else {
            old.session.record(key, song.artist, played, SystemClock.elapsedRealtime())
        }
        mutableSnapshot.value = IntelligenceSnapshot(rows.toMap(), old.revision + 1, old.resetEpoch, session)
    }

    /** Keep learned taste, but invalidate any in-flight listening work when pausing. */
    @Synchronized
    fun pauseSession() {
        mutablePreparedProfile.value = null
        val old = mutableSnapshot.value
        mutableSnapshot.value = old.copy(
            revision = old.revision + 1,
            resetEpoch = old.resetEpoch + 1,
            session = IntelligenceSession(),
        )
    }

    @Synchronized
    fun evaluated(revision: Long, home: Boolean, candidates: Int, neural: NeuralPreferenceModel? = null) {
        if (!AppSettings.intelligenceEnabled.value || revision != mutableSnapshot.value.revision) return
        if (home && !AppSettings.intelligenceHome.value || !home && !AppSettings.intelligenceAutoplay.value) return
        if (candidates <= 0) return
        val now = System.currentTimeMillis()
        val old = mutableDiagnostics.value
        val latest = old.activity.firstOrNull()
        val isDuplicateBurst = latest != null &&
            latest.home == home &&
            latest.candidates == candidates &&
            (now - latest.timestamp) in 0L..120_000L
        val event = IntelligenceActivity(now, home, candidates)
        mutableDiagnostics.value = old.copy(
            homeRuns = old.homeRuns + if (home && !isDuplicateBurst) 1 else 0,
            autoplayRuns = old.autoplayRuns + if (!home && !isDuplicateBurst) 1 else 0,
            lastCandidates = event.candidates,
            lastRun = event.timestamp,
            activity = if (isDuplicateBurst) old.activity else (listOf(event) + old.activity).take(12),
            neuralExamples = neural?.examples ?: 0,
            neuralLoss = neural?.trainingLoss,
        )
    }

    /** Applies an edit to AI memory only. Call on IO. */
    @Synchronized
    fun editRememberedTrack(key: String, rating: Int?): Boolean {
        require(rating == null || rating in -1..1)
        val store = writableStore() ?: return false
        val old = mutableSnapshot.value
        val previous = old.tracks[key] ?: return false
        val replacement = rating?.let { previous.copy(rating = it, last = System.currentTimeMillis()) }
            ?.takeUnless { it.rating == 0 && it.plays == 0 && it.skips == 0 }
        val rows = old.tracks.toMutableMap()
        val editor = store.edit()
        if (replacement == null) {
            rows.remove(key)
            editor.remove(key)
        } else {
            rows[key] = replacement
            editor.putString(key, json.encodeToString(replacement))
        }
        val saved = editor.commit()
        mutablePreparedProfile.value = null
        mutableSnapshot.value = IntelligenceSnapshot(rows.toMap(), old.revision + 1, old.resetEpoch + 1)
        if (!saved) mutableDiagnostics.value = mutableDiagnostics.value.copy(storageError = true)
        return saved
    }

    /** A short-lived UI undo token. It cannot restore data across a reset or another edit. */
    data class MemoryUndo internal constructor(
        internal val previous: Map<String, LearnedTrack>,
        internal val revision: Long,
        internal val epoch: Long,
    )

    /** Edit or forget an exact selection in private memory only, on IO. */
    @Synchronized
    fun editSelection(keys: Set<String>, rating: Int?, expectedRevision: Long): MemoryUndo? {
        require(rating == null || rating in -1..1)
        val store = writableStore() ?: return null
        val old = mutableSnapshot.value
        if (old.revision != expectedRevision) return null
        val previous = old.tracks.filterKeys { it in keys }
        if (previous.isEmpty()) return null
        val rows = old.tracks.toMutableMap()
        val editor = store.edit()
        previous.forEach { (key, track) ->
            val replacement = rating?.let { track.copy(rating = it, last = System.currentTimeMillis()) }
                ?.takeUnless { it.rating == 0 && it.plays == 0 && it.skips == 0 }
            if (replacement == null) {
                rows.remove(key)
                editor.remove(key)
            } else {
                rows[key] = replacement
                editor.putString(key, json.encodeToString(replacement))
            }
        }
        val saved = editor.commit()
        mutablePreparedProfile.value = null
        val updated = IntelligenceSnapshot(rows.toMap(), old.revision + 1, old.resetEpoch + 1)
        mutableSnapshot.value = updated
        if (!saved) {
            mutableDiagnostics.value = mutableDiagnostics.value.copy(storageError = true)
            return null
        }
        return MemoryUndo(previous, updated.revision, updated.resetEpoch)
    }

    @Synchronized
    fun undoSelection(token: MemoryUndo): Boolean {
        val store = writableStore() ?: return false
        val old = mutableSnapshot.value
        if (old.revision != token.revision || old.resetEpoch != token.epoch) return false
        val rows = old.tracks + token.previous
        if (rows.size > MAX_TRACKS) return false
        val editor = store.edit()
        token.previous.forEach { (key, track) -> editor.putString(key, json.encodeToString(track)) }
        val saved = editor.commit()
        mutablePreparedProfile.value = null
        mutableSnapshot.value = IntelligenceSnapshot(rows, old.revision + 1, old.resetEpoch + 1)
        if (!saved) mutableDiagnostics.value = mutableDiagnostics.value.copy(storageError = true)
        return saved
    }

    /** Call on IO. The lock serializes reset with recording; stale evaluations are rejected. */
    @Synchronized
    fun clear(): Boolean {
        val store = writableStore() ?: return false
        clearedForAccountKey = activeAccountKey
        mutablePreparedProfile.value = null
        val old = mutableSnapshot.value
        mutableSnapshot.value = IntelligenceSnapshot(revision = old.revision + 1, resetEpoch = old.resetEpoch + 1)
        val ok = store.edit().clear().commit()
        mutableDiagnostics.value = IntelligenceDiagnostics(storageError = !ok)
        return ok
    }

    /**
     * Portable JSON snapshot of learned taste weights for encrypted backups.
     * Contains only compact per-track affinity signals (never ONNX model files).
     */
    @Synchronized
    fun exportRawJson(): String? {
        publishInitialMemory()
        val tracks = mutableSnapshot.value.tracks
        if (tracks.isEmpty()) return null
        return runCatching { json.encodeToString(tracks) }.getOrNull()
    }

    /** Restores learned taste weights from a validated encrypted backup snapshot. */
    @Synchronized
    fun importRawJson(context: Context, rawJson: String?) {
        if (rawJson.isNullOrBlank()) return
        val decoded = runCatching {
            json.decodeFromString<Map<String, LearnedTrack>>(rawJson)
        }.getOrNull() ?: return
        val bounded = decoded.entries
            .sortedByDescending { it.value.last }
            .take(MAX_TRACKS)
            .associate { it.toPair() }
        val store = writableStore() ?: context.applicationContext
            .getSharedPreferences("aurelis_intelligence_memory_v1", Context.MODE_PRIVATE)
            .also { prefs = it }
        val editor = store.edit().clear()
        bounded.forEach { (key, track) -> editor.putString(key, json.encodeToString(track)) }
        val saved = editor.commit()
        clearedForAccountKey = null
        mutablePreparedProfile.value = null
        val old = mutableSnapshot.value
        mutableSnapshot.value = IntelligenceSnapshot(bounded, old.revision + 1, old.resetEpoch + 1)
        mutableDiagnostics.value = IntelligenceDiagnostics(storageError = !saved)
    }
}
