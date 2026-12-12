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
    fun youtubeSessionHandshakeCanNavigateButCannotConfirmAProfile() {
        for (url in listOf(
            "https://accounts.youtube.com/accounts/SetSID",
            "https://accounts.youtube.com/SetSID",
            "https://ACCOUNTS.YOUTUBE.COM:443/accounts/SetSID?hl=en",
            "https://accounts.youtube.com/accounts/",
            "https://consent.google.com/",
            "https://consent.youtube.com/",
            "https://myaccount.google.com/",
        )) {
            assertTrue(url, YtMusicLoginOrigin.isAllowed(url))
            assertFalse(url, YtMusicLoginOrigin.isMusic(url))
        }
        for (url in listOf(
            "https://accounts.youtube.com.example.org/accounts/SetSID",
            "https://consent.google.com.example.org/",
            "https://www.google.com/",
            "https://example.org@accounts.youtube.com/accounts/SetSID",
            "https://accounts.youtube.com:444/accounts/SetSID",
            "http://accounts.youtube.com/accounts/SetSID",
        )) {
            assertFalse(url, YtMusicLoginOrigin.isAllowed(url))
        }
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
