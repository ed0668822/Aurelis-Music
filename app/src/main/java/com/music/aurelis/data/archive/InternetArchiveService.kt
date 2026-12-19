// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.archive

import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.sources.StreamFormat
import com.music.aurelis.data.sources.StreamLengthProbe
import com.music.aurelis.data.sources.StreamRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class ArchiveSearchDoc(
    val identifier: String = "",
    val title: String = "",
    val creator: JsonElement? = null,
    val downloads: Long = 0L,
) {
    val artistName: String
        get() = when (val c = creator) {
            is JsonPrimitive -> c.content.trim()
            is JsonArray -> c.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
                .filter { it.isNotBlank() }
                .joinToString(", ")
            else -> ""
        }.ifBlank { "Internet Archive" }
}

@Serializable
private data class ArchiveSearchInner(
    val docs: List<ArchiveSearchDoc> = emptyList(),
)

@Serializable
private data class ArchiveSearchResponse(
    val response: ArchiveSearchInner = ArchiveSearchInner(),
)

@Serializable
data class ArchiveFileEntry(
    val name: String = "",
    val format: String = "",
    val length: String? = null,
    val bitrate: String? = null,
    val title: String? = null,
) {
    /** Duration in whole seconds parsed from either `"214.5"` or `"3:34"`. */
    val lengthSeconds: Int?
        get() {
            val raw = length?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            raw.toDoubleOrNull()?.let { secs ->
                return secs.toInt().takeIf { it > 0 }
            }
            val parts = raw.split(':')
            return when (parts.size) {
                2 -> {
                    val m = parts[0].toIntOrNull() ?: return null
                    val s = parts[1].toDoubleOrNull()?.toInt() ?: return null
                    (m * 60 + s).takeIf { it > 0 }
                }
                3 -> {
                    val h = parts[0].toIntOrNull() ?: return null
                    val m = parts[1].toIntOrNull() ?: return null
                    val s = parts[2].toDoubleOrNull()?.toInt() ?: return null
                    (h * 3600 + m * 60 + s).takeIf { it > 0 }
                }
                else -> null
            }
        }
}

@Serializable
private data class ArchiveFilesResponse(
    val result: List<ArchiveFileEntry> = emptyList(),
)

data class ArchiveSelectedAudio(
    val fileName: String,
    val format: StreamFormat,
    val durationSec: Int?,
)

/**
 * Official public Internet Archive (archive.org) audio search and metadata resolver.
 * Supports Live Music Archive & open collections with lossless 16/24-bit FLAC and MP3/OGG streams.
 */
object InternetArchiveService {
    private const val TAG = "Aurelis Music"
    private const val SEARCH_URL = "https://archive.org/advancedsearch.php"
    private const val METADATA_BASE = "https://archive.org/metadata"
    private const val DOWNLOAD_BASE = "https://archive.org/download"
    private const val IMAGE_BASE = "https://archive.org/services/img"
    private const val TIMEOUT_SEC = 8L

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

    fun thumbnailUrl(identifier: String): String = "$IMAGE_BASE/$identifier"

