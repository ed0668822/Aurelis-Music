// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.model.Song
import java.text.Normalizer

/**
 * Last check before a third-party provider's row may stand in for a track.
 *
 * [TrackMatcher] ranks candidates; this one only vetoes. It trusts metadata,
 * not audio: a mislabelled upload cannot be detected here. A refusal costs
 * nothing worse than playing the YouTube Music copy.
 */
object TrackVerifier {

    /** Why [candidate] must not play as [target], or null when it may. */
    fun rejection(target: TrackMatcher.Target, candidate: Song): String? {
        // Same title by someone else is a different song, however close the runtime.
        if (TrackMatcher.artistNames(target.artist).isNotEmpty() &&
            !TrackMatcher.sharesArtist(target.artist, candidate.artist)
        ) {
            return "different artist"
        }
        val wanted = searchable(target.title, target.album, target.artist)
        val got = searchable(candidate.title, candidate.albumName, candidate.artist)
        val marker = NO_VOCAL_MARKERS.firstOrNull { " $it " in got && " $it " !in wanted }
        return marker?.let { "no-vocal or imitation version ($it)" }
    }

    fun accepts(target: TrackMatcher.Target, candidate: Song): Boolean =
        rejection(target, candidate) == null

    /** Lowercase words without accents or punctuation, padded for whole-word lookups. */
    private fun searchable(vararg parts: String?): String {
        val text = Normalizer.normalize(parts.filterNotNull().joinToString(" | "), Normalizer.Form.NFD)
            .replace(ACCENTS, "")
            .lowercase(java.util.Locale.ROOT)
        return " " + text.replace(NOT_WORD, " ").trim() + " "
    }

    private val ACCENTS = Regex("[\\u0300-\\u036f]+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    private val NO_VOCAL_MARKERS = listOf(
        "karaoke", "instrumental", "instrumentals", "instrumentale",
        "backing track", "minus one", "off vocal", "no vocals", "without vocals",
        "sin voz", "solo musica", "pista musical",
        "originally performed by", "made famous by", "in the style of", "tribute to",
    )
}
