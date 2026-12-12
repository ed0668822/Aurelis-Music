// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.auth

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.music.aurelis.R
import com.music.aurelis.data.DebugLog as Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

private const val MUSIC_ORIGIN = "https://music.youtube.com"

private const val LOGIN_URL =
    "https://accounts.google.com/ServiceLogin" +
        "?ltmpl=music&service=youtube&prompt=select_account" +
        "&continue=https%3A%2F%2Fmusic.youtube.com%2F"

private const val TAG = "Aurelis Music"

/** Pure-JVM fast-path decisions for Google sign-in auto-capture. */
internal object YtMusicLoginFastPath {
    const val AUTO_CAPTURE_POLL_INTERVAL_MS = 160L
    const val AUTO_CAPTURE_MAX_ATTEMPTS = 25

    /** Auto-capture only during fresh sign-in; channel switching remains explicit. */
    fun shouldAutoCapture(mode: WebSessionMode): Boolean = mode == WebSessionMode.SIGN_IN

    /**
     * Skip heavy cover art / thumbnails once a fresh sign-in lands on YouTube Music.
     * Google login, consent, and 2FA pages keep images enabled so challenges render normally.
     */
    fun shouldSkipNonEssentialImages(mode: WebSessionMode, url: String?): Boolean =
        mode == WebSessionMode.SIGN_IN && YtMusicLoginOrigin.isMusic(url)
}

