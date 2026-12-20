// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.radio

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.isLiveStream
import com.music.aurelis.playback.loadAutoplayTracks
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStreamGuardTest {

    private fun song(durationText: String?) = Song(
        videoId = "src:radio-browser:test-uuid",
        title = "Test Stream",
        artist = "Test Country · FLAC",
        thumbnailUrl = null,
        durationText = durationText,
    )

    @Test
    fun `isLiveStream matches LIVE regardless of case or whitespace`() {
        assertTrue(isLiveStream("LIVE"))
        assertTrue(isLiveStream("live"))
        assertTrue(isLiveStream(" Live "))
        assertTrue(isLiveStream(song("LIVE")))
        assertTrue(isLiveStream(song("live")))
    }

    @Test
    fun `isLiveStream returns false for normal durations and non-live labels`() {
        assertFalse(isLiveStream("3:42"))
        assertFalse(isLiveStream("0:00"))
        assertFalse(isLiveStream("1:05:12"))
        assertFalse(isLiveStream(null as String?))
        assertFalse(isLiveStream(""))
        assertFalse(isLiveStream("Live Version"))
        assertFalse(isLiveStream(song("3:42")))
        assertFalse(isLiveStream(song(null)))
        assertFalse(isLiveStream(song("")))
    }

    @Test
    fun `loadAutoplayTracks returns empty immediately for live streams`() = runBlocking {
        val live = song("LIVE")
        val result = loadAutoplayTracks(existing = listOf(live), seedSong = live)
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
    }
}
