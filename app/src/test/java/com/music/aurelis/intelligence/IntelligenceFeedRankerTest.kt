// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.LikeStatus
import com.music.aurelis.data.model.MoodGenre
import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceFeedRankerTest {
    private fun song(id: String, artist: String, local: Boolean = true) =
        Song(id, "Track $id", artist, null, localUri = "content://music/$id".takeIf { local })

    private fun ranker(snapshot: IntelligenceSnapshot) =
        LocalMusicIntelligence.prepare(snapshot, true, 0L, IntelligenceBudget(0, 0))

    @Test fun homePreservesUnrankedRemoteSlotsWithoutOptIn() {
        val ordinary = song("a", "Unknown")
        val remote = song("remote", "Bright", false)
        val preferred = song("favorite", "Bright")
        val set = listOf(ordinary, remote, preferred)
        val memory = IntelligenceSnapshot(mapOf(preferred.localUri!! to LearnedTrack("Bright", rating = 1)))
        val ranking = IntelligenceFeedRanker.home(ranker(memory), set, includeOnline = false)
        assertEquals(listOf(preferred, remote, ordinary), IntelligenceFeedRanker.reorderHomeMix(set, ranking))
        assertTrue(ranking.mix.isEmpty())
        val online = IntelligenceFeedRanker.home(ranker(memory), set, includeOnline = true)
        assertTrue(remote.videoId in online.orderById)
    }

    @Test fun homeDoesNotLabelColdFallbackOrExplicitDislikesAsRecommendations() {
        val liked = song("base", "Bright")
        val likedArtistPeers = listOf(song("other1", "Bright"), song("other2", "Bright"))
        val rejected = song("reject", "Bright")
        val songs = listOf(rejected) + likedArtistPeers + liked
        val favored = IntelligenceSnapshot(mapOf(
            liked.localUri!! to LearnedTrack("Bright", rating = 1, plays = 25),
            rejected.localUri!! to LearnedTrack("Bright", rating = -1),
        ))
        assertTrue(IntelligenceFeedRanker.home(ranker(IntelligenceSnapshot()), songs, false).mix.isEmpty())
        val mix = IntelligenceFeedRanker.home(ranker(favored), songs, false).mix
        assertEquals(listOf(liked) + likedArtistPeers, mix)
    }

    @Test fun homeGenreMixDoesNotReintroduceExplicitDislikes() {
        val liked = song("a", "Bright")
        val rejected = song("b", "Bright")
        val unranked = song("remote", "Other", false)
        val snapshot = IntelligenceSnapshot(mapOf(
            liked.localUri!! to LearnedTrack("Bright", rating = 1),
            rejected.localUri!! to LearnedTrack("Bright", rating = -1),
        ))
        val candidates = listOf(rejected, unranked, liked)
        val ranking = IntelligenceFeedRanker.home(ranker(snapshot), candidates, false)
        assertEquals(listOf(unranked, liked), IntelligenceFeedRanker.reorderHomeMix(candidates, ranking))
    }

    @Test fun homeMixSpreadsSimilarlyScoredArtistsButLeavesTheFirstPickIntact() {
        val one = song("one", "First")
        val two = song("two", "First")
        val three = song("three", "Second")
        val ranked = listOf(one, two, three)
        val memory = IntelligenceSnapshot(ranked.associate {
            it.localUri!! to LearnedTrack(it.artist, rating = 1)
        })
        assertEquals(listOf(one, three, two),
            IntelligenceFeedRanker.home(ranker(memory), ranked, false).mix)
    }

    @Test fun exploreNeedsRepeatedOrExplicitEvidenceAndSubtractsCounterEvidence() {
        val genresByArtist = mapOf("Bright" to listOf("Hip-Hop", "Hip Hop"), "South" to listOf("Latin"))
        fun genres(rows: List<LearnedTrack>) = IntelligenceFeedRanker.preferredGenres(rows) { genresByArtist[it].orEmpty() }
        assertTrue(genres(listOf(LearnedTrack("Bright", plays = 1))).isEmpty())
        assertTrue(genres(listOf(LearnedTrack("Unknown", rating = 1))).isEmpty())
        assertEquals(listOf("Hip-Hop"), genres(listOf(LearnedTrack("Bright", plays = 5))))
        assertEquals(listOf("Latin"), genres(listOf(
            LearnedTrack("Bright", rating = 1), LearnedTrack("Bright", rating = -1),
            LearnedTrack("South", rating = 1),
        )))
        assertTrue(genres(emptyList()).isEmpty())
    }

    @Test fun exploreDoesNotLetOneLargeDiscographyOutvoteSeveralFavoriteArtists() {
        val rows = List(50) { LearnedTrack("One", rating = 1) } +
            listOf(LearnedTrack("Two", rating = 1), LearnedTrack("Three", rating = 1))
        assertEquals(listOf("Latin", "Rock"), IntelligenceFeedRanker.preferredGenres(rows) {
            if (it == "One") listOf("Rock") else listOf("Latin")
        })
    }

    @Test fun exploreFiltersExactGenreCardsWithoutTreatingMoodsAsMusicTaste() {
        val hipHop = MoodGenre("Hip-Hop & Rap", "genre", "hh")
        val latin = MoodGenre("Música latina", "genre", "lat")
        val mood = MoodGenre("Feel-good hip-hop", "mood", "party")
        val rock = MoodGenre("Rock", "genre", "rock")
        val original = listOf(MoodGenreSection("Catalogue", listOf(mood, rock, latin, hipHop, hipHop)))
        val filtered = IntelligenceFeedRanker.filterExplore(original, listOf("Hip Hop", "Latin"))
        assertEquals(listOf(hipHop, latin), filtered.single().items)
        assertEquals(5, original.single().items.size)
        assertTrue(IntelligenceFeedRanker.filterExplore(original, emptyList()).isEmpty())
    }

    @Test fun exploreKeepsTheCatalogueUntilAPreferenceMatches() {
        val rock = MoodGenre("Rock", "genre", "rock")
        val latin = MoodGenre("Música latina", "genre", "latin")
        val catalogue = listOf(MoodGenreSection("Catalogue", listOf(rock, latin)))
        assertEquals(catalogue, IntelligenceFeedRanker.exploreOrFallback(catalogue, emptyList()))
        assertEquals(catalogue, IntelligenceFeedRanker.exploreOrFallback(catalogue, listOf("Jazz")))
        assertEquals(listOf(latin), IntelligenceFeedRanker.exploreOrFallback(catalogue, listOf("Latin")).single().items)
        assertEquals(IntelligenceFeedRanker.genreKey("Música electrónica"), IntelligenceFeedRanker.genreKey("Electronic"))
    }

    @Test fun preferredGenresFallsBackToAcousticTagLabelsWhenCatalogGenresAreMissing() {
        val localArtistRows = listOf(
            LearnedTrack("LocalProducer", rating = 1, acoustic = AcousticSignature(tagLabels = listOf("Música electrónica"))),
            LearnedTrack("CatalogBand", rating = 1, acoustic = AcousticSignature(tagLabels = listOf("Jazz"))),
        )
        val genres = IntelligenceFeedRanker.preferredGenres(localArtistRows) { artist ->
            if (artist == "CatalogBand") listOf("Rock") else emptyList()
        }
        assertEquals(listOf("Música electrónica", "Rock"), genres)
    }

    @Test fun homeDeduplicatesTrackAndCollectionCardsAcrossEveryShelf() {
        val repeatedTrack = ShelfItem("Track", "Artist", null, "same-track", null)
        val repeatedAlbum = ShelfItem("Album", "Artist", null, null, "same-album")
        val first = HomeShelf("Recents", listOf(repeatedTrack, repeatedAlbum))
        val second = HomeShelf("Recommended", listOf(
            repeatedTrack,
            repeatedAlbum,
            ShelfItem("New track", "Other", null, "new-track", null),
        ))
        val organized = IntelligenceFeedRanker.organizeHome(
            listOf(first, second),
            ranker(IntelligenceSnapshot()),
            emptyMap(),
        )
        assertEquals(listOf(repeatedTrack, repeatedAlbum), organized.first().items)
        assertEquals(listOf("new-track"), organized.last().items.mapNotNull { it.videoId })
    }

    @Test fun homeRanksLearnedTracksButKeepsRecentsChronological() {
        val recentFirst = ShelfItem("Recent first", "Artist A", null, "recent-a", null)
        val recentSecond = ShelfItem("Recent second", "Artist B", null, "recent-b", null)
        val liked = ShelfItem("Liked", "Bright", null, "liked", null)
        val neutral = ShelfItem("Neutral", "Unknown", null, "neutral", null)
        val recents = HomeShelf("Recents", listOf(recentFirst, recentSecond))
        val recommendations = HomeShelf("Recommended", listOf(neutral, liked))
        val memory = IntelligenceSnapshot(mapOf(
            "recent-a" to LearnedTrack("Artist A", plays = 3),
            "recent-b" to LearnedTrack("Artist B", plays = 2),
            "liked" to LearnedTrack("Bright", rating = 1),
            "neutral" to LearnedTrack("Unknown"),
        ))
        val organized = IntelligenceFeedRanker.organizeHome(
            listOf(recents, recommendations),
            ranker(memory),
            memory.tracks,
        )
        assertEquals(listOf(recentFirst, recentSecond), organized.first().items)
        assertEquals(listOf(liked, neutral), organized.last().items)
    }

    @Test fun homeRanksYouTubeMusicCollectionCardsUsingSyncedTaste() {
        val unknownAlbum = ShelfItem("Generic Hits", "Various Artists", null, null, "MPREb_generic")
        val favoriteAlbum = ShelfItem("Meteora", "Linkin Park", null, null, "MPREb_meteora")
        val shelf = HomeShelf("Recommended albums", listOf(unknownAlbum, favoriteAlbum))
        val memory = IntelligenceSnapshot(mapOf(
            "ytNumb00001" to LearnedTrack("Linkin Park", album = "Meteora", rating = 1),
        ))
        val organized = IntelligenceFeedRanker.organizeHome(
            listOf(shelf),
            ranker(memory),
            memory.tracks,
        )
        assertEquals(listOf(favoriteAlbum, unknownAlbum), organized.single().items)
    }

    @Test fun syncYouTubeTasteMergesLikesHistoryAndOverridesIdempotently() {
        val liked = song("ytLiked0001", "Linkin Park", local = false)
        val history = song("ytHist00001", "Daft Punk", local = false)
        val disliked = song("ytSkip00001", "Noise Artist", local = false)
        val existing = mapOf(
            disliked.videoId to LearnedTrack("Noise Artist", rating = -1, last = 100L),
        )

        val firstMerge = IntelligenceMemory.mergeYouTubeTasteTracks(
            existing = existing,
            likedSongs = listOf(liked, disliked),
            historySongs = listOf(history),
            ratingOverrides = mapOf(disliked.videoId to LikeStatus.DISLIKE),
            nowMs = 1_000L,
        )
        assertNotNull(firstMerge)
        assertEquals(1, firstMerge!![liked.videoId]?.rating)
        assertEquals(2, firstMerge[history.videoId]?.plays)
        assertEquals(-1, firstMerge[disliked.videoId]?.rating)

        // Running the exact same sync again must be a no-op (returns null).
        val secondMerge = IntelligenceMemory.mergeYouTubeTasteTracks(
            existing = firstMerge,
            likedSongs = listOf(liked, disliked),
            historySongs = listOf(history),
            ratingOverrides = mapOf(disliked.videoId to LikeStatus.DISLIKE),
            nowMs = 2_000L,
        )
        assertNull(secondMerge)
    }

    @Test fun shelfClassifiersMatchRecentsAndPersonalizedMixesAccurately() {
        assertTrue(IntelligenceFeedRanker.isRecentsOrHistoryShelf("Recents"))
        assertTrue(IntelligenceFeedRanker.isRecentsOrHistoryShelf("Escuchado recientemente"))
        assertTrue(IntelligenceFeedRanker.isRecentsOrHistoryShelf("Volver a escuchar"))
        assertTrue(IntelligenceFeedRanker.isRecentsOrHistoryShelf("Listen again"))
        assertFalse(IntelligenceFeedRanker.isRecentsOrHistoryShelf("Mixed for you"))
        assertFalse(IntelligenceFeedRanker.isRecentsOrHistoryShelf("Selecciones rápidas"))

        assertTrue(IntelligenceFeedRanker.isPersonalizedMixShelf("Mixed for you"))
        assertTrue(IntelligenceFeedRanker.isPersonalizedMixShelf("Mixes para ti"))
        assertTrue(IntelligenceFeedRanker.isPersonalizedMixShelf("My Supermix"))
        assertFalse(IntelligenceFeedRanker.isPersonalizedMixShelf("New releases"))
    }

    @Test fun exploreMovesPreferredGenresAheadWithoutRemovingTheCatalogue() {
        val rock = MoodGenre("Rock", "rock", null)
        val latin = MoodGenre("Música latina", "latin", null)
        val jazz = MoodGenre("Jazz", "jazz", null)
        val original = listOf(MoodGenreSection("Catalogue", listOf(rock, jazz, latin)))
        val ordered = IntelligenceFeedRanker.orderExplore(original, listOf("Latin", "Rock"))
        assertEquals(listOf(latin, rock, jazz), ordered.single().items)
        assertEquals(3, ordered.single().items.size)
        assertEquals(original, IntelligenceFeedRanker.orderExplore(original, emptyList()))
    }
}