/**
 * In-app Google sign-in for YouTube Music, and the way to change which channel
 * it listens as.
 *
 * [WebSessionMode.SIGN_IN] loads the standard Google web login with
 * `continue=music.youtube.com`. The user authenticates directly against
 * accounts.google.com. As soon as Google redirects back to music.youtube.com
 * and the committed document exposes a signed-in `ytcfg` alongside a valid
 * `SAPISID` cookie, the session is captured automatically without waiting for
 * the full web player SPA to finish loading. Multi-channel accounts are then
 * resolved natively in Aurelis via Innertube's channel list.
 *
 * [WebSessionMode.SWITCH_CHANNEL] keeps those cookies and opens YouTube Music
 * itself, so the listener can use the avatar menu's own Accounts list — the one
 * screen that authoritatively knows which channels exist and which is which.
 * Nothing is taken automatically there: the session is read when they say so,
 * by raising [captureRequest].
 *
 * Either way what is read is the page's own `ytcfg`, not a guess made later
 * from a server-side fetch. The credential itself never passes through app code.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtMusicLoginScreen(
    mode: WebSessionMode,
    /** Cookie snapshot to install before opening an existing account's channel picker. */
    initialCookie: String? = null,
    onCaptured: (CapturedSession) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Raise to take the session from the page as it stands. Ignored at its
     * initial value, so arriving on the screen doesn't capture anything.
     */
    captureRequest: Int = 0,
    /** Automatically capture as soon as a signed-in Music document exposes `ytcfg`. */
    autoCapture: Boolean = YtMusicLoginFastPath.shouldAutoCapture(mode),
    /** Notified immediately when auto-capture finds a valid session and hands it off. */
    onAutoCaptureStarted: () -> Unit = {},
    /** Told when a manual capture was asked for and there was no session to take. */
    onCaptureUnavailable: () -> Unit = {},
    /** True once a signed-in YouTube Music page is available for confirmation. */
    onPageReady: (Boolean) -> Unit = {},
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var navigation by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var showRetry by remember { mutableStateOf(false) }
    var navigationFailed by remember { mutableStateOf(false) }
    var atMusic by remember { mutableStateOf(false) }
    var autoCaptured by remember(mode) { mutableStateOf(false) }
    val startUrl = if (mode == WebSessionMode.SIGN_IN) LOGIN_URL else "$MUSIC_ORIGIN/"

    // Google can wait on an in-page request without starting a WebView navigation.
    LaunchedEffect(atMusic, navigation) {
        if (!atMusic) {
            delay(30_000)
            showRetry = true
        }
    }

    val currentOnCaptured by rememberUpdatedState(onCaptured)
    val currentOnAutoCaptureStarted by rememberUpdatedState(onAutoCaptureStarted)
    val currentOnUnavailable by rememberUpdatedState(onCaptureUnavailable)
    val currentOnPageReady by rememberUpdatedState(onPageReady)

    // Fast path: as soon as SIGN_IN commits music.youtube.com, poll ytcfg lightly
    // so we don't wait for the full web SPA or an extra manual button tap.
    LaunchedEffect(atMusic, autoCapture, navigation) {
        if (!atMusic || !autoCapture || autoCaptured) return@LaunchedEffect
        val captureNavigation = navigation
        repeat(YtMusicLoginFastPath.AUTO_CAPTURE_MAX_ATTEMPTS) {
            val view = webView ?: return@LaunchedEffect
            if (captureNavigation != navigation || autoCaptured) return@LaunchedEffect
            val deferred = CompletableDeferred<CapturedSession?>()
            captureFrom(
                view = view,
                stillCurrent = { view === webView && captureNavigation == navigation && !autoCaptured },
                onCaptured = { deferred.complete(it) },
                onUnavailable = { deferred.complete(null) },
                logUnavailable = false,
            )
            val session = deferred.await()
            if (session != null && !autoCaptured) {
                autoCaptured = true
                currentOnAutoCaptureStarted()
                currentOnCaptured(session)
                return@LaunchedEffect
            }
            delay(YtMusicLoginFastPath.AUTO_CAPTURE_POLL_INTERVAL_MS)
        }
    }

    LaunchedEffect(captureRequest) {
        if (captureRequest == 0) return@LaunchedEffect
        val view = webView
        if (view == null) currentOnUnavailable()
        else {
            val captureNavigation = navigation
            captureFrom(
                view = view,
                stillCurrent = { view === webView && captureNavigation == navigation },
                onCaptured = {
                    autoCaptured = true
                    currentOnCaptured(it)
                },
                onUnavailable = currentOnUnavailable,
                logUnavailable = true,
            )
        }
    }

    Column(modifier.fillMaxSize()) {
        if (showRetry) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (loading || navigationFailed) {
                    Text(stringResource(if (loading) R.string.checking else R.string.something_went_wrong))
                }
                TextButton(onClick = {
                    showRetry = false
                    loading = true
                    autoCaptured = false
                    // Restart with GET, never resubmit Google's verification form.
                    webView?.let { view ->
                        view.stopLoading()
                        view.loadUrl(startUrl)
                    }
                }) { Text(stringResource(R.string.retry)) }
            }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { context ->
                if (mode == WebSessionMode.SIGN_IN) {
                    BrowserSession.clearGoogleCookies()
                } else initialCookie?.let(BrowserSession::installGoogleCookies)
                WebView(context).apply {
                    if (mode == WebSessionMode.SIGN_IN) {
                        clearCache(true)
                        clearHistory()
                        clearFormData()
                    }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                    // Handle the web UI without writing page logs to logcat.
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean = true
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            if (view === webView && newProgress < 100 && !showRetry) loading = true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        private fun reportFailure(view: WebView) {
                            if (view !== webView) return
                            navigation++
                            loading = false
                            navigationFailed = true
                            showRetry = true
                            atMusic = false
                            autoCaptured = false
                            currentOnPageReady(false)
                        }

                        private fun markMusicReady(view: WebView?, url: String?) {
                            if (view !== webView || navigationFailed || !YtMusicLoginOrigin.isMusic(url)) return
                            loading = false
                            atMusic = true
                            showRetry = false
                            currentOnPageReady(true)
                        }

                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (!request.isForMainFrame || YtMusicLoginOrigin.isAllowed(request.url.toString())) return false
                            reportFailure(view)
                            return true
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) reportFailure(view)
                        }

                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                            if (request.isForMainFrame) reportFailure(view)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            if (view !== webView) return
                            navigation++
                            atMusic = false
                            autoCaptured = false
                            currentOnPageReady(false)
                            if (view != null && !YtMusicLoginOrigin.isAllowed(url)) {
                                view.stopLoading()
                                reportFailure(view)
                            } else {
                                if (view != null) {
                                    val skipImages = YtMusicLoginFastPath.shouldSkipNonEssentialImages(mode, url)
                                    view.settings.blockNetworkImage = skipImages
                                    view.settings.loadsImagesAutomatically = !skipImages
                                }
                                loading = true
                                navigationFailed = false
                                showRetry = false
                            }
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            // ytcfg is embedded in the initial HTML of music.youtube.com,
                            // so SIGN_IN can begin probing well before onPageFinished.
                            if (mode == WebSessionMode.SIGN_IN) {
                                markMusicReady(view, url)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (view === webView && url == view?.url) {
                                loading = false
                                val ready = !navigationFailed && YtMusicLoginOrigin.isMusic(url)
                                atMusic = ready
                                if (ready) showRetry = false
                                currentOnPageReady(ready)
                            }
                        }
                    }

                    webView = this
                    loadUrl(startUrl)
                }
            },
            onRelease = { view ->
                if (webView === view) {
                    navigation++
                    webView = null
                }
                view.stopLoading()
                view.destroy()
            },
        )
    }
}

