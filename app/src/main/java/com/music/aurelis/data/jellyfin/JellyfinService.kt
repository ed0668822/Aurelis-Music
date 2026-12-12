// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.jellyfin

import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.lyrics.LyricLine
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.data.sources.StreamFormat
import com.music.aurelis.data.sources.StreamRequest
import com.music.aurelis.data.sources.TrackMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class JellyfinEndpoint(
    val baseUrl: String,
    val username: String?,
    val password: String?,
    val apiKey: String?,
    val normalizedUrl: String,
) {
    val usesApiKey: Boolean get() = !apiKey.isNullOrBlank()
}

data class JellyfinServerInfo(
    val serverName: String,
    val version: String,
)

data class JellyfinAuthSession(
    val accessToken: String,
    val userId: String?,
)

data class JellyfinStreamSpec(
    val url: String,
    val headers: Map<String, String>,
    val format: StreamFormat,
)

@Serializable
data class JellyfinMediaStream(
    @SerialName("Type") val type: String = "",
    @SerialName("Codec") val codec: String? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null,
    @SerialName("SampleRate") val sampleRate: Int? = null,
    @SerialName("BitRate") val bitRate: Int? = null,
)

@Serializable
data class JellyfinMediaSource(
    @SerialName("Id") val id: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Bitrate") val bitrate: Int? = null,
    @SerialName("MediaStreams") val mediaStreams: List<JellyfinMediaStream> = emptyList(),
)

@Serializable
data class JellyfinAudioItem(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Artists") val artists: List<String> = emptyList(),
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("Album") val album: String? = null,
    @SerialName("AlbumId") val albumId: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long = 0L,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("AlbumPrimaryImageTag") val albumPrimaryImageTag: String? = null,
    @SerialName("MediaSources") val mediaSources: List<JellyfinMediaSource> = emptyList(),
) {
    val durationSec: Int
        get() = if (runTimeTicks > 0L) (runTimeTicks / TICKS_PER_SECOND).toInt() else 0

    val displayArtist: String
        get() = artists.filter { it.isNotBlank() }.joinToString(", ")
            .ifBlank { albumArtist.orEmpty() }

    private val primarySource: JellyfinMediaSource?
        get() = mediaSources.firstOrNull()

    private val audioStream: JellyfinMediaStream?
        get() = primarySource?.mediaStreams?.firstOrNull { it.type.equals("Audio", ignoreCase = true) }

    val codec: String
        get() = (audioStream?.codec ?: primarySource?.container).orEmpty()
            .trim()
            .lowercase(Locale.ROOT)

    val bitDepth: Int?
        get() = audioStream?.bitDepth?.takeIf { it > 0 }

    val sampleRateHz: Int?
        get() = audioStream?.sampleRate?.takeIf { it > 0 }

    val bitrateKbps: Int?
        get() = (audioStream?.bitRate ?: primarySource?.bitrate)
            ?.takeIf { it > 0 }
            ?.let { raw -> if (raw > 10_000) raw / 1000 else raw }

    val isLossless: Boolean
        get() = codec in LOSSLESS_CODECS ||
            primarySource?.container?.trim()?.lowercase(Locale.ROOT) in LOSSLESS_CODECS

    val isHiRes: Boolean
        get() = isLossless && ((bitDepth ?: 0) >= 24 || (sampleRateHz ?: 0) > 48_000)

    fun toStreamFormat(request: StreamRequest): StreamFormat {
        val detectedCodec = codec.ifBlank { if (isLossless) "flac" else "mp3" }
        return when (request) {
            is StreamRequest.Lossless -> {
                if (isLossless) {
                    StreamFormat(
                        codec = detectedCodec,
                        sampleRateHz = sampleRateHz,
                        bitDepth = bitDepth,
                    )
                } else {
                    StreamFormat(
                        codec = detectedCodec,
                        kbps = bitrateKbps,
                    )
                }
            }
            is StreamRequest.Best -> {
                if (isLossless) {
                    StreamFormat(
                        codec = detectedCodec,
                        sampleRateHz = sampleRateHz,
                        bitDepth = bitDepth,
                    )
                } else {
                    StreamFormat(
                        codec = detectedCodec,
                        kbps = bitrateKbps ?: 320,
                    )
                }
            }
            is StreamRequest.Capped -> StreamFormat(
                codec = if (isLossless) "aac" else detectedCodec,
                kbps = minOf(bitrateKbps ?: request.maxKbps, request.maxKbps),
            )
        }
    }

    companion object {
        private const val TICKS_PER_SECOND = 10_000_000L
        private val LOSSLESS_CODECS = setOf("flac", "alac", "wav", "aiff", "pcm", "dsf", "dff", "ape", "wv")
    }
}

