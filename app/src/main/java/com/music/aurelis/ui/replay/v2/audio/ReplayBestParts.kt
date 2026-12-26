// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.audio

import android.content.Context
import android.util.Log
import com.music.aurelis.data.innertube.Innertube
import com.music.aurelis.data.innertube.MostReplayed
import com.music.aurelis.data.lyrics.EmbeddedLyrics
import com.music.aurelis.data.lyrics.LyricLine
import com.music.aurelis.data.lyrics.LyricsRepository
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.durationMillis
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.download.Downloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure policy governing Replay v2 clip streaming, preloading, and metadata lookups
 * according to connectivity, mobile-data settings, and enabled user sources.
 */
object ReplayAudioNetworkPolicy {

    data class State(
        val meteredConnection: Boolean?,
        val wifiOnlyDownloads: Boolean,
        val youtubeEnabled: Boolean,
        val syncedLyricsEnabled: Boolean,
        val hasLyricsSources: Boolean,
    )

    fun isLocalOrDownloaded(song: Song, downloadedUri: String?): Boolean =
        !song.localUri.isNullOrBlank() ||
            song.videoId.startsWith("content://") ||
            song.videoId.startsWith("file://") ||
            !downloadedUri.isNullOrBlank()

    fun canFetchRemoteHeatmap(policy: State): Boolean =
        policy.youtubeEnabled &&
            (policy.meteredConnection == false || (policy.meteredConnection == true && !policy.wifiOnlyDownloads))

    fun canFetchRemoteLyrics(policy: State): Boolean =
        policy.syncedLyricsEnabled &&
            policy.hasLyricsSources &&
            (policy.meteredConnection == false || (policy.meteredConnection == true && !policy.wifiOnlyDownloads))

    fun canStreamClip(
        policy: State,
        isLocalOrDownloaded: Boolean,
        isYouTubeId: Boolean,
    ): Boolean {
        if (isLocalOrDownloaded) return true
        return isYouTubeId &&
            policy.youtubeEnabled &&
            (policy.meteredConnection == false || (policy.meteredConnection == true && !policy.wifiOnlyDownloads))
    }

    /** Avoid speculative remote preloads on metered connections or offline. */
    fun canPreloadClip(
        policy: State,
        isLocalOrDownloaded: Boolean,
        isYouTubeId: Boolean,
    ): Boolean {
        if (isLocalOrDownloaded) return true
        return canStreamClip(policy, isLocalOrDownloaded = false, isYouTubeId = isYouTubeId) &&
            policy.meteredConnection == false
    }

    fun currentFromSettings(): State {
        val youtubeEnabled = SourceRegistry.configs.value
            .firstOrNull { it.kind == SourceKind.YOUTUBE }
            ?.enabled ?: true
        return State(
            meteredConnection = AppSettings.meteredConnection.value,
            wifiOnlyDownloads = AppSettings.wifiOnlyDownloads.value,
            youtubeEnabled = youtubeEnabled,
            syncedLyricsEnabled = AppSettings.syncedLyrics.value,
            hasLyricsSources = AppSettings.lyricsSources.value.isNotEmpty(),
        )
    }
}

/**
 * Fetches and caches YouTube "Most replayed" curves on disk (`replay_heatmaps.json`)
 * and combines them with local/remote synced lyrics to resolve each Replay clip's start offset.
 *
 * Only curves are persisted on disk; failed/offline requests are never cached negatively.
 */
object ReplayBestParts {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val lock = Mutex()
    private var file: File? = null
    private val stored = ConcurrentHashMap<String, StoredHeat>()

    /** Starts already worked out this process run (excluding fallbacks). */
    private val starts = ConcurrentHashMap<String, ReplayBestPartStart>()

    /** Whether [id] is an 11-character YouTube video id. */
    fun isYouTubeId(id: String): Boolean = MostReplayed.isYouTubeId(id)

    /** Non-blocking lookup of a previously resolved non-fallback start point. */
    fun known(videoId: String): ReplayBestPartStart? = starts[videoId]

    /**
     * Resolves where [song]'s best part starts, respecting [policy] for remote requests.
     * Always returns promptly with at worst [ReplayBestPart.fallbackMs].
     */
    suspend fun startFor(
        context: Context,
        song: Song,
        policy: ReplayAudioNetworkPolicy.State = ReplayAudioNetworkPolicy.currentFromSettings(),
    ): ReplayBestPartStart {
        starts[song.videoId]?.let { return it }
        ensureLoaded(context)
        val localOrDownloadedUri = song.localUri?.takeIf { it.isNotBlank() }
            ?: song.videoId.takeIf { it.startsWith("content://") || it.startsWith("file://") }
            ?: Downloads.saved.value[song.videoId]?.takeIf { it.isNotBlank() }
        val heat = heatmapFor(song, localOrDownloadedUri, policy)
        val durationMs = song.durationText.durationMillis().takeIf { it > 0L } ?: heat?.durationMs ?: 0L
        val lines = syncedLines(context, song, localOrDownloadedUri, durationMs, policy).orEmpty()
        val result = ReplayBestPart.pick(heat, lines, durationMs)
        if (result.source != ReplayBestPartStart.Source.FALLBACK) {
            starts[song.videoId] = result
        }
        return result
    }

