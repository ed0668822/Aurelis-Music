// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.jiosaavn

import android.util.Base64
import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

@Serializable
data class RawArtistMapItem(
    val id: String = "",
    val name: String = "",
)

@Serializable
data class RawArtistMap(
    @SerialName("primary_artists") val primaryArtists: List<RawArtistMapItem> = emptyList(),
)

@Serializable
data class RawMoreInfo(
    val album_id: String = "",
    val album: String = "",
    @SerialName("encrypted_media_url") val encryptedMediaUrl: String = "",
    val duration: String = "",
    /**
     * Whether a 320kbps rendition exists, as `"true"`/`"false"`.
     *
     * The catalogue states this per track and it is frequently false. Asking
     * the CDN for `_320` anyway does not produce one.
     */
    @SerialName("320kbps") val has320: String = "",
    val artistMap: RawArtistMap = RawArtistMap(),
) {
    val supports320: Boolean get() = has320.equals("true", ignoreCase = true)
}

/** A decoded CDN URL and the bitrate it will really deliver. */
data class SaavnStream(val url: String, val kbps: Int?)

/**
 * Select the highest JioSaavn CDN rendition without losing URL parameters.
 *
 * The encrypted URL normally names the 96 kbps file and the catalogue states
 * whether the parallel 320 kbps object exists. CDN URLs are not guaranteed to
 * end at `.mp4`: cache-busting or access query parameters may follow it. The
 * old end-anchored match missed those URLs, left `_96.mp4` in place, and still
 * reported 320 upstream. Playback and Downloads consequently displayed 320
 * while both fetched the 96 kbps object.
 */
