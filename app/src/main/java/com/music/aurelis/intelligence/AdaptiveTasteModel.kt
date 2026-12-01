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
            val artists = HashMap<String, Double>()
            val albums = HashMap<Pair<String, String>, Double>()
            for (row in evidence.take(1_000)) {
                val artist = artistKey(row.artist) ?: continue
                val album = albumKey(artist, row.album)
                val updates = row.plays.coerceIn(0, 8) + if (row.favorite) 4 else 0
                val negative = row.skips.coerceIn(0, 4) + if (row.disliked) 4 else 0
                fun update(target: Double, rate: Double) {
                    val a = artists[artist] ?: 0.0
                    val b = album?.let(albums::get) ?: 0.0
                    val error = target - sigmoid(a + 0.5 * b)
                    artists[artist] = (a + rate * (error - 0.04 * a)).coerceIn(-4.0, 4.0)
                    if (album != null) {
                        albums[album] = (b + rate * (0.5 * error - 0.04 * b)).coerceIn(-4.0, 4.0)
                    }
                }
                repeat(updates) { update(1.0, 0.35) }
                repeat(negative) { update(0.0, if (row.disliked) 0.35 else 0.12) }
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
