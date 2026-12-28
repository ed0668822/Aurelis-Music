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
    /** The app blocks cleartext traffic, so an https address wins whenever there is one. */
    val streamUrl: String
        get() {
            val candidates = listOf(urlResolved.trim(), url.trim()).filter { it.isNotBlank() }
            return candidates.firstOrNull { it.startsWith("https://", ignoreCase = true) }
                ?: candidates.firstOrNull().orEmpty()
        }

    /** Favicon the app can actually load: https (upgraded if needed) and not SVG. */
    val artworkUrl: String?
        get() {
            val raw = favicon.trim()
            val secure = when {
                raw.startsWith("https://", ignoreCase = true) -> raw
                raw.startsWith("http://", ignoreCase = true) -> "https://" + raw.substring(7)
                else -> return null
            }
            val parsed = secure.toHttpUrlOrNull() ?: return null
            return secure.takeUnless { parsed.encodedPath.endsWith(".svg", ignoreCase = true) }
        }

    /** False for streams the player cannot open: cleartext, playlist files and video channels. */
    val isPlayable: Boolean
        get() {
            val parsed = streamUrl.toHttpUrlOrNull() ?: return false
            val path = parsed.encodedPath.lowercase(Locale.ROOT)
            return parsed.isHttps &&
                PLAYLIST_EXTENSIONS.none { path.endsWith(it) } &&
                VIDEO_CODECS.none { it in codec.uppercase(Locale.ROOT) }
        }

    companion object {
        private val PLAYLIST_EXTENSIONS = listOf(".pls", ".m3u", ".asx", ".xspf")
        private val VIDEO_CODECS = listOf("H.264", "H.265", "H264", "HEVC", "VP8", "VP9", "AV1")
    }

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
    private const val MIN_WITH_ARTWORK = 6
    private const val OVERFETCH_LIMIT = 100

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

    private fun playable(stations: List<RadioStation>): List<RadioStation> =
        stations.filter { station ->
            station.uuid.isNotBlank() &&
                station.name.isNotBlank() &&
                station.lastCheckOk == 1 &&
                station.isPlayable
        }

    /**
     * Directory order (votes) for the browse shelves, without repeated entries.
     * Stations with no logo are left out when enough have one, and go last otherwise.
     */
    internal fun curateStations(stations: List<RadioStation>): List<RadioStation> {
        val unique = playable(stations)
            .distinctBy { it.streamUrl }
            .distinctBy { it.name.trim().lowercase(Locale.ROOT) }
        val (withArt, withoutArt) = unique.partition { it.artworkUrl != null }
        return if (withArt.size >= MIN_WITH_ARTWORK) withArt else withArt + withoutArt
    }

    internal fun rankStations(stations: List<RadioStation>): List<RadioStation> =
        playable(stations)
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

    fun cachedStation(uuid: String): RadioStation? =
        CuratedStations.byUuid(uuid) ?: synchronized(stationCache) { stationCache[uuid] }

    suspend fun searchStations(query: String, limit: Int = 25): List<RadioStation> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val capped = limit.coerceIn(1, 50)
        val wantFlacOnly = trimmed.equals("flac", ignoreCase = true) || trimmed.equals("hifi radio", ignoreCase = true)
        val wantTop = trimmed.isEmpty() || trimmed.equals("radio", ignoreCase = true) || trimmed.equals("live", ignoreCase = true)

        for (mirror in orderedMirrors()) {
            val url = when {
                wantFlacOnly -> stationSearch(mirror, order = "votes", limit = capped)
                    .addQueryParameter("codec", "FLAC")
                    .build()
                wantTop -> stationSearch(mirror, order = "clickcount", limit = capped).build()
                else -> stationSearch(mirror, order = "bitrate", limit = capped)
                    .addQueryParameter("name", trimmed)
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
            buildUrl = { mirror -> stationSearch(mirror, order = "votes", limit = OVERFETCH_LIMIT).build() },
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
                stationSearch(mirror, order = "votes", limit = OVERFETCH_LIMIT)
                    .addQueryParameter("tag", normalized)
                    .build()
            },
        )
    }

    private fun stationSearch(mirror: String, order: String, limit: Int) =
        "$mirror/json/stations/search".toHttpUrl().newBuilder()
            .addQueryParameter("hidebroken", "true")
            .addQueryParameter("is_https", "true")
            .addQueryParameter("order", order)
            .addQueryParameter("reverse", "true")
            .addQueryParameter("limit", limit.toString())

    private fun fetchStationList(
        cacheKey: String,
        limit: Int,
        buildUrl: (String) -> okhttp3.HttpUrl,
    ): Result<List<RadioStation>> {
        var lastError: Throwable? = null
        var receivedEmpty = false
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
                    else curateStations(json.decodeFromString<List<RadioStation>>(body))
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                lastError = e
                TrackLog.w(TAG, "Radio Browser mirror $mirror failed: ${e.message}")
                null
            }
            if (parsed != null && parsed.isEmpty()) {
                receivedEmpty = true
                continue
            }
            if (parsed != null) {
                lastHealthyMirror = mirror
                val capped = parsed.take(limit)
                cacheStations(capped)
                putCachedList(cacheKey, capped)
                return Result.success(capped)
            }
        }
        cachedList(cacheKey)?.takeIf { it.isNotEmpty() }?.let { return Result.success(it.take(limit)) }
        if (receivedEmpty) return Result.success(emptyList())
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
