// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.webdav

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor

/** One atomic snapshot: a request cannot observe a new server with an old password. */
object WebDavAuth {
    private data class Credential(val root: HttpUrl, val header: String)
    @Volatile private var active: Credential? = null

    fun update(url: String?, header: String?) {
        val root = url?.let(::safeUrl)
        active = if (root != null && !header.isNullOrBlank()) Credential(root, header) else null
    }

    /** Run as a network interceptor so credentials are recalculated after every redirect. */
    val networkInterceptor = Interceptor { chain ->
        val request = chain.request()
        val header = if (request.header("Authorization") == null &&
            request.tag(ExplicitAuth::class.java) == null
        ) headerFor(request.url) else null
        chain.proceed(if (header == null) request else request.newBuilder().header("Authorization", header).build())
    }

    /** The editor/client supplied credentials for exactly this request, even when empty. */
    object ExplicitAuth

    fun headerFor(url: HttpUrl): String? =
        active?.takeIf { isInFolder(it.root, url) }?.header

    fun safeUrl(raw: String): HttpUrl? = raw.toHttpUrlOrNull()?.takeIf { url ->
        (url.isHttps || isLocalHttpHost(url.host)) &&
            url.username.isEmpty() && url.password.isEmpty() &&
            url.query == null && url.fragment == null && hasSafePath(url)
    }

    fun isInFolder(root: HttpUrl, request: HttpUrl): Boolean {
        if (root.scheme != request.scheme || root.host != request.host || root.port != request.port ||
            request.username.isNotEmpty() || request.password.isNotEmpty() || !hasSafePath(request)
        ) return false
        val prefix = root.pathSegments.dropLastWhile { it.isEmpty() }
        return request.pathSegments.size >= prefix.size && request.pathSegments.take(prefix.size) == prefix
    }

    private val escapedPathControl = Regex("%(?:2e|2f|5c|25)", RegexOption.IGNORE_CASE)

    private fun hasSafePath(url: HttpUrl): Boolean = url.pathSegments.none {
        it == "." || it == ".." || it.any { c -> c == '/' || c == '\\' || c.isISOControl() } || escapedPathControl.containsMatchIn(it)
    }

    /** Insecure HTTP is supported only for explicitly chosen local endpoints, never public DNS. */
    private fun isLocalHttpHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local") || host == "::1") return true
        if (':' in host) return host.startsWith("fc") || host.startsWith("fd") ||
            host.startsWith("fe8") || host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb")
        val parts = host.split('.').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        if (parts.size != 4) return false
        val a = parts[0]
        val b = parts[1]
        return a == 10 || a == 127 || a == 172 && b in 16..31 || a == 192 && b == 168 || a == 169 && b == 254
    }
}
