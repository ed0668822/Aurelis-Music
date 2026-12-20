// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.radiobrowser

import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.sources.StreamFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class RadioStation(
    @SerialName("stationuuid") val uuid: String = "",
    val name: String = "",
    @SerialName("url_resolved") val urlResolved: String = "",
    val url: String = "",
    val favicon: String = "",
    val country: String = "",
    val tags: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    @SerialName("lastcheckok") val lastCheckOk: Int = 1,
    val hls: Int = 0,
) {
    val streamUrl: String
        get() = urlResolved.trim().ifBlank { url.trim() }

    val normalizedCodec: String?
        get() {
            val raw = codec.trim().lowercase(Locale.ROOT)
            return when {
                "flac" in raw -> "flac"
                "aac" in raw -> "aac"
                "mp3" in raw -> "mp3"
                "ogg" in raw || "vorbis" in raw -> "ogg"
                "opus" in raw -> "opus"
                raw.isNotEmpty() -> raw
                else -> null
            }
        }

    val isLossless: Boolean get() = normalizedCodec == "flac"

    fun toStreamFormat(): StreamFormat = StreamFormat(
        codec = normalizedCodec,
        kbps = bitrate.takeIf { it > 0 && !isLossless },
    )
}

/**
 * Official Radio Browser distributed directory client (zero API key required).
 * Prioritizes verified live FLAC and high-bitrate AAC/MP3 stations across redundant mirrors.
 */
object RadioBrowserService {
    private const val TAG = "Aurelis Music"
    private const val USER_AGENT = "AurelisMusic/1.0 (Android; RadioBrowser)"
    private const val TIMEOUT_SEC = 6L
    private const val CACHE_CAPACITY = 128
    private const val LIST_CACHE_CAPACITY = 32
    private const val LIST_CACHE_TTL_MS = 120_000L

    private data class CachedStationList(
        val stations: List<RadioStation>,
        val fetchedAtMs: Long,
    )

    private val MIRRORS = listOf(
        "https://de1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
    )

    @Volatile
    private var lastHealthyMirror: String = MIRRORS.first()

    private fun orderedMirrors(): List<String> {
        val preferred = lastHealthyMirror
        return listOf(preferred) + MIRRORS.filterNot { it == preferred }
    }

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

