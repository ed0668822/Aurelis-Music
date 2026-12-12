// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.spotify

import com.music.aurelis.data.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Typed Spotify Web errors for clean fallback and rate-limit handling. */
sealed class SpotifyWebException(message: String) : IllegalStateException(message) {
    class RateLimited(val retryAfterSec: Int? = null) :
        SpotifyWebException("Spotify rate-limited (HTTP 429)${retryAfterSec?.let { ", retry after ${it}s" }.orEmpty()}")

    class Unauthorized(message: String = "Spotify token expired or unauthorized") :
        SpotifyWebException(message)

    class HttpFailure(val code: Int, operation: String) :
        SpotifyWebException("Spotify $operation failed ($code)")
}

/**
 * Centralized HTTP, token, and endpoint layer for Spotify Web metadata.
 *
 * Keeps all Spotify Web URLs, headers, anonymous embed tokens, authenticated
 * fallback via [SpotifyLibrary.auth], and 401/429 handling in one place without
 * interfering with [com.music.aurelis.data.canvas.CanvasRepository].
 */
object SpotifyWebClient {
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/122.0.0.0 Safari/537.36"

    const val EMBED_BASE = "https://open.spotify.com/embed"
    const val PATHFINDER_V1 = "https://api-partner.spotify.com/pathfinder/v1/query"
    const val PATHFINDER_V2 = "https://api-partner.spotify.com/pathfinder/v2/query"
    const val WEB_API_BASE = "https://api.spotify.com/v1"

    private const val DEFAULT_ANON_TTL_MS = 20 * 60 * 1000L
    private const val TOKEN_REFRESH_MARGIN_MS = 30_000L

    private val NEXT_DATA_REGEX =
        Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private data class CachedAnonymousToken(val token: String, val expiresAtMs: Long)

    @Volatile
    private var cachedAnonToken: CachedAnonymousToken? = null

    fun clearAnonymousToken() {
        cachedAnonToken = null
    }

    internal fun cacheAnonymousToken(token: String?, expiresAtMs: Long? = null) {
        if (token.isNullOrBlank()) return
        val expiry = expiresAtMs?.takeIf { it > System.currentTimeMillis() }
            ?: (System.currentTimeMillis() + DEFAULT_ANON_TTL_MS)
        cachedAnonToken = CachedAnonymousToken(token, expiry)
    }

    internal fun activeAnonymousToken(): String? =
        cachedAnonToken?.takeIf { System.currentTimeMillis() < it.expiresAtMs - TOKEN_REFRESH_MARGIN_MS }?.token

    /**
     * Resolves usable Spotify Web tokens:
     * - Public/anonymous flows prefer the embed's anonymous token first, falling back
     *   cleanly to an authenticated [SpotifyLibrary.auth] session if one exists.
     * - Authenticated flows prefer [SpotifyLibrary.auth] first.
     */
    suspend fun resolveTokens(
        preferAuthenticated: Boolean = false,
        embedToken: String? = null,
    ): SpotifyLibrary.Tokens? {
        val anon = embedToken?.takeIf { it.isNotBlank() } ?: activeAnonymousToken()
        return if (preferAuthenticated) {
            runCatching { SpotifyLibrary.auth?.tokens() }.getOrNull()
                ?: anon?.let { SpotifyLibrary.Tokens(it, null) }
        } else {
            anon?.let { SpotifyLibrary.Tokens(it, null) }
                ?: runCatching { SpotifyLibrary.auth?.tokens() }.getOrNull()
        }
    }

    fun authHeaders(tokens: SpotifyLibrary.Tokens): Map<String, String> = buildMap {
        put("Authorization", "Bearer ${tokens.bearer}")
        put("Accept", "application/json")
        put("app-platform", "WebPlayer")
        put("Origin", "https://open.spotify.com")
        put("Referer", "https://open.spotify.com/")
        put("User-Agent", USER_AGENT)
        tokens.clientToken?.takeIf { it.isNotBlank() }?.let { put("Client-Token", it) }
    }

    /** Extracts `<script id="__NEXT_DATA__">` JSON from a Spotify embed HTML document. */
    internal fun parseNextDataFromHtml(html: String): JsonObject {
        val match = NEXT_DATA_REGEX.find(html)
            ?: throw IllegalStateException("Could not parse Spotify metadata. Make sure the link is public.")
        val root = json.parseToJsonElement(match.groupValues[1]).jsonObject
        val session = root.obj("props")
            ?.obj("pageProps")
            ?.obj("state")
            ?.obj("settings")
            ?.obj("session")
        val token = session?.str("accessToken")
        val expiresAt = session?.long("accessTokenExpirationTimestampMs")
        cacheAnonymousToken(token, expiresAt)
        return root
    }

