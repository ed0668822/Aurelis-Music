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
import kotlinx.coroutines.withContext

/**
 * B08: offline-only input for the existing AutoPlay queue.
 *
 * Queries at most two small, bounded MediaStore result windows, then merges
 * locally persisted playlists. No full-library scan and no PCM/BPM analysis.
 * Cached windows refresh at most once every 15 minutes, never on audio thread.
 */
internal object LocalAutoplaySource {
    private const val TTL_MS = 15L * 60 * 1000
    private const val MAX_MEDIA_ROWS = 320
    private const val MAX_PERSISTED = 500
    private val mutex = kotlinx.coroutines.sync.Mutex()
    private var cachedAt = 0L
    private var mediaCandidates: List<Song> = emptyList()

    suspend fun suggestions(
        context: Context,
        seed: Song,
        current: Song,
        existing: List<Song>,
        limit: Int,
        cachedAnalysisFor: (Song) -> TrackAnalysis?,
    ): LocalAutoplaySuggestions = withContext(Dispatchers.IO) {
        if (limit <= 0 || seed.localUri.isNullOrBlank()) return@withContext LocalAutoplaySuggestions(emptyList())
        refreshIfStale(context.applicationContext, seed.artist)
        // Read at most a bounded prefix of the already-in-memory local lists.
        val pool = OfflinePlaylists.playlists.value.asSequence()
            .flatMap { it.songs.asSequence() }.take(MAX_PERSISTED).toList() + mediaCandidates
        val liked = OfflinePlaylists.liked.value
        val replayCounts = ListeningStats.currentMonthTrackPlays(limit = 200)
        val analysis = mutableMapOf<Pair<String, String?>, TrackAnalysis>()
        fun cached(song: Song): TrackAnalysis? {
            val key = song.videoId to song.localUri
            return analysis[key] ?: cachedAnalysisFor(song)?.also { analysis[key] = it }
        }
        fun bpm(song: Song) = cached(song)?.bpm?.takeIf { it in 45.0..230.0 }

        val baseline = LocalAutoplayRanker.suggest(
            seed, pool, existing, liked, replayCounts, limit, bpmFor = ::bpm,
        )
        val policy = policy() ?: return@withContext LocalAutoplaySuggestions(LocalMediaRepository.present(context, baseline))
        val snapshot = IntelligenceMemory.snapshot.value
        if (snapshot.revision != policy.revision) {
            return@withContext LocalAutoplaySuggestions(LocalMediaRepository.present(context, baseline))
        }
        val budget = IntelligenceBudget.resolve(context, policy.performance)
        val excluded = existing.mapNotNullTo(HashSet()) { it.localUri }
        seed.localUri?.let(excluded::add)
        current.localUri?.let(excluded::add)
        val shortlist = pool.asSequence().filter { !it.localUri.isNullOrBlank() && it.localUri !in excluded }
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
                    dislikedUris = shortlist.mapNotNullTo(HashSet()) { song ->
                        song.localUri?.takeIf { snapshot.tracks[it]?.rating == -1 }
                    },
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
        )
    }

    private suspend fun refreshIfStale(context: Context, artist: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - cachedAt < TTL_MS && cachedAt != 0L) return
        mutex.lock()
        try {
            val recent = android.os.SystemClock.elapsedRealtime()
            if (recent - cachedAt < TTL_MS && cachedAt != 0L) return
            val candidates = ArrayList<Song>()
            if (artist.isNotBlank() && artist != "Unknown Artist") {
                candidates.addAll(readBounded(context, artist, 96))
            }
            candidates.addAll(readBounded(context, null, MAX_MEDIA_ROWS))
            mediaCandidates = candidates.distinctBy { it.localUri }.take(MAX_MEDIA_ROWS)
            cachedAt = android.os.SystemClock.elapsedRealtime()
        } finally {
            mutex.unlock()
        }
    }

    private fun readBounded(context: Context, artist: String?, limit: Int): List<Song> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
        )
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
                if (artist != null) "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.ARTIST} = ?"
                else "${MediaStore.Audio.Media.IS_MUSIC} != 0")
            if (artist != null) putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(artist))
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val result = ArrayList<Song>(limit)
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, query, null,
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val data = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val duration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (result.size < limit && cursor.moveToNext()) {
                    val row = cursor.getLong(id)
                    val uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, row,
                    ).toString()
                    result += Song(
                        videoId = uri,
                        title = cursor.getString(title)?.takeIf { it.isNotBlank() } ?: "Track $row",
                        artist = cursor.getString(artistColumn)?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                        thumbnailUrl = null,
                        albumName = cursor.getString(album),
                        localUri = uri,
                        localPath = cursor.getString(data),
                    )
                }
            }
        }
        return result
    }
}

internal data class LocalAutoplayPolicy(
    val revision: Long,
    val performance: IntelligencePerformanceMode,
    val autoMix: Boolean,
)

internal data class LocalAutoplaySuggestions(
    val baseline: List<Song>,
    val personalized: List<Song> = baseline,
    val policy: LocalAutoplayPolicy? = null,
    val neural: NeuralPreferenceModel? = null,
) {
    fun usesPersonalization(livePolicy: LocalAutoplayPolicy?) = policy != null && livePolicy == policy

    fun select(livePolicy: LocalAutoplayPolicy?): List<Song> =
        if (usesPersonalization(livePolicy)) personalized else baseline
}
