// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private var prefs: SharedPreferences? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableSnapshot = MutableStateFlow(IntelligenceSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private val mutablePreparedProfile = MutableStateFlow<PreparedIntelligenceProfile?>(null)
    val preparedProfile = mutablePreparedProfile.asStateFlow()
    private val mutableLearning = MutableStateFlow(false)
    val isLearning = mutableLearning.asStateFlow()
    private val mutableDiagnostics = MutableStateFlow(IntelligenceDiagnostics())
    val diagnostics = mutableDiagnostics.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("aurelis_intelligence_memory_v1", Context.MODE_PRIVATE)
        prefs = store
        val loaded = mutableMapOf<String, LearnedTrack>()
        var damaged = false
        for ((key, raw) in store.all) {
            try {
                if (raw is String) loaded[key] = json.decodeFromString<LearnedTrack>(raw)
            } catch (_: Exception) { damaged = true }
        }
        mutableSnapshot.value = IntelligenceSnapshot(
            loaded.entries.sortedByDescending { it.value.last }.take(MAX_TRACKS).associate { it.toPair() },
            1,
        )
        mutableDiagnostics.value = IntelligenceDiagnostics(storageError = damaged)
        startProfileWorker(context.applicationContext)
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
                            PreparedIntelligenceProfile(
                                source.resetEpoch, source.revision, budget.examples,
                                null,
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
            if (prepared.acoustic != null) IntelligenceCore.record(IntelligenceWorker.LEARNING)
        }
    }

    fun play(song: Song, acoustic: AcousticSignature? = null, expectedEpoch: Long? = null) =
        update(song, played = true, expectedEpoch = expectedEpoch) {
            it.copy(plays = (it.plays + 1).coerceAtMost(10_000), acoustic = acoustic ?: it.acoustic)
        }
    @Synchronized
    fun enrichAcoustic(song: Song, acoustic: AcousticSignature, expectedEpoch: Long? = null) {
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

    @Synchronized
    private fun update(
        song: Song,
        played: Boolean? = null,
        expectedEpoch: Long? = null,
        refreshInteraction: Boolean = true,
        change: (LearnedTrack) -> LearnedTrack,
    ) {
        if (!AppSettings.intelligenceEnabled.value) return
        val store = prefs ?: return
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
        val old = mutableDiagnostics.value
        val event = IntelligenceActivity(System.currentTimeMillis(), home, candidates.coerceAtLeast(0))
        mutableDiagnostics.value = old.copy(
            homeRuns = old.homeRuns + if (home) 1 else 0,
            autoplayRuns = old.autoplayRuns + if (home) 0 else 1,
            lastCandidates = event.candidates,
            lastRun = event.timestamp,
            activity = (listOf(event) + old.activity).take(12),
            neuralExamples = neural?.examples ?: 0,
            neuralLoss = neural?.trainingLoss,
        )
    }

    /** Applies an edit to AI memory only. Call on IO. */
    @Synchronized
    fun editRememberedTrack(key: String, rating: Int?): Boolean {
        require(rating == null || rating in -1..1)
        val store = prefs ?: return false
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
        val store = prefs ?: return null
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
        val store = prefs ?: return false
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
        val store = prefs ?: return false
        mutablePreparedProfile.value = null
        val old = mutableSnapshot.value
        mutableSnapshot.value = IntelligenceSnapshot(revision = old.revision + 1, resetEpoch = old.resetEpoch + 1)
        val ok = store.edit().clear().commit()
        mutableDiagnostics.value = IntelligenceDiagnostics(storageError = !ok)
        return ok
    }
}
