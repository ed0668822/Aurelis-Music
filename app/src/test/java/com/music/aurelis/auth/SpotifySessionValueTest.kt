// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifySessionValueTest {
    @Test
    fun acceptsOnlyASingleOpaqueCookieValue() {
        assertEquals("abc~._%+/=-", normalizeSpotifySession(" abc~._%+/=- "))
        listOf("", "value; Domain=other.example", "value,other", "line\nbreak",
            "\"quoted\"", "space included", "café", "a".repeat(4097),
        ).forEach { assertNull(normalizeSpotifySession(it)) }
    }
}
