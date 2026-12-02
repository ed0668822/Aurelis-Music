// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.auth

import java.net.URI
import java.util.Locale

/** Exact HTTPS origins that may own the top-level login page. */
internal object YtMusicLoginOrigin {
    private const val MUSIC_HOST = "music.youtube.com"
    private val allowed = setOf(MUSIC_HOST, "accounts.google.com", "www.youtube.com", "youtube.com")

    fun isAllowed(url: String?): Boolean {
        val uri = trustedUri(url) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT)
        if (host in allowed) return true
        // Google's sign-in can hand off to this YouTube endpoint to establish
        // the YouTube session before returning to music.youtube.com.
        return host == "accounts.youtube.com" &&
            (uri.rawPath == "/accounts/SetSID" || uri.rawPath == "/SetSID")
    }

    fun isMusic(url: String?): Boolean = trustedUri(url)?.host.equals(MUSIC_HOST, ignoreCase = true)

    private fun trustedUri(url: String?): URI? {
        if (url.isNullOrBlank()) return null
        val parsed = runCatching { URI(url) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true) || parsed.rawUserInfo != null) return null
        if (parsed.port != -1 && parsed.port != 443) return null
        return parsed.takeIf { it.host != null }
    }
}
