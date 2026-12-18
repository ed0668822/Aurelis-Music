// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.innertube

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.MonotonicClock
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.YouTubeAddressFamily
import com.music.aurelis.data.innertube.potoken.PoTokenGenerator
import com.music.aurelis.data.innertube.potoken.PoTokenWebView
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.sources.SourceResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The phone's answers to what the shared stream resolution asks of its
 * platform: the clock, logcat, the exported log's header, the quality
 * ceiling, network IPv4 tracking, and InnerTubeX's config store and BotGuard minter.
 */
object AndroidStreamHooks {

    private val poTokenWarmupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var poTokenGenerator: PoTokenGenerator? = null

    /** Tears down the offscreen PoToken WebView when backgrounded or under memory pressure. */
    fun releaseIdleWebView() {
        val generator = poTokenGenerator ?: return
        poTokenWarmupScope.launch {
            runCatching { generator.releaseIdle() }
        }
    }

    /** Before anything logs or resolves. */
    fun installEarly() {
        MonotonicClock.nowMs = SystemClock::elapsedRealtime
        // logcat on debug builds only; a release build keeps the lines for Copy
        // Log and writes them nowhere else.
        if (BuildConfig.DEBUG) {
            TrackLog.echo = { level, tag, message, error ->
                when (level) {
                    'D' -> Log.d(tag, message, error)
                    'I' -> Log.i(tag, message, error)
                    'W' -> Log.w(tag, message, error)
                    else -> Log.e(tag, message, error)
                }
            }
        }
        TrackLog.sourcesLine = {
            "sources: substitution=${SourceResolver.canSubstituteForYouTube()} " +
                "request=${SourceResolver.requestForNow()}"
        }
        TrackLog.headerLines = {
            listOf(
                "build: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})",
                "device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            )
        }
        StreamResolver.maxKbps = { AppSettings.effectiveAudioQuality.maxKbps }
        StreamResolver.premiumAudio = { AppSettings.youtubePremiumAudio.value }
        InnerTubeXResolver.debugLogging = BuildConfig.DEBUG
    }

    /** What `InnerTubeXResolver.init(context)` did when it lived in the app. */
    fun initInnerTubeX(context: Context) {
        val app = context.applicationContext
        MostReplayed.configureCache(app.filesDir)
        // Which networks need YouTube on IPv4, and which network this is.
        val networkPrefs = app.getSharedPreferences("youtube_network", Context.MODE_PRIVATE)
        YouTubeAddressFamily.install(object : YouTubeAddressFamily.Store {
            override fun read(): String? = networkPrefs.getString("ipv4_networks", null)
            override fun write(value: String) = networkPrefs.edit().putString("ipv4_networks", value).apply()
        })
        AndroidNetworkKey.install(app)
        val prefs = app.getSharedPreferences("innertubex_player_config", Context.MODE_PRIVATE)
        // BotGuard PoTokens minted in a hidden WebView; what WEB_REMIX needs for age-restricted tracks.
        val webViewSupported by lazy { runCatching { CookieManager.getInstance() }.isSuccess }
        val poTokens = PoTokenGenerator(
            createMinter = { PoTokenWebView.getNewPoTokenGenerator(app) },
            available = { webViewSupported },
        )
        poTokenGenerator = poTokens
        InnerTubeXResolver.init(
            filesDir = app.filesDir,
            store = object : InnerTubeXResolver.ConfigStore {
                override fun getString(key: String): String? = prefs.getString(key, null)
                override fun getLong(key: String): Long? = if (prefs.contains(key)) prefs.getLong(key, 0L) else null
                override fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
                override fun putLong(key: String, value: Long) = prefs.edit().putLong(key, value).apply()
            },
            poTokenProvider = poTokens.asTokenProvider(),
        )
        // Do the expensive WebView/BotGuard setup off the playback request path.
        // It is only useful when the listener has enabled Premium audio and is signed in.
        if (AppSettings.youtubePremiumAudio.value && !Innertube.cookie.isNullOrBlank()) {
            poTokenWarmupScope.launch {
                // Visitor data can be unavailable offline; let normal extraction
                // obtain it later rather than passing null to the BotGuard minter.
                Innertube.ensureVisitorData()?.let { sessionId ->
                    poTokens.prewarm(sessionId)
                }
            }
        }
    }
}
