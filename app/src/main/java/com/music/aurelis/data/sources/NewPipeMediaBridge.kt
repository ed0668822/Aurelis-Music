// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.Http
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.model.Song
import com.music.aurelis.playback.StreamContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.exceptions.SoundCloudGoPlusContentException
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class NewPipeAudioCandidate(
    val url: String,
    val codec: String?,
    val kbps: Int?,
    val deliveryMethod: DeliveryMethod,
)

/**
 * Shared bridge over the already-bundled NewPipeExtractor (v0.26.3) for native
 * SoundCloud and Bandcamp playback. Zero extra APK dependencies and lazy init.
 */
internal object NewPipeMediaBridge {
    private const val TAG = "Aurelis Music"
    private const val TIMEOUT_SEC = 8L

    private val client: OkHttpClient by lazy {
        Http.client.newBuilder()
            .callTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    private val fallbackDownloader: Downloader by lazy {
        object : Downloader() {
            override fun execute(request: Request): Response {
                val builder = okhttp3.Request.Builder().url(request.url())
                request.headers().forEach { (name, values) ->
                    values.forEach { value -> builder.addHeader(name, value) }
                }
                val body = request.dataToSend()?.toRequestBody(null)
                when (request.httpMethod().uppercase(Locale.ROOT)) {
                    "POST" -> builder.post(body ?: ByteArray(0).toRequestBody(null))
                    "HEAD" -> builder.head()
                    else -> builder.get()
                }
                client.newCall(builder.build()).execute().use { response ->
                    return Response(
                        response.code,
                        response.message,
                        response.headers.toMultimap(),
                        response.body?.string(),
                        response.request.url.toString(),
                    )
                }
            }
        }
    }

    @Synchronized
    fun ensureInitialized() {
        val current = runCatching { NewPipe.getDownloader() }.getOrNull()
        if (current == null) {
            NewPipe.init(fallbackDownloader)
        }
    }

    internal fun isPreviewUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return "/preview/" in lower ||
            "/preview." in lower ||
            "preview_mp3" in lower ||
            "preview=true" in lower ||
            "/snippets/" in lower ||
            "stream/preview" in lower ||
            "/sample/" in lower
    }

    internal fun codecOf(formatName: String?, mimeType: String?): String? {
        val combined = "${formatName.orEmpty()} ${mimeType.orEmpty()}".lowercase(Locale.ROOT)
        return when {
            "flac" in combined -> "flac"
            "opus" in combined -> "opus"
            "m4a" in combined || "mp4a" in combined || "aac" in combined -> "aac"
            "mp3" in combined || "mpeg" in combined -> "mp3"
            "ogg" in combined || "vorbis" in combined -> "ogg"
            else -> formatName?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        }
    }

    internal fun selectBestAudioCandidate(
        candidates: List<NewPipeAudioCandidate>,
        request: StreamRequest,
    ): NewPipeAudioCandidate? {
        val usable = candidates.filter { candidate ->
            candidate.url.startsWith("http", ignoreCase = true) &&
                !isPreviewUrl(candidate.url) &&
                (candidate.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP ||
                    candidate.deliveryMethod == DeliveryMethod.HLS ||
                    candidate.deliveryMethod == DeliveryMethod.DASH)
        }
        if (usable.isEmpty()) return null

        fun codecPriority(codec: String?): Int = when (codec) {
            "flac" -> 5
            "opus" -> 4
            "aac" -> 3
            "ogg" -> 2
            "mp3" -> 1
            else -> 0
        }

        fun deliveryPriority(method: DeliveryMethod): Int = when (method) {
            DeliveryMethod.PROGRESSIVE_HTTP -> 2
            DeliveryMethod.HLS -> 1
            else -> 0
        }

        return when (request) {
            is StreamRequest.Capped -> {
                val underCap = usable.filter { (it.kbps ?: 128) <= request.maxKbps }
                underCap.maxWithOrNull(
                    compareBy<NewPipeAudioCandidate>(
                        { it.kbps ?: 0 },
                        { deliveryPriority(it.deliveryMethod) },
                        { codecPriority(it.codec) },
                    ),
                ) ?: usable.minByOrNull { it.kbps ?: Int.MAX_VALUE }
            }
            is StreamRequest.Best, is StreamRequest.Lossless -> usable.maxWithOrNull(
                compareBy<NewPipeAudioCandidate>(
                    { it.codec == "flac" },
                    { it.kbps ?: 0 },
                    { codecPriority(it.codec) },
                    { deliveryPriority(it.deliveryMethod) },
                ),
            )
        }
    }

