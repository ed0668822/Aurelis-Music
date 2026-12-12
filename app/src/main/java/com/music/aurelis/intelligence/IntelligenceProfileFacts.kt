// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** UTF-8 payload, not XML overhead, application RAM, or downloaded model weights. */
internal data class StudioProfileCounts(
    val remembered: Long,
    val acoustic: Long,
    val artists: Long,
    val likes: Long,
    val dislikes: Long,
    val plays: Long,
    val skips: Long,
    val lastUpdated: Long?,
) {
    val acousticCoverage: Float? get() = if (remembered == 0L) null else acoustic.toFloat() / remembered
}

internal object IntelligenceProfileFacts {
    fun counts(tracks: Map<String, LearnedTrack>): StudioProfileCounts {
        val rows = tracks.values
        return StudioProfileCounts(
            remembered = rows.size.toLong(),
            acoustic = rows.count { it.acoustic != null }.toLong(),
            artists = rows.mapNotNull { intelligenceKey(it.artist) }.distinct().size.toLong(),
            likes = rows.count { it.rating == 1 }.toLong(),
            dislikes = rows.count { it.rating == -1 }.toLong(),
            plays = rows.sumOf { it.plays.toLong().coerceAtLeast(0) },
            skips = rows.sumOf { it.skips.toLong().coerceAtLeast(0) },
            lastUpdated = rows.maxOfOrNull { it.last }?.takeIf { it > 0L },
        )
    }

    fun storedPayloadBytes(tracks: Map<String, LearnedTrack>): Long =
        tracks.entries.sumOf { (key, track) ->
            key.encodeToByteArray().size.toLong() + Json.encodeToString(track).encodeToByteArray().size
        }
}
