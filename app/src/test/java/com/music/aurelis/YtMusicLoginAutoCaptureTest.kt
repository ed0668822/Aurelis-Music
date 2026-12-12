// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.auth.WebSessionMode
import com.music.aurelis.auth.YtMusicLoginFastPath
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtMusicLoginAutoCaptureTest {

    @Test
    fun autoCaptureEnabledOnlyForFreshSignIn() {
        assertTrue(YtMusicLoginFastPath.shouldAutoCapture(WebSessionMode.SIGN_IN))
        assertFalse(YtMusicLoginFastPath.shouldAutoCapture(WebSessionMode.SWITCH_CHANNEL))
    }

    @Test
    fun skipsNonEssentialImagesOnlyOnYouTubeMusicDuringSignIn() {
        assertTrue(
            YtMusicLoginFastPath.shouldSkipNonEssentialImages(
                WebSessionMode.SIGN_IN,
                "https://music.youtube.com/",
            ),
        )
        assertTrue(
            YtMusicLoginFastPath.shouldSkipNonEssentialImages(
                WebSessionMode.SIGN_IN,
                "https://music.youtube.com/library",
            ),
        )
        // Google sign-in, consent, and 2FA pages must keep images enabled.
        assertFalse(
            YtMusicLoginFastPath.shouldSkipNonEssentialImages(
                WebSessionMode.SIGN_IN,
                "https://accounts.google.com/ServiceLogin",
            ),
        )
        assertFalse(
            YtMusicLoginFastPath.shouldSkipNonEssentialImages(
                WebSessionMode.SIGN_IN,
                "https://consent.google.com/",
            ),
        )
        // Explicit channel switching in the web UI keeps images enabled.
        assertFalse(
            YtMusicLoginFastPath.shouldSkipNonEssentialImages(
                WebSessionMode.SWITCH_CHANNEL,
                "https://music.youtube.com/",
            ),
        )
        assertFalse(
            YtMusicLoginFastPath.shouldSkipNonEssentialImages(
                WebSessionMode.SIGN_IN,
                null,
            ),
        )
    }
}
