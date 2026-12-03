// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.OfflinePlaylists
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.AutoplayDiscovery
import com.music.aurelis.data.settings.AutoplayDiscoverySettings
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.AcousticSignature
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.LocalMusicIntelligence
import com.music.aurelis.intelligence.MusicCandidate
import com.music.aurelis.intelligence.MusicRankingGoal
import com.music.aurelis.intelligence.MusicRankingRequest
import com.music.aurelis.intelligence.MusicReason
import com.music.aurelis.intelligence.NeuralPreferenceModel
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import com.music.aurelis.playback.smart.TrackAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * B08: offline-only input for the existing AutoPlay queue.
 *
 * Mixes recent, seed-artist and rotating MediaStore windows with bounded
 * playlist candidates. Keyset rotation reaches older songs over time without
 * a full-library scan, audio decoding or work on the playback thread.
 */
internal object LocalAutoplaySource {
    private const val RECENT_TTL_MS = 15L * 60 * 1000
    private const val ROTATION_TTL_MS = 90_000L
    private const val ARTIST_COOLDOWN_MS = 45_000L
    private val mutex = Mutex()
    private var recent: CachedWindow? = null
    private var rotating: CachedWindow? = null
    private var rotationAfterId: Long? = null
    private var seedArtist: Pair<String, CachedWindow>? = null

    suspend fun suggestions(
        context: Context,
        seed: Song,
        current: Song,
        existing: List<Song>,
        limit: Int,
        cachedAnalysisFor: (Song) -> TrackAnalysis?,
    ): LocalAutoplaySuggestions = withContext(Dispatchers.IO) {
        if (limit <= 0 || seed.localUri.isNullOrBlank()) return@withContext LocalAutoplaySuggestions(emptyList())
        val media = mediaWindows(context.applicationContext, seed.artist)
        val pool = LocalAutoplayCandidatePool.merge(
            rotating = media.rotating.asSequence(),
            artist = media.artist.asSequence(),
            recent = media.recent.asSequence(),
            playlists = OfflinePlaylists.playlists.value.asSequence().flatMap { it.songs.asSequence() },
        )
        val liked = OfflinePlaylists.liked.value
        val replayCounts = ListeningStats.currentMonthTrackPlays(limit = 200)
        val analysis = mutableMapOf<Pair<String, String?>, TrackAnalysis>()
        fun cached(song: Song): TrackAnalysis? {
            val key = song.videoId to song.localUri
            return analysis[key] ?: cachedAnalysisFor(song)?.also { analysis[key] = it }
        }
        fun bpm(song: Song) = cached(song)?.bpm?.takeIf { it in 45.0..230.0 }

        val snapshot = IntelligenceMemory.snapshot.value
        val discovery = AutoplayDiscoverySettings.load(context)
        val disliked = snapshot.tracks.keys.filterTo(HashSet()) { snapshot.tracks[it]?.rating == -1 }
        val baseline = LocalAutoplayRanker.suggest(
            seed, pool, existing, liked, replayCounts, limit, bpmFor = ::bpm,
            dislikedUris = disliked,
            discovery = discovery,
        )
        val policy = policy() ?: return@withContext LocalAutoplaySuggestions(LocalMediaRepository.present(context, baseline))
        if (snapshot.revision != policy.revision || discovery != policy.discovery) {
            return@withContext LocalAutoplaySuggestions(LocalMediaRepository.present(context, baseline))
        }
        val budget = IntelligenceBudget.resolve(context, policy.performance)
        val excluded = existing.mapNotNullTo(HashSet()) { it.localUri }
        seed.localUri?.let(excluded::add)
        current.localUri?.let(excluded::add)
        val shortlist = pool.asSequence().filter {
            !it.localUri.isNullOrBlank() && it.localUri !in excluded && it.localUri !in disliked
        }
            .distinctBy { it.localUri }.take(LocalMusicIntelligence.MAX_CANDIDATES).toList()

        val (personalized, neural) = withContext(Dispatchers.Default) {
            val ranker = LocalMusicIntelligence.prepare(snapshot, true, SystemClock.elapsedRealtime(), budget)
            val candidates = shortlist.mapIndexed { index, song ->
                val signature = if (index < budget.candidates) cached(song)?.let(AcousticSignature::from) else null
                MusicCandidate(song.localUri.orEmpty(), song.artist, song.albumName, signature)
            }
            val currentAcoustic = if (policy.autoMix && !current.isVideoOrigin && budget.candidates > 0) {
                cached(current)?.let(AcousticSignature::from)
            } else null
            val ranking = ranker.rank(MusicRankingRequest(
                MusicRankingGoal.AUTOPLAY, candidates, excluded, currentAcoustic, candidates.size,
            ))
            // No learned evidence (or usable transition hint): preserve today's
            // behavior. Otherwise, use the model rather than double-counting
            // its listening input with the Replay aggregates.
            val hasTransitionHints = ranking.any { candidate ->
                candidate.signals.any { it.reason == MusicReason.TRANSITION_FIT }
            }
            val chosen = if (ranking.none { it.signals.isNotEmpty() }) baseline else {
                LocalAutoplayRanker.suggest(
                    seed, shortlist, existing, liked, emptyMap(), limit,
                    bpmFor = if (hasTransitionHints) ({ null }) else ::bpm,
                    intelligenceScores = ranking.associate { it.candidate.id to it.score },
                    dislikedUris = disliked,
                    discovery = discovery,
                )
            }
            chosen to snapshot.neural(budget.examples)
        }

        // Check file presence once for the two bounded lists. The caller still
        // revalidates the setting and snapshot immediately before queuing.
        val stillPresent = LocalMediaRepository.present(context, (baseline + personalized).distinctBy { it.localUri })
            .mapNotNullTo(HashSet()) { it.localUri }
        LocalAutoplaySuggestions(
            baseline.filter { it.localUri in stillPresent },
            personalized.filter { it.localUri in stillPresent },
            policy, neural,
        )
    }

