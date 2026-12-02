// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.auth

import java.net.URI
import java.util.Locale

/** Exact HTTPS origins that may own the top-level login page. */
internal object YtMusicLoginOrigin {
    private const val MUSIC_HOST = "music.youtube.com"
    private val allowed = setOf(MUSIC_HOST, "accounts.google.com", "www.youtube.com", "youtube.com")

    fun isAllowed(url: String?): Boolean = host(url) in allowed

    fun isMusic(url: String?): Boolean = host(url) == MUSIC_HOST

    private fun host(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val parsed = runCatching { URI(url) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true) || parsed.rawUserInfo != null) return null
        if (parsed.port != -1 && parsed.port != 443) return null
        return parsed.host?.lowercase(Locale.ROOT)
    }
}
