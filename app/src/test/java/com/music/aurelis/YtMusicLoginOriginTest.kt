// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.auth.YtMusicLoginOrigin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtMusicLoginOriginTest {
    @Test
    fun googleAndYouTubeCanNavigateButOnlyMusicCanConfirm() {
        assertTrue(YtMusicLoginOrigin.isAllowed("https://accounts.google.com/ServiceLogin"))
        assertTrue(YtMusicLoginOrigin.isAllowed("https://www.youtube.com/channel_switcher"))
        assertFalse(YtMusicLoginOrigin.isMusic("https://accounts.google.com/ServiceLogin"))
        assertFalse(YtMusicLoginOrigin.isMusic("https://www.youtube.com/channel_switcher"))
        assertTrue(YtMusicLoginOrigin.isMusic("https://MUSIC.YOUTUBE.COM:443/"))
    }

    @Test
    fun similarAndNonHttpsUrlsCannotNavigateOrConfirm() {
        for (url in listOf(
            null,
            "https://music.youtube.com.example.org/",
            "https://music.youtube.com@example.org/",
            "https://example.org@music.youtube.com/",
            "https://music.youtube.com:444/",
            "http://music.youtube.com/",
            "file:///music.youtube.com/",
            "javascript:window.location",
            "https://music.youtube.com%2eexample.org/",
        )) {
            assertFalse(url, YtMusicLoginOrigin.isAllowed(url))
            assertFalse(url, YtMusicLoginOrigin.isMusic(url))
        }
    }
}