    fun policy(): LocalAutoplayPolicy? {
        if (!AppSettings.intelligenceEnabled.value || !AppSettings.intelligenceAutoplay.value) return null
        return LocalAutoplayPolicy(
            IntelligenceMemory.snapshot.value.revision,
            AppSettings.intelligencePerformance.value,
            AppSettings.smartFadeEnabled.value && !BitPerfectOutput.status.value.active,
            AutoplayDiscoverySettings.mode.value,
        )
    }

    private data class CachedWindow(val songs: List<Song>, val checkedAt: Long)
    private data class MediaWindows(val rotating: List<Song>, val artist: List<Song>, val recent: List<Song>)
    private data class MediaRow(val id: Long, val song: Song)

    private suspend fun mediaWindows(context: Context, artist: String): MediaWindows = mutex.withLock {
        if (!LocalMediaRepository.hasStoragePermission(context)) {
            // Do not surface cached MediaStore rows after the OS revokes access.
            recent = null
            rotating = null
            seedArtist = null
            rotationAfterId = null
            return@withLock MediaWindows(emptyList(), emptyList(), emptyList())
        }
        val now = SystemClock.elapsedRealtime()
        val oldRecent = recent
        if (oldRecent == null || now - oldRecent.checkedAt >= RECENT_TTL_MS) {
            val rows = readBounded(context, LocalAutoplayCandidatePool.RECENT_LIMIT)
            recent = CachedWindow(rows?.map { it.song } ?: oldRecent?.songs.orEmpty(), now)
        }
        val oldRotation = rotating
        if (oldRotation == null || now - oldRotation.checkedAt >= ROTATION_TTL_MS) {
            val afterId = rotationAfterId
            val limit = LocalAutoplayCandidatePool.ROTATING_LIMIT
            var rows = readBounded(context, limit, ascendingIds = true, afterId = afterId)
            if (rows != null && rows.isEmpty() && afterId != null) {
                // A page can end exactly at the final row, or rows can disappear.
                rows = readBounded(context, limit, ascendingIds = true)
            }
            if (rows != null) {
                rotationAfterId = LocalAutoplayCandidatePool.nextAnchor(rows.size, rows.lastOrNull()?.id)
            }
            rotating = CachedWindow(rows?.map { it.song } ?: oldRotation?.songs.orEmpty(), now)
        }
        val validArtist = artist.takeUnless { it.isBlank() || it.equals("Unknown Artist", true) || it == "<unknown>" }
        if (validArtist != null) {
            val previous = seedArtist
            val same = validArtist == previous?.first
            val checkedAt = previous?.second?.checkedAt
            if (checkedAt == null || now - checkedAt >= (if (same) RECENT_TTL_MS else ARTIST_COOLDOWN_MS)) {
                val rows = readBounded(context, LocalAutoplayCandidatePool.ARTIST_LIMIT, artist = validArtist)
                seedArtist = validArtist to CachedWindow(rows?.map { it.song } ?: emptyList(), now)
            }
        }
        MediaWindows(
            rotating?.songs.orEmpty(),
            seedArtist?.takeIf { it.first == validArtist }?.second?.songs.orEmpty(),
            recent?.songs.orEmpty(),
        )
    }

