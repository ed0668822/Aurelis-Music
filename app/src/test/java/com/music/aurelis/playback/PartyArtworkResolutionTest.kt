// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartyArtworkResolutionTest {
    @Test
    fun keepsPublicHttpsArtworkUrls() {
        val url = "https://lh3.googleusercontent.com/example=w544-h544"
        assertEquals(url, resolvePartyArtworkUrl(url, "dQw4w9WgXcQ"))
    }

    @Test
    fun upgradesProtocolRelativeArtworkUrls() {
        assertEquals(
            "https://lh3.googleusercontent.com/example",
            resolvePartyArtworkUrl("//lh3.googleusercontent.com/example", "dQw4w9WgXcQ"),
        )
    }

    @Test
    fun rejectsLocalFileAndContentUrisAndFallsBackToYouTubeThumbnail() {
        val expected = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        assertEquals(expected, resolvePartyArtworkUrl("file:///data/user/0/com.music.aurelis/files/cover.jpg", "dQw4w9WgXcQ"))
        assertEquals(expected, resolvePartyArtworkUrl("content://media/external/audio/albumart/42", "dQw4w9WgXcQ"))
        assertEquals(expected, resolvePartyArtworkUrl(null, "dQw4w9WgXcQ"))
        assertEquals(expected, resolvePartyArtworkUrl("   ", "yt:dQw4w9WgXcQ"))
    }

    @Test
    fun returnsNullWhenNonYoutubeIdHasNoPublicArtworkUrl() {
        assertNull(resolvePartyArtworkUrl("file:///local/cover.jpg", "soundcloud:12345"))
        assertNull(resolvePartyArtworkUrl(null, "jiosaavn:abc"))
    }
}
