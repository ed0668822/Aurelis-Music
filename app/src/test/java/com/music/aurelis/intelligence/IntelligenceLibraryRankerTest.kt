// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class IntelligenceLibraryRankerTest {
    private val metadataOnly = IntelligenceBudget(0, 0)

    @Test
    fun emptyOrUnrelatedTasteLeavesOriginalOrder() {
        val conventional = listOf(song("First"), song("Second"))
        assertSame(conventional, IntelligenceLibraryRanker.rank(conventional, IntelligenceSnapshot(), metadataOnly, 0))
        val snapshot = IntelligenceSnapshot(mapOf("content://other" to LearnedTrack("Other", rating = 1)))
        assertSame(conventional, IntelligenceLibraryRanker.rank(conventional, snapshot, metadataOnly, 0))
    }

    @Test
    fun promoteLikedButKeepNeutralOrderAndAllSongs() {
        val liked = song("Liked", "Preferred")
        val disliked = song("Disliked", "Avoid")
        val a = song("A")
        val b = song("B")
        val conventional = listOf(disliked, b, a, liked)
        val snapshot = IntelligenceSnapshot(mapOf(
            liked.localUri.orEmpty() to LearnedTrack(liked.artist, rating = 1),
            disliked.localUri.orEmpty() to LearnedTrack(disliked.artist, rating = -1),
        ))
        assertEquals(listOf(liked, b, a, disliked), IntelligenceLibraryRanker.rank(conventional, snapshot, metadataOnly, 0))
        assertEquals(listOf(disliked, b, a, liked), conventional)
    }

    @Test
    fun likedTrackBeyondCandidateWindowCanStillBePromoted() {
        val liked = song("Deep", "Preferred")
        val conventional = List(LocalMusicIntelligence.MAX_CANDIDATES) { song("Song$it") } + liked
        val snapshot = IntelligenceSnapshot(mapOf(liked.localUri.orEmpty() to LearnedTrack(liked.artist, rating = 1)))
        val sorted = IntelligenceLibraryRanker.rank(conventional, snapshot, metadataOnly, 0)
        assertEquals(liked, sorted.first())
        assertEquals(conventional.dropLast(1), sorted.drop(1))
    }

    private fun song(title: String, artist: String = "Not rated") =
        Song(videoId = title, title = title, artist = artist, thumbnailUrl = null, localUri = "content://library/$title")
}
