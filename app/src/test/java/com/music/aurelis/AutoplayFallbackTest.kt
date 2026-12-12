// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.model.Song
import com.music.aurelis.playback.autoplayQueueNeedsRefresh
import com.music.aurelis.playback.isLocalDeviceFile
import com.music.aurelis.playback.shouldResumeEndedAutoplay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoplayFallbackTest {
    @Test
    fun `enabled autoplay refreshes when current track has no queue after it`() {
        assertTrue(
            autoplayQueueNeedsRefresh(
                enabled = true,
                repeatAll = false,
                currentIndex = 2,
                itemCount = 3,
                loadInProgress = false,
            ),
        )
    }

    @Test
    fun `an existing queue or active load does not start a duplicate refresh`() {
        assertFalse(autoplayQueueNeedsRefresh(true, false, 1, 3, false))
        assertFalse(autoplayQueueNeedsRefresh(true, false, 2, 3, true))
    }

    @Test
    fun `disabled autoplay repeat all and a missing current track do not refresh`() {
        assertFalse(autoplayQueueNeedsRefresh(false, false, 0, 1, false))
        assertFalse(autoplayQueueNeedsRefresh(true, true, 0, 1, false))
        assertFalse(autoplayQueueNeedsRefresh(true, false, -1, 0, false))
    }

    @Test
    fun `remote stream urls in localUri are not treated as local device files`() {
        val deviceSong = Song("local_1", "Song", "Artist", null, localUri = "content://media/external/audio/media/42")
        val cloudSong = Song("cloud_1", "Song", "Artist", null, localUri = "https://drive.example.com/stream/42")
        val onlineSong = Song("dQw4w9WgXcQ", "Song", "Artist", null, localUri = null)
        assertTrue(isLocalDeviceFile(deviceSong))
        assertFalse(isLocalDeviceFile(cloudSong))
        assertFalse(isLocalDeviceFile(onlineSong))
    }

    @Test
    fun `ended playback resumes only when playWhenReady is true and items were appended`() {
        assertTrue(shouldResumeEndedAutoplay(wasEnded = true, playWhenReady = true, insertIndex = 3, newItemCount = 6))
        assertFalse(shouldResumeEndedAutoplay(wasEnded = false, playWhenReady = true, insertIndex = 3, newItemCount = 6))
        assertFalse(shouldResumeEndedAutoplay(wasEnded = true, playWhenReady = false, insertIndex = 3, newItemCount = 6))
        assertFalse(shouldResumeEndedAutoplay(wasEnded = true, playWhenReady = true, insertIndex = 3, newItemCount = 3))
    }
}
