// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.Song
import java.text.Normalizer
import java.util.Locale

/** Adapters for inputs already available on-device. No fetching, training from Replay or mutations. */
internal object IntelligenceFeedRanker {
    private const val HOME_MIX_CAP = 24
    private const val HOME_MIX_MIN = 3
    private const val EXPLORE_GENRES_CAP = 12

    private fun Song.key(): String = localUri?.takeIf { it.isNotBlank() } ?: videoId

    fun home(
        ranker: PreparedMusicRanker,
        songs: List<Song>,
        includeOnline: Boolean,
        context: AcousticSignature? = null,
        cached: Map<String, AcousticSignature> = emptyMap(),
    ): HomeIntelligenceRanking {
        val candidates = songs.asSequence().filter { includeOnline || !it.localUri.isNullOrBlank() }
            .distinctBy { it.key() }.take(LocalMusicIntelligence.MAX_CANDIDATES).toList()
        val byId = candidates.associateBy { it.key() }
        val rejected = songs.asSequence().map { it.key() }.filter(ranker::isExplicitlyRejected).toSet()
        val ranked = ranker.rank(MusicRankingRequest(
            goal = MusicRankingGoal.HOME,
            candidates = candidates.map { MusicCandidate(it.key(), it.artist, it.albumName, cached[it.key()]) },
            current = context,
            limit = candidates.size,
        ))
        val positive = ranked.filter { result ->
            result.confidence != MusicConfidence.NONE && result.score > 0 &&
                result.signals.none { it.reason == MusicReason.EXPLICIT_RATING && it.points < 0 }
        }
        val mix = if (positive.size >= HOME_MIX_MIN) {
            diversifyMix(positive).mapNotNull { byId[it.candidate.id] }
        } else emptyList()
        return HomeIntelligenceRanking(
            if (ranked.none { it.signals.isNotEmpty() }) emptyMap()
            else ranked.mapIndexed { index, candidate -> candidate.candidate.id to index }.toMap(),
            mix,
            rejected,
            if (mix.isEmpty()) DecisionMode.FALLBACK else positive.decisionMode(),
        )
    }

    /**
     * Join a bounded shortlist with a small penalty for repeating a recent
     * artist/album. Never promote non-positive candidates or invent variety
     * when the evidence all points to the same artist.
     */
    private fun diversifyMix(ordered: List<RankedMusicCandidate>): List<RankedMusicCandidate> {
        val pool = ordered.take(HOME_MIX_CAP * 4).toMutableList()
        val picked = mutableListOf<RankedMusicCandidate>()
        repeat(minOf(HOME_MIX_CAP, pool.size)) {
            val recent = picked.takeLast(3).map { it.candidate }
            val index = pool.indices.maxByOrNull { i ->
                val item = pool[i].candidate
                val artist = intelligenceKey(item.artist)
                val album = intelligenceKey(item.album)
                val sameArtist = if (artist == null) 0 else recent.count { intelligenceKey(it.artist) == artist }
                val sameAlbum = if (artist == null || album == null) 0 else recent.count {
                    intelligenceKey(it.artist) == artist && intelligenceKey(it.album) == album
                }
                pool[i].score - sameArtist * 4.0 - sameAlbum * 1.5
            } ?: return picked
            picked += pool.removeAt(index)
        }
        return picked
    }

    /** Keep untouched positions for songs not eligible for the on-device ranker. */
    fun reorderHomeMix(songs: List<Song>, ranking: HomeIntelligenceRanking): List<Song> {
        val eligible = if (ranking.rejectedIds.isEmpty()) songs else songs.filterNot { it.key() in ranking.rejectedIds }
        if (ranking.orderById.isEmpty()) return eligible
        val ordered = eligible.filter { it.key() in ranking.orderById }
            .sortedBy { ranking.orderById.getValue(it.key()) }.iterator()
        return eligible.map { if (it.key() in ranking.orderById) ordered.next() else it }
    }

