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
import com.music.aurelis.data.sources.StreamRequest
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.unified.LambdaAuthorizedProviderBackend
import com.music.aurelis.intelligence.unified.ProviderId
import com.music.aurelis.intelligence.unified.ProviderIntelligenceManager
import com.music.aurelis.intelligence.unified.QualityTier
import com.music.aurelis.streamintelligence.api.AuthorizedAudioStream
import com.music.aurelis.streamintelligence.api.FailureReason
import com.music.aurelis.streamintelligence.api.ProviderResult
import com.music.aurelis.streamintelligence.orchestration.CandidateVerifier
import com.music.aurelis.streamintelligence.orchestration.RequestBudget
import com.music.aurelis.streamintelligence.orchestration.Resolution
import com.music.aurelis.streamintelligence.providers.InnerTubeXAdapter
import com.music.aurelis.streamintelligence.providers.NewPipeAdapter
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
        installAiProviderRouting()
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

    private fun installAiProviderRouting() {
        val manager = ProviderIntelligenceManager(
            innerTubeXBackend = LambdaAuthorizedProviderBackend(
                providerId = InnerTubeXAdapter.ID,
                version = InnerTubeXAdapter.VERSION,
                resolver = { req ->
                    val stream = StreamResolver.extractInnerTubeXCandidateForAi(req.recordingId)
                        ?: return@LambdaAuthorizedProviderBackend ProviderResult.Failed(FailureReason.EMPTY_RESPONSE)
                    ProviderResult.Available(
                        AuthorizedAudioStream(
                            serviceId = req.serviceId,
                            recordingId = req.recordingId,
                            locator = stream.url,
                            bitrateKbps = stream.kbps.takeIf { it > 0 },
                        ),
                    )
                },
            ),
            newPipeBackend = LambdaAuthorizedProviderBackend(
                providerId = NewPipeAdapter.ID,
                version = NewPipeAdapter.VERSION,
                resolver = { req ->
                    val stream = StreamResolver.extractNewPipeCandidateForAi(req.recordingId)
                        ?: return@LambdaAuthorizedProviderBackend ProviderResult.Failed(FailureReason.EMPTY_RESPONSE)
                    ProviderResult.Available(
                        AuthorizedAudioStream(
                            serviceId = req.serviceId,
                            recordingId = req.recordingId,
                            locator = stream.url,
                            bitrateKbps = stream.kbps.takeIf { it > 0 },
                        ),
                    )
                },
            ),
            budget = RequestBudget(
                maxConcurrentRequests = 4,
                maxAttempts = 2,
                attemptTimeoutMs = 4_500L,
                totalTimeoutMs = 6_500L,
                parallelProviders = true,
                qualityWindowMs = 200L,
                hedgeDelayMs = 1_200L,
            ),
            verifier = CandidateVerifier { _, providerId, stream ->
                if (!StreamResolver.verifyCandidateUrlForAi(stream.locator, timeoutMs = 1_500L)) {
                    StreamResolver.consumeAiCandidateStream(stream.locator)
                    return@CandidateVerifier null
                }
                when {
                    (stream.bitrateKbps ?: 0) >= 240 -> 1.0
                    providerId == InnerTubeXAdapter.ID -> 0.90
                    else -> 0.85
                }
            },
        )
        AurelisUnifiedIntelligence.attachProviderManager(manager)
        StreamResolver.aiRouteDelegate = { videoId, premium, isUpload ->
            val qualityTier = when (SourceResolver.requestForNow()) {
                is StreamRequest.Lossless -> QualityTier.LOSSLESS
                is StreamRequest.Best -> QualityTier.HIGH
                is StreamRequest.Capped -> QualityTier.MEDIUM
            }
            val preferred = if (isUpload || premium) ProviderId.INNERTUBEX else null
            val outcome = manager.resolve(
                videoId = videoId,
                qualityTier = qualityTier,
                preferredProvider = preferred,
            )
            val candidate = outcome.resolution as? Resolution.Candidate
            val selectedId = outcome.selectedProviderId
            if (candidate != null && selectedId != null) {
                AurelisUnifiedIntelligence.rememberResolvedProvider(candidate.stream.locator, selectedId)
                TrackLog.d(
                    "Aurelis Music",
                    "ASI resolved $videoId via $selectedId in ${outcome.elapsedMs}ms " +
                        "(failover=${outcome.failoverOccurred}, health=${manager.healthSnapshot(selectedId).state})",
                )
                StreamResolver.consumeAiCandidateStream(candidate.stream.locator)
            } else {
                null
            }
        }
    }
}