    private val stationCache = object : LinkedHashMap<String, RadioStation>(CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RadioStation>?): Boolean =
            size > CACHE_CAPACITY
    }

    private val listCache = object : LinkedHashMap<String, CachedStationList>(LIST_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStationList>?): Boolean =
            size > LIST_CACHE_CAPACITY
    }

    private fun cachedList(key: String): List<RadioStation>? {
        val now = System.currentTimeMillis()
        synchronized(listCache) {
            val entry = listCache[key] ?: return null
            if (now - entry.fetchedAtMs > LIST_CACHE_TTL_MS) {
                listCache.remove(key)
                return null
            }
            return entry.stations
        }
    }

    private fun putCachedList(key: String, stations: List<RadioStation>) {
        synchronized(listCache) {
            listCache[key] = CachedStationList(stations, System.currentTimeMillis())
        }
    }

    internal fun rankStations(stations: List<RadioStation>): List<RadioStation> =
        stations
            .filter { station ->
                station.uuid.isNotBlank() &&
                    station.name.isNotBlank() &&
                    station.lastCheckOk == 1 &&
                    station.streamUrl.toHttpUrlOrNull() != null
            }
            .sortedWith(
                compareByDescending<RadioStation> { it.isLossless }
                    .thenByDescending { it.bitrate }
                    .thenBy { it.name.lowercase(Locale.ROOT) },
            )

    private fun cacheStations(stations: List<RadioStation>) {
        synchronized(stationCache) {
            stations.forEach { stationCache[it.uuid] = it }
        }
    }

    fun cachedStation(uuid: String): RadioStation? = synchronized(stationCache) { stationCache[uuid] }

    suspend fun searchStations(query: String, limit: Int = 25): List<RadioStation> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val capped = limit.coerceIn(1, 50)
        val wantFlacOnly = trimmed.equals("flac", ignoreCase = true) || trimmed.equals("hifi radio", ignoreCase = true)
        val wantTop = trimmed.isEmpty() || trimmed.equals("radio", ignoreCase = true) || trimmed.equals("live", ignoreCase = true)

        for (mirror in orderedMirrors()) {
            val url = when {
                wantFlacOnly -> "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("codec", "FLAC")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", capped.toString())
                    .build()
                wantTop -> "$mirror/json/stations/topclick/$capped".toHttpUrl().newBuilder()
                    .addQueryParameter("hidebroken", "true")
                    .build()
                else -> "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("name", trimmed)
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "bitrate")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", capped.toString())
                    .build()
            }
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            val parsed = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        TrackLog.w(TAG, "Radio Browser mirror $mirror returned HTTP ${response.code}")
                        return@use null
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) emptyList()
                    else rankStations(json.decodeFromString<List<RadioStation>>(body))
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                TrackLog.w(TAG, "Radio Browser mirror $mirror failed: ${e.message}")
                null
            }
            if (parsed != null) {
                lastHealthyMirror = mirror
                cacheStations(parsed)
                return@withContext parsed.take(capped)
            }
        }
        emptyList()
    }

    suspend fun topStations(
        limit: Int = 20,
        forceRefresh: Boolean = false,
    ): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        val capped = limit.coerceIn(1, 50)
        val cacheKey = "top:$capped"
        if (!forceRefresh) {
            cachedList(cacheKey)?.let { return@withContext Result.success(it.take(capped)) }
        }
        fetchStationList(
            cacheKey = cacheKey,
            limit = capped,
            buildUrl = { mirror ->
                "$mirror/json/stations/topvote/$capped".toHttpUrl().newBuilder()
                    .addQueryParameter("hidebroken", "true")
                    .build()
            },
        )
    }

    suspend fun stationsByTag(
        tag: String,
        limit: Int = 20,
        forceRefresh: Boolean = false,
    ): Result<List<RadioStation>> = withContext(Dispatchers.IO) {
        val normalized = tag.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return@withContext Result.success(emptyList())
        val capped = limit.coerceIn(1, 50)
        val cacheKey = "tag:$normalized:$capped"
        if (!forceRefresh) {
            cachedList(cacheKey)?.let { return@withContext Result.success(it.take(capped)) }
        }
        fetchStationList(
            cacheKey = cacheKey,
            limit = capped,
            buildUrl = { mirror ->
                "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("tag", normalized)
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", capped.toString())
                    .build()
            },
        )
    }

    private fun fetchStationList(
        cacheKey: String,
        limit: Int,
        buildUrl: (String) -> okhttp3.HttpUrl,
    ): Result<List<RadioStation>> {
        var lastError: Throwable? = null
        for (mirror in orderedMirrors()) {
            val request = Request.Builder()
                .url(buildUrl(mirror))
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            val parsed = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        TrackLog.w(TAG, "Radio Browser mirror $mirror returned HTTP ${response.code}")
                        return@use null
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) emptyList()
                    else rankStations(json.decodeFromString<List<RadioStation>>(body))
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                lastError = e
                TrackLog.w(TAG, "Radio Browser mirror $mirror failed: ${e.message}")
                null
            }
            if (parsed != null) {
                lastHealthyMirror = mirror
                val capped = parsed.take(limit)
                cacheStations(capped)
                putCachedList(cacheKey, capped)
                return Result.success(capped)
            }
        }
        return Result.failure(lastError ?: IOException("Radio Browser unreachable"))
    }

    suspend fun stationByUuid(uuid: String): RadioStation? = withContext(Dispatchers.IO) {
        cachedStation(uuid)?.let { return@withContext it }
        if (uuid.isBlank()) return@withContext null
        for (mirror in orderedMirrors()) {
            val request = Request.Builder()
                .url("$mirror/json/stations/byuuid/$uuid")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            val found = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        TrackLog.w(TAG, "Radio Browser mirror $mirror returned HTTP ${response.code}")
                        return@use null
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) null
                    else rankStations(json.decodeFromString<List<RadioStation>>(body)).firstOrNull()
                }
            }.getOrNull()
            if (found != null) {
                lastHealthyMirror = mirror
                cacheStations(listOf(found))
                return@withContext found
            }
        }
        null
    }

    suspend fun checkHealth(): Boolean = withContext(Dispatchers.IO) {
        for (mirror in orderedMirrors()) {
            val request = Request.Builder()
                .url("$mirror/json/stats")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            val ok = runCatching {
                client.newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (ok) {
                lastHealthyMirror = mirror
                return@withContext true
            }
        }
        false
    }
}