/** Decodes common HTML entities returned by JioSaavn titles/albums so TrackMatcher matches accurately. */
internal fun decodeSaavnEntities(raw: String): String {
    if ('&' !in raw) return raw
    return raw
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

internal fun selectBestSaavnStream(
    decryptedUrl: String,
    supports320: Boolean,
    maxKbps: Int = Int.MAX_VALUE,
): SaavnStream? {
    if (decryptedUrl.isBlank()) return null
    val rendition = Regex(
        "_(48|96|160|320)\\.(mp4|aac|mp3)(?=[?#]|$)",
        RegexOption.IGNORE_CASE,
    ).find(decryptedUrl)
        // An unrecognised URL must not be labelled 320 merely because the
        // catalogue says that rendition exists; no rewrite was actually made.
        ?: return SaavnStream(decryptedUrl, null)

    val offered = rendition.groupValues[1].toInt()
    val extension = rendition.groupValues[2]
    val targetKbps = when {
        supports320 && maxKbps >= 320 -> 320
        (supports320 || offered >= 160) && maxKbps >= 160 -> 160
        offered <= maxKbps -> offered
        else -> 96
    }
    if (targetKbps == offered) return SaavnStream(decryptedUrl, offered)
    return SaavnStream(
        decryptedUrl.replaceRange(rendition.range, "_${targetKbps}.$extension"),
        targetKbps,
    )
}

@Serializable
data class RawSongItem(
    val id: String = "",
    val title: String = "",
    val image: String = "",
    /** JioSaavn sends this as the string `"1"` or `"0"`. */
    @SerialName("explicit_content") val explicitContent: String = "",
    @SerialName("more_info") val moreInfo: RawMoreInfo = RawMoreInfo()
) {
    val isExplicit: Boolean
        get() = explicitContent == "1" || explicitContent.equals("true", ignoreCase = true)
}

@Serializable
data class RawSearchResponse(
    val results: List<RawSongItem> = emptyList()
)

@Serializable
data class RawSongsResponse(
    val songs: List<RawSongItem> = emptyList()
)

/**
 * Put uncensored catalogue rows ahead of their clean duplicates.
 *
 * Top-level so the pure ordering rule remains unit-testable without
 * initialising Android's Base64-backed service singleton on the JVM.
 */
internal fun prioritizeExplicit(songs: List<RawSongItem>): List<RawSongItem> =
    songs.sortedByDescending { it.isExplicit }

object JioSaavnService {
    private const val TAG = "Aurelis Music"
    
    // https://www.jiosaavn.com/api.php
    private val BASE_URL = String(Base64.decode("aHR0cHM6Ly93d3cuamlvc2Fhdm4uY29tL2FwaS5waHA=", Base64.DEFAULT), Charsets.UTF_8)

    private val json = Json {
        isLenient = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private data class CachedSearch(val items: List<RawSongItem>, val expiresAtMs: Long)
    private data class CachedStreamMeta(val encryptedUrl: String, val supports320: Boolean, val expiresAtMs: Long)

    private const val SEARCH_CACHE_TTL_MS = 5L * 60L * 1000L
    private const val STREAM_META_CACHE_TTL_MS = 20L * 60L * 1000L
    private const val MAX_SEARCH_CACHE = 64
    private const val MAX_STREAM_META_CACHE = 256
    private const val FAILURE_COOLDOWN_MS = 30_000L
    private const val CONSECUTIVE_FAILURES_TO_BACKOFF = 3

    private val searchCache = ConcurrentHashMap<String, CachedSearch>()
    private val streamMetaCache = ConcurrentHashMap<String, CachedStreamMeta>()
    private val consecutiveFailures = AtomicInteger(0)
    private val backoffUntilMs = AtomicLong(0L)

    private fun recordFailure() {
        if (consecutiveFailures.incrementAndGet() >= CONSECUTIVE_FAILURES_TO_BACKOFF) {
            backoffUntilMs.set(System.currentTimeMillis() + FAILURE_COOLDOWN_MS)
        }
    }

    private fun recordSuccess() {
        consecutiveFailures.set(0)
        backoffUntilMs.set(0L)
    }

    private fun isBackedOff(): Boolean = System.currentTimeMillis() < backoffUntilMs.get()

    private fun rememberStreamMeta(song: RawSongItem) {
        if (song.id.isBlank() || song.moreInfo.encryptedMediaUrl.isBlank()) return
        val now = System.currentTimeMillis()
        if (streamMetaCache.size >= MAX_STREAM_META_CACHE) {
            streamMetaCache.entries.removeAll { it.value.expiresAtMs <= now }
            if (streamMetaCache.size >= MAX_STREAM_META_CACHE) streamMetaCache.clear()
        }
        streamMetaCache[song.id] = CachedStreamMeta(
            encryptedUrl = song.moreInfo.encryptedMediaUrl,
            supports320 = song.moreInfo.supports320,
            expiresAtMs = now + STREAM_META_CACHE_TTL_MS,
        )
    }

    // Reuse shared OkHttp connection pool & HTTP/2 keep-alive to eliminate cold TLS handshakes.
    private val client by lazy {
        HttpClient(OkHttp) {
            engine { preconfigured = Http.client }
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                requestTimeoutMillis = 4_500
                connectTimeoutMillis = 3_000
                socketTimeoutMillis = 4_000
            }
            defaultRequest {
                url(BASE_URL)
                headers.append(HttpHeaders.Accept, "application/json")
                headers.append(HttpHeaders.UserAgent, "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36")
                headers.append("X-Forwarded-For", "49.36.0.1")
                headers.append("X-Real-IP", "49.36.0.1")
                headers.append("Accept-Language", "en-IN,en;q=0.9")
                headers.append(HttpHeaders.Cookie, "explicit_content=1")
            }
            expectSuccess = false
        }
    }

    private fun decryptUrl(encryptedUrl: String): String {
        if (encryptedUrl.isBlank()) return ""
        return try {
            val key = "38346591" // DES 8-byte key
            val secretKey = SecretKeySpec(key.toByteArray(Charsets.UTF_8), "DES")
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey)
            val decodedBytes = Base64.decode(encryptedUrl, Base64.DEFAULT)
            val decryptedBytes = cipher.doFinal(decodedBytes)
            String(decryptedBytes, Charsets.UTF_8).trim()
        } catch (e: Exception) {
            TrackLog.e(TAG, "JioSaavn URL decryption failed", e)
            ""
        }
    }

    /**
     * The best CDN URL this track really has, and the bitrate it will deliver.
     *
     * The rewrite to `_320` is conditional on [RawMoreInfo.supports320] rather
     * than applied to everything. Rewriting unconditionally is not an upgrade —
     * the CDN has no 320 rendition to serve for a track that hasn't got one —
     * and the old code did it anyway *and* then reported a flat 320 upstream.
     * A 96kbps stream advertised as 320 clears
     * [SourceResolver.worthSwapping][com.music.aurelis.data.sources.SourceResolver]
     * against YouTube's 160kbps Opus, so the listener was swapped down to a
     * third of the bitrate on a line that claimed twice YouTube's.
     */
    private fun bestStream(encryptedUrl: String, supports320: Boolean, maxKbps: Int = Int.MAX_VALUE): SaavnStream? {
        val decryptedUrl = decryptUrl(encryptedUrl)
        return selectBestSaavnStream(decryptedUrl, supports320, maxKbps)
    }

    suspend fun searchSongs(query: String): List<RawSongItem> {
        val key = query.trim().lowercase()
        val now = System.currentTimeMillis()
        searchCache[key]?.takeIf { it.expiresAtMs > now }?.let { return it.items }
        if (isBackedOff()) return emptyList()
        return runCatching {
            val response = client.get("") {
                parameter("__call", "search.getResults")
                parameter("_format", "json")
                parameter("_marker", "0")
                parameter("api_version", "4")
                parameter("ctx", "android")
                parameter("q", query)
                parameter("p", "1")
                parameter("n", "10")
            }

            if (response.status != HttpStatusCode.OK) {
                recordFailure()
                TrackLog.w(TAG, "Saavn search failed: HTTP ${response.status.value}")
                return@runCatching emptyList()
            }

            val body = json.decodeFromString<RawSearchResponse>(response.bodyAsText())
            recordSuccess()
            body.results.forEach(::rememberStreamMeta)
            if (searchCache.size >= MAX_SEARCH_CACHE) {
                searchCache.entries.removeAll { it.value.expiresAtMs <= now }
                if (searchCache.size >= MAX_SEARCH_CACHE) searchCache.clear()
            }
            searchCache[key] = CachedSearch(body.results, now + SEARCH_CACHE_TTL_MS)
            body.results
        }.getOrElse {
            if (it is CancellationException) throw it
            recordFailure()
            TrackLog.w(TAG, "Saavn search error: ${it.message}")
            emptyList()
        }
    }

    suspend fun checkHealth(): Boolean = try {
        val response = client.get("") {
            parameter("__call", "search.getResults")
            parameter("_format", "json")
            parameter("_marker", "0")
            parameter("api_version", "4")
            parameter("ctx", "android")
            parameter("q", "a")
            parameter("p", "1")
            parameter("n", "1")
        }
        response.status == HttpStatusCode.OK
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TrackLog.w(TAG, "Saavn health check error: ${e.message}")
        false
    }

    suspend fun getStreamUrl(saavnSongId: String, maxKbps: Int = Int.MAX_VALUE): SaavnStream? {
        val now = System.currentTimeMillis()
        streamMetaCache[saavnSongId]?.takeIf { it.expiresAtMs > now }?.let { cached ->
            bestStream(cached.encryptedUrl, cached.supports320, maxKbps)?.let { return it }
        }
        if (isBackedOff()) return null
        val result = runCatching {
            val response = client.get("") {
                parameter("__call", "song.getDetails")
                parameter("_format", "json")
                parameter("_marker", "0")
                parameter("api_version", "4")
                parameter("ctx", "android")
                parameter("pids", saavnSongId)
            }

            if (response.status != HttpStatusCode.OK) {
                TrackLog.w(TAG, "Saavn getDetails failed: HTTP ${response.status.value}")
                return@runCatching null
            }

            // `song.getDetails` does not answer with the `{"songs":[…]}`
            // envelope `search.getResults` uses. It answers with a map keyed by
            // the id that was asked for — `{"5xceLLNe":{…}}` — so decoding it
            // as [RawSongsResponse] found no `songs` key, produced an empty
            // list under `ignoreUnknownKeys`, and returned null without an
            // error or an exception to explain itself. Both shapes are read
            // here so neither endpoint changing its mind breaks the other.
            val root = json.parseToJsonElement(response.bodyAsText()) as? JsonObject
                ?: return@runCatching null
            val songElement = (root["songs"] as? JsonArray)?.firstOrNull()
                ?: root.values.firstOrNull { it is JsonObject }
                ?: run {
                    TrackLog.w(TAG, "Saavn getDetails held no song for $saavnSongId")
                    return@runCatching null
                }
            val rawSong = json.decodeFromJsonElement(RawSongItem.serializer(), songElement)
            recordSuccess()
            rememberStreamMeta(rawSong)
            bestStream(rawSong.moreInfo.encryptedMediaUrl, rawSong.moreInfo.supports320, maxKbps)
        }
        return result.onFailure {
            if (it is CancellationException) throw it
            recordFailure()
            TrackLog.w(TAG, "Saavn getDetails error: ${it.message}")
        }.getOrNull()
    }
}
