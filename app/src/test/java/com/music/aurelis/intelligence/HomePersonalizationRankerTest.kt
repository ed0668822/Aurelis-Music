// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePersonalizationRankerTest {

    private fun shelfItem(
        title: String,
        subtitle: String,
        videoId: String? = null,
        browseId: String? = null,
        isVideo: Boolean = false,
    ) = ShelfItem(
        title = title,
        subtitle = subtitle,
        thumbnailUrl = "https://example.com/${videoId ?: browseId ?: "art"}.jpg",
        videoId = videoId,
        browseId = browseId,
        isVideo = isVideo,
    )

    @Test
    fun coldStartPromotesTopMusicAndDropsRandomMusicVideos() {
        val randomVideos = HomeShelf(
            title = "Recommended music videos",
            items = listOf(
                shelfItem("Viking Woman Chant", "Unknown Channel", videoId = "vid_viking1", isVideo = true),
            ),
        )
        val topMusic = HomeShelf(
            title = "Top songs",
            items = listOf(
                shelfItem("Blinding Lights", "The Weeknd", videoId = "top_1", isVideo = false),
                shelfItem("Starboy", "The Weeknd", videoId = "top_2", isVideo = false),
            ),
        )
        val albums = HomeShelf(
            title = "New albums",
            items = listOf(
                shelfItem("Random Video Clip", "Random", videoId = "vid_rand2", isVideo = true),
                shelfItem("After Hours", "The Weeknd", browseId = "MPREb_1", isVideo = false),
            ),
        )

        val result = Aui2SurfaceCoordinator.rankHomeFeed(
            quickPickCandidates = listOf(
                Song("vid_viking1", "Viking Woman Chant", "Unknown Channel", thumbnailUrl = null, isVideo = true),
                Song("top_1", "Blinding Lights", "The Weeknd", thumbnailUrl = null, isVideo = false),
            ),
            shelves = listOf(randomVideos, albums, topMusic),
            signedIn = false,
            preferredArtists = emptySet(),
            preferredGenres = emptyList(),
            favoriteIds = emptySet(),
            snapshot = IntelligenceSnapshot(),
            enabled = true,
            includeOnline = true,
        )

        // Cold-start quick picks exclude random videos
        assertEquals(listOf("top_1"), result.quickPicks.map { it.videoId })
        // Top songs shelf leads, random music videos shelf is dropped, and stray video items are filtered
        assertEquals("Top songs", result.shelves.first().title)
        assertFalse(result.shelves.any { it.title == "Recommended music videos" })
        val albumShelf = result.shelves.first { it.title == "New albums" }
        assertTrue(albumShelf.items.none { it.isVideo })
    }

    @Test
    fun guestWithLocalListeningHistoryPromotesMatchingShelvesAndSongs() {
        val genericShelf = HomeShelf(
            title = "Trending",
            items = listOf(
                shelfItem("Pop Hit", "Some Pop Star", videoId = "pop_1"),
            ),
        )
        val rockShelf = HomeShelf(
            title = "Rock Essentials",
            items = listOf(
                shelfItem("Numb", "Linkin Park", videoId = "lp_1"),
                shelfItem("In The End", "Linkin Park", videoId = "lp_2"),
            ),
        )
        val indieShelf = HomeShelf(
            title = "Indie Mix",
            items = listOf(
                shelfItem("Midnight City", "M83", videoId = "m83_1"),
            ),
        )

        val result = Aui2SurfaceCoordinator.rankHomeFeed(
            quickPickCandidates = listOf(
                Song("pop_1", "Pop Hit", "Some Pop Star", thumbnailUrl = null),
                Song("lp_1", "Numb", "Linkin Park", thumbnailUrl = null),
            ),
            shelves = listOf(genericShelf, indieShelf, rockShelf),
            signedIn = false,
            preferredArtists = setOf("Linkin Park"),
            preferredGenres = listOf("Rock"),
            favoriteIds = setOf("lp_1"),
            snapshot = IntelligenceSnapshot(),
            enabled = false,
            includeOnline = true,
        )

        assertEquals("lp_1", result.quickPicks.first().videoId)
        assertEquals("Rock Essentials", result.shelves.first().title)
        assertFalse(result.shelves.any { it.title == "Trending" })
    }
}
