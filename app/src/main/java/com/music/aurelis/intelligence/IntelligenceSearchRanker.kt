// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ArtistFacts
import java.text.Normalizer
import java.util.Locale

/** Ranking within a catalogue. Query text and cached listening signals stay on the device. */
internal class IntelligenceSearchRanker(
    query: String,
    private val snapshot: IntelligenceSnapshot,
    private val neural: NeuralPreferenceModel?,
    private val lookup: ((Song) -> AcousticSignature?)? = null,
) {
    private val phrase = normalize(query)
    private val terms = phrase.split(' ').filter(String::isNotEmpty)
    private val likedGenres by lazy {
        IntelligenceFeedRanker.preferredGenres(snapshot.tracks.values, ArtistFacts::genresFor)
            .map(IntelligenceFeedRanker::genreKey).toSet()
    }
    private val artistGenreScores = mutableMapOf<String, Double>()

    fun relevance(song: Song): Int {
        if (terms.isEmpty()) return 0
        val title = normalize(song.title)
        val artist = normalize(song.artist)
        val album = normalize(song.albumName.orEmpty())
        val words = "$title $artist $album".split(' ')
        return when {
            title == phrase -> 5
            title.startsWith(phrase) || artist == phrase -> 4
            title.contains(phrase) || artist.startsWith(phrase) -> 3
            terms.all { term -> words.any { it.startsWith(term) } } -> 2
            album.contains(phrase) -> 1
            else -> 0
        }
    }

    fun rankSongs(songs: List<Song>): List<Song> = rank(songs) { it }

    /** Keep the provider's top hit, sections and unrelated results in their original slots. */
    fun rankResults(rows: List<SearchResult>): List<SearchResult> =
        rank(rows) { (it as? SearchResult.Track)?.song }

    var decisionMode = DecisionMode.FALLBACK
        private set

    private fun <T> rank(rows: List<T>, songOf: (T) -> Song?): List<T> {
        decisionMode = DecisionMode.FALLBACK
        val cached = mutableMapOf<String, AcousticSignature?>()
        fun audio(song: Song): AcousticSignature? {
            val id = song.localUri ?: song.videoId
            val learned = snapshot.tracks[id]?.acoustic
            if (lookup == null || song.localUri == null || cached.size >= 32) return learned
            if (id !in cached) cached[id] = lookup.invoke(song) ?: learned
            return cached[id]
        }
        val context = rows.asSequence().take(MAX_RANKED).mapNotNull(songOf)
            .filter { relevance(it) == 5 }.mapNotNull(::audio)
            .firstOrNull { it.approvedVector.size == 256 }
        val candidates = rows.take(MAX_RANKED).mapIndexedNotNull { index, row ->
            val song = songOf(row) ?: return@mapIndexedNotNull null
            val relevance = relevance(song)
            if (relevance == 0) null else Candidate(index, row, relevance, preference(song, context, audio(song)))
        }
        if (candidates.size < 2) return rows
        val ordered = candidates.sortedWith(
            compareByDescending<Candidate<T>> { it.relevance }.thenByDescending { it.preference.second },
        )
        if (ordered == candidates) return rows
        decisionMode = when {
            candidates.any { it.preference.first != 0.0 } -> DecisionMode.NEURAL
            candidates.any { it.preference.second != 0.0 } -> DecisionMode.LEARNING
            else -> DecisionMode.RULES
        }
        return rows.toMutableList().apply {
            candidates.forEachIndexed { index, candidate -> this[candidate.index] = ordered[index].row }
        }
    }

    private fun preference(song: Song, context: AcousticSignature?, target: AcousticSignature?): Pair<Double, Double> {
        val learned = snapshot.tracks[song.localUri ?: song.videoId]
        val rating = (learned?.rating ?: 0) * 20.0
        val similarity = if (context != null && target != null) {
            AcousticTasteProfile.approvedSimilarity(context.approvedVector, target.approvedVector)
                ?.let { (2.0 * it - 1.0) * 6.0 } ?: 0.0
        } else 0.0
        val genre = if (likedGenres.isEmpty()) 0.0 else artistGenreScores.getOrPut(song.artist) {
            if (ArtistFacts.genresFor(song.artist).any { IntelligenceFeedRanker.genreKey(it) in likedGenres }) 3.0 else 0.0
        }
        val neuralPoints = neural?.boost(song.artist, song.albumName, learned?.acoustic) ?: 0.0
        val score = rating + snapshot.model().boost(song.artist, song.albumName) + similarity + genre +
            (snapshot.acousticTaste(128)?.boost(target) ?: 0.0) + neuralPoints
        return neuralPoints to score
    }

    private data class Candidate<T>(val index: Int, val row: T, val relevance: Int, val preference: Pair<Double, Double>)

    private companion object {
        const val MAX_RANKED = 250
        val marks = Regex("\\p{M}+")
        val separators = Regex("[^\\p{L}\\p{N}]+")
        fun normalize(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(marks, "").replace(separators, " ").trim()
    }
}
