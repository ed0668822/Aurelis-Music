// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.replay

import com.music.aurelis.data.innertube.MostReplayed
import com.music.aurelis.data.lyrics.LyricLine
import com.music.aurelis.data.lyrics.LyricsRepository
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.durationMillis
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.player.bestPartChorusStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Replay uses the same verified anchors as the player's Best Part control:
 * a real YouTube Most Replayed peak first, then repeatable synced lyrics.
 * If neither exists, the established preview heuristic remains the fallback.
 */
internal object ReplayBestPart {
    fun chorusStart(lines: List<LyricLine>, durationMs: Long): Long? =
        bestPartChorusStart(lines, durationMs)

    /** Pure offset selection, shared by live playback and MP4 audio export. */
    fun chooseStart(candidateMs: Long?, durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        val room = (durationMs - REPLAY_PREVIEW_WINDOW_MS).coerceAtLeast(0L)
        val candidate = candidateMs?.takeIf { it > 0L } ?: replayPreviewStartMs(durationMs)
        return candidate.coerceIn(0L, room)
    }

    /** Resolve one track without asking lyric sources the user has disabled. */
    suspend fun resolveStart(song: Song, isLocal: Boolean): Long {
        val durationMs = song.durationMillis()
        if (durationMs <= 0L) return 0L
        if (!AppSettings.showBestPart.value) return chooseStart(null, durationMs)

        val publicPeak = if (!isLocal && MostReplayed.isYouTubeId(song.videoId)) {
            try {
                withTimeoutOrNull(PUBLIC_PEAK_TIMEOUT_MS) {
                    MostReplayed.peakFor(song.videoId, durationMs)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } else null
        if (publicPeak != null) return chooseStart(publicPeak, durationMs)

        val sources = if (AppSettings.syncedLyrics.value) AppSettings.lyricsSources.value else emptySet()
        if (sources.isNotEmpty()) {
            val lyrics = try {
                withTimeoutOrNull(LYRICS_TIMEOUT_MS) {
                    LyricsRepository.lyrics(
                        videoId = song.videoId,
                        title = song.title,
                        artist = song.artist,
                        durationMs = durationMs,
                        album = song.albumName,
                        sources = sources,
                        order = AppSettings.lyricsSourceOrder.value,
                        prioritizeSyllableSync = AppSettings.prioritizeSyllableSync.value,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val chorus = lyrics?.let { chorusStart(it.lines, durationMs) }
            if (chorus != null) return chooseStart(chorus, durationMs)
        }
        return chooseStart(null, durationMs)
    }

    /** Resolve each distinct soundtrack recording once, with bounded concurrency. */
    suspend fun resolveTracks(
        tracks: Map<ReplayStoryPage, ReplayTrack>,
        localIds: Set<String>,
    ): Map<ReplayStoryPage, ReplayTrack> = coroutineScope {
        if (tracks.isEmpty()) return@coroutineScope tracks
        val semaphore = Semaphore(MAX_PARALLEL_LOOKUPS)
        val resolved = tracks.values.distinctBy { it.song.videoId }.map { track ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val song = track.song
                    val local = song.videoId in localIds || song.localUri != null ||
                        song.videoId.startsWith("content://media/")
                    track.copy(startMs = resolveStart(song, local))
                }
            }
        }.awaitAll().associateBy { it.song.videoId }
        tracks.mapValues { (_, track) -> resolved[track.song.videoId] ?: track }
    }

    private const val PUBLIC_PEAK_TIMEOUT_MS = 3_500L
    private const val LYRICS_TIMEOUT_MS = 2_000L
    private const val MAX_PARALLEL_LOOKUPS = 4
}
