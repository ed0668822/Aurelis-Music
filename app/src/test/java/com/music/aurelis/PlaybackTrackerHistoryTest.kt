// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.innertube.PlaybackTracker
import com.music.aurelis.data.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaybackTrackerHistoryTest {

    @Before
    fun setUp() {
        PlaybackTracker.clearLocalPlaysForTest()
    }

    @After
    fun tearDown() {
        PlaybackTracker.clearLocalPlaysForTest()
    }

    private fun song(id: String, title: String, feedbackToken: String? = null) = Song(
        videoId = id,
        title = title,
        artist = "Artist",
        thumbnailUrl = null,
        feedbackToken = feedbackToken,
    )

    @Test
    fun `isSuccessfulStatus accepts only 2xx responses`() {
        assertTrue(PlaybackTracker.isSuccessfulStatus(200))
        assertTrue(PlaybackTracker.isSuccessfulStatus(204))
        assertFalse(PlaybackTracker.isSuccessfulStatus(400))
        assertFalse(PlaybackTracker.isSuccessfulStatus(401))
        assertFalse(PlaybackTracker.isSuccessfulStatus(403))
        assertFalse(PlaybackTracker.isSuccessfulStatus(500))
    }

    @Test
    fun `mergeIntoHistory preserves artist plays at top and deduplicates remote history`() {
        PlaybackTracker.recordLocalPlay(song("seedSong001", "Seed Song"))
        PlaybackTracker.recordLocalPlay(song("artistTrk01", "Artist Track 1"))
        PlaybackTracker.recordLocalPlay(song("artistTrk02", "Artist Track 2"))

        val remote = listOf(
            song("seedSong001", "Seed Song", feedbackToken = "tok-seed"),
            song("olderSong01", "Older Song", feedbackToken = "tok-older"),
        )

        val merged = PlaybackTracker.mergeIntoHistory(remote)
        assertEquals(
            listOf("artistTrk02", "artistTrk01", "seedSong001", "olderSong01"),
            merged.map { it.videoId },
        )
        assertEquals("tok-seed", merged.first { it.videoId == "seedSong001" }.feedbackToken)
    }

    @Test
    fun `removeLocalPlay removes deleted entry from session buffer`() {
        PlaybackTracker.recordLocalPlay(song("artistTrk01", "Artist Track 1"))
        PlaybackTracker.recordLocalPlay(song("artistTrk02", "Artist Track 2"))
        PlaybackTracker.removeLocalPlay("artistTrk01")

        assertEquals(listOf("artistTrk02"), PlaybackTracker.recentPlaysSnapshot().map { it.videoId })
    }
}
