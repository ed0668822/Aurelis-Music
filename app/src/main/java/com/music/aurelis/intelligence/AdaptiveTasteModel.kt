// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale
import kotlin.math.exp

internal data class TasteEvidence(
    val artist: String,
    val album: String?,
    val plays: Int = 0,
    val favorite: Boolean = false,
    val skips: Int = 0,
    val disliked: Boolean = false,
)

/**
 * ARE Adaptive v1: bounded logistic learning over sparse artist
 * and album features. Unknown songs are neutral, not negative examples.
 * Refit from persisted aggregates rather than training twice on the same event.
 * No I/O, network, model download or mutable state shared with playback.
 * The boost is a ranking signal, not a calibrated probability.
 */
internal class AdaptiveTasteModel private constructor(
    private val artists: Map<String, Double>,
    private val albums: Map<Pair<String, String>, Double>,
) {
    fun boost(artist: String, album: String?): Double {
        val key = artistKey(artist) ?: return 0.0
        val logit = (artists[key] ?: 0.0) +
            0.5 * (albumKey(key, album)?.let(albums::get) ?: 0.0)
        return 18.0 * (2.0 * sigmoid(logit) - 1.0)
    }

    companion object {
        val EMPTY = AdaptiveTasteModel(emptyMap(), emptyMap())

        fun fit(evidence: List<TasteEvidence>): AdaptiveTasteModel {
            // Combine positive and negative evidence before updating. The same
            // retained rows must give the same fit, irrespective of their order.
            data class Counts(var positive: Int = 0, var negative: Int = 0) {
                val total: Int get() = positive + negative
            }
            val groups = sortedMapOf<String, MutableMap<String, Counts>>()
            for (row in evidence.take(1_000)) {
                val artist = artistKey(row.artist) ?: continue
                val album = albumKey(artist, row.album)?.second.orEmpty()
                val positive = (row.plays.coerceIn(0, 8) + if (row.favorite) 4 else 0) * 35
                val negative = (row.skips.coerceIn(0, 4) + if (row.disliked) 4 else 0) *
                    (if (row.disliked) 35 else 12)
                if (positive == 0 && negative == 0) continue
                val counts = groups.getOrPut(artist) { sortedMapOf() }.getOrPut(album) { Counts() }
                counts.positive += positive
                counts.negative += negative
            }
            val artists = HashMap<String, Double>()
            val albums = HashMap<Pair<String, String>, Double>()
            for ((artist, rows) in groups) {
                val total = rows.values.sumOf { it.total }.coerceAtLeast(560)
                val albumWeights = rows.keys.filter { it.isNotEmpty() }.associateWith { 0.0 }.toMutableMap()
                var weight = 0.0
                repeat(12) {
                    var artistGradient = 0.0
                    for ((album, counts) in rows) {
                        val albumWeight = albumWeights[album] ?: 0.0
                        val error = counts.positive - counts.total * sigmoid(weight + 0.5 * albumWeight)
                        artistGradient += error
                        if (album.isNotEmpty()) {
                            val step = 0.5 * error / counts.total.coerceAtLeast(560) - 0.04 * albumWeight
                            albumWeights[album] = (albumWeight + 0.8 * step).coerceIn(-4.0, 4.0)
                        }
                    }
                    weight = (weight + 0.8 * (artistGradient / total - 0.04 * weight)).coerceIn(-4.0, 4.0)
                }
                artists[artist] = weight
                albumWeights.forEach { (album, value) -> albums[artist to album] = value }
            }
            return AdaptiveTasteModel(artists, albums)
        }

        private fun sigmoid(value: Double): Double = 1.0 / (1.0 + exp(-value))

        private fun artistKey(value: String): String? =
            value.trim().lowercase(Locale.ROOT).takeIf {
                it.isNotEmpty() && it != "unknown artist" && it != "<unknown>"
            }

        private fun albumKey(artist: String, value: String?): Pair<String, String>? =
            value?.trim()?.lowercase(Locale.ROOT)?.takeIf {
                it.isNotEmpty() && it != "unknown album" && it != "<unknown>"
            }?.let { artist to it }
    }
}
