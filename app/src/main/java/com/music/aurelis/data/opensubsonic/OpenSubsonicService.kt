// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.opensubsonic

import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.sources.StreamFormat
import com.music.aurelis.data.sources.StreamRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit

data class OpenSubsonicEndpoint(
    val baseUrl: String,
    val username: String,
    val password: String,
    val normalizedUrl: String,
)

data class OpenSubsonicPingInfo(
    val version: String,
    val type: String?,
)

@Serializable
data class OpenSubsonicSong(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val duration: Int = 0,
    val bitRate: Int = 0,
    val suffix: String = "",
    val contentType: String = "",
    val coverArt: String? = null,
    val samplingRate: Int? = null,
    val bitDepth: Int? = null,
) {
    fun toStreamFormat(request: StreamRequest): StreamFormat {
        val rawSuffix = suffix.trim().lowercase(Locale.ROOT)
        val rawMime = contentType.trim().lowercase(Locale.ROOT)
        val isLosslessFile = rawSuffix in setOf("flac", "wav", "alac", "aiff", "dsf", "dff") ||
            "flac" in rawMime || "wav" in rawMime
        return when (request) {
            is StreamRequest.Lossless -> {
                if (isLosslessFile) {
                    StreamFormat(
                        codec = rawSuffix.ifBlank { "flac" },
                        sampleRateHz = samplingRate?.takeIf { it > 0 },
                        bitDepth = bitDepth?.takeIf { it > 0 },
                    )
                } else {
                    StreamFormat(
                        codec = rawSuffix.ifBlank { "mp3" },
                        kbps = bitRate.takeIf { it > 0 },
                    )
                }
            }
            is StreamRequest.Best -> {
                if (isLosslessFile) {
                    StreamFormat(
                        codec = rawSuffix.ifBlank { "flac" },
                        sampleRateHz = samplingRate?.takeIf { it > 0 },
                        bitDepth = bitDepth?.takeIf { it > 0 },
                    )
                } else {
                    StreamFormat(
                        codec = rawSuffix.ifBlank { "mp3" },
                        kbps = bitRate.takeIf { it > 0 } ?: 320,
                    )
                }
            }
            is StreamRequest.Capped -> StreamFormat(
                codec = if (isLosslessFile) "mp3" else rawSuffix.ifBlank { "mp3" },
                kbps = minOf(bitRate.takeIf { it > 0 } ?: request.maxKbps, request.maxKbps),
            )
        }
    }
}

@Serializable
private data class OpenSubsonicError(
    val code: Int = 0,
    val message: String = "",
)

@Serializable
private data class OpenSubsonicSearchResult3(
    val song: List<OpenSubsonicSong> = emptyList(),
)

@Serializable
private data class OpenSubsonicInnerResponse(
    val status: String = "",
    val version: String = "",
    val type: String? = null,
    val error: OpenSubsonicError? = null,
    val searchResult3: OpenSubsonicSearchResult3? = null,
)

@Serializable
private data class OpenSubsonicEnvelope(
    @SerialName("subsonic-response") val response: OpenSubsonicInnerResponse = OpenSubsonicInnerResponse(),
)

/**
 * Native OpenSubsonic / Subsonic REST API v1.16.1 client for personal Hi-Fi libraries
 * (Navidrome, Jellyfin, Gonic, Subsonic). Uses salted MD5 tokens and never logs credentials.
 */
object OpenSubsonicService {
    private const val TAG = "Aurelis Music"
    private const val API_VERSION = "1.16.1"
    private const val CLIENT_NAME = "AurelisMusic"
    private const val TIMEOUT_SEC = 8L

    private val random by lazy { SecureRandom() }

