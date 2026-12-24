// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.canvas

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * Disk cache for canvas clips — the looping video some releases publish
 * alongside a track, played over the cover art by
 * [CanvasArtworkPlayer][com.music.aurelis.ui.player.CanvasArtworkPlayer].
 *
 * Initialized lazily or on a background startup thread so opening the
 * underlying [SimpleCache] SQLite index never blocks the cold-start main
 * thread. If playback requests a canvas before background startup completes,
 * [ensureCache] initializes it safely under a lock.
 */
@UnstableApi
object CanvasCache {

    private const val CACHE_LIMIT_BYTES = 150L * 1024 * 1024

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cache: SimpleCache? = null

    /** Captures application context without performing disk I/O. */
    fun prepare(context: Context) {
        appContext = context.applicationContext
    }

    /** Opened once per process; safe to call from a background startup thread. */
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        ensureCache(app)
    }

    private fun ensureCache(context: Context?): SimpleCache? {
        cache?.let { return it }
        val app = context ?: appContext ?: return null
        return synchronized(this) {
            cache ?: SimpleCache(
                File(app.cacheDir, "canvas"),
                LeastRecentlyUsedCacheEvictor(CACHE_LIMIT_BYTES),
                StandaloneDatabaseProvider(app),
            ).also { cache = it }
        }
    }

    /**
     * [upstream] wrapped so a clip already on disk never touches the
     * network again. Falls back cleanly to [upstream] if the cache cannot
     * be opened yet.
     */
    fun dataSourceFactory(upstream: DataSource.Factory): DataSource.Factory {
        val activeCache = ensureCache(appContext) ?: return upstream
        return CacheDataSource.Factory()
            .setCache(activeCache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}
