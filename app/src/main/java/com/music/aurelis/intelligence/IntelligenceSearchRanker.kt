// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.BrowseItem
import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.intelligence.unified.LightweightIntelligenceEngine
import java.text.Normalizer
import java.util.Locale

/**
 * On-device search ranker with intent-aware song/artist disambiguation,
 * [TrackMatcher.parseTitle] version-penalty handling, typo tolerance, and
 * 98-tag acoustic semantic matching. Query text and signals stay on the device.
 */
internal class IntelligenceSearchRanker(
    private val rawQuery: String,
    private val snapshot: IntelligenceSnapshot,
    private val neural: NeuralPreferenceModel?,
    private val lookup: ((Song) -> AcousticSignature?)? = null,
    private val knownArtists: Set<String> = emptySet(),
    intentOverride: SearchIntentResult? = null,
) {
    private val phrase = normalize(rawQuery)
    private val terms = phrase.split(' ').filter(String::isNotEmpty)
    private val queryParts = TrackMatcher.parseTitle(rawQuery)
    private val queryVersions: Set<String> = buildVersionTokens(phrase, queryParts.versions)

    val intent: SearchIntentResult = intentOverride ?: SearchIntentClassifier.classify(
        rawQuery = rawQuery,
        knownArtists = knownArtists + snapshot.tracks.values.mapNotNull { it.artist.takeIf(String::isNotBlank) },
    )

    private val likedGenres by lazy {
        IntelligenceFeedRanker.preferredGenres(snapshot.tracks.values, ArtistFacts::genresFor)
            .map(IntelligenceFeedRanker::genreKey).toSet()
    }
    private val artistGenreScores = mutableMapOf<String, Double>()

    /**
     * Coarse 0..5 relevance tier used for filtering local matches and sorting primary tiers.
     * Preserves exact-title/multi-term tier contract while also recognizing typo-tolerant
     * matches and 98-tag acoustic mood matches.
     */
    fun relevance(song: Song): Int {
        if (terms.isEmpty()) return 0
        val title = normalize(song.title)
        val parsed = TrackMatcher.parseTitle(song.title, song.artist)
        val cleanTitle = parsed.words.joinToString(" ").ifBlank { title }
        val artist = normalize(song.artist)
        val album = normalize(song.albumName.orEmpty())
        val words = "$title $artist $album".split(' ').filter(String::isNotEmpty)

        val lexical = when {
            title == phrase || (cleanTitle == phrase && !hasUnsolicitedVersion(title, parsed.versions)) -> 5
            title.startsWith(phrase) || artist == phrase -> 4
            title.contains(phrase) || artist.startsWith(phrase) -> 3
            terms.all { term -> words.any { it.startsWith(term) } } -> 2
            album.contains(phrase) -> 1
            isFuzzyMatch(words) -> 1
            else -> 0
        }
        if (lexical > 0) return lexical

        if (intent.matchedAcousticTags.isNotEmpty()) {
            val sig = resolveAudio(song, mutableMapOf())
            if (acousticTagMatchCount(sig) > 0) return 1
        }
        return 0
    }

    fun rankSongs(songs: List<Song>): List<Song> = rank(songs) { it }

    /**
     * Ranks catalogue [SearchResult] rows with intent-aware disambiguation across
     * [SearchResult.TopTrack], [SearchResult.Track], and [SearchResult.Browse]
     * while preserving provider layout when ties are broken by taste.
     */
    fun rankResults(rows: List<SearchResult>): List<SearchResult> {
        if (rows.size < 2 || terms.isEmpty()) return rows

        // 1. First rank Track rows in-place with disambiguated relevance + version penalty + preference
        val rankedTracks = rank(rows) { (it as? SearchResult.Track)?.song }

        // 2. Intent-aware top-slot disambiguation across TopTrack, Track, and Browse
        val mutable = rankedTracks.toMutableList()
        when (intent.intent) {
            SearchIntent.ARTIST -> {
                val targetArtist = normalize(intent.artistQuery ?: intent.cleanedQuery)
                val bestArtistIdx = mutable.indexOfFirst { row ->
                    row is SearchResult.Browse &&
                        row.item.type == BrowseType.ARTIST &&
                        artistBrowseMatch(row.item, targetArtist) >= 0.85
                }
                if (bestArtistIdx > 0) {
                    val artistRow = mutable.removeAt(bestArtistIdx)
                    mutable.add(0, artistRow)
                    if (decisionMode == DecisionMode.FALLBACK) decisionMode = DecisionMode.RULES
                }
            }

            SearchIntent.SONG_TITLE, SearchIntent.SONG_BY_ARTIST -> {
                val first = mutable.firstOrNull()
                if (first is SearchResult.TopTrack) {
                    val firstScore = disambiguationScore(first.song)
                    // Only demote TopTrack if it's an unsolicited cover/remix/unrelated song
                    // AND there is a strictly canonical Track matching the query.
                    val firstUnsolicited = hasUnsolicitedVersion(
                        normalize(first.song.title),
                        TrackMatcher.parseTitle(first.song.title, first.song.artist).versions,
                    )
                    val bestCanonicalIdx = mutable.indices.drop(1)
                        .filter { mutable[it] is SearchResult.Track }
                        .maxByOrNull { disambiguationScore((mutable[it] as SearchResult.Track).song) }
                    if (bestCanonicalIdx != null) {
                        val candidateSong = (mutable[bestCanonicalIdx] as SearchResult.Track).song
                        val candScore = disambiguationScore(candidateSong)
                        val candUnsolicited = hasUnsolicitedVersion(
                            normalize(candidateSong.title),
                            TrackMatcher.parseTitle(candidateSong.title, candidateSong.artist).versions,
                        )
                        if (!candUnsolicited && (firstUnsolicited || candScore - firstScore >= 35.0)) {
                            val promoted = mutable.removeAt(bestCanonicalIdx)
                            mutable.add(0, promoted)
                            if (decisionMode == DecisionMode.FALLBACK) decisionMode = DecisionMode.RULES
                        }
                    }
                } else if (first is SearchResult.Browse && first.item.type == BrowseType.ARTIST) {
                    // If intent is SONG_BY_ARTIST (e.g. "Blinding Lights by The Weeknd"), promote exact canonical song
                    if (intent.intent == SearchIntent.SONG_BY_ARTIST) {
                        val bestSongIdx = mutable.indices.drop(1)
                            .filter { mutable[it] is SearchResult.Track || mutable[it] is SearchResult.TopTrack }
                            .maxByOrNull { idx ->
                                val s = when (val r = mutable[idx]) {
                                    is SearchResult.Track -> r.song
                                    is SearchResult.TopTrack -> r.song
                                    else -> null
                                }
                                if (s != null) disambiguationScore(s) else Double.NEGATIVE_INFINITY
                            }
                        if (bestSongIdx != null) {
                            val s = when (val r = mutable[bestSongIdx]) {
                                is SearchResult.Track -> r.song
                                is SearchResult.TopTrack -> r.song
                                else -> null
                            }
                            if (s != null && disambiguationScore(s) >= 85.0) {
                                val promoted = mutable.removeAt(bestSongIdx)
                                mutable.add(0, promoted)
                                if (decisionMode == DecisionMode.FALLBACK) decisionMode = DecisionMode.RULES
                            }
                        }
                    }
                }
            }

            SearchIntent.ALBUM -> {
                val target = normalize(intent.cleanedQuery)
                val albumIdx = mutable.indexOfFirst { row ->
                    row is SearchResult.Browse &&
                        row.item.type == BrowseType.ALBUM &&
                        normalize(row.item.title).contains(target)
                }
                if (albumIdx > 0) {
                    val albumRow = mutable.removeAt(albumIdx)
                    mutable.add(0, albumRow)
                    if (decisionMode == DecisionMode.FALLBACK) decisionMode = DecisionMode.RULES
                }
            }

            SearchIntent.PLAYLIST -> {
                val target = normalize(intent.cleanedQuery)
                val playlistIdx = mutable.indexOfFirst { row ->
                    row is SearchResult.Browse &&
                        row.item.type == BrowseType.PLAYLIST &&
                        normalize(row.item.title).contains(target)
                }
                if (playlistIdx > 0) {
                    val playlistRow = mutable.removeAt(playlistIdx)
                    mutable.add(0, playlistRow)
                    if (decisionMode == DecisionMode.FALLBACK) decisionMode = DecisionMode.RULES
                }
            }

            SearchIntent.MOOD_ACTIVITY, SearchIntent.LOCAL_LIBRARY -> Unit
        }

        return mutable
    }

    var decisionMode = DecisionMode.FALLBACK
        private set

    private fun resolveAudio(song: Song, cached: MutableMap<String, AcousticSignature?>): AcousticSignature? {
        val id = song.localUri ?: song.videoId
        val learned = snapshot.tracks[id]?.acoustic
        if (lookup == null || song.localUri == null || cached.size >= 32) return learned
        if (id !in cached) cached[id] = lookup.invoke(song) ?: learned
        return cached[id]
    }

    private fun <T> rank(rows: List<T>, songOf: (T) -> Song?): List<T> {
        decisionMode = DecisionMode.FALLBACK
        val cached = mutableMapOf<String, AcousticSignature?>()
        val context = rows.asSequence().take(MAX_RANKED).mapNotNull(songOf)
            .filter { relevance(it) == 5 }.mapNotNull { resolveAudio(it, cached) }
            .firstOrNull { it.approvedVector.size == 256 }

        val candidates = rows.take(MAX_RANKED).mapIndexedNotNull { index, row ->
            val song = songOf(row) ?: return@mapIndexedNotNull null
            val rel = relevance(song)
            val sig = resolveAudio(song, cached)
            val acousticBonus = acousticTagMatchCount(sig) * 28.0
            if (rel == 0 && acousticBonus == 0.0) return@mapIndexedNotNull null
            val disamb = disambiguationScore(song) + acousticBonus
            Candidate(index, row, rel, disamb, preference(song, context, sig))
        }
        if (candidates.size < 2) return rows
        val ordered = candidates.sortedWith(
            compareByDescending<Candidate<T>> { it.relevance }
                .thenByDescending { it.disambiguationBucket }
                .thenByDescending { it.preference.second },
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

    /**
     * Separate title/artist/album scoring + unsolicited version penalty using [TrackMatcher.parseTitle].
     */
    internal fun disambiguationScore(song: Song): Double {
        val rawTitle = normalize(song.title)
        val parsed = TrackMatcher.parseTitle(song.title, song.artist)
        val baseTitle = parsed.words.joinToString(" ").ifBlank { rawTitle }
        val artist = normalize(song.artist)
        val album = normalize(song.albumName.orEmpty())

        val targetSong = normalize(intent.songQuery ?: intent.cleanedQuery)
        val targetArtist = normalize(intent.artistQuery ?: intent.cleanedQuery)

        val titleScore = when {
            targetSong.isEmpty() -> 0.0
            rawTitle == targetSong -> 60.0
            baseTitle == targetSong -> 56.0
            baseTitle.startsWith(targetSong) -> 40.0
            baseTitle.contains(targetSong) -> 28.0
            else -> 0.0
        }

        val artistScore = when {
            targetArtist.isEmpty() -> 0.0
            artist == targetArtist -> 55.0
            artist.startsWith(targetArtist) -> 38.0
            artist.contains(targetArtist) -> 24.0
            else -> 0.0
        }

        val albumScore = if (album.isNotEmpty() && album.contains(phrase)) 12.0 else 0.0
        val versionPenalty = if (hasUnsolicitedVersion(rawTitle, parsed.versions)) -45.0 else 0.0

        return when (intent.intent) {
            SearchIntent.SONG_BY_ARTIST -> (titleScore * 1.1) + (artistScore * 1.0) + albumScore + versionPenalty
            SearchIntent.ARTIST -> (artistScore * 1.25) + (titleScore * 0.4) + albumScore + versionPenalty
            SearchIntent.ALBUM -> (albumScore * 2.5) + titleScore * 0.5 + artistScore * 0.5 + versionPenalty
            else -> (titleScore * 1.15) + (artistScore * 0.65) + albumScore + versionPenalty
        }
    }

    private fun hasUnsolicitedVersion(normalizedTitle: String, parsedVersions: Set<String>): Boolean {
        val trackVersions = buildVersionTokens(normalizedTitle, parsedVersions)
        val unsolicited = trackVersions.filter { it in PENALIZED_VERSIONS && it !in queryVersions }
        return unsolicited.isNotEmpty()
    }

    private fun buildVersionTokens(normalizedText: String, parsedVersions: Set<String>): Set<String> {
        val out = LinkedHashSet<String>(parsedVersions)
        val words = normalizedText.split(' ')
        for (marker in PENALIZED_VERSIONS) {
            if (marker.contains(' ')) {
                if (normalizedText.contains(marker)) out += marker
            } else if (marker in words) {
                out += marker
            }
        }
        return out
    }

    private fun artistBrowseMatch(item: BrowseItem, targetArtist: String): Double {
        if (targetArtist.isBlank()) return 0.0
        val title = normalize(item.title)
        return when {
            title == targetArtist -> 1.0
            title.startsWith(targetArtist) || targetArtist.startsWith(title) -> 0.88
            LightweightIntelligenceEngine.boundedLevenshtein(title, targetArtist, 1) <= 1 -> 0.86
            else -> 0.0
        }
    }

    private fun isFuzzyMatch(words: List<String>): Boolean {
        if (terms.isEmpty() || words.isEmpty()) return false
        return terms.all { term ->
            if (term.length < 4) {
                words.any { it.startsWith(term) }
            } else {
                val maxDist = if (term.length >= 7) 2 else 1
                words.any { w ->
                    w.startsWith(term) || LightweightIntelligenceEngine.boundedLevenshtein(w, term, maxDist) <= maxDist
                }
            }
        }
    }

    private fun acousticTagMatchCount(signature: AcousticSignature?): Int {
        if (signature == null || intent.matchedAcousticTags.isEmpty()) return 0
        val songTags = LinkedHashSet<String>()
        signature.tagLabels.forEach { songTags += it.trim().lowercase(Locale.ROOT) }
        signature.topTags.forEach { idx ->
            SearchIntentClassifier.tagNameForIndex(idx)?.let { songTags += it.lowercase(Locale.ROOT) }
        }
        if (songTags.isEmpty()) return 0
        return intent.matchedAcousticTags.count { it.lowercase(Locale.ROOT) in songTags }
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

    private data class Candidate<T>(
        val index: Int,
        val row: T,
        val relevance: Int,
        val disambiguationScore: Double,
        val preference: Pair<Double, Double>,
    ) {
        /** Quantize to 10-point buckets so identical-tier ties fall through cleanly to user preference. */
        val disambiguationBucket: Int get() = (disambiguationScore / 10.0).toInt()
    }

    private companion object {
        const val MAX_RANKED = 250
        val marks = Regex("\\p{M}+")
        val separators = Regex("[^\\p{L}\\p{N}]+")
        val PENALIZED_VERSIONS = setOf(
            "cover", "karaoke", "remix", "sped up", "sped", "slowed", "nightcore",
            "instrumental", "8d", "reverb", "mashup", "tribute", "parody", "ringtone",
        )
        fun normalize(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(marks, "").replace(separators, " ").trim()
    }
}
