// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.innertube.potoken

import com.metrolist.innertubex.extraction.TokenProvider
import com.metrolist.innertubex.extraction.TokenProviderCapabilities
import com.metrolist.innertubex.extraction.strategy.PoTokenProviderKind
import com.music.aurelis.data.TrackLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * One loaded BotGuard: a browser page that has run the challenge, holds an
 * integrity token, and mints PoTokens from it until it expires or dies. The
 * phone's is an Android WebView, the desktop's a JavaFX one; both drive the
 * same [PO_TOKEN_HTML].
 */
interface PoTokenMinter {
    /** Past the integrity token's lifetime, less a margin. */
    val isExpired: Boolean

    /** The page crashed, threw after start-up, or a mint timed out. */
    val isDead: Boolean

    /** A PoToken bound to [identifier] — a visitor data or a video id. */
    suspend fun generatePoToken(identifier: String): String

    /** Tears the page down, on whatever thread the browser needs. */
    fun close()
}

/**
 * BotGuard PoTokens for YouTube's web clients, minted in a browser page.
 *
 * Keeps one loaded page per session (visitor data): the session's streaming
 * token is minted once when the page is made, and each track's player token is
 * minted from the same page. A page that has expired, died or belongs to
 * another session is replaced; a mint that fails on an old page gets one retry
 * on a fresh one.
 *
 * @param createMinter loads a new BotGuard page; the platform's browser.
 * @param available whether this platform can host a page at all.
 */
