// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.innertube

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.MonotonicClock
import com.music.aurelis.data.TrackLog
import android.webkit.CookieManager
import com.music.aurelis.data.innertube.potoken.PoTokenGenerator
import com.music.aurelis.data.innertube.potoken.PoTokenWebView
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.sources.SourceResolver
import com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
import com.music.aurelis.streamintelligence.routing.ProviderRouteSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The phone's answers to what the shared stream resolution asks of its
 * platform: the clock, logcat, the exported log's header, the quality
 * ceiling, and InnerTubeX's config store and BotGuard minter.
 */
object AndroidStreamHooks {

    private val poTokenWarmupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        StreamResolver.premiumAudio = {
            AppSettings.youtubePremiumAudio.value && !Innertube.cookie.isNullOrBlank()
        }
        InnerTubeXResolver.debugLogging = BuildConfig.DEBUG
    }

    /** What `InnerTubeXResolver.init(context)` did when it lived in the app. */
    fun initInnerTubeX(context: Context) {
        val app = context.applicationContext
        MostReplayed.configureCache(app.filesDir)
        val prefs = app.getSharedPreferences("innertubex_player_config", Context.MODE_PRIVATE)
        // Aggregate provider health only: no track IDs, account identifiers, or playback history.
        val routePrefs = app.getSharedPreferences("asi_route_stats_v1", Context.MODE_PRIVATE)
        val restoredProviderIds = (listOf("innertubex", "newpipe") +
            routePrefs.all.keys.filter { it.endsWith(".attempts") }.map { it.removeSuffix(".attempts") })
            .distinct()
        val restoredRoutes = restoredProviderIds.mapNotNull { providerId ->
            val prefix = "$providerId."
            val attempts = routePrefs.getInt(prefix + "attempts", 0)
            if (attempts <= 0) return@mapNotNull null
            providerId to ProviderRouteSnapshot(
                attempts = attempts,
                successes = routePrefs.getInt(prefix + "successes", 0),
                latencyEwmaMs = java.lang.Double.longBitsToDouble(
                    routePrefs.getLong(prefix + "latency_bits", 0L),
                ),
                qualityEwmaKbps = java.lang.Double.longBitsToDouble(
                    routePrefs.getLong(prefix + "quality_bits", 0L),
                ),
            )
        }.toMap()
        PlaybackRouteIntelligence.restore(restoredRoutes)
        PlaybackRouteIntelligence.onSnapshot = { snapshot ->
            val editor = routePrefs.edit()
            val persistedProviderIds = (snapshot.keys + routePrefs.all.keys
                .filter { it.endsWith(".attempts") }
                .map { it.removeSuffix(".attempts") }).distinct()
            persistedProviderIds.forEach { providerId ->
                val prefix = "$providerId."
                val value = snapshot[providerId]
                if (value == null) {
                    editor.remove(prefix + "attempts")
                    editor.remove(prefix + "successes")
                    editor.remove(prefix + "latency_bits")
                    editor.remove(prefix + "quality_bits")
                } else {
                    editor.putInt(prefix + "attempts", value.attempts)
                    editor.putInt(prefix + "successes", value.successes)
                    editor.putLong(prefix + "latency_bits", java.lang.Double.doubleToRawLongBits(value.latencyEwmaMs))
                    editor.putLong(prefix + "quality_bits", java.lang.Double.doubleToRawLongBits(value.qualityEwmaKbps))
                }
            }
            editor.apply()
        }
        // BotGuard PoTokens minted in a hidden WebView; what WEB_REMIX needs for age-restricted tracks.
        val webViewSupported by lazy { runCatching { CookieManager.getInstance() }.isSuccess }
        val poTokens = PoTokenGenerator(
            createMinter = { PoTokenWebView.getNewPoTokenGenerator(app) },
            available = { webViewSupported },
        )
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