    private val json by lazy {
        Json {
            isLenient = true
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }

    private val client: OkHttpClient by lazy {
        Http.client.newBuilder()
            .callTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Parses `https://user:pass@host[:port][/subpath]` into an [OpenSubsonicEndpoint].
     * Credentials remain encrypted in [com.music.aurelis.data.sources.SourceRegistry].
     */
    fun parseEndpoint(rawUrl: String): OpenSubsonicEndpoint? {
        val trimmed = rawUrl.trim().trimEnd('/')
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        val username = parsed.username
        val password = parsed.password
        if (username.isBlank() || password.isBlank()) return null

        val cleanPath = parsed.encodedPath.trimEnd('/')
            .removeSuffix("/rest")
        val cleanBase = parsed.newBuilder()
            .username("")
            .password("")
            .encodedPath(cleanPath.ifEmpty { "/" })
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
        return OpenSubsonicEndpoint(
            baseUrl = cleanBase,
            username = username,
            password = password,
            normalizedUrl = trimmed,
        )
    }

    fun redactUrl(rawUrl: String): String {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return "***"
        return "${parsed.scheme}://${parsed.host}${if (parsed.port != HttpUrl.defaultPort(parsed.scheme)) ":${parsed.port}" else ""}"
    }

    internal fun saltedToken(password: String, salt: String = generateSalt()): Pair<String, String> {
        val digest = MessageDigest.getInstance("MD5")
            .digest((password + salt).toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return hex to salt
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun buildEndpointUrl(
        endpoint: OpenSubsonicEndpoint,
        restMethod: String,
        extraParams: Map<String, String> = emptyMap(),
    ): HttpUrl {
        val (token, salt) = saltedToken(endpoint.password)
        val base = "${endpoint.baseUrl}/rest/$restMethod".toHttpUrlOrNull()
            ?: error("Invalid OpenSubsonic endpoint")
        return base.newBuilder().apply {
            addQueryParameter("u", endpoint.username)
            addQueryParameter("t", token)
            addQueryParameter("s", salt)
            addQueryParameter("v", API_VERSION)
            addQueryParameter("c", CLIENT_NAME)
            addQueryParameter("f", "json")
            extraParams.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
    }

    internal fun parseSearchSongs(body: String): List<OpenSubsonicSong> {
        val envelope = json.decodeFromString<OpenSubsonicEnvelope>(body).response
        if (envelope.status != "ok") return emptyList()
        return envelope.searchResult3?.song
            .orEmpty()
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
    }

    fun streamUrl(rawUrl: String, songId: String, request: StreamRequest): String? {
        val endpoint = parseEndpoint(rawUrl) ?: return null
        val params = linkedMapOf("id" to songId)
        when (request) {
            is StreamRequest.Lossless -> params["format"] = "raw"
            is StreamRequest.Best -> params["format"] = "raw"
            is StreamRequest.Capped -> params["maxBitRate"] = request.maxKbps.toString()
        }
        return buildEndpointUrl(endpoint, "stream.view", params).toString()
    }

    fun coverArtUrl(rawUrl: String, coverArtId: String): String? {
        if (coverArtId.isBlank()) return null
        val endpoint = parseEndpoint(rawUrl) ?: return null
        return buildEndpointUrl(
            endpoint,
            "getCoverArt.view",
            mapOf("id" to coverArtId, "size" to "600"),
        ).toString()
    }

    suspend fun ping(rawUrl: String): Result<OpenSubsonicPingInfo> = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid OpenSubsonic credentials URL"))
        val request = Request.Builder()
            .url(buildEndpointUrl(endpoint, "ping.view"))
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body?.string().orEmpty()
                val inner = json.decodeFromString<OpenSubsonicEnvelope>(body).response
                if (inner.status != "ok") {
                    error(inner.error?.message?.ifBlank { "Authentication rejected" } ?: "Authentication rejected")
                }
                OpenSubsonicPingInfo(
                    version = inner.version.ifBlank { API_VERSION },
                    type = inner.type,
                )
            }
        }
    }

    suspend fun searchSongs(rawUrl: String, query: String, limit: Int = 20): List<OpenSubsonicSong> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val endpoint = parseEndpoint(rawUrl) ?: return@withContext emptyList()
            val url = buildEndpointUrl(
                endpoint,
                "search3.view",
                mapOf(
                    "query" to query,
                    "songCount" to limit.coerceIn(1, 50).toString(),
                    "artistCount" to "0",
                    "albumCount" to "0",
                ),
            )
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        TrackLog.w(TAG, "OpenSubsonic search failed at ${redactUrl(rawUrl)}: HTTP ${response.code}")
                        return@use emptyList()
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) emptyList() else parseSearchSongs(body)
                }
            }.getOrElse { e ->
                TrackLog.w(TAG, "OpenSubsonic search error at ${redactUrl(rawUrl)}: ${e.message}")
                emptyList()
            }
        }
}
