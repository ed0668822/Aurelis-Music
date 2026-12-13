// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1MetadataRoutingTest {

    @Test
    fun trendingForYouShelvesAreNotFilteredAsGenericUnpersonalized() {
        assertFalse(IntelligenceFeedRanker.isGenericUnpersonalizedShelf("Trending songs for you"))
        assertFalse(IntelligenceFeedRanker.isGenericUnpersonalizedShelf("Tendencias para ti"))
        assertTrue(IntelligenceFeedRanker.isGenericUnpersonalizedShelf("Trending"))
        assertTrue(IntelligenceFeedRanker.isGenericUnpersonalizedShelf("Trending songs"))
        assertTrue(IntelligenceFeedRanker.isGenericUnpersonalizedShelf("Top charts"))
    }

    @Test
    fun orderShelvesForHomePreservesTrendingSongsForYouForPersonalizedUsers() {
        val shelves = listOf(
            HomeShelf(
                title = "Trending songs for you",
                items = listOf(
                    ShelfItem(
                        title = "MONACO",
                        subtitle = "Canción • Bad Bunny",
                        thumbnailUrl = null,
                        videoId = "vid_1",
                        browseId = null,
                        artist = "Bad Bunny",
                    ),
                ),
            ),
            HomeShelf(
                title = "Quick picks",
                items = listOf(
                    ShelfItem(
                        title = "Track 2",
                        subtitle = "Song • Feid",
                        thumbnailUrl = null,
                        videoId = "vid_2",
                        browseId = null,
                        artist = "Feid",
                    ),
                ),
            ),
            HomeShelf(
                title = "Top charts",
                items = listOf(
                    ShelfItem(
                        title = "Chart Hit",
                        subtitle = "Song • Other",
                        thumbnailUrl = null,
                        videoId = "vid_3",
                        browseId = null,
                        artist = "Other",
                    ),
                ),
            ),
        )

        val ordered = IntelligenceFeedRanker.orderShelvesForHome(
            shelves = shelves,
            hasPersonalProfile = true,
            signedIn = true,
            preferredArtists = setOf("Bad Bunny"),
            preferredGenres = emptyList(),
        )

        assertTrue(ordered.any { it.title == "Trending songs for you" })
        assertFalse(ordered.any { it.title == "Top charts" })
    }

    @Test
    fun intelligenceMemorySkipsNoiseArtistsAndRepairsPoisonedEntries() {
        val existing = mapOf(
            "vid_poisoned" to LearnedTrack(
                artist = "Canción",
                plays = 5,
                rating = 1,
                last = 100L,
                title = "MONACO",
            ),
        )
        val incoming = listOf(
            Song(videoId = "vid_poisoned", title = "MONACO", artist = "Bad Bunny", thumbnailUrl = null),
            Song(videoId = "vid_noise", title = "Broken", artist = "12 M de reproducciones", thumbnailUrl = null),
        )

        val merged = IntelligenceMemory.mergeYouTubeTasteTracks(
            existing = existing,
            likedSongs = incoming,
            historySongs = emptyList(),
            nowMs = 1_000L,
        )

        assertNotNull(merged)
        assertEquals("Bad Bunny", merged!!["vid_poisoned"]?.artist)
        assertEquals(5, merged["vid_poisoned"]?.plays)
        assertEquals(1, merged["vid_poisoned"]?.rating)
        assertNull(merged["vid_noise"])
    }
}
