// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.audius

import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Serializable
data class AudiusArtwork(
    @SerialName("150x150") val small: String? = null,
    @SerialName("480x480") val medium: String? = null,
    @SerialName("1000x1000") val large: String? = null,
) {
    val bestUrl: String?
        get() = large?.takeIf { it.isNotBlank() }
            ?: medium?.takeIf { it.isNotBlank() }
            ?: small?.takeIf { it.isNotBlank() }
}

@Serializable
data class AudiusUser(
    val id: String = "",
    val name: String = "",
    val handle: String = "",
)

@Serializable
data class AudiusTrack(
    val id: String = "",
    val title: String = "",
    val duration: Int = 0,
    val artwork: AudiusArtwork? = null,
    val user: AudiusUser = AudiusUser(),
    @SerialName("is_streamable") val isStreamable: Boolean = true,
    @SerialName("is_unlisted") val isUnlisted: Boolean = false,
    @SerialName("isrc") val isrc: String? = null,
)

@Serializable
private data class AudiusTrackListResponse(
    val data: List<AudiusTrack> = emptyList(),
)

/**
 * Official Audius Open Audio Protocol client (no API key required for read/stream).
 * Serves 320 kbps MP3 streams directly from decentralized discovery/content nodes
 * with automatic failover across healthy discovery endpoints.
 */
object AudiusService {
    private const val TAG = "Aurelis Music"
    private const val APP_NAME = "AurelisMusic"
    private const val TIMEOUT_SEC = 6L

    private val DISCOVERY_NODES = listOf(
        "https://api.audius.co/v1",
        "https://discoveryprovider.audius.co/v1",
        "https://discoveryprovider2.audius.co/v1",
    )

    @Volatile
    private var lastHealthyBase: String = DISCOVERY_NODES.first()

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

    private fun orderedNodes(): List<String> {
        val preferred = lastHealthyBase
        return listOf(preferred) + DISCOVERY_NODES.filterNot { it == preferred }
    }

    internal fun parseSearchResponse(body: String): List<AudiusTrack> =
        json.decodeFromString<AudiusTrackListResponse>(body).data
            .filter { it.id.isNotBlank() && it.title.isNotBlank() && it.isStreamable && !it.isUnlisted }

    fun streamUrl(trackId: String): String =
        lastHealthyBase.toHttpUrl().newBuilder()
            .addPathSegment("tracks")
            .addPathSegment(trackId.trim())
            .addPathSegment("stream")
            .addQueryParameter("app_name", APP_NAME)
            .build()
            .toString()

    suspend fun searchTracks(query: String, limit: Int = 20): List<AudiusTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        var lastError: String? = null
        for (base in orderedNodes()) {
            val url = "$base/tracks/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
                .addQueryParameter("app_name", APP_NAME)
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            try {
                val parsed = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastError = "HTTP ${response.code} at $base"
                        return@use null
                    }
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) emptyList() else parseSearchResponse(body)
                }
                if (parsed != null) {
                    lastHealthyBase = base
                    return@withContext parsed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "${e.javaClass.simpleName}: ${e.message} at $base"
            }
        }
        if (lastError != null) {
            TrackLog.w(TAG, "Audius search failed across all discovery nodes: $lastError")
        }
        emptyList()
    }

    suspend fun checkHealth(): Boolean = withContext(Dispatchers.IO) {
        for (base in orderedNodes()) {
            val url = "$base/tracks/trending".toHttpUrl().newBuilder()
                .addQueryParameter("limit", "1")
                .addQueryParameter("app_name", APP_NAME)
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .get()
                .build()
            try {
                val ok = client.newCall(request).execute().use { it.isSuccessful }
                if (ok) {
                    lastHealthyBase = base
                    return@withContext true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w(TAG, "Audius health check failed at $base: ${e.message}")
            }
        }
        false
    }
}
