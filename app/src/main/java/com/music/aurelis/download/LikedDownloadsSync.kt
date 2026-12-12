// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.download

import android.app.Application
import android.content.Context
import com.music.aurelis.data.LikeState
import com.music.aurelis.data.YtMusicRepository
import com.music.aurelis.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Keeps Liked Music downloaded when [AppSettings.downloadLikedSongs] is enabled:
 * - Enqueues every song newly liked during the session (respecting Wi-Fi rules).
 * - When turned on, fetches the user's Liked Music playlist ("LM") and enqueues
 *   missing tracks in the background.
 */
object LikedDownloadsSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    fun init(app: Application) {
        if (started) return
        started = true

        // 1. Download any newly liked song immediately when enabled and network allows.
        scope.launch {
            var seenIds = LikeState.recentlyLikedSongs.value.keys
            LikeState.recentlyLikedSongs.collect { likedMap ->
                val newlyLiked = likedMap.filterKeys { it !in seenIds }.values
                seenIds = likedMap.keys
                if (!AppSettings.downloadLikedSongs.value || !AppSettings.downloadsAllowedNow) {
                    return@collect
                }
                val saved = Downloads.saved.value
                newlyLiked.forEach { song ->
                    if (song.localUri == null && song.videoId !in saved) {
                        Downloads.enqueue(app, song, from = "LM")
                    }
                }
            }
        }

        // 2. When toggled on, fetch Liked Music ("LM") and enqueue missing tracks.
        scope.launch {
            var previous: Boolean? = null
            AppSettings.downloadLikedSongs
                .collect { enabled ->
                    val turnedOn = previous == false && enabled
                    previous = enabled
                    if (turnedOn) {
                        syncExistingLikedSongs(app)
                    }
                }
        }
    }

    private suspend fun syncExistingLikedSongs(context: Context) {
        if (!AppSettings.downloadLikedSongs.value || !AppSettings.downloadsAllowedNow) return
        val listing = PlaylistSync.readWholePlaylist(
            first = { YtMusicRepository.browseSongs("VLLM") },
            more = { token -> YtMusicRepository.moreSongs(token) },
        )
        if (listing.songs.isEmpty()) return
        val saved = Downloads.saved.value
        val missing = listing.songs.filter { it.localUri == null && it.videoId !in saved }
        missing.forEach { song ->
            if (!AppSettings.downloadLikedSongs.value || !AppSettings.downloadsAllowedNow) return
            Downloads.enqueue(context, song, from = "LM")
        }
    }
}
