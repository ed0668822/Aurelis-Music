// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineDiscoveryRankerTest {
    private fun song(id: String, artist: String) = Song(videoId = id, title = id, artist = artist, thumbnailUrl = null)
    @Test fun emptyMemoryKeepsProviderOrder() {
        val input = listOf(song("a", "A"), song("b", "B"))
        assertEquals(input, OnlineDiscoveryRanker.rank(input, IntelligenceSnapshot()))
    }
    @Test fun learnedArtistAndNoveltyBeatDislikedTrack() {
        val disliked = song("a", "A")
        val unseen = song("b", "B")
        val profile = IntelligenceSnapshot(mapOf("a" to LearnedTrack("A", rating = -1), "c" to LearnedTrack("B", plays = 8)))
        assertEquals(listOf(unseen, disliked), OnlineDiscoveryRanker.rank(listOf(disliked, unseen), profile))
    }
}
