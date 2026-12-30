// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import java.text.Normalizer
import java.util.Locale

private val combiningMarks = Regex("""\p{M}+""")
private val wordBreaks = Regex("""\s+""")

/** Lower case with accents and marks dropped, so "Beyoncé" is found by "beyonce". */
private fun folded(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKD).replace(combiningMarks, "").lowercase(Locale.ROOT)

/**
 * Add to playlist's Find a playlist: the playlists whose name holds every word
 * of [query], in any order, ignoring case and accents. All of them for a blank
 * query. Kept in the order they came in, which is the library's.
 */
fun <T> filterPlaylists(playlists: List<T>, query: String, name: (T) -> String): List<T> {
    if (query.isBlank()) return playlists
    val words = folded(query).split(wordBreaks).filter { it.isNotEmpty() }
    if (words.isEmpty()) return playlists
    return playlists.filter { playlist ->
        val title = folded(name(playlist))
        words.all { it in title }
    }
}
