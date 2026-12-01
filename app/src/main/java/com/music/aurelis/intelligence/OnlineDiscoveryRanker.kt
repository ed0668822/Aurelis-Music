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
    fun rank(candidates: List<Song>, snapshot: IntelligenceSnapshot, neural: NeuralPreferenceModel? = null): List<Song> {
        if (snapshot.tracks.isEmpty()) return candidates
        val model = snapshot.model()
        return candidates.take(250).sortedByDescending { song ->
            val track = snapshot.tracks[song.localUri ?: song.videoId]
            model.boost(song.artist, song.albumName) +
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
