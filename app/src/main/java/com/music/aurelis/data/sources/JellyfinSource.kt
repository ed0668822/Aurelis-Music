// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.jellyfin.JellyfinAudioItem
import com.music.aurelis.data.jellyfin.JellyfinService
import com.music.aurelis.data.model.Song
import java.util.Locale

private const val TAG = "Aurelis Music"

/**
 * Native Jellyfin source for personal Hi-Fi music servers.
 * Opt-in and disabled by default in balanced_defaults_v3 until configured.
 */
class JellyfinSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.JELLYFIN
    override val displayName: String get() = config.label.ifBlank { SourceKind.JELLYFIN.label }

    private val itemCache = object : LinkedHashMap<String, JellyfinAudioItem>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JellyfinAudioItem>?): Boolean =
            size > 64
    }

    override suspend fun health(): SourceHealth {
        if (config.baseUrl.isBlank()) {
            return SourceHealth.Rejected("Not configured")
        }
        return JellyfinService.health(config.baseUrl).fold(
            onSuccess = { info ->
                val detail = listOfNotNull(
                    info.serverName.takeIf { it.isNotBlank() },
                    info.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                ).joinToString(" · ")
                SourceHealth.Ok(detail.ifBlank { "Jellyfin" })
            },
            onFailure = { err ->
                val msg = err.message ?: "Could not reach server"
                if ("Authentication" in msg || "credentials" in msg || "401" in msg || "403" in msg) {
                    SourceHealth.Rejected(msg)
                } else {
                    SourceHealth.Unreachable(msg)
                }
            },
        )
    }

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        if (config.baseUrl.isBlank()) return emptyList()
        TrackLog.d(TAG, "▶ Jellyfin search() at ${JellyfinService.redactUrl(config.baseUrl)} query=\"$query\"")
        val items = JellyfinService.searchItems(config.baseUrl, query, limit)
            .filter { it.durationSec == 0 || it.durationSec >= StreamLengthProbe.MIN_FULL_TRACK_SECONDS }
        synchronized(itemCache) {
            items.forEach { itemCache[it.id] = it }
        }
        return items.take(limit).map { item ->
            val durationText = item.durationSec.takeIf { it > 0 }?.let { secs ->
                String.format(Locale.ROOT, "%d:%02d", secs / 60, secs % 60)
            }
            Song(
                videoId = SourceRegistry.trackKey(config.id, item.id),
                title = item.name,
                artist = item.displayArtist.ifBlank { displayName },
                thumbnailUrl = JellyfinService.coverArtUrl(config.baseUrl, item),
                durationText = durationText,
                albumName = item.album,
                sourceQuality = if (item.isLossless) ModuleSource.LOSSLESS else ModuleSource.HIGH,
                sourceHiRes = item.isHiRes,
            )
        }
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        if (config.baseUrl.isBlank() || trackId.isBlank()) return null
        val cached = synchronized(itemCache) { itemCache[trackId] }
        val spec = JellyfinService.streamSpec(config.baseUrl, trackId, request, cached) ?: return null
        TrackLog.d(TAG, "  ✓ Jellyfin ${spec.format.summary} at ${JellyfinService.redactUrl(config.baseUrl)}")
        return SourceStream(
            url = spec.url,
            format = spec.format,
            headers = spec.headers,
            durationSec = cached?.durationSec?.takeIf { it > 0 },
        )
    }
}
