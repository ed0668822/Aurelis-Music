// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.model.Song
import org.schabi.newpipe.extractor.ServiceList

private const val TAG = "Aurelis Music"

/**
 * Built-in SoundCloud source powered by the already-bundled NewPipeExtractor.
 * Zero extra APK dependencies; skips < 30s and SoundCloud Go+ preview clips.
 */
class SoundCloudSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.SOUNDCLOUD
    override val displayName: String get() = config.label.ifBlank { SourceKind.SOUNDCLOUD.label }

    override suspend fun health(): SourceHealth {
        val sample = NewPipeMediaBridge.searchTracks(
            service = ServiceList.SoundCloud,
            configId = config.id,
            sourceLabel = displayName,
            query = "electronic",
            limit = 1,
            sourceQuality = ModuleSource.HIGH,
        )
        return if (sample.isNotEmpty()) {
            SourceHealth.Ok("Native · Opus / AAC")
        } else {
            SourceHealth.Unreachable("Could not reach SoundCloud")
        }
    }

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        TrackLog.d(TAG, "▶ SoundCloud search() query=\"$query\" limit=$limit")
        return NewPipeMediaBridge.searchTracks(
            service = ServiceList.SoundCloud,
            configId = config.id,
            sourceLabel = displayName,
            query = query,
            limit = limit,
            sourceQuality = ModuleSource.HIGH,
        )
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? =
        NewPipeMediaBridge.resolveStream(
            service = ServiceList.SoundCloud,
            sourceLabel = displayName,
            trackUrl = trackId,
            request = request,
        )
}
