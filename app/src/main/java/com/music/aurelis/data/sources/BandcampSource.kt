// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.model.Song
import org.schabi.newpipe.extractor.ServiceList

private const val TAG = "Aurelis Music"

/**
 * Built-in Bandcamp source powered by the already-bundled NewPipeExtractor.
 * Surfaces independent artists and full-length public tracks with zero extra dependencies.
 */
class BandcampSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.BANDCAMP
    override val displayName: String get() = config.label.ifBlank { SourceKind.BANDCAMP.label }

    override suspend fun health(): SourceHealth {
        val sample = NewPipeMediaBridge.searchTracks(
            service = ServiceList.Bandcamp,
            configId = config.id,
            sourceLabel = displayName,
            query = "ambient",
            limit = 1,
            sourceQuality = ModuleSource.HIGH,
        )
        return if (sample.isNotEmpty()) {
            SourceHealth.Ok("Native · Indie Catalogue")
        } else {
            SourceHealth.Unreachable("Could not reach Bandcamp")
        }
    }

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        TrackLog.d(TAG, "▶ Bandcamp search() query=\"$query\" limit=$limit")
        return NewPipeMediaBridge.searchTracks(
            service = ServiceList.Bandcamp,
            configId = config.id,
            sourceLabel = displayName,
            query = query,
            limit = limit,
            sourceQuality = ModuleSource.HIGH,
        )
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? =
        NewPipeMediaBridge.resolveStream(
            service = ServiceList.Bandcamp,
            sourceLabel = displayName,
            trackUrl = trackId,
            request = request,
        )
}
