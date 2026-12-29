// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttpClient
import com.music.aurelis.auth.AuthStore
import com.music.aurelis.data.DebugLog
import com.music.aurelis.data.Http
import com.music.aurelis.data.jellyfin.JellyfinService
import com.music.aurelis.data.lyrics.LyricsRepository
import com.music.aurelis.data.lyrics.LyricsTranslation
import androidx.appcompat.app.AppCompatDelegate
import com.music.aurelis.ui.player.AndroidPlayerHost
import com.music.aurelis.ui.player.PlayerPlatform
import com.music.aurelis.data.canvas.CanvasCache
import com.music.aurelis.data.smb.SmbCoverFetcher
import com.music.aurelis.data.canvas.SpotifyToken
import com.music.aurelis.data.spotify.SpotifyImporter
import com.music.aurelis.data.spotify.SpotifyLibrary
import com.music.aurelis.playback.AudioCache
import com.music.aurelis.playback.LastPlayed
import com.music.aurelis.playback.BoundedContextPersistence
import com.music.aurelis.playback.OriginalVersion
import com.music.aurelis.data.innertube.Innertube
import com.music.aurelis.data.innertube.AndroidStreamHooks
import com.music.aurelis.data.listentogether.ListenTogether
import com.music.aurelis.data.scrobbling.LastFM
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.SearchHistory
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.data.sources.SourceResolver
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.download.Downloads
import com.music.aurelis.download.PlaylistSync
import androidx.work.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.concurrent.thread

class AurelisApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    /** Asked for on first use rather than at launch; see [PlaylistSync.init]. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    @OptIn(UnstableApi::class)
    @kotlin.OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        com.music.aurelis.data.stats.Backup.recover(this)
        // Overlap the private history read with session and source setup.
        IntelligenceMemory.preload(this)
        // The player is drawn by the shared UI module; this is what it reads
        // underneath — settings, the Canvas decoder, outputs, the party.
        AndroidStreamHooks.installEarly()
        PlayerPlatform.install(AndroidPlayerHost(this))
        com.music.aurelis.ui.AppUi.install(com.music.aurelis.ui.AndroidAppUiHost)
        // The shared data layer (lyrics, the YouTube Music client) logs to
        // logcat on debug builds only, as the app's own DebugLog always has.
        if (BuildConfig.DEBUG) {
            DebugLog.sink = DebugLog.Sink { level, tag, message, error ->
                when (level) {
                    'D' -> android.util.Log.d(tag, message, error)
                    'I' -> android.util.Log.i(tag, message, error)
                    'W' -> android.util.Log.w(tag, message, error)
                    else -> android.util.Log.e(tag, message, error)
                }
            }
        } else {
            // R8 strips android.util.Log from a release build (proguard-rules.pro);
            // this stops Media3 composing the lines it would have handed it.
            androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
            // java.util.logging reaches logcat without android.util.Log, through
            // the handler Android installs on its root logger — the Discord
            // gateway's connection chatter went out that way.
            java.util.logging.LogManager.getLogManager().reset()
            java.util.logging.Logger.getLogger("").level = java.util.logging.Level.OFF
        }
        // Compose re-votes the window's frame rate from dispatchDraw on every
        // frame (API 35+), and Samsung's View logs each vote together with a
        // stack walk of its caller: measured on an S22, 8,000 lines in two
        // minutes, two stack traces built on the main thread per frame. The app
        // asks for its refresh rate itself (MainActivity.applyPerformanceMode),
        // so those votes buy nothing — and they kept resetting that request.
        ComposeUiFlags.isAdaptiveRefreshRateEnabled = false
        // The Spotify library and import live in the shared module; the tokens are the WebView's.
        SpotifyLibrary.auth = SpotifyLibrary.Auth {
            SpotifyToken.accessToken()?.let { SpotifyLibrary.Tokens(it, SpotifyToken.clientToken()) }
        }
        SpotifyImporter.providerResolver = SpotifyImporter.ProviderTrackResolver { target, language ->
            SourceResolver.resolveSongFromActiveSources(target, language)
        }
        // The per-app language picker, which YouTube Music's `hl` follows.
        // Full tag (zh-Hant / zh-Hans preserved); Innertube maps to hl/gl.
        Innertube.appLanguage = { AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag() }
        migrateScriptOnlyAppLocale()
        LyricsTranslation.cacheDir = cacheDir
        LyricsRepository.jellyfinLyricsProvider = { videoId, title, artist, durationMs ->
            JellyfinService.fetchLyricsForConfiguredServers(videoId, title, artist, durationMs)
        }
        // PlaybackService shares this process, so seeding the cookie here means
        // stream resolution is authenticated from the first play onwards.
        authStore = AuthStore(this)
        // Opened off the main thread, alongside everything below: none of these
        // reads a setting or the session, and between them they are the slowest
        // opens at startup — SourceRegistry's encrypted store most of all.
        // Started only once [AuthStore] exists, because both encrypted stores
        // share one keystore master key and a first launch must not have two
        // threads racing to create it. Joined before onCreate returns, so
        // nothing that runs after startup can see any of them half open.
        val backgroundInit = thread(name = "startup-init") {
            SourceRegistry.init(this)
            AndroidStreamHooks.initInnerTubeX(this)
            // Its own directory: canvas clips are looping video, not audio, and
            // belong in a cache AudioCache's own limit and eviction policy were
            // never sized for. See CanvasCache's doc for why this one exists at
            // all — it is the fix for canvas clips re-fetching the same few
            // seconds of video from the network on every loop.
            CanvasCache.init(this)
        }
        // Migration-safe: an old single cookie becomes the first encrypted
        // session, while newer installs restore the profile the listener chose.
        val restoredSession = authStore.activeSession
        if (restoredSession != null && authStore.activeAccountId == null) {
            authStore.select(restoredSession.accountId, restoredSession.activeProfileId)
        }
        authStore.cookie = restoredSession?.cookie
        Innertube.cookie = restoredSession?.cookie
        // Which account that cookie actually acts as. Read here rather than on
        // demand so the answer is usually in hand before the first request needs
        // it: a play registered under the wrong account is indistinguishable, to
        // the listener, from one that was never registered at all. Fire and
        // forget — every caller works without it, just less precisely.
        if (restoredSession != null) {
            // After the cookie, never before: setting the cookie clears any
            // channel the last session was acting as, so restoring the choice
            // first would restore it into the value about to be wiped.
            restoredSession.profiles.firstOrNull { it.profileId == restoredSession.activeProfileId }
                ?.let { Innertube.selectChannel(it.pageId, it.dataSyncId, it.authUser) }
            CoroutineScope(Dispatchers.IO).launch { Innertube.ensureSessionScope() }
        }
        AppSettings.init(this, authStore)
        com.music.aurelis.streamintelligence.android.V21FeatureFlags.initialize(this)
        // A single unified facade coordinates AIP verification, ONNX readiness, ASI wrapping and opt-out.
        com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence.startApplication(this)
        // Restores the addon token, so the first search after a process restart
        // doesn't have to attest the device again.
        com.music.aurelis.data.sources.addon.AddonAuth.init(this)
        CoroutineScope(Dispatchers.Default).launch {
            AppSettings.intelligencePerformance.collect {
                com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence.updateResources(this@AurelisApplication)
            }
        }
        // Before anything resolves a track: an addon with `checkValidLossless`
        // shows a warning from this, which reads "no" until it has looked.
        com.music.aurelis.playback.audio.LosslessOutput.init(this)
        // Restores a party this device is still a member of, so a process death
        // mid-session is something the rest of the party never sees. The socket
        // and the clock offset are not restored — both are re-established on
        // the next connect, which is the only way to be sure they are current.
        ListenTogether.init(this)
        SearchHistory.init(this)
        LastPlayed.init(this)
        BoundedContextPersistence.init(this)
        com.music.aurelis.playback.PartyPersonalQueueStash.init(this)
        // Which tracks the listener has reverted to YouTube's own upload. Read
        // by [Song.toMediaItem], so it has to be open before the restart
        // snapshot below is turned back into queue items.
        OriginalVersion.init(this)
        // What's already saved to Downloads, so the song menu can say so
        // without a media-store query per row.
        Downloads.init(this)
        // After both of the things a check reads: the setting and the record.
        PlaylistSync.init(this)
        // The device's own listening record. Opened here rather than in
        // PlaybackService because the Replay page reads it from the UI side and
        // both live in this process — one owner, one directory.
        ListeningStats.init(this)
        com.music.aurelis.data.presence.ListeningRankSync.init(this)
        // After AppSettings, whose switch decides whether half of it runs.
        ArtistFacts.init(this)
        // One cache directory can only be opened once per process, and
        // PlaybackService shares this one — so it's opened here, not there.
        AudioCache.init(this)
        // The offscreen WebView that mints a Spotify access token from the
        // listener's own session cookie needs a Context, and nothing in the
        // suspend call chain that reaches it (a track's canvas lookup) has
        // one to hand — see SpotifyToken's doc for why.
        SpotifyToken.init(this)
        // A sideloaded update is just a new APK over the old one, so app data —
        // including whatever the old build left in the image cache — survives
        // it untouched. Wipe that on the first launch of a higher versionCode so
        // a format change between builds can't serve stale bytes.
        //
        // The song cache is deliberately *not* wiped here any more. It is the
        // Cached songs folder and what plays offline, and clearing it on every
        // update is what made the whole folder disappear overnight whenever a
        // new build was installed. A build that really does change its keys or
        // its bytes says so through AudioCache's own cache format instead.
        if (AppSettings.consumeVersionUpdate(BuildConfig.VERSION_CODE)) {
            SingletonImageLoader.get(this).let { loader ->
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
        }
        // Initialize LastFM with saved settings if available
        initLastfm()
        com.music.aurelis.data.presence.AndroidPresence.install(this@AurelisApplication)
        android.os.Trace.beginSection("Aurelis.startup.waitForSources")
        try {
            backgroundInit.join()
        } finally {
            android.os.Trace.endSection()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (shouldClearImageMemoryCache(level)) {
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            AndroidStreamHooks.releaseIdleWebView()
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence.releaseIdle()
                }
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        AndroidStreamHooks.releaseIdleWebView()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence.releaseIdle()
            }
        }
    }

    /**
     * Coil's own transport, separate from [Http][com.music.aurelis.data.Http]'s
     * playback-tuned client.
     *
     * Wikimedia (which serves signature art) answers generic clients with
     * HTTP 403 under its User-Agent policy, so every image request carries an
     * identifying agent. Anything else falls through to Coil's own fetchers.
     */
    private val coilHttpClient: OkHttpClient by lazy {
        // Share Http.client's ConnectionPool and Dispatcher (maxRequestsPerHost = 16)
        // instead of spawning a duplicate OkHttp thread/socket pool for artwork.
        Http.client.newBuilder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header(
                            "User-Agent",
                            "Aurelis/${BuildConfig.VERSION_NAME} (Android; +https://github.com/kushagrasinghx/BitChord)",
                        )
                        .build(),
                )
            }
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                val host = chain.request().url.host
                val existingCc = response.header("Cache-Control").orEmpty()
                if (response.isSuccessful && isImmutableArtworkHost(host) &&
                    (existingCc.isBlank() || existingCc.contains("no-cache", ignoreCase = true))
                ) {
                    response.newBuilder()
                        .header("Cache-Control", "public, max-age=604800")
                        .build()
                } else {
                    response
                }
            }
            .build()
    }

    /**
     * Artwork loading tuned for instant cache hits with bounded RAM usage.
     *
     * Shares [Http.client]'s connection pool, adapts the in-memory bitmap pool
     * to the device's RAM class, and keeps a 150 MiB dedicated disk cache so
     * Home/Library covers survive app switches and cold starts without
     * re-downloading.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val isLowRam = (getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true
        return ImageLoader.Builder(context)
            .components {
                // Covers filed on the SMB share; anything else falls
                // through to Coil's own fetchers. See SmbCoverFetcher.
                add(SmbCoverFetcher.Factory())
                // Artist signatures are usually SVG, which Coil can't
                // decode without this. See ArtistSignatureRepository.
                add(SvgDecoder.Factory())
                // Wikimedia 403s Coil's default client; see [coilHttpClient].
                add(OkHttpNetworkFetcherFactory(callFactory = { coilHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, recommendedImageCachePercent(isLowRam))
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(150L * 1024 * 1024)
                    .build()
            }
            // Coil automatically skips crossfade on MEMORY_CACHE hits; keep the
            // disk/network reveal snappy so covers never linger over placeholders.
            .crossfade(160)
            .allowHardware(!emulatedGpu)
            .build()
    }

    /**
     * Whether graphics here go through an emulator's GL translator rather than
     * a real GPU driver — see [newImageLoader].
     *
     * On BlueStacks (Android 9) uploading a hardware bitmap aborts the whole
     * process: the renderer turns a cover into a texture, the translator
     * answers GL_INVALID_ENUM, and hwui's own error check kills the app —
     * `glGenTextures error! GL_INVALID_ENUM`, from RenderThread, each time the
     * app came back to the foreground with a 640px cover to decode. Covers in
     * ordinary bitmaps never take that path.
     *
     * Asked of the driver on disk rather than of build properties, because
     * emulators spoof those — BlueStacks reports itself as a Qualcomm Galaxy
     * S22. `libEGL_emulation` is the AOSP emulator's translator, which no
     * phone ships.
     */
    private val emulatedGpu: Boolean by lazy {
        listOf("/vendor/lib64", "/vendor/lib", "/system/lib64", "/system/lib")
            .any { java.io.File("$it/egl/libEGL_emulation.so").exists() }
    }

    private fun initLastfm() {
        val sessionKey = AppSettings.lastfmSessionKey.value
        if (sessionKey.isBlank()) return
        val endpoint = AppSettings.lastfmEndpoint.value.ifBlank { LastFM.DEFAULT_API_ENDPOINT }
        val apiKey = AppSettings.lastfmApiKey.value.trim()
        val secret = AppSettings.lastfmSecret.value.trim()
        if (apiKey.isBlank() || secret.isBlank()) return
        LastFM.configure(
            endpoint = endpoint,
            apiKey = apiKey,
            secret = secret,
            sessionKey = sessionKey,
        )
    }

    companion object {
        lateinit var authStore: AuthStore
            private set

        /**
         * One-time move from region-less script tags to regional ones.
         *
         * Early builds of the Simplified/Traditional picker stored `zh-Hant` /
         * `zh-Hans`. Android Views resolve those (script qualifiers), but the
         * shared Compose resources only match language + region — so Settings
         * read Traditional while the player read Simplified. Regional tags
         * match on both systems. Bare `zh` is left alone: it historically
         * meant Simplified.
         */
        private fun migrateScriptOnlyAppLocale() {
            val current = AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
            val replacement = when (current) {
                "zh-Hant" -> "zh-TW"
                "zh-Hans" -> "zh-CN"
                else -> return
            }
            AppCompatDelegate.setApplicationLocales(
                androidx.core.os.LocaleListCompat.forLanguageTags(replacement),
            )
        }
    }
}

/**
 * Preserves Coil's in-memory cover cache across brief app switches
 * (`TRIM_MEMORY_UI_HIDDEN`), clearing it only under genuine memory pressure.
 */
internal fun shouldClearImageMemoryCache(level: Int): Boolean =
    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
        level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE

/** Scales Coil's memory cache ceiling to the device's RAM class. */
internal fun recommendedImageCachePercent(isLowRamDevice: Boolean): Double =
    if (isLowRamDevice) 0.10 else 0.15

/**
 * Artwork CDNs whose content-addressed image URLs are safe to cache on disk
 * even when an upstream proxy omits `max-age` or sends `no-cache`.
 */
internal fun isImmutableArtworkHost(host: String): Boolean {
    val normalized = host.trim().lowercase()
    return normalized == "googleusercontent.com" || normalized.endsWith(".googleusercontent.com") ||
        normalized == "ggpht.com" || normalized.endsWith(".ggpht.com") ||
        normalized == "ytimg.com" || normalized.endsWith(".ytimg.com") ||
        normalized == "mzstatic.com" || normalized.endsWith(".mzstatic.com") ||
        normalized == "resources.tidal.com"
}
