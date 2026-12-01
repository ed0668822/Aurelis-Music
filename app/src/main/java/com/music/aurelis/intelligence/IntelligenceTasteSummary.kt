// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale
import kotlin.math.roundToInt

/** A read-only view of saved evidence; opening the profile never trains the neural model. */
internal data class IntelligenceTasteSummary(
    val artists: Int,
    val preferred: List<String>,
    val lowerAffinity: List<String>,
    val albums: List<Pair<String, String>>,
    val acousticTracks: Int,
    val meanBpm: Int?,
    val updatedAt: Long?,
) {
    companion object {
        fun from(tracks: Collection<LearnedTrack>, model: AdaptiveTasteModel): IntelligenceTasteSummary {
            fun key(value: String?) = value?.trim()?.lowercase(Locale.ROOT)?.takeUnless {
                it.isBlank() || it in setOf("unknown artist", "unknown album", "<unknown>")
            }

            val named = tracks.sortedByDescending { it.last }.mapNotNull { track ->
                key(track.artist)?.let { it to track }
            }
            val artists = named.distinctBy { it.first }
                .map { (_, track) -> track.artist.trim() }
            val affinity = artists.map { it to model.boost(it, null) }
            val albums = named.mapNotNull { (artistKey, track) ->
                val album = track.album?.trim() ?: return@mapNotNull null
                val albumKey = key(album) ?: return@mapNotNull null
                val artist = track.artist.trim()
                val delta = model.boost(artist, album) - model.boost(artist, null)
                Triple(artistKey to albumKey, album to artist, delta)
            }.distinctBy { it.first }
                .filter { it.third > 0.01 }.sortedByDescending { it.third }.take(5).map { it.second }

            val tempo = tracks.asSequence()
                .filter { it.rating == 1 || (it.rating != -1 && it.plays > it.skips) }
                .mapNotNull { it.acoustic?.bpm?.takeIf { bpm -> bpm.isFinite() && bpm in 45.0..230.0 } }
                .average().takeIf { it.isFinite() }?.roundToInt()

            return IntelligenceTasteSummary(
                artists = artists.size,
                preferred = affinity.filter { it.second > 0.01 }.sortedByDescending { it.second }.take(5).map { it.first },
                lowerAffinity = affinity.filter { it.second < -0.01 }.sortedBy { it.second }.take(5).map { it.first },
                albums = albums,
                acousticTracks = tracks.count { it.acoustic != null },
                meanBpm = tempo,
                updatedAt = tracks.maxOfOrNull { it.last }?.takeIf { it > 0L },
            )
        }
    }
}