    suspend fun searchTracks(
        service: StreamingService,
        configId: String,
        sourceLabel: String,
        query: String,
        limit: Int,
        sourceQuality: String,
    ): List<Song> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        ensureInitialized()
        runCatching {
            val extractor = service.getSearchExtractor(query)
            extractor.fetchPage()
            val items = extractor.initialPage.items.filterIsInstance<StreamInfoItem>()
            items.mapNotNull { item ->
                val url = item.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val durationSec = item.duration.takeIf { it > 0L }?.toInt()
                if (StreamLengthProbe.isUnderMinimumDuration(durationSec)) return@mapNotNull null
                val thumbnail = item.thumbnails
                    .maxByOrNull { (it.height.coerceAtLeast(0)) * (it.width.coerceAtLeast(0)) }
                    ?.url
                    ?.takeIf { it.isNotBlank() }
                val durationText = durationSec?.let { secs ->
                    String.format(Locale.ROOT, "%d:%02d", secs / 60, secs % 60)
                }
                Song(
                    videoId = SourceRegistry.trackKey(configId, url),
                    title = title,
                    artist = item.uploaderName?.takeIf { it.isNotBlank() } ?: sourceLabel,
                    thumbnailUrl = thumbnail,
                    durationText = durationText,
                    sourceQuality = sourceQuality,
                )
            }.take(limit)
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            TrackLog.w(TAG, "$sourceLabel search failed: ${e.message}")
            emptyList()
        }
    }

    suspend fun resolveStream(
        service: StreamingService,
        sourceLabel: String,
        trackUrl: String,
        request: StreamRequest,
    ): SourceStream? = withContext(Dispatchers.IO) {
        if (trackUrl.isBlank()) return@withContext null
        ensureInitialized()
        runCatching {
            val extractor = service.getStreamExtractor(trackUrl)
            extractor.fetchPage()
            val durationSec = extractor.length.takeIf { it > 0L }?.toInt()
            if (StreamLengthProbe.isUnderMinimumDuration(durationSec)) {
                TrackLog.w(TAG, "$sourceLabel skipped short stream (${durationSec}s < 30s) for $trackUrl")
                return@runCatching null
            }
            val candidates = extractor.audioStreams.mapNotNull { audio: AudioStream ->
                val content = audio.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val kbps = audio.averageBitrate.takeIf { it > 0 }
                NewPipeAudioCandidate(
                    url = content,
                    codec = codecOf(audio.format?.name, audio.format?.mimeType),
                    kbps = kbps,
                    deliveryMethod = audio.deliveryMethod,
                )
            }
            val picked = selectBestAudioCandidate(candidates, request) ?: return@runCatching null
            when (picked.deliveryMethod) {
                DeliveryMethod.HLS -> StreamContainer.declare(picked.url, "hls")
                DeliveryMethod.DASH -> StreamContainer.declare(picked.url, "dash")
                else -> Unit
            }
            val format = StreamFormat(
                codec = picked.codec,
                kbps = picked.kbps?.takeIf { picked.codec != "flac" },
            )
            TrackLog.d(TAG, "  ✓ $sourceLabel ${format.summary} (${picked.deliveryMethod}) ${picked.url.take(96)}")
            SourceStream(
                url = picked.url,
                format = format,
                durationSec = durationSec,
            )
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            if (e is SoundCloudGoPlusContentException) {
                TrackLog.d(TAG, "$sourceLabel skipped Go+ paywall preview for $trackUrl")
            } else {
                TrackLog.w(TAG, "$sourceLabel stream extraction failed: ${e.message}")
            }
            null
        }
    }
}