    private suspend fun heatmapFor(
        song: Song,
        localOrDownloadedUri: String?,
        policy: ReplayAudioNetworkPolicy.State,
    ): ReplayBestHeatmap? {
        val id = song.videoId
        if (!song.localUri.isNullOrBlank() || !isYouTubeId(id)) return null
        val now = System.currentTimeMillis()
        stored[id]?.let { kept ->
            val heat = kept.heatmap()
            val ttl = if (heat != null) MONTH_MS else WEEK_MS
            if ((now - kept.fetchedAt) in 0L until ttl) return heat
        }
        // Only skip network fetch if remote heatmap is disallowed; keep stale cache if available.
        if (!ReplayAudioNetworkPolicy.canFetchRemoteHeatmap(policy)) {
            return stored[id]?.heatmap()
        }
        val answer = withTimeoutOrNull(HEATMAP_TIMEOUT_MS) {
            try {
                Innertube.webNext(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "no heatmap answer for $id: ${e.message}")
                null
            }
        } ?: return stored[id]?.heatmap()
        val heat = ReplayBestPart.parseHeatmap(answer)
        stored[id] = StoredHeat(heat?.segmentMs ?: 0L, heat?.intensity.orEmpty(), now)
        save()
        return heat
    }

    private suspend fun syncedLines(
        context: Context,
        song: Song,
        localOrDownloadedUri: String?,
        durationMs: Long,
        policy: ReplayAudioNetworkPolicy.State,
    ): List<LyricLine>? {
        return withTimeoutOrNull(LYRICS_TIMEOUT_MS) {
            try {
                val embedded = localOrDownloadedUri
                    ?.let { EmbeddedLyrics.forUri(context, it) }
                    ?.takeIf(EmbeddedLyrics::isSynced)
                if (embedded != null) return@withTimeoutOrNull embedded
                if (durationMs <= 0L || !ReplayAudioNetworkPolicy.canFetchRemoteLyrics(policy)) {
                    return@withTimeoutOrNull null
                }
                LyricsRepository.lyrics(
                    videoId = song.videoId,
                    title = song.title,
                    artist = song.artist,
                    durationMs = durationMs,
                    album = song.albumName,
                    sources = AppSettings.lyricsSources.value,
                    order = AppSettings.lyricsSourceOrder.value,
                )?.lines?.takeIf(EmbeddedLyrics::isSynced)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "no lyrics for ${song.videoId}: ${e.message}")
                null
            }
        }
    }

    private suspend fun ensureLoaded(context: Context) = lock.withLock {
        if (file != null) return@withLock
        val target = File(context.applicationContext.filesDir, FILE_NAME)
        file = target
        withContext(Dispatchers.IO) {
            if (!target.exists()) return@withContext
            runCatching { json.decodeFromString(Stored.serializer(), target.readText()) }
                .onSuccess { kept -> stored.putAll(kept.heats) }
                .onFailure {
                    Log.w(TAG, "Discarding unreadable heatmap cache", it)
                    target.delete()
                }
        }
    }

    private suspend fun save() = lock.withLock {
        val target = file ?: return@withLock
        withContext(Dispatchers.IO) {
            runCatching {
                val kept = stored.entries
                    .sortedByDescending { it.value.fetchedAt }
                    .take(MAX_KEPT)
                    .associate { it.key to it.value }
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(json.encodeToString(Stored.serializer(), Stored(heats = kept)))
                if (!tmp.renameTo(target)) {
                    target.writeText(tmp.readText())
                    tmp.delete()
                }
            }.onFailure { Log.w(TAG, "Could not write heatmap cache", it) }
        }
    }

    @Serializable
    private data class Stored(val version: Int = 1, val heats: Map<String, StoredHeat> = emptyMap())

    @Serializable
    private data class StoredHeat(val segmentMs: Long, val intensity: List<Float>, val fetchedAt: Long) {
        fun heatmap(): ReplayBestHeatmap? =
            if (segmentMs > 0L && intensity.isNotEmpty()) ReplayBestHeatmap(segmentMs, intensity) else null
    }

    private const val TAG = "AurelisReplayBestPart"
    private const val FILE_NAME = "replay_heatmaps.json"
    private const val MAX_KEPT = 500
    private const val HEATMAP_TIMEOUT_MS = 8_000L
    private const val LYRICS_TIMEOUT_MS = 6_000L
    private const val MONTH_MS = 30L * 24 * 3600 * 1000
    private const val WEEK_MS = 7L * 24 * 3600 * 1000
}