@Serializable
private data class JellyfinPublicInfoResponse(
    @SerialName("ServerName") val serverName: String = "",
    @SerialName("Version") val version: String = "",
)

@Serializable
private data class JellyfinAuthUser(
    @SerialName("Id") val id: String = "",
)

@Serializable
private data class JellyfinAuthResponse(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("User") val user: JellyfinAuthUser? = null,
)

@Serializable
private data class JellyfinItemsResponse(
    @SerialName("Items") val items: List<JellyfinAudioItem> = emptyList(),
)

@Serializable
private data class JellyfinLyricDto(
    @SerialName("Text") val text: String = "",
    @SerialName("Start") val start: Long? = null,
)

@Serializable
private data class JellyfinLyricsResponse(
    @SerialName("Lyrics") val lyrics: List<JellyfinLyricDto> = emptyList(),
)

/**
 * Native Jellyfin REST API client for personal Hi-Fi music servers.
 *
 * Credentials (`https://user:password@host`, `https://apikey@host`, or
 * `https://host?api_key=...`) are persisted exclusively inside
 * [SourceRegistry]'s [com.music.aurelis.auth.EncryptedPrefs] store and are
 * redacted from every log message via [redactUrl].
 */
object JellyfinService {
    private const val TAG = "Aurelis Music"
    private const val CLIENT_NAME = "AurelisMusic"
    private const val DEVICE_NAME = "Android"
    private const val DEVICE_ID = "aurelis-music-android"
    private const val CLIENT_VERSION = "1.0"
    private const val TIMEOUT_SEC = 8L
    private const val TICKS_PER_MS = 10_000L

