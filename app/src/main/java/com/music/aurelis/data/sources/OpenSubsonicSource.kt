// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.opensubsonic.OpenSubsonicService
import com.music.aurelis.data.opensubsonic.OpenSubsonicSong
import java.util.Locale

private const val TAG = "Aurelis Music"

/**
 * Native OpenSubsonic / Subsonic source for personal Hi-Fi servers
 * (Navidrome, Jellyfin, Gonic, Subsonic). Off by default until configured.
 */
class OpenSubsonicSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.OPENSUBSONIC
    override val displayName: String get() = config.label.ifBlank { SourceKind.OPENSUBSONIC.label }

    private val songCache = object : LinkedHashMap<String, OpenSubsonicSong>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, OpenSubsonicSong>?): Boolean =
            size > 64
    }

    override suspend fun health(): SourceHealth {
        if (config.baseUrl.isBlank()) {
            return SourceHealth.Rejected("Not configured")
        }
        return OpenSubsonicService.ping(config.baseUrl).fold(
            onSuccess = { info ->
                val detail = listOfNotNull(
                    info.type?.takeIf { it.isNotBlank() },
                    "v${info.version}",
                ).joinToString(" · ")
                SourceHealth.Ok(detail.ifBlank { "OpenSubsonic" })
            },
            onFailure = { err ->
                val msg = err.message ?: "Could not reach server"
                if ("Authentication" in msg || "credentials" in msg) {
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
        TrackLog.d(TAG, "▶ OpenSubsonic search() at ${OpenSubsonicService.redactUrl(config.baseUrl)} query=\"$query\"")
        val songs = OpenSubsonicService.searchSongs(config.baseUrl, query, limit)
            .filter { it.duration == 0 || it.duration >= StreamLengthProbe.MIN_FULL_TRACK_SECONDS }
        synchronized(songCache) {
            songs.forEach { songCache[it.id] = it }
        }
        return songs.take(limit).map { item ->
            val durationText = item.duration.takeIf { it > 0 }?.let { secs ->
                String.format(Locale.ROOT, "%d:%02d", secs / 60, secs % 60)
            }
            val isLossless = item.suffix.lowercase(Locale.ROOT) in setOf("flac", "wav", "alac", "aiff", "dsf", "dff")
            val isHiRes = isLossless && ((item.bitDepth ?: 0) >= 24 || (item.samplingRate ?: 0) > 48_000)
            Song(
                videoId = SourceRegistry.trackKey(config.id, item.id),
                title = item.title,
                artist = item.artist.ifBlank { displayName },
                thumbnailUrl = item.coverArt?.let { OpenSubsonicService.coverArtUrl(config.baseUrl, it) },
                durationText = durationText,
                albumName = item.album,
                sourceQuality = if (isLossless) ModuleSource.LOSSLESS else ModuleSource.HIGH,
                sourceHiRes = isHiRes,
            )
        }
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        if (config.baseUrl.isBlank() || trackId.isBlank()) return null
        val url = OpenSubsonicService.streamUrl(config.baseUrl, trackId, request) ?: return null
        val cached = synchronized(songCache) { songCache[trackId] }
        val format = cached?.toStreamFormat(request) ?: StreamFormat(codec = "flac")
        TrackLog.d(TAG, "  ✓ OpenSubsonic ${format.summary} at ${OpenSubsonicService.redactUrl(config.baseUrl)}")
        return SourceStream(
            url = url,
            format = format,
            durationSec = cached?.duration?.takeIf { it > 0 },
        )
    }
}