    /** Fetches public embed page metadata for `track`, `album`, or `playlist`. */
    fun fetchEmbedNextData(entitySegment: String, id: String, baseUrl: String = EMBED_BASE): JsonObject {
        val url = "${baseUrl.trimEnd('/')}/$entitySegment/$id"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        val html = Http.client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            when {
                response.code == 429 -> throw SpotifyWebException.RateLimited(
                    response.header("Retry-After")?.toIntOrNull(),
                )
                response.code == 401 || response.code == 403 -> throw SpotifyWebException.Unauthorized()
                !response.isSuccessful || body.isBlank() ->
                    throw SpotifyWebException.HttpFailure(response.code, "embed/$entitySegment")
                else -> body
            }
        }
        return parseNextDataFromHtml(html)
    }

    /** Executes a persisted GraphQL POST against Pathfinder v2 (used by [SpotifyLibrary]). */
    fun postPathfinder(
        operation: String,
        hash: String,
        variables: JsonObject,
        headers: Map<String, String>,
        endpoint: String = PATHFINDER_V2,
    ): JsonObject {
        val body = buildJsonObject {
            put("variables", variables)
            put("operationName", operation)
            putJsonObject("extensions") {
                putJsonObject("persistedQuery") {
                    put("version", 1)
                    put("sha256Hash", hash)
                }
            }
        }
        val request = Request.Builder()
            .url(endpoint)
            .post(body.toString().toRequestBody(jsonMediaType))
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        val text = Http.client.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            when {
                response.code == 429 -> throw SpotifyWebException.RateLimited(
                    response.header("Retry-After")?.toIntOrNull(),
                )
                response.code == 401 -> {
                    clearAnonymousToken()
                    throw SpotifyWebException.Unauthorized("Spotify $operation unauthorized (401)")
                }
                !response.isSuccessful -> throw SpotifyWebException.HttpFailure(response.code, operation)
                else -> payload
            }
        }
        val root = json.parseToJsonElement(text).jsonObject
        val error = root.arr("errors")?.firstOrNull()?.jsonObject?.str("message")
        if (!error.isNullOrBlank()) throw IllegalStateException(error)
        return root
    }

    /** Executes a GET persisted query against Pathfinder v1 (anonymous pagination). */
    fun getPathfinderV1(
        operation: String,
        hash: String,
        variablesJson: String,
        tokens: SpotifyLibrary.Tokens,
        endpoint: String = PATHFINDER_V1,
    ): JsonObject {
        val extensions = """{"persistedQuery":{"version":1,"sha256Hash":"$hash"}}"""
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("operationName", operation)
            .addQueryParameter("variables", variablesJson)
            .addQueryParameter("extensions", extensions)
            .build()
        val request = Request.Builder()
            .url(url)
            .apply { authHeaders(tokens).forEach { (k, v) -> header(k, v) } }
            .get()
            .build()
        val body = Http.client.newCall(request).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            when {
                response.code == 429 -> throw SpotifyWebException.RateLimited(
                    response.header("Retry-After")?.toIntOrNull(),
                )
                response.code == 401 -> {
                    clearAnonymousToken()
                    throw SpotifyWebException.Unauthorized("Spotify $operation unauthorized (401)")
                }
                !response.isSuccessful -> throw SpotifyWebException.HttpFailure(response.code, operation)
                else -> payload
            }
        }
        return json.parseToJsonElement(body).jsonObject
    }

    /**
     * Best-effort GET against Spotify Web API v1 (e.g., `tracks/{id}`, `albums/{id}`).
     * Returns null on 401/403/429 or network errors so callers gracefully keep embed data.
     */
    fun getWebApi(
        path: String,
        tokens: SpotifyLibrary.Tokens,
        baseUrl: String = WEB_API_BASE,
    ): JsonObject? {
        val cleanPath = path.trimStart('/')
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/$cleanPath")
            .apply { authHeaders(tokens).forEach { (k, v) -> header(k, v) } }
            .get()
            .build()
        return runCatching {
            Http.client.newCall(request).execute().use { response ->
                if (response.code == 401) {
                    clearAnonymousToken()
                    return@use null
                }
                if (response.code == 429 || !response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) null else json.parseToJsonElement(body).jsonObject
            }
        }.getOrNull()
    }

    /** Selects the highest-resolution image URL from any Spotify `sources` or `images` array. */
    fun largestImageUrl(sources: JsonArray?): String? {
        if (sources == null || sources.isEmpty()) return null
        val candidates = sources.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            val url = obj.str("url")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val width = obj.int("width") ?: obj.int("maxWidth") ?: 0
            val height = obj.int("height") ?: obj.int("maxHeight") ?: 0
            Triple(url, width, height)
        }
        if (candidates.isEmpty()) return null
        val maxDim = candidates.maxByOrNull { maxOf(it.second, it.third) }
        return if (maxDim != null && maxOf(maxDim.second, maxDim.third) > 0) {
            maxDim.first
        } else {
            candidates.last().first
        }
    }

    internal fun JsonObject.obj(key: String): JsonObject? =
        this[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonObject }.getOrNull() }

    internal fun JsonObject.arr(key: String): JsonArray? =
        this[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonArray }.getOrNull() }

    internal fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    internal fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    internal fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

    internal fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull?.toBooleanStrictOrNull()
}