/**
 * Takes the session from [view], if it is holding one.
 *
 * Capture only while the same trusted YouTube Music document remains active.
 */
private fun captureFrom(
    view: WebView,
    stillCurrent: () -> Boolean,
    onCaptured: (CapturedSession) -> Unit,
    onUnavailable: () -> Unit,
    logUnavailable: Boolean = true,
) {
    if (!stillCurrent() || !YtMusicLoginOrigin.isMusic(view.url)) {
        onUnavailable()
        return
    }
    view.evaluateJavascript(YTCFG_PROBE) { raw ->
        if (!stillCurrent() || !YtMusicLoginOrigin.isMusic(view.url)) {
            onUnavailable()
            return@evaluateJavascript
        }
        val config = raw.parseConfig()
        val manager = CookieManager.getInstance()
        val cookies = manager.getCookie(MUSIC_ORIGIN)
        val loggedIn = YtMusicLoginStatus.isSignedIn(config?.get("loggedIn"))
        if (config == null || !loggedIn || cookies == null || !AuthStore.hasApiSid(cookies)) {
            if (logUnavailable) {
                Log.w(TAG, "confirmation requested before the page exposed a signed-in identity")
            }
            onUnavailable()
            return@evaluateJavascript
        }
        manager.flush()
        val pageId = config.string("pageId")
        onCaptured(
            CapturedSession(
                cookie = cookies,
                // A delegated identity is the most specific answer the live
                // page can give. Otherwise normalise its DATASYNC_ID.
                dataSyncId = pageId ?: normalizeDataSyncId(config.string("dataSyncId")),
                pageId = pageId,
                authUser = config.string("authUser"),
                visitorData = config.string("visitorData"),
                clientVersion = config.string("clientVersion"),
                loggedIn = true,
            ),
        )
    }
}

/**
 * The identity of the page as the page itself has it.
 *
 * Returns an object rather than a string so the WebView serialises it — a
 * probe that stringified its own result would come back double-encoded. A page
 * without `ytcfg` (an error page, a redirect that hasn't landed) returns null,
 * which is a fine answer and not an error.
 */
private const val YTCFG_PROBE = """
(function () {
  try {
    if (window.location.origin !== 'https://music.youtube.com' || !window.ytcfg || !window.ytcfg.get) return null;
    var get = function (key) {
      var value = window.ytcfg.get(key);
      return (value === undefined || value === null || value === '') ? null : String(value);
    };
    return {
      loggedIn: window.ytcfg.get('LOGGED_IN'),
      pageId: get('DELEGATED_SESSION_ID'),
      dataSyncId: get('DATASYNC_ID'),
      authUser: get('SESSION_INDEX'),
      visitorData: get('VISITOR_DATA'),
      clientVersion: get('INNERTUBE_CLIENT_VERSION')
    };
  } catch (e) {
    return null;
  }
})()
"""

private val json = Json { ignoreUnknownKeys = true }

/** The probe's result, or null for anything that isn't the object it promises. */
private fun String?.parseConfig(): JsonObject? =
    this?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
