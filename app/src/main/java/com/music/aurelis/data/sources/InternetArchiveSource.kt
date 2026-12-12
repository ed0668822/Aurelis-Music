// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.sources

import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.archive.InternetArchiveService
import com.music.aurelis.data.model.Song

private const val TAG = "Aurelis Music"

/**
 * Built-in Internet Archive (archive.org) music source.
 * Provides official, keyless access to lossless FLAC (16/24-bit) concerts and open audio collections.
 */
class InternetArchiveSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.INTERNET_ARCHIVE
    override val displayName: String get() = config.label.ifBlank { SourceKind.INTERNET_ARCHIVE.label }

    override suspend fun health(): SourceHealth =
        if (InternetArchiveService.checkHealth()) {
            SourceHealth.Ok("FLAC · Official Archive")
        } else {
            SourceHealth.Unreachable("Could not reach archive.org")
        }

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        TrackLog.d(TAG, "▶ Internet Archive searchAudio() query=\"$query\" limit=$limit")
        val docs = InternetArchiveService.searchAudio(query, limit)
        TrackLog.d(TAG, "  ✓ Internet Archive returned ${docs.size} items")
        return docs.take(limit).map { doc ->
            Song(
                videoId = SourceRegistry.trackKey(config.id, doc.identifier),
                title = doc.title,
                artist = doc.artistName,
                thumbnailUrl = InternetArchiveService.thumbnailUrl(doc.identifier),
                sourceQuality = ModuleSource.LOSSLESS,
            )
        }
    }

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        if (trackId.isBlank()) return null
        val files = InternetArchiveService.fetchFiles(trackId)
        val picked = InternetArchiveService.selectBestAudioFile(files, request) ?: run {
            TrackLog.w(TAG, "  ✗ Internet Archive had no full-length playable audio for $trackId")
            return null
        }
        val url = InternetArchiveService.downloadUrl(trackId, picked.fileName)
        TrackLog.d(TAG, "  ✓ Internet Archive ${picked.format.summary} ${url.take(96)}")
        return SourceStream(
            url = url,
            format = picked.format,
            durationSec = picked.durationSec,
        )
    }
}