    /**
     * Evidence belongs to the AI's erasable memory, not historical Replay.
     * Implicit evidence requires a lead of at least two plays for one track,
     * then either a stronger track/several tracks or an explicit like for the genre.
     */
    fun preferredGenres(
        tracks: Collection<LearnedTrack>,
        cachedGenresFor: (String) -> List<String>,
    ): List<String> {
        if (tracks.isEmpty()) return emptyList()
        val byArtist = mutableMapOf<String, List<String>>()
        val perArtistGenre = linkedMapOf<Pair<String, String>, GenreEvidence>()
        tracks.forEach { track ->
            val artist = intelligenceKey(track.artist) ?: return@forEach
            val margin = (track.plays.coerceIn(0, 5) - track.skips.coerceIn(0, 5))
            val positive = when {
                track.rating == 1 -> 5
                track.rating == -1 -> 0
                margin >= 2 -> margin
                else -> 0
            }
            val negative = when {
                track.rating == -1 -> 5
                track.rating == 1 -> 0
                margin <= -2 -> -margin
                else -> 0
            }
            if (positive == 0 && negative == 0) return@forEach
            byArtist.getOrPut(artist) { cachedGenresFor(track.artist).distinctBy(::genreKey) }
                .forEach genre@{ name ->
                    val key = genreKey(name)
                    if (key.isEmpty()) return@genre
                    val evidence = perArtistGenre.getOrPut(artist to key) { GenreEvidence(name) }
                    evidence.positive += positive
                    evidence.negative += negative
                    if (positive > 0) evidence.supportingTracks++
                }
        }
        // A large discography from one artist must not drown out independent votes.
        val totals = linkedMapOf<String, GenreEvidence>()
        perArtistGenre.forEach { (artistGenre, votes) ->
            val genre = totals.getOrPut(artistGenre.second) { GenreEvidence(votes.label) }
            genre.positive += votes.positive.coerceAtMost(8)
            genre.negative += votes.negative.coerceAtMost(8)
            genre.supportingTracks += votes.supportingTracks.coerceAtMost(2)
        }
        return totals.values.asSequence().filter {
            it.positive - it.negative >= 3 && (it.positive >= 4 || it.supportingTracks >= 2)
        }.sortedByDescending { it.positive - it.negative }.take(EXPLORE_GENRES_CAP).map { it.label }.toList()
    }

    /** Compare complete, normalized genre labels; never classify free-form moods by substring. */
    fun filterExplore(sections: List<MoodGenreSection>, genres: List<String>): List<MoodGenreSection> {
        val weights = genres.mapIndexed { order, name -> genreKey(name) to order }.toMap()
        if (weights.isEmpty()) return emptyList()
        val seen = HashSet<Pair<String, String?>>()
        return sections.mapNotNull { section ->
            val items = section.items.filter { it.browseId.isNotBlank() && genreKey(it.title) in weights }
                .sortedBy { weights.getValue(genreKey(it.title)) }
                .filter { seen.add(it.browseId to it.params) }
            section.copy(items = items).takeIf { items.isNotEmpty() }
        }.sortedBy { section -> weights.getValue(genreKey(section.items.first().title)) }
    }

    /** A new profile or an unmatched catalogue must not hide the normal Explore page. */
    fun exploreOrFallback(sections: List<MoodGenreSection>, genres: List<String>): List<MoodGenreSection> =
        filterExplore(sections, genres).ifEmpty { sections }

    private data class GenreEvidence(
        val label: String,
        var positive: Int = 0,
        var negative: Int = 0,
        var supportingTracks: Int = 0,
    )

    internal fun genreKey(name: String): String {
        val key = Normalizer.normalize(name, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            .replace(DIACRITICS, "").replace("&", " and ").replace(SEPARATORS, " ").trim()
        return GENRE_ALIASES[key] ?: key
    }

    private val DIACRITICS = Regex("\\p{M}+")
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
    // Narrow equivalences used by common localized catalogue labels; unknown
    // languages still match identical labels, rather than guessing by words.
    private val GENRE_ALIASES = mapOf(
        "hiphop" to "hip hop", "hip hop and rap" to "hip hop", "hip hop rap" to "hip hop",
        "randb" to "r and b", "rnb" to "r and b", "rhythm and blues" to "r and b",
        "kpop" to "k pop", "jpop" to "j pop", "cpop" to "c pop", "lofi" to "lo fi",
        "electronica" to "electronic", "musica electronica" to "electronic",
        "musique electronique" to "electronic", "elektronische musik" to "electronic",
        "musica clasica" to "classical", "musica classica" to "classical", "musique classique" to "classical",
        "klassik" to "classical", "musica latina" to "latin", "musiques latines" to "latin",
        "musica country" to "country", "musica folk" to "folk",
    )
}

internal data class HomeIntelligenceRanking(
    val orderById: Map<String, Int> = emptyMap(),
    val mix: List<Song> = emptyList(),
    val rejectedIds: Set<String> = emptySet(),
    val decisionMode: DecisionMode = DecisionMode.FALLBACK,
)
