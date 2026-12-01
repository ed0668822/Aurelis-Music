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
)

/**
 * ARE Adaptive v1: bounded positive-only logistic learning over sparse artist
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
                repeat(updates) {
                    val a = artists[artist] ?: 0.0
                    val b = album?.let(albums::get) ?: 0.0
                    val error = 1.0 - sigmoid(a + 0.5 * b)
                    artists[artist] = (a + 0.35 * (error - 0.04 * a)).coerceIn(0.0, 4.0)
                    if (album != null) {
                        albums[album] = (b + 0.35 * (0.5 * error - 0.04 * b)).coerceIn(0.0, 4.0)
                    }
                }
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
