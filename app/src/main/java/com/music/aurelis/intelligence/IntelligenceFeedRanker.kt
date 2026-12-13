// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.innertube.InnertubeParser
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.MoodGenre
import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.ShelfItem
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
     * Organizes the complete Home feed without changing its presentation.
     * Recents retain chronological order; duplicate tracks/collections are
     * removed after their first occurrence, and learned tracks & collections are
     * ranked inside each shelf while unknown items retain their relative positions.
     */
    fun normalizedTrackKey(title: String, artist: String): String {
        val cleanTitle = Normalizer.normalize(title, Normalizer.Form.NFKD)
            .replace(DIACRITICS, "")
            .replace(BRACKET_SUFFIX, " ")
            .lowercase(Locale.ROOT)
            .replace(SEPARATORS, " ")
            .trim()
        if (cleanTitle.isEmpty()) return ""
        val cleanArtist = Normalizer.normalize(artist, Normalizer.Form.NFKD)
            .replace(DIACRITICS, "")
            .lowercase(Locale.ROOT)
            .replace(SEPARATORS, " ")
            .trim()
        return if (cleanArtist.isEmpty()) cleanTitle else "$cleanTitle|$cleanArtist"
    }

    fun deduplicateSongs(songs: List<Song>): List<Song> {
        val seenIds = HashSet<String>()
        val seenKeys = HashSet<String>()
        return songs.filter { song ->
            val idOk = seenIds.add(song.key())
            if (!idOk) return@filter false
            val key = normalizedTrackKey(song.title, song.artist)
            key.isEmpty() || seenKeys.add(key)
        }
    }

    /** Normalized title without parenthetical suffixes for strict title+artist collision checks. */
    fun normalizedTitleOnly(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFKD)
            .replace(DIACRITICS, "")
            .replace(BRACKET_SUFFIX, " ")
            .lowercase(Locale.ROOT)
            .replace(SEPARATORS, " ")
            .trim()

    /**
     * Strict title + artist validation for Recommendations:
     * - Drops tracks missing a valid title or artist.
     * - Prevents homonym collisions where a candidate shares the exact normalized title
     *   of a known/listened song but belongs to a different artist.
     * - Boosts candidates matching preferred artists or learned Replay genres.
     */
    fun filterStrictRecommendations(
        candidates: List<Song>,
        knownSongs: Collection<Song>,
        preferredArtists: Set<String>,
        preferredGenres: List<String>,
    ): List<Song> {
        if (candidates.isEmpty()) return emptyList()
        val knownArtistsByTitle = HashMap<String, MutableSet<String>>()
        knownSongs.forEach { song ->
            val titleKey = normalizedTitleOnly(song.title)
            val artistKey = intelligenceKey(song.artist)
            if (titleKey.isNotEmpty() && !artistKey.isNullOrBlank()) {
                knownArtistsByTitle.getOrPut(titleKey) { HashSet() }.add(artistKey)
            }
        }
        val normalizedArtists = preferredArtists.mapNotNull(::intelligenceKey).toSet()
        val normalizedGenres = preferredGenres.map(::genreKey).filter { it.length >= 3 }.toSet()

        val valid = deduplicateSongs(candidates).filter { song ->
            val titleKey = normalizedTitleOnly(song.title)
            val artistKey = intelligenceKey(song.artist)
            if (titleKey.isEmpty() || artistKey.isNullOrBlank()) return@filter false
            val expectedArtists = knownArtistsByTitle[titleKey]
            if (expectedArtists != null && expectedArtists.isNotEmpty()) {
                // Same song title as a known track: require matching artist so covers/homonyms never slip in.
                expectedArtists.any { expected ->
                    artistKey == expected || artistKey.contains(expected) || expected.contains(artistKey)
                }
            } else {
                true
            }
        }

        if (valid.size < 2 || (normalizedArtists.isEmpty() && normalizedGenres.isEmpty())) return valid
        return valid.withIndex().sortedWith(
            compareByDescending<IndexedValue<Song>> { (_, song) ->
                var score = 0
                val artistKey = intelligenceKey(song.artist)
                if (artistKey != null && artistKey in normalizedArtists) score += 24
                val meta = "${song.title} ${song.artist} ${song.albumName.orEmpty()}".lowercase(Locale.ROOT)
                if (normalizedGenres.any { meta.contains(it) }) score += 10
                if (!song.isVideo) score += 3
                score
            }.thenBy { it.index },
        ).map { it.value }
    }

    /** Identifies Recents / Listen Again / History shelves across locales without stealing recommendation shelves. */
    fun isRecentsOrHistoryShelf(title: String): Boolean {
        val lower = title.lowercase(Locale.ROOT).trim()
        if (lower.isEmpty()) return false
        return lower == "recents" ||
            lower.contains("recent") ||
            lower.contains("recient") ||
            lower.contains("escuchado") ||
            lower.contains("volver a escuchar") ||
            lower.contains("escuchar de nuevo") ||
            lower.contains("listen again") ||
            lower.contains("history") ||
            lower.contains("historial") ||
            lower.contains("récent") ||
            lower.contains("zuletzt") ||
            lower.contains("最近") ||
            lower.contains("최근")
    }

    /** Identifies personalized YouTube Music mix shelves ("Mixed for you", "Mixes para ti", etc.). */
    fun isPersonalizedMixShelf(title: String): Boolean {
        val lower = title.lowercase(Locale.ROOT).trim()
        if (lower.isEmpty()) return false
        return lower.contains("mixed for you") ||
            lower.contains("mixes for you") ||
            lower.contains("mixes para ti") ||
            lower.contains("mezclas para ti") ||
            lower.contains("your mixes") ||
            lower.contains("tus mixes") ||
            lower.contains("my mixes") ||
            lower.contains("mis mixes") ||
            lower.contains("supermix") ||
            (lower.contains("mix") && (lower.contains("you") || lower.contains("ti") || lower.contains("pour vous")))
    }

    private fun shelfItemRankKey(item: ShelfItem): String? =
        item.videoId?.takeIf { it.isNotBlank() }
            ?: item.browseId?.takeIf { it.isNotBlank() }?.let { "browse:$it" }

    fun organizeHome(
        shelves: List<HomeShelf>,
        ranker: PreparedMusicRanker,
        learned: Map<String, LearnedTrack>,
    ): List<HomeShelf> {
        val seenTracks = HashSet<String>()
        val seenCollections = HashSet<String>()
        val seenTrackKeys = HashSet<String>()
        val seenShelfKeys = HashSet<String>()
        return shelves.mapNotNull { shelf ->
            val shelfKey = genreKey(shelf.title)
            if (shelfKey.isNotEmpty() && !seenShelfKeys.add(shelfKey)) return@mapNotNull null
            val isRecents = isRecentsOrHistoryShelf(shelf.title)
            val unique = shelf.items.filter { item ->
                val trackId = item.videoId?.takeIf { it.isNotBlank() }
                if (trackId != null && !isRecents && ranker.isExplicitlyRejected(trackId)) {
                    return@filter false
                }
                val collectionId = item.browseId?.takeIf { it.isNotBlank() }
                val primaryOk = when {
                    trackId != null -> seenTracks.add(trackId)
                    collectionId != null -> seenCollections.add(collectionId)
                    else -> true
                }
                if (!primaryOk) return@filter false
                val artist = InnertubeParser.artistOf(item)
                val semanticKey = normalizedTrackKey(item.title, artist)
                semanticKey.isEmpty() || seenTrackKeys.add(semanticKey)
            }
            if (unique.isEmpty()) return@mapNotNull null
            val hasTasteEvidence = learned.isNotEmpty()
            val candidates = unique.mapNotNull { item ->
                val trackId = item.videoId?.takeIf { it.isNotBlank() }
                val browseId = item.browseId?.takeIf { it.isNotBlank() }
                when {
                    trackId != null -> {
                        val track = learned[trackId]
                        when {
                            track != null -> MusicCandidate(trackId, track.artist, track.album)
                            hasTasteEvidence -> {
                                val artist = InnertubeParser.artistOf(item)
                                if (artist.isNotBlank()) MusicCandidate(trackId, artist, null) else null
                            }
                            else -> null
                        }
                    }
                    browseId != null && hasTasteEvidence -> {
                        val artist = InnertubeParser.artistOf(item)
                        if (artist.isNotBlank()) MusicCandidate("browse:$browseId", artist, item.title) else null
                    }
                    else -> null
                }
            }
            val order = if (candidates.isEmpty() || isRecents) emptyMap()
            else ranker.rank(MusicRankingRequest(
                goal = MusicRankingGoal.HOME,
                candidates = candidates,
                limit = candidates.size,
            )).mapIndexed { index, result -> result.candidate.id to index }.toMap()
            if (order.isEmpty()) shelf.copy(items = unique)
            else {
                val sorted = unique.filter { item -> shelfItemRankKey(item)?.let(order::containsKey) == true }
                    .sortedBy { item -> shelfItemRankKey(item)?.let(order::get) }
                    .iterator()
                shelf.copy(items = unique.map { item ->
                    if (shelfItemRankKey(item)?.let(order::containsKey) == true) sorted.next() else item
                })
            }
        }
    }

    /**
     * Ranks Explore shelf items (Featured Release & New Releases) by personal artist
     * and genre affinity so unrelated releases never hijack the top hero card when
     * the user has real listening history.
     */
    fun rankExploreItems(
        items: List<ShelfItem>,
        preferredArtists: Set<String>,
        preferredGenres: List<String>,
        ranker: PreparedMusicRanker? = null,
    ): List<ShelfItem> {
        if (items.size < 2 || (preferredArtists.isEmpty() && preferredGenres.isEmpty() && ranker == null)) {
            return items
        }
        val normalizedArtists = preferredArtists.mapNotNull(::intelligenceKey).toSet()
        val normalizedGenres = preferredGenres.map(::genreKey).filter { it.isNotEmpty() }.toSet()
        val rankScores = if (ranker != null) {
            val cands = items.mapNotNull { item ->
                val id = item.videoId ?: item.browseId ?: return@mapNotNull null
                val artist = InnertubeParser.artistOf(item)
                if (artist.isBlank() && item.videoId == null) return@mapNotNull null
                MusicCandidate(id, artist, item.title)
            }
            if (cands.isEmpty()) emptyMap()
            else ranker.rank(MusicRankingRequest(MusicRankingGoal.HOME, cands, limit = cands.size))
                .associate { it.candidate.id to it.score }
        } else emptyMap()

        return items.withIndex().sortedWith(
            compareByDescending<IndexedValue<ShelfItem>> { (_, item) ->
                val id = item.videoId ?: item.browseId
                if (id != null && ranker?.isExplicitlyRejected(id) == true) return@compareByDescending -1000.0
                val artistText = InnertubeParser.artistOf(item)
                val artistKey = intelligenceKey(artistText)
                val fullLower = "${item.title} ${item.subtitle}".lowercase(Locale.ROOT)
                var score = id?.let(rankScores::get) ?: 0.0
                if (artistKey != null && artistKey in normalizedArtists) score += 25.0
                else if (normalizedArtists.any { it.length >= 3 && fullLower.contains(it) }) score += 16.0
                if (normalizedGenres.any { it.length >= 3 && fullLower.contains(it) }) score += 8.0
                score
            }.thenBy { it.index },
        ).map { it.value }
    }

    /**
     * Put strongest exact genre matches first while retaining the complete
     * server catalogue. Unmatched categories keep their original relative order.
     */
    fun orderExplore(sections: List<MoodGenreSection>, genres: List<String>): List<MoodGenreSection> {
        if (sections.isEmpty() || genres.isEmpty()) return sections
        val weights = genres.mapIndexed { index, name -> genreKey(name) to index }.toMap()
        return sections.withIndex().map { (sectionIndex, section) ->
            val items = section.items.withIndex().sortedWith(
                compareBy<IndexedValue<MoodGenre>> { weights[genreKey(it.value.title)] ?: Int.MAX_VALUE }
                    .thenBy { it.index },
            ).map { it.value }
            val firstMatch = items.minOfOrNull { weights[genreKey(it.title)] ?: Int.MAX_VALUE }
                ?: Int.MAX_VALUE
            Triple(sectionIndex, firstMatch, section.copy(items = items))
        }.sortedWith(compareBy<Triple<Int, Int, MoodGenreSection>> { it.second }.thenBy { it.first })
            .map { it.third }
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
            val catalogGenres = byArtist.getOrPut(artist) { cachedGenresFor(track.artist).distinctBy(::genreKey) }
            val resolvedGenres = if (catalogGenres.isNotEmpty()) {
                catalogGenres
            } else {
                track.acoustic?.tagLabels?.distinctBy(::genreKey).orEmpty()
            }
            resolvedGenres.forEach genre@{ name ->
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

    /** Identifies Music Video / Video shelves across locales so strict taste filtering applies. */
    fun isMusicVideoShelf(title: String): Boolean {
        val lower = title.lowercase(Locale.ROOT)
        return lower.contains("music video") ||
            lower.contains("video musical") ||
            lower.contains("videos musicales") ||
            lower.contains("vídeo") ||
            lower.contains("videoclip") ||
            (lower.contains("mv") && (lower.contains("music") || lower.contains("top") || lower.contains("recommended")))
    }

    private val OFF_TASTE_VIDEO_NOISE = listOf(
        "lingerie", "bikini", "underwear", "ropa interior", "sexy dance", "twerk",
        "hot girl", "babes", "try on haul", "onlyfans", "strip", "erotic", "sensual dance",
        "beach girls", "club girls", "model walk", "swimsuit",
    )

    private fun isSuspiciousOffTasteVideo(item: ShelfItem): Boolean {
        val text = "${item.title} ${item.subtitle}".lowercase(Locale.ROOT)
        return OFF_TASTE_VIDEO_NOISE.any { text.contains(it) }
    }

    /**
     * Filters and ranks a Home shelf's items:
     * - Blocks off-taste/inappropriate music videos unrelated to the user's artists/genres.
     * - When [aiEnabled] is true, ranks via [rankExploreItems] (AUI 2.0 + acoustic/taste profile).
     * - When [aiEnabled] is false, applies a lightweight Basic History fallback using known
     *   artists/favorites so disabling AI still personalizes the feed cleanly.
     */
    /** Generic catalog shelves (Trending / Charts / New releases) not tailored to listening history. */
    /** Identifies Top Music / Charts / Popular Hits shelves used as cold-start anchor. */
    fun isTopMusicOrChartShelf(title: String): Boolean {
        val lower = title.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        return lower.contains("top songs") ||
            lower.contains("top music") ||
            lower.contains("top charts") ||
            lower.contains("top 100") ||
            lower.contains("top artists") ||
            lower.contains("charts") ||
            lower.contains("canciones populares") ||
            lower.contains("éxitos") ||
            lower.contains("exitos") ||
            lower.contains("listas de éxitos") ||
            lower.contains("listas de exitos") ||
            lower.contains("música top") ||
            lower.contains("musica top") ||
            lower.contains("popular songs") ||
            lower == "trending" ||
            lower.startsWith("trending songs") ||
            lower.startsWith("tendencias")
    }

    fun isGenericUnpersonalizedShelf(title: String): Boolean {
        val lower = title.trim().lowercase(Locale.ROOT)
        if (
            lower.contains("for you") ||
            lower.contains("para ti") ||
            lower.contains("pour vous") ||
            lower.contains("für dich") ||
            lower.contains("per te") ||
            lower.contains("para você") ||
            lower.contains("para voce")
        ) {
            return false
        }
        return lower == "trending" ||
            lower == "albums & singles" ||
            lower == "new albums & singles" ||
            lower.startsWith("trending ") ||
            lower.startsWith("tendencias") ||
            lower.contains("álbumes y sencillos") ||
            lower.contains("albumes y sencillos") ||
            lower.contains("top charts") ||
            lower.contains("listas de éxitos") ||
            lower.contains("listas de exitos")
    }

    /**
     * Orders Home shelves based on user state:
     * - Cold-start (guest with no listening history): promotes Top Music / Charts first
     *   and suppresses random Music Video shelves so unfamiliar niche videos never lead.
     * - Signed-in YouTube Music: keeps personalized YT Music shelves first and ranks by AI/taste.
     * - Guest with local listening history: promotes shelves matching listened artists/genres.
     */
    fun orderShelvesForHome(
        shelves: List<HomeShelf>,
        hasPersonalProfile: Boolean,
        signedIn: Boolean,
        preferredArtists: Set<String>,
        preferredGenres: List<String>,
    ): List<HomeShelf> {
        if (shelves.isEmpty()) return emptyList()
        if (!hasPersonalProfile) {
            val cleanColdStart = shelves.filterNot { isMusicVideoShelf(it.title) }
            val pool = if (cleanColdStart.isNotEmpty()) cleanColdStart else shelves
            return pool.withIndex().sortedWith(
                compareByDescending<IndexedValue<HomeShelf>> { (_, shelf) ->
                    when {
                        isTopMusicOrChartShelf(shelf.title) -> 100
                        shelf.items.any { !it.isVideo && it.videoId != null } -> 40
                        shelf.items.any { it.browseId != null } -> 20
                        else -> 0
                    }
                }.thenBy { it.index },
            ).map { it.value }
        }

        val normalizedArtists = preferredArtists.mapNotNull(::intelligenceKey).toSet()
        val normalizedGenres = preferredGenres.map(::genreKey).filter { it.length >= 3 }.toSet()
        val filtered = shelves.filterNot { isGenericUnpersonalizedShelf(it.title) }
        val pool = if (filtered.size >= 2) filtered else shelves
        if (normalizedArtists.isEmpty() && normalizedGenres.isEmpty()) return pool

        return pool.withIndex().sortedWith(
            compareByDescending<IndexedValue<HomeShelf>> { (_, shelf) ->
                var score = 0
                if (signedIn && isPersonalizedMixShelf(shelf.title)) score += 35
                if (isMusicVideoShelf(shelf.title)) score -= 25
                val matches = shelf.items.count { item ->
                    val artistKey = intelligenceKey(InnertubeParser.artistOf(item))
                    val fullLower = "${item.title} ${item.subtitle}".lowercase(Locale.ROOT)
                    (artistKey != null && artistKey in normalizedArtists) ||
                        normalizedArtists.any { it.length >= 3 && fullLower.contains(it) } ||
                        normalizedGenres.any { fullLower.contains(it) }
                }
                score + (matches.coerceAtMost(8) * 10)
            }.thenBy { it.index },
        ).map { it.value }
    }

    fun filterAndRankHomeShelfItems(
        shelfTitle: String,
        items: List<ShelfItem>,
        preferredArtists: Set<String>,
        preferredGenres: List<String>,
        aiEnabled: Boolean,
        ranker: PreparedMusicRanker? = null,
    ): List<ShelfItem> {
        if (items.isEmpty()) return emptyList()
        val isVideoShelf = isMusicVideoShelf(shelfTitle)
        val isChartShelf = isTopMusicOrChartShelf(shelfTitle)
        val normalizedArtists = preferredArtists.mapNotNull(::intelligenceKey).toSet()
        val normalizedGenres = preferredGenres.map(::genreKey).filter { it.length >= 3 }.toSet()
        val hasTasteSignals = normalizedArtists.isNotEmpty() || normalizedGenres.isNotEmpty()

        // On cold start (no listening history yet), suppress random Music Video shelves completely
        // so niche/unfamiliar YouTube video uploads do not hijack Home.
        if (isVideoShelf && !hasTasteSignals) return emptyList()

        val safeItems = items.filter { item ->
            if (isVideoShelf || item.isVideo) {
                if (isSuspiciousOffTasteVideo(item)) return@filter false
                if (!hasTasteSignals) {
                    // Cold-start guest: allow non-video songs and official chart entries, drop random videos.
                    if (item.isVideo && !isChartShelf) return@filter false
                } else {
                    val artistKey = intelligenceKey(InnertubeParser.artistOf(item))
                    val fullLower = "${item.title} ${item.subtitle}".lowercase(Locale.ROOT)
                    val matchesArtist = (artistKey != null && artistKey in normalizedArtists) ||
                        normalizedArtists.any { it.length >= 3 && fullLower.contains(it) }
                    val matchesGenre = normalizedGenres.any { fullLower.contains(it) }
                    if ((isVideoShelf || item.isVideo) && !isChartShelf && !matchesArtist && !matchesGenre) {
                        return@filter false
                    }
                }
            }
            true
        }

        if (safeItems.isEmpty()) return emptyList()
        return if (aiEnabled) {
            rankExploreItems(
                items = safeItems,
                preferredArtists = preferredArtists,
                preferredGenres = preferredGenres,
                ranker = ranker,
            )
        } else {
            rankBasicShelfByHistory(safeItems, normalizedArtists)
        }
    }

    /** Lightweight deterministic fallback when Aurelis Intelligence is disabled. */
    fun rankBasicSongsByHistory(
        songs: List<Song>,
        preferredArtists: Set<String>,
        favoriteIds: Set<String>,
    ): List<Song> {
        if (songs.size < 2) return songs
        val normalizedArtists = preferredArtists.mapNotNull(::intelligenceKey).toSet()
        return songs.withIndex().sortedWith(
            compareByDescending<IndexedValue<Song>> { (_, song) ->
                var score = 0
                if (song.videoId in favoriteIds) score += 20
                val artistKey = intelligenceKey(song.artist)
                if (artistKey != null && artistKey in normalizedArtists) score += 15
                if (!song.isVideo) score += 2
                score
            }.thenBy { it.index },
        ).map { it.value }
    }

    private fun rankBasicShelfByHistory(
        items: List<ShelfItem>,
        normalizedArtists: Set<String>,
    ): List<ShelfItem> {
        if (items.size < 2 || normalizedArtists.isEmpty()) return items
        return items.withIndex().sortedWith(
            compareByDescending<IndexedValue<ShelfItem>> { (_, item) ->
                val artistKey = intelligenceKey(InnertubeParser.artistOf(item))
                val fullLower = "${item.title} ${item.subtitle}".lowercase(Locale.ROOT)
                when {
                    artistKey != null && artistKey in normalizedArtists -> 20
                    normalizedArtists.any { it.length >= 3 && fullLower.contains(it) } -> 12
                    else -> 0
                }
            }.thenBy { it.index },
        ).map { it.value }
    }

    private val SEARCH_SUGGESTION_NOISE = listOf(
        "reaction", "reacts to", "tiktok", "ringtone", "karaoke", "8d audio",
        "slowed + reverb", "nightcore", "parody", "meme", "fortnite", "roblox",
        "minecraft", "gacha", "lyrics prank", "shorts",
    )

    /**
     * Cleans and ranks search autocomplete suggestions so queries like "Linkin Park"
     * prioritize relevant artist/track completions over noisy or unrelated terms.
     */
    fun refineSearchSuggestions(
        query: String,
        rawSuggestions: List<String>,
        preferredArtists: Set<String> = emptySet(),
    ): List<String> {
        val cleanQuery = query.trim().lowercase(Locale.ROOT)
        if (cleanQuery.isEmpty() || rawSuggestions.isEmpty()) return rawSuggestions
        val queryTokens = cleanQuery.split(Regex("\\s+")).filter { it.length >= 2 }
        val normalizedArtists = preferredArtists.mapNotNull(::intelligenceKey).toSet()

        val seen = HashSet<String>()
        val filtered = rawSuggestions.map { it.trim() }.filter { candidate ->
            if (candidate.isBlank()) return@filter false
            val lower = candidate.lowercase(Locale.ROOT)
            if (!seen.add(lower)) return@filter false
            if (SEARCH_SUGGESTION_NOISE.any { noise -> lower.contains(noise) && !cleanQuery.contains(noise) }) {
                return@filter false
            }
            lower.startsWith(cleanQuery) ||
                lower.contains(cleanQuery) ||
                queryTokens.any { lower.contains(it) }
        }

        val rawPool = filtered.ifEmpty { rawSuggestions.distinctBy { it.trim().lowercase(Locale.ROOT) } }
        // Drop bare query echo when richer autocomplete completions exist.
        val withoutEcho = rawPool.filterNot { it.trim().lowercase(Locale.ROOT) == cleanQuery }
        val pool = if (withoutEcho.isNotEmpty()) withoutEcho else rawPool
        return pool.withIndex().sortedWith(
            compareByDescending<IndexedValue<String>> { (_, suggestion) ->
                val lower = suggestion.lowercase(Locale.ROOT)
                var score = 0
                if (lower.startsWith(cleanQuery)) score += 25
                else if (lower.contains(cleanQuery)) score += 15
                if (normalizedArtists.any { it.length >= 3 && lower.contains(it) }) score += 14
                if (suggestion.length <= 42) score += 3
                score
            }.thenBy { it.index },
        ).map { it.value }
    }

    internal fun genreKey(name: String): String {
        val key = Normalizer.normalize(name, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            .replace(DIACRITICS, "").replace("&", " and ").replace(SEPARATORS, " ").trim()
        return GENRE_ALIASES[key] ?: key
    }

    private val DIACRITICS = Regex("\\p{M}+")
    private val BRACKET_SUFFIX = Regex("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]")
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