    private val json by lazy {
        Json {
            isLenient = true
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        Http.client.newBuilder()
            .callTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private val sessionCache = ConcurrentHashMap<String, JellyfinAuthSession>()

    /**
     * Parses any supported Jellyfin server URI:
     * - `https://username:password@server.example[:port][/subpath]`
     * - `https://api_key@server.example[:port][/subpath]`
     * - `https://server.example[:port][/subpath]?api_key=TOKEN`
     */
    fun parseEndpoint(rawUrl: String): JellyfinEndpoint? {
        val trimmed = rawUrl.trim().trimEnd('/')
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null

        val queryApiKey = parsed.queryParameter("api_key")?.takeIf { it.isNotBlank() }
            ?: parsed.queryParameter("token")?.takeIf { it.isNotBlank() }
        val user = parsed.username.takeIf { it.isNotBlank() }
        val pass = parsed.password.takeIf { it.isNotBlank() }

        val apiKey: String?
        val username: String?
        val password: String?
        when {
            queryApiKey != null -> {
                apiKey = queryApiKey
                username = null
                password = null
            }
            user != null && pass != null -> {
                apiKey = null
                username = user
                password = pass
            }
            user != null && pass == null -> {
                apiKey = user
                username = null
                password = null
            }
            else -> return null
        }

        val cleanPath = parsed.encodedPath.trimEnd('/')
        val cleanBase = parsed.newBuilder()
            .username("")
            .password("")
            .encodedPath(cleanPath.ifEmpty { "/" })
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')

        return JellyfinEndpoint(
            baseUrl = cleanBase,
            username = username,
            password = password,
            apiKey = apiKey,
            normalizedUrl = trimmed,
        )
    }

    /** Strips credentials and query tokens before writing any URL to logs. */
    fun redactUrl(rawUrl: String): String {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return "***"
        val portSuffix = if (parsed.port != HttpUrl.defaultPort(parsed.scheme)) ":${parsed.port}" else ""
        return "${parsed.scheme}://${parsed.host}$portSuffix"
    }

    internal fun clearSessionCache() {
        sessionCache.clear()
    }

    internal fun authHeaders(token: String?): Map<String, String> {
        val tokenPart = token?.takeIf { it.isNotBlank() }?.let { ", Token=\"$it\"" }.orEmpty()
        val embyAuth =
            """MediaBrowser Client="$CLIENT_NAME", Device="$DEVICE_NAME", DeviceId="$DEVICE_ID", Version="$CLIENT_VERSION"$tokenPart"""
        return buildMap {
            put("X-Emby-Authorization", embyAuth)
            put("Authorization", embyAuth)
            if (!token.isNullOrBlank()) {
                put("X-Emby-Token", token)
            }
        }
    }

    internal fun parseSearchItems(body: String): List<JellyfinAudioItem> {
        val parsed = json.decodeFromString<JellyfinItemsResponse>(body)
        return parsed.items.filter { it.id.isNotBlank() && it.name.isNotBlank() }
    }

    internal fun parseLyricsResponse(body: String): List<LyricLine> {
        if (body.isBlank()) return emptyList()
        val parsed = runCatching { json.decodeFromString<JellyfinLyricsResponse>(body) }.getOrNull()
            ?: return emptyList()
        return parsed.lyrics.mapNotNull { entry ->
            val text = entry.text.trim()
            if (text.isEmpty()) return@mapNotNull null
            val timeMs = entry.start?.takeIf { it >= 0L }?.div(TICKS_PER_MS) ?: 0L
            LyricLine(timeMs = timeMs, text = text)
        }
    }

    fun coverArtUrl(rawUrl: String, item: JellyfinAudioItem): String? {
        val endpoint = parseEndpoint(rawUrl) ?: return null
        val primaryTag = item.imageTags["Primary"]?.takeIf { it.isNotBlank() }
        val targetId: String
        val tag: String
        when {
            primaryTag != null -> {
                targetId = item.id
                tag = primaryTag
            }
            !item.albumId.isNullOrBlank() && !item.albumPrimaryImageTag.isNullOrBlank() -> {
                targetId = item.albumId
                tag = item.albumPrimaryImageTag
            }
            else -> return null
        }
        val base = "${endpoint.baseUrl}/Items/$targetId/Images/Primary".toHttpUrlOrNull() ?: return null
        return base.newBuilder()
            .addQueryParameter("maxWidth", "600")
            .addQueryParameter("quality", "90")
            .addQueryParameter("tag", tag)
            .build()
            .toString()
    }

    fun buildStreamSpec(
        endpoint: JellyfinEndpoint,
        token: String,
        itemId: String,
        request: StreamRequest,
        cachedItem: JellyfinAudioItem? = null,
        userId: String? = null,
    ): JellyfinStreamSpec? {
        if (itemId.isBlank() || token.isBlank()) return null
        val url = when (request) {
            is StreamRequest.Lossless -> {
                val base = "${endpoint.baseUrl}/Audio/$itemId/stream".toHttpUrlOrNull() ?: return null
                base.newBuilder()
                    .addQueryParameter("static", "true")
                    .build()
                    .toString()
            }
            is StreamRequest.Capped -> {
                val base = "${endpoint.baseUrl}/Audio/$itemId/universal".toHttpUrlOrNull() ?: return null
                base.newBuilder().apply {
                    userId?.takeIf { it.isNotBlank() }?.let { addQueryParameter("UserId", it) }
                    addQueryParameter("DeviceId", DEVICE_ID)
                    addQueryParameter("Container", "opus,mp3,aac,m4a")
                    addQueryParameter("AudioCodec", "aac")
                    addQueryParameter("MaxStreamingBitrate", (request.maxKbps.coerceAtLeast(32) * 1000).toString())
                    addQueryParameter("TranscodingContainer", "mp3")
                    addQueryParameter("TranscodingProtocol", "http")
                }.build().toString()
            }
            is StreamRequest.Best -> {
                val base = "${endpoint.baseUrl}/Audio/$itemId/universal".toHttpUrlOrNull() ?: return null
                base.newBuilder().apply {
                    userId?.takeIf { it.isNotBlank() }?.let { addQueryParameter("UserId", it) }
                    addQueryParameter("DeviceId", DEVICE_ID)
                    addQueryParameter("Container", "flac,alac,opus,mp3,aac,m4a")
                    addQueryParameter("MaxStreamingBitrate", "320000")
                    addQueryParameter("TranscodingContainer", "mp3")
                    addQueryParameter("TranscodingProtocol", "http")
                }.build().toString()
            }
        }
        val format = cachedItem?.toStreamFormat(request) ?: when (request) {
            is StreamRequest.Lossless -> StreamFormat(codec = "flac")
            is StreamRequest.Best -> StreamFormat(codec = "aac", kbps = 320)
            is StreamRequest.Capped -> StreamFormat(codec = "aac", kbps = request.maxKbps)
        }
        return JellyfinStreamSpec(
            url = url,
            headers = authHeaders(token),
            format = format,
        )
    }

    suspend fun streamSpec(
        rawUrl: String,
        itemId: String,
        request: StreamRequest,
        cachedItem: JellyfinAudioItem? = null,
    ): JellyfinStreamSpec? = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawUrl) ?: return@withContext null
        val session = resolveSession(endpoint).getOrNull() ?: return@withContext null
        buildStreamSpec(
            endpoint = endpoint,
            token = session.accessToken,
            itemId = itemId,
            request = request,
            cachedItem = cachedItem,
            userId = session.userId,
        )
    }

