// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.BrowseItem
import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceSearchRankerTest {
    private fun song(id: String, title: String, artist: String = "Artist") =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null)

    @Test
    fun exactTitleBeatsTasteAndAccents() {
        val exact = song("exact", "Corazón")
        val liked = song("liked", "Corazón en vivo")
        val snapshot = IntelligenceSnapshot(mapOf("liked" to LearnedTrack("Artist", rating = 1)))
        val ranker = IntelligenceSearchRanker("corazon", snapshot, null)

        assertEquals(listOf(exact, liked), ranker.rankSongs(listOf(liked, exact)))
        assertEquals(2, IntelligenceSearchRanker("corazon artist", snapshot, null).relevance(exact))
    }

    @Test
    fun preferenceBreaksTiesWithoutMovingProviderRows() {
        val disliked = SearchResult.Track(song("a", "Luna", "A"))
        val favorite = SearchResult.Track(song("b", "Luna", "B"))
        val top = SearchResult.TopTrack(song("c", "Luna", "C"))
        val album = SearchResult.Browse(BrowseItem("album", "Luna", "C", null, BrowseType.ALBUM))
        val snapshot = IntelligenceSnapshot(mapOf(
            "a" to LearnedTrack("A", rating = -1),
            "b" to LearnedTrack("B", rating = 1),
        ))

        assertEquals(
            listOf(top, favorite, album, disliked),
            IntelligenceSearchRanker("luna", snapshot, null).rankResults(listOf(top, disliked, album, favorite)),
        )
    }

    @Test
    fun approvedAcousticContextSortsSimilarTitlesBelowTheExactTitle() {
        val exact = song("exact", "Luna")
        val near = song("near", "Luna acústica")
        val far = song("far", "Luna en vivo")
        val vector = List(256) { if (it == 0) 1f else 0f }
        val common = AcousticSignature(approvedVector = vector)
        val snapshot = IntelligenceSnapshot(mapOf(
            "exact" to LearnedTrack("Artist", acoustic = common),
            "near" to LearnedTrack("Artist", acoustic = common),
            "far" to LearnedTrack("Artist", acoustic = AcousticSignature(approvedVector = vector.map { -it })),
        ))
        assertEquals(listOf(exact, near, far),
            IntelligenceSearchRanker("Luna", snapshot, null).rankSongs(listOf(far, near, exact)))
    }

    @Test
    fun acousticsFromCacheWorkWithoutListeningHistory() {
        val exact = song("q", "Luna").copy(localUri = "file:///q")
        val near = song("a", "Luna acústica").copy(localUri = "file:///a")
        val far = song("b", "Luna en vivo").copy(localUri = "file:///b")
        val vector = List(256) { if (it == 0) 1f else 0f }
        val ranker = IntelligenceSearchRanker(
            rawQuery = "Luna",
            snapshot = IntelligenceSnapshot(),
            neural = null,
            lookup = {
                AcousticSignature(approvedVector = if (it == far) vector.map { value -> -value } else vector)
            },
        )
        assertEquals(listOf(exact, near, far), ranker.rankSongs(listOf(far, near, exact)))
    }

    @Test
    fun canonicalTrackBeatsUnsolicitedCoverAndKaraoke() {
        val karaoke = SearchResult.TopTrack(song("k", "Yellow (Karaoke Version)", "Karaoke Stars"))
        val remix = SearchResult.Track(song("r", "Yellow (Sped Up Remix)", "DJ Nightcore"))
        val canonical = SearchResult.Track(song("c", "Yellow", "Coldplay"))
        val ranker = IntelligenceSearchRanker("Yellow", IntelligenceSnapshot(), null)

        val ranked = ranker.rankResults(listOf(karaoke, remix, canonical))
        assertEquals(canonical, ranked.first())
    }

    @Test
    fun artistIntentPromotesMatchingArtistCardAboveTracks() {
        val track = SearchResult.Track(song("t1", "Numb", "Linkin Park"))
        val artistCard = SearchResult.Browse(BrowseItem("UC123", "Linkin Park", "Artist", null, BrowseType.ARTIST))
        val ranker = IntelligenceSearchRanker(
            rawQuery = "Linkin Park",
            snapshot = IntelligenceSnapshot(),
            neural = null,
            knownArtists = setOf("Linkin Park"),
        )

        val ranked = ranker.rankResults(listOf(track, artistCard))
        assertEquals(SearchIntent.ARTIST, ranker.intent.intent)
        assertEquals(artistCard, ranked.first())
    }

    @Test
    fun moodActivityQueryMatchesAcousticTags() {
        val studyTrack = song("s1", "Midnight Library", "LoFi Beats").copy(localUri = "file:///s1")
        val partyTrack = song("p1", "Club Anthem", "DJ Loud").copy(localUri = "file:///p1")
        val ranker = IntelligenceSearchRanker(
            rawQuery = "música tranquila para estudiar",
            snapshot = IntelligenceSnapshot(),
            neural = null,
            lookup = { s ->
                if (s.videoId == "s1") AcousticSignature(tagLabels = listOf("Focus", "Lo-Fi", "Peaceful"))
                else AcousticSignature(tagLabels = listOf("Party", "Aggressive"))
            },
        )

        assertEquals(SearchIntent.MOOD_ACTIVITY, ranker.intent.intent)
        assertTrue(ranker.relevance(studyTrack) > 0)
        assertEquals(0, ranker.relevance(partyTrack))
    }
}
