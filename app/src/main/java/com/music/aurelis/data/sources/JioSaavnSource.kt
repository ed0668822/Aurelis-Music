// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.sources

import com.music.aurelis.data.model.Song

/**
 * Opt-in external catalogue link, not a MusicSource that may resolve audio.
 * No authorized first-party catalogue API is configured. The UI may open the
 * public service in the listener's browser; we must not use the old private
 * web API or return guessed/unauthorized in-app catalogue results.
 */
class JioSaavnSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.JIOSAAVN
    override val displayName: String get() = config.label.ifBlank { kind.label }

    override suspend fun health(): SourceHealth =
        SourceHealth.Rejected("Authorized JioSaavn catalogue API not configured")

    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> = emptyList()

    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? = null

    companion object {
        const val CATALOG_URL = "https://www.jiosaavn.com/"
    }
}