class PoTokenGenerator(
    private val createMinter: suspend () -> PoTokenMinter,
    private val available: () -> Boolean = { true },
    private val idleReleaseTimeoutMs: Long = DEFAULT_IDLE_RELEASE_MS,
) {
    private val TAG = "PoTokenGenerator"

    private var webViewBadImpl = false // whether the platform's browser turned out to be unusable

    private val idleScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val idleLock = Any()
    private var idleReleaseJob: Job? = null

    private val webPoTokenGenLock = Mutex()
    private var webPoTokenSessionId: String? = null
    private var webPoTokenAuthenticated: Boolean? = null
    private var webPoTokenStreamingPot: String? = null
    private var webPoTokenGenerator: PoTokenMinter? = null

    suspend fun getWebClientPoToken(
        videoId: String,
        sessionId: String,
        authenticated: Boolean = false,
    ): PoTokenResult? {
        val supported = available()
        TrackLog.d(TAG, "WebView state: supported=$supported, badImpl=$webViewBadImpl")
        if (!supported || webViewBadImpl) {
            TrackLog.d(TAG, "WebView not available: supported=$supported, badImpl=$webViewBadImpl")
            return null
        }
        return try {
            withTimeout(POTOKEN_TIMEOUT_MS) {
                getWebClientPoToken(videoId, sessionId, authenticated, forceRecreate = false)
            }
        } catch (e: TimeoutCancellationException) {
            TrackLog.w(TAG, "poToken generation timed out after ${POTOKEN_TIMEOUT_MS}ms; proceeding without PoToken")
            clearGenerator()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: BadWebViewException) {
            TrackLog.e(TAG, "Could not obtain PO token because WebView is unavailable")
            webViewBadImpl = true
            null
        } catch (e: Exception) {
            TrackLog.e(TAG, "PO token generation failed type=${e::class.simpleName ?: "unknown"}")
            throw e
        }
    }

    /**
     * Warm BotGuard before a Premium playback request. The visitor/session token is
     * retained; the disposable player token only exercises the minter so the first
     * real track does not pay WebView + BotGuard initialization latency.
     */
    suspend fun prewarm(sessionId: String, authenticated: Boolean = true) {
        if (!available() || webViewBadImpl || sessionId.isBlank()) return
        try {
            withTimeout(POTOKEN_PREWARM_TIMEOUT_MS) {
                getWebClientPoToken(PREWARM_VIDEO_ID, sessionId, authenticated, forceRecreate = false)
            }
            TrackLog.d(TAG, "BotGuard PoToken minter prewarmed")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TrackLog.w(TAG, "BotGuard prewarm unavailable type=" + (e::class.simpleName ?: "unknown"))
        }
    }

    /** Releases the offscreen WebView minter when idle or under memory pressure. */
    suspend fun releaseIdle() {
        clearGenerator()
    }

    suspend fun close() {
        clearGenerator()
    }

    private fun scheduleIdleRelease() {
        if (idleReleaseTimeoutMs <= 0L) return
        synchronized(idleLock) {
            idleReleaseJob?.cancel()
            idleReleaseJob = idleScope.launch {
                delay(idleReleaseTimeoutMs)
                TrackLog.d(TAG, "Releasing idle PoToken WebView after ${idleReleaseTimeoutMs}ms")
                clearGenerator()
            }
        }
    }

    private suspend fun clearGenerator() {
        synchronized(idleLock) {
            idleReleaseJob?.cancel()
            idleReleaseJob = null
        }
        webPoTokenGenLock.withLock {
            try {
                webPoTokenGenerator?.close()
            } catch (error: Exception) {
                TrackLog.e(TAG, "PO token WebView cleanup failed type=${error::class.simpleName ?: "unknown"}")
            }
            webPoTokenGenerator = null
            webPoTokenStreamingPot = null
            webPoTokenSessionId = null
            webPoTokenAuthenticated = null
        }
    }

    private companion object {
        const val POTOKEN_TIMEOUT_MS = 8_000L
        const val POTOKEN_PREWARM_TIMEOUT_MS = 45_000L
        const val DEFAULT_IDLE_RELEASE_MS = 3L * 60_000L
        const val PREWARM_VIDEO_ID = "aurelis_botguard_prewarm"
    }

    private suspend fun getWebClientPoToken(
        videoId: String,
        sessionId: String,
        authenticated: Boolean,
        forceRecreate: Boolean,
    ): PoTokenResult {
        val (poTokenGenerator, streamingPot, hasBeenRecreated) =
            webPoTokenGenLock.withLock {
                val shouldRecreate =
                    forceRecreate || webPoTokenGenerator == null || webPoTokenGenerator!!.isExpired ||
                        webPoTokenGenerator!!.isDead ||
                        webPoTokenSessionId != sessionId ||
                        webPoTokenAuthenticated != authenticated
                if (shouldRecreate) {
                    TrackLog.d(TAG, "Creating new PoTokenWebView (forceRecreate=$forceRecreate, auth=$authenticated)")
                    webPoTokenGenerator?.close()
                    webPoTokenGenerator = null
                    webPoTokenStreamingPot = null
                    webPoTokenSessionId = null
                    webPoTokenAuthenticated = null
                    val newGenerator = createMinter()
                    val newStreamingPot = try {
                        newGenerator.generatePoToken(sessionId)
                    } catch (t: Throwable) {
                        runCatching { newGenerator.close() }
                        throw t
                    }
                    webPoTokenGenerator = newGenerator
                    webPoTokenStreamingPot = newStreamingPot
                    webPoTokenSessionId = sessionId
                    webPoTokenAuthenticated = authenticated
                    TrackLog.d(TAG, "Streaming PO token generated")
                }
                Triple(webPoTokenGenerator!!, webPoTokenStreamingPot!!, shouldRecreate)
            }
        val playerPot = try {
            poTokenGenerator.generatePoToken(videoId)
        } catch (throwable: Throwable) {
            if (hasBeenRecreated) {
                throw throwable
            } else {
                TrackLog.e(TAG, "PO-token generation failed; recreating WebView")
                return getWebClientPoToken(
                    videoId = videoId,
                    sessionId = sessionId,
                    authenticated = authenticated,
                    forceRecreate = true,
                )
            }
        }
        scheduleIdleRelease()
        TrackLog.d(TAG, "PO token generated successfully")
        return PoTokenResult(
            playerRequestPoToken = playerPot,
            streamingDataPoToken = streamingPot,
        )
    }

    /** This generator as InnerTubeX's token provider, for WEB_REMIX and the other BotGuard clients. */
    fun asTokenProvider(): TokenProvider = object : TokenProvider {
        override val capabilities = TokenProviderCapabilities(
            providers = setOf(PoTokenProviderKind.WEB_BOTGUARD),
            usesWebView = true,
        )

        override suspend fun getPoToken(
            videoId: String,
            visitorData: String,
            cookie: String?,
        ): com.metrolist.innertubex.extraction.PoTokenResult? =
            getWebClientPoToken(
                videoId = videoId,
                sessionId = visitorData,
                authenticated = !cookie.isNullOrBlank(),
            )?.let { token ->
                com.metrolist.innertubex.extraction.PoTokenResult(
                    playerRequestToken = token.playerRequestPoToken,
                    streamingDataToken = token.streamingDataPoToken,
                    visitorData = visitorData,
                )
            }

        override suspend fun close() {
            this@PoTokenGenerator.close()
        }
    }
}