    fun downloadUrl(identifier: String, fileName: String): String {
        val encodedPath = fileName.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
        }
        return "$DOWNLOAD_BASE/$identifier/$encodedPath"
    }

    internal fun parseSearchResponse(body: String): List<ArchiveSearchDoc> =
        json.decodeFromString<ArchiveSearchResponse>(body).response.docs
            .filter { it.identifier.isNotBlank() && it.title.isNotBlank() }

    /**
     * Picks the best playable audio file inside an archive.org item for [request],
     * skipping preview/intro clips shorter than [StreamLengthProbe.MIN_FULL_TRACK_SECONDS].
     */
    internal fun selectBestAudioFile(
        files: List<ArchiveFileEntry>,
        request: StreamRequest,
    ): ArchiveSelectedAudio? {
        val playable = files.mapNotNull { entry ->
            val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext !in SUPPORTED_EXTENSIONS) return@mapNotNull null
            val lowerName = entry.name.lowercase(Locale.ROOT)
            if (PREVIEW_FILENAME_MARKERS.any { it in lowerName }) return@mapNotNull null
            val duration = entry.lengthSeconds
            if (duration != null && duration in 1 until StreamLengthProbe.MIN_FULL_TRACK_SECONDS) {
                return@mapNotNull null
            }
            val fmt = formatOf(entry, ext)
            ArchiveSelectedAudio(
                fileName = entry.name,
                format = fmt,
                durationSec = duration,
            )
        }
        if (playable.isEmpty()) return null

        return when (request) {
            is StreamRequest.Lossless -> playable.maxWithOrNull(
                compareBy<ArchiveSelectedAudio>(
                    { it.format.isLossless == true },
                    { it.format.bitDepth ?: 0 },
                    { it.format.kbps ?: 0 },
                ),
            )
            is StreamRequest.Best -> {
                val lossy = playable.filter { it.format.isLossless != true }
                lossy.maxByOrNull { it.format.kbps ?: 0 }
                    ?: playable.maxByOrNull { it.format.bitDepth ?: 0 }
            }
            is StreamRequest.Capped -> {
                val lossy = playable.filter { it.format.isLossless != true }
                val withinCap = lossy.filter { (it.format.kbps ?: 192) <= request.maxKbps }
                withinCap.maxByOrNull { it.format.kbps ?: 0 }
                    ?: lossy.minByOrNull { it.format.kbps ?: Int.MAX_VALUE }
                    ?: playable.first()
            }
        }
    }

    private fun formatOf(entry: ArchiveFileEntry, ext: String): StreamFormat {
        val label = entry.format.lowercase(Locale.ROOT)
        val parsedKbps = entry.bitrate?.toDoubleOrNull()?.toInt()?.takeIf { it in 32..5000 }
        return when (ext) {
            "flac" -> {
                val bitDepth = if ("24bit" in label || "24-bit" in label || "24 bit" in label) 24 else 16
                StreamFormat(codec = "flac", bitDepth = bitDepth, sampleRateHz = 44_100)
            }
            "wav" -> StreamFormat(codec = "wav", bitDepth = 16, sampleRateHz = 44_100)
            "alac" -> StreamFormat(codec = "alac", bitDepth = 16, sampleRateHz = 44_100)
            "m4a", "aac" -> StreamFormat(codec = "aac", kbps = parsedKbps ?: 256, kbpsInferred = parsedKbps == null)
            "ogg" -> StreamFormat(codec = "ogg", kbps = parsedKbps ?: 192, kbpsInferred = parsedKbps == null)
            else -> StreamFormat(codec = "mp3", kbps = parsedKbps ?: 256, kbpsInferred = parsedKbps == null)
        }
    }

    internal fun sanitizeLuceneQuery(raw: String): String =
        raw.replace(LUCENE_SPECIAL_CHARS, " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    suspend fun searchAudio(query: String, limit: Int = 20): List<ArchiveSearchDoc> = withContext(Dispatchers.IO) {
        val cleaned = sanitizeLuceneQuery(query)
        if (cleaned.isEmpty()) return@withContext emptyList()
        val termClause = cleaned.split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" AND ") { "\"$it\"" }
        val lucene = "mediatype:(audio) AND (title:(\"$cleaned\") OR ($termClause))"
        val url = SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("q", lucene)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "creator")
            .addQueryParameter("fl[]", "downloads")
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", limit.coerceIn(1, 30).toString())
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    TrackLog.w(TAG, "Internet Archive search failed: HTTP ${response.code}")
                    return@use emptyList()
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) emptyList() else parseSearchResponse(body)
            }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            TrackLog.w(TAG, "Internet Archive search error: ${e.message}")
            emptyList()
        }
    }

    suspend fun fetchFiles(identifier: String): List<ArchiveFileEntry> = withContext(Dispatchers.IO) {
        if (identifier.isBlank()) return@withContext emptyList()
        val request = Request.Builder()
            .url("$METADATA_BASE/$identifier/files")
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    TrackLog.w(TAG, "Internet Archive metadata failed for $identifier: HTTP ${response.code}")
                    return@use emptyList()
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) emptyList()
                else json.decodeFromString<ArchiveFilesResponse>(body).result
            }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            TrackLog.w(TAG, "Internet Archive metadata error for $identifier: ${e.message}")
            emptyList()
        }
    }

    suspend fun checkHealth(): Boolean = withContext(Dispatchers.IO) {
        val url = SEARCH_URL.toHttpUrl().newBuilder()
            .addQueryParameter("q", "mediatype:audio")
            .addQueryParameter("rows", "1")
            .addQueryParameter("output", "json")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrackLog.w(TAG, "Internet Archive health error: ${e.message}")
            false
        }
    }

    private val SUPPORTED_EXTENSIONS = setOf("flac", "alac", "wav", "mp3", "m4a", "aac", "ogg")
    private val LUCENE_SPECIAL_CHARS = Regex("""[+\-&|!(){}\[\]^"~*?:\\/]""")
    private val PREVIEW_FILENAME_MARKERS = listOf("preview", "sample", "snippet", "_clip", "clip_")
}
