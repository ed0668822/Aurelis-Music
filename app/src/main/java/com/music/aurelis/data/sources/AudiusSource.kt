// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.audius.AudiusService
import com.music.aurelis.data.model.Song
import java.util.Locale

private const val TAG = "Aurelis Music"

/**
 * Built-in Audius music source backed by the official Open Audio Protocol REST API.
 * Streams at 320 kbps MP3 with zero API key or proxy server requirements.
 */
class AudiusSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.AUDIUS
    override val displayName: String get() = config.label.ifBlank { SourceKind.AUDIUS.label }

    override suspend fun health(): SourceHealth =
        if (AudiusService.checkHealth()) {
            SourceHealth.Ok("320 kbps · Official API")
        } else {
            SourceHealth.Unreachable("Could not reach Audius API")
        }

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        TrackLog.d(TAG, "▶ Audius searchTracks() query=\"$query\" limit=$limit")
        val results = AudiusService.searchTracks(query, limit)
            .filter { it.duration == 0 || it.duration >= StreamLengthProbe.MIN_FULL_TRACK_SECONDS }
        TrackLog.d(TAG, "  ✓ Audius returned ${results.size} full-length tracks")
        return results.take(limit).map { track ->
            val artist = track.user.name.ifBlank { track.user.handle.ifBlank { "Unknown Artist" } }
            val durationText = track.duration.takeIf { it > 0 }?.let { seconds ->
                String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
            }
            Song(
                videoId = SourceRegistry.trackKey(config.id, track.id),
                title = track.title,
                artist = artist,
                thumbnailUrl = track.artwork?.bestUrl,
                durationText = durationText,
                sourceQuality = ModuleSource.HIGH,
                isrc = track.isrc?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        if (trackId.isBlank()) return null
        val url = AudiusService.streamUrl(trackId)
        TrackLog.d(TAG, "  ✓ Audius 320kbps MP3 ${url.take(96)}")
        return SourceStream(
            url = url,
            format = StreamFormat(codec = "mp3", kbps = 320),
        )
    }
}
