// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.Song

/**
 * Local reranking of already-returned YouTube Music radio results.
 * Does not select a network seed or make requests. Unknown tracks remain
 * eligible; direct dislikes receive a stronger penalty than artist affinity.
 */
internal object OnlineDiscoveryRanker {
    fun rank(
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot,
        neural: NeuralPreferenceModel? = null,
        seed: Song? = null,
        nowMs: Long = 0L,
    ): List<Song> {
        if (snapshot.tracks.isEmpty()) return candidates
        val model = snapshot.model()
        val seedAudio = seed?.let { snapshot.tracks[it.localUri ?: it.videoId]?.acoustic }
        val profile = snapshot.acousticTaste(128)
        val recent = if (nowMs > 0) snapshot.session.recent(nowMs).takeLast(8) else emptyList()
        return candidates.take(250).sortedByDescending { song ->
            val track = snapshot.tracks[song.localUri ?: song.videoId]
            val context = track?.acoustic?.let { candidate ->
                seedAudio?.let { AcousticTasteProfile.approvedSimilarity(it.approvedVector, candidate.approvedVector) }
            } ?: .5
            val repeatedArtist = recent.count { it.played && it.artistKey == intelligenceKey(song.artist) }
            val recentSkip = recent.any { !it.played && it.trackId == (song.localUri ?: song.videoId) }
            model.boost(song.artist, song.albumName) + (profile?.boost(track?.acoustic) ?: 0.0) +
                8.0 * (context - .5) - 2.0 * repeatedArtist - (if (recentSkip) 8.0 else 0.0) +
                (neural?.boost(song.artist, song.albumName, track?.acoustic) ?: 0.0) +
                when {
                    track?.rating == -1 -> -36.0
                    track == null -> 4.0
                    track.rating == 1 -> 8.0
                    else -> 0.0
                }
        } + candidates.drop(250)
    }
}
