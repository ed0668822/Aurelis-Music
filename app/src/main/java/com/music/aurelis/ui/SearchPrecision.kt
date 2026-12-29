package com.music.aurelis.ui

import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.Song
import java.text.Normalizer
import java.util.Locale

/** Only literal metadata can promote a hit above the provider and learned ordering. */
internal class SearchPrecision(input: String) {
    private val query = clean(input)
    private val wanted = editions.findAll(query).map { it.value }.toSet()

    private fun matches(title: String, artist: String): Boolean =
        artist.isNotEmpty() && title.isNotEmpty() &&
            (query == "$title $artist" || query == "$artist $title" ||
                query == "$title de $artist" || query == "$title by $artist")

    fun tier(song: Song): Int {
        if (query.isEmpty()) return 0
        val title = clean(song.title)
        val artist = clean(song.artist)
        val plain = official.replace(title, "").trim()
        if (matches(title, artist) || matches(plain, artist)) return 100
        if (title == query || plain == query) return 95
        val base = editions.replace(plain, " ").replace(spaces, " ").trim()
        val variants = editions.findAll(plain).map { it.value }.toSet()
        if (variants.isNotEmpty() && variants == wanted &&
            clean(editions.replace(query, " ")) in listOf("$base $artist", "$artist $base")) return 98
        if (credits.split(song.artist).any { matches(plain, clean(it)) }) return 90
        if (variants.isNotEmpty() && (matches(base, artist) || base == query)) return 35
        return 0
    }

    private fun track(row: SearchResult): Song? = when (row) {
        is SearchResult.Track -> row.song
        is SearchResult.TopTrack -> row.song
        is SearchResult.Browse -> null
    }

    private fun score(row: SearchResult): Int = when (row) {
        is SearchResult.Browse -> if (clean(row.item.title) == query) 95 else 0
        else -> track(row)?.let(::tier) ?: 0
    }

    fun needsSongs(rows: List<SearchResult>): Boolean =
        query.length >= 3 && rows.none { score(it) >= 90 } &&
            (rows.isEmpty() || rows.any { track(it) != null })

    fun order(rows: List<SearchResult>, highlight: Boolean, original: List<SearchResult> = rows): List<SearchResult> {
        val seen = HashSet<String>()
        val source = if (original !== rows && original.count { score(it) == 95 } > 1) original else rows
        val sorted = source.filter { row ->
            val id = track(row)?.videoId
            id.isNullOrBlank() || seen.add(id)
        }.map { it to score(it) }.sortedByDescending { it.second }
        return sorted.mapIndexed { index, (row, _) ->
            val song = track(row)
            when {
                song == null -> row
                index == 0 && highlight -> SearchResult.TopTrack(song)
                row is SearchResult.TopTrack -> SearchResult.Track(song)
                else -> row
            }
        }
    }

    companion object {
        private val marks = Regex("\\p{M}+")
        private val separators = Regex("[^\\p{L}\\p{N}]+")
        private val spaces = Regex(" +")
        private val credits = Regex("(?i)\\s*(?:,|&|•|·|\\bfeat\\.?|\\bft\\.)\\s*")
        private val official = Regex(" (?:official (?:music )?(?:video|audio)|video oficial|audio oficial|lyrics|letra)$")
        private val editions = Regex("\\b(?:en vivo|live|karaoke|instrumental|remix|cover|acoustic|acustic[ao]|sped up|slowed|remastered(?: [0-9]{4})?|version)\\b")
        private fun clean(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(marks, "").replace(separators, " ").trim()
    }
}
