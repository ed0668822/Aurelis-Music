// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.auth

/** A single cookie value, never a header or a list of cookie attributes. */
internal fun normalizeSpotifySession(raw: String): String? = raw.trim().takeIf { value ->
    value.length in 1..4096 && value.all { c ->
        c in '!'..'~' && c !in forbiddenSpotifyCookieChars
    }
}

private val forbiddenSpotifyCookieChars = setOf('"', ',', ';', '\\')