    /**
     * Checks reachability via `/System/Info/Public`, then validates authentication
     * via `X-Emby-Token` or `/Users/AuthenticateByName`.
     */
    suspend fun health(rawUrl: String): Result<JellyfinServerInfo> = withContext(Dispatchers.IO) {
        val endpoint = parseEndpoint(rawUrl)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Authentication credentials required (https://user:password@server or https://apikey@server)"),
            )

        runCatching {
            val publicUrl = "${endpoint.baseUrl}/System/Info/Public".toHttpUrlOrNull()
                ?: error("Invalid Jellyfin server URL")
            val publicRequest = Request.Builder()
                .url(publicUrl)
                .header("Accept", "application/json")
                .get()
                .build()

            val publicInfo = client.newCall(publicRequest).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    JellyfinPublicInfoResponse()
                } else {
                    json.decodeFromString<JellyfinPublicInfoResponse>(body)
                }
            }

            if (endpoint.usesApiKey) {
                val token = endpoint.apiKey.orEmpty()
                val verifyUrl = "${endpoint.baseUrl}/System/Info".toHttpUrlOrNull()
                    ?: error("Invalid Jellyfin server URL")
                val verifyRequest = Request.Builder()
                    .url(verifyUrl)
                    .header("Accept", "application/json")
                    .apply { authHeaders(token).forEach { (k, v) -> header(k, v) } }
                    .get()
                    .build()
                client.newCall(verifyRequest).execute().use { response ->
                    if (response.code == 401 || response.code == 403) {
                        error("Authentication rejected (HTTP ${response.code})")
                    }
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code}")
                    }
                }
                sessionCache[endpoint.normalizedUrl] = JellyfinAuthSession(accessToken = token, userId = null)
            } else {
                authenticateByName(endpoint).getOrThrow()
            }

            JellyfinServerInfo(
                serverName = publicInfo.serverName.ifBlank { "Jellyfin" },
                version = publicInfo.version,
            )
        }
    }

    private fun authenticateByName(endpoint: JellyfinEndpoint): Result<JellyfinAuthSession> = runCatching {
        val username = endpoint.username?.takeIf { it.isNotBlank() }
            ?: error("Authentication credentials missing")
        val password = endpoint.password ?: error("Authentication credentials missing")
        val url = "${endpoint.baseUrl}/Users/AuthenticateByName".toHttpUrlOrNull()
            ?: error("Invalid Jellyfin server URL")
        val payload = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply { authHeaders(null).forEach { (k, v) -> header(k, v) } }
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code == 401 || response.code == 403) {
                error("Authentication rejected (HTTP ${response.code})")
            }
            if (!response.isSuccessful) {
                error("HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val parsed = json.decodeFromString<JellyfinAuthResponse>(body)
            if (parsed.accessToken.isBlank()) {
                error("Authentication rejected: missing AccessToken")
            }
            val session = JellyfinAuthSession(
                accessToken = parsed.accessToken,
                userId = parsed.user?.id?.takeIf { it.isNotBlank() },
            )
            sessionCache[endpoint.normalizedUrl] = session
            session
        }
    }

    private fun resolveSession(endpoint: JellyfinEndpoint, forceRefresh: Boolean = false): Result<JellyfinAuthSession> {
        if (endpoint.usesApiKey) {
            val token = endpoint.apiKey.orEmpty()
            return Result.success(JellyfinAuthSession(accessToken = token, userId = null))
        }
        if (!forceRefresh) {
            sessionCache[endpoint.normalizedUrl]?.let { return Result.success(it) }
        }
        return authenticateByName(endpoint)
    }

    suspend fun searchItems(rawUrl: String, query: String, limit: Int = 25): List<JellyfinAudioItem> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val endpoint = parseEndpoint(rawUrl) ?: return@withContext emptyList()
            val session = resolveSession(endpoint).getOrNull() ?: return@withContext emptyList()

            fun executeSearch(activeSession: JellyfinAuthSession): Pair<Int, List<JellyfinAudioItem>> {
                val path = if (!activeSession.userId.isNullOrBlank()) {
                    "${endpoint.baseUrl}/Users/${activeSession.userId}/Items"
                } else {
                    "${endpoint.baseUrl}/Items"
                }
                val url = path.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("IncludeItemTypes", "Audio")
                    ?.addQueryParameter("Recursive", "true")
                    ?.addQueryParameter("SearchTerm", query)
                    ?.addQueryParameter("Limit", limit.coerceIn(1, 50).toString())
                    ?.addQueryParameter("Fields", "MediaSources,Artists,AlbumArtist,Album")
                    ?.build()
                    ?: return 0 to emptyList()
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .apply { authHeaders(activeSession.accessToken).forEach { (k, v) -> header(k, v) } }
                    .get()
                    .build()
                return client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        response.code to emptyList()
                    } else {
                        val body = response.body?.string().orEmpty()
                        response.code to if (body.isBlank()) emptyList() else parseSearchItems(body)
                    }
                }
            }

            runCatching {
                val (code, items) = executeSearch(session)
                if (code == 401 && !endpoint.usesApiKey) {
                    val refreshed = resolveSession(endpoint, forceRefresh = true).getOrNull()
                        ?: return@runCatching emptyList()
                    executeSearch(refreshed).second
                } else {
                    if (code !in 200..299) {
                        TrackLog.w(TAG, "Jellyfin search failed at ${redactUrl(rawUrl)}: HTTP $code")
                    }
                    items
                }
            }.getOrElse { e ->
                TrackLog.w(TAG, "Jellyfin search error at ${redactUrl(rawUrl)}: ${e.message}")
                emptyList()
            }
        }

    /** Optional Jellyfin `/Audio/{id}/Lyrics` lookup for a known item ID. */
    suspend fun fetchLyrics(rawUrl: String, itemId: String): List<LyricLine>? = withContext(Dispatchers.IO) {
        if (rawUrl.isBlank() || itemId.isBlank()) return@withContext null
        val endpoint = parseEndpoint(rawUrl) ?: return@withContext null
        val session = resolveSession(endpoint).getOrNull() ?: return@withContext null
        val url = "${endpoint.baseUrl}/Audio/$itemId/Lyrics".toHttpUrlOrNull() ?: return@withContext null
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply { authHeaders(session.accessToken).forEach { (k, v) -> header(k, v) } }
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                parseLyricsResponse(body).takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    /**
     * Queries Jellyfin lyrics only when at least one Jellyfin server is enabled
     * and configured in [SourceRegistry]. Returns null immediately otherwise.
     */
    suspend fun fetchLyricsForConfiguredServers(
        videoId: String,
        title: String,
        artist: String,
        durationMs: Long,
    ): List<LyricLine>? {
        val configured = SourceRegistry.configs.value.filter {
            it.kind == SourceKind.JELLYFIN && it.enabled && it.isComplete
        }
        if (configured.isEmpty()) return null

        val parsedKey = SourceRegistry.parseTrackKey(videoId)
        if (parsedKey != null) {
            val (configId, itemId) = parsedKey
            val matching = configured.firstOrNull { it.id == configId }
            if (matching != null) {
                fetchLyrics(matching.baseUrl, itemId)?.let { return it }
            }
        }

        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return null
        val durationSec = (durationMs / 1000L).toInt().takeIf { it > 0 }
        val target = TrackMatcher.Target(title = title, artist = artist, durationSec = durationSec)

        for (config in configured) {
            val items = searchItems(config.baseUrl, query, limit = 5)
            if (items.isEmpty()) continue
            val candidates = items.map { item ->
                val durText = item.durationSec.takeIf { it > 0 }?.let { secs ->
                    String.format(Locale.ROOT, "%d:%02d", secs / 60, secs % 60)
                }
                com.music.aurelis.data.model.Song(
                    videoId = item.id,
                    title = item.name,
                    artist = item.displayArtist,
                    thumbnailUrl = null,
                    durationText = durText,
                    albumName = item.album,
                )
            }
            val best = TrackMatcher.best(candidates, target) ?: continue
            fetchLyrics(config.baseUrl, best.videoId)?.let { return it }
        }
        return null
    }
}
