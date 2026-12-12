// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.radiobrowser.RadioBrowserService

private const val TAG = "Aurelis Music"

/**
 * Built-in Radio Browser live internet radio source (FLAC & high-bitrate AAC/MP3).
 * Uses distributed community mirrors with zero API key requirements.
 */
class RadioBrowserSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.RADIO_BROWSER
    override val displayName: String get() = config.label.ifBlank { SourceKind.RADIO_BROWSER.label }

    override suspend fun health(): SourceHealth =
        if (RadioBrowserService.checkHealth()) {
            SourceHealth.Ok("Live FLAC / AAC")
        } else {
            SourceHealth.Unreachable("Could not reach Radio Browser directory")
        }

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        TrackLog.d(TAG, "▶ RadioBrowser searchStations() query=\"$query\" limit=$limit")
        val stations = RadioBrowserService.searchStations(query, limit)
        TrackLog.d(TAG, "  ✓ RadioBrowser returned ${stations.size} live stations")
        return stations.take(limit).map { station ->
            val subtitle = buildList {
                if (station.country.isNotBlank()) add(station.country)
                station.normalizedCodec?.uppercase()?.let { codec ->
                    if (station.isLossless) add("FLAC")
                    else if (station.bitrate > 0) add("$codec ${station.bitrate}kbps")
                    else add(codec)
                }
            }.joinToString(" · ").ifBlank { "Live Radio" }
            Song(
                videoId = SourceRegistry.trackKey(config.id, station.uuid),
                title = station.name.trim(),
                artist = subtitle,
                thumbnailUrl = station.favicon.takeIf { it.startsWith("http") },
                durationText = "LIVE",
                sourceQuality = if (station.isLossless) ModuleSource.LOSSLESS else ModuleSource.HIGH,
            )
        }
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        if (trackId.isBlank()) return null
        val station = RadioBrowserService.stationByUuid(trackId) ?: run {
            TrackLog.w(TAG, "  ✗ RadioBrowser could not resolve station $trackId")
            return null
        }
        val url = station.streamUrl
        if (url.isBlank()) return null
        val format = station.toStreamFormat()
        TrackLog.d(TAG, "  ✓ RadioBrowser '${station.name}' ${format.summary} ${url.take(96)}")
        return SourceStream(
            url = url,
            format = format,
        )
    }
}