    private fun readBounded(
        context: Context,
        limit: Int,
        artist: String? = null,
        ascendingIds: Boolean = false,
        afterId: Long? = null,
    ): List<MediaRow>? {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DATA,
        )
        val selection = mutableListOf("${MediaStore.Audio.Media.IS_MUSIC} != 0")
        val args = mutableListOf<String>()
        if (artist != null) {
            selection += "${MediaStore.Audio.Media.ARTIST} = ?"
            args += artist
        }
        if (afterId != null) {
            selection += "${MediaStore.Audio.Media._ID} > ?"
            args += afterId.toString()
        }
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection.joinToString(" AND "))
            if (args.isNotEmpty()) putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args.toTypedArray())
            putString(
                ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                if (ascendingIds) "${MediaStore.Audio.Media._ID} ASC"
                else "${MediaStore.Audio.Media.DATE_ADDED} DESC, ${MediaStore.Audio.Media._ID} DESC",
            )
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val result = ArrayList<MediaRow>(limit)
        return runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, query, null,
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val data = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                while (result.size < limit && cursor.moveToNext()) {
                    val row = cursor.getLong(id)
                    val uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, row,
                    ).toString()
                    result += MediaRow(row, Song(
                        videoId = uri,
                        title = cursor.getString(title)?.takeIf { it.isNotBlank() } ?: "Track $row",
                        artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                        thumbnailUrl = null,
                        albumName = cursor.getString(album),
                        localUri = uri,
                        localPath = cursor.getString(data),
                    ))
                }
                result
            }
        }.getOrNull()
    }
}

internal data class LocalAutoplayPolicy(
    val revision: Long,
    val performance: IntelligencePerformanceMode,
    val autoMix: Boolean,
    val discovery: AutoplayDiscovery = AutoplayDiscovery.BALANCED,
)

internal data class LocalAutoplaySuggestions(
    val baseline: List<Song>,
    val personalized: List<Song> = baseline,
    val policy: LocalAutoplayPolicy? = null,
    val neural: NeuralPreferenceModel? = null,
) {
    fun usesPersonalization(livePolicy: LocalAutoplayPolicy?) = policy != null && livePolicy == policy

    fun select(livePolicy: LocalAutoplayPolicy?): List<Song> {
        val chosen = if (usesPersonalization(livePolicy)) personalized else baseline
        val latest = IntelligenceMemory.snapshot.value
        return chosen.filterNot { it.localUri?.let(latest.tracks::get)?.rating == -1 }
    }
}
