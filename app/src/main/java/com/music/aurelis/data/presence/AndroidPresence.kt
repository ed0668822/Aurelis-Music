// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.presence

import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceReports
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.ui.components.DeviceNetworkMonitor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import com.music.aurelis.AurelisApplication
import okhttp3.ConnectionSpec
import okhttp3.TlsVersion
import kotlin.random.Random

internal object AndroidPresence {
    private const val ENDPOINT = "wss://aurelis-presence.ed0668822.workers.dev/v1/presence"
    private const val SESSION_HEADER = "X-Aurelis-Session"
    private const val INSTALL_HEADER = "X-Aurelis-Installation"
    private const val ACCOUNT_HEADER = "X-Aurelis-Signed-In"
    private const val ACCOUNT_IN_HEADER = "X-Aurelis-Account-IN"
    private const val VERSION_HEADER = "X-Aurelis-Version"
    private const val BUILD_HEADER = "X-Aurelis-Build"
    private const val PING_INTERVAL_MS = 90_000L
    private const val PONG_TIMEOUT_MS = 20_000L
    private const val INITIAL_RETRY_MS = 5_000L
    private const val MAX_RETRY_MS = 120_000L

    private val session = MutableStateFlow<String?>(null)

    // Activity and Media3 callbacks update these flags on the main thread.
    private var taskOpen = false
    private var playbackActive = false

    fun setTaskOpen(open: Boolean) {
        taskOpen = open
        updateSession()
    }

    fun setPlaybackActive(active: Boolean) {
        playbackActive = active
        updateSession()
    }

    private fun updateSession() {
        if (taskOpen || playbackActive) {
            if (session.value == null) session.value = UUID.randomUUID().toString()
        } else {
            session.value = null
        }
    }

    // This client deliberately has no account cookies or auth interceptors.
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2).build())).build() }

    internal fun installationId(context: android.content.Context): String? = runCatching {
        val file = AtomicFile(File(context.noBackupFilesDir, "presence-installation-id"))
        val existing = runCatching { file.readFully().decodeToString() }.getOrNull()
        val valid = existing?.takeIf { runCatching { UUID.fromString(it).toString() == it && UUID.fromString(it).version() == 4 }.getOrDefault(false) }
        valid ?: UUID.randomUUID().toString().also { id ->
            val stream = file.startWrite()
            try { stream.write(id.encodeToByteArray()); file.finishWrite(stream) }
            catch (e: Exception) { file.failWrite(stream); throw e }
        }
    }.getOrNull()

    private data class AccountPresence(val signedIn: Boolean, val accountIn: String? = null)
    private data class LocalIdentity(val signedIn: Boolean, val stableId: String? = null)

    // YouTube profile scope, not a verified Google-account subject. Never use
    // the handle, name, email, cookie or the cookie-derived accountId fallback.
    private fun localIdentity(): LocalIdentity = runCatching {
        val store = AurelisApplication.authStore
        if (!store.isSignedIn) return LocalIdentity(false)
        val account = store.activeSession ?: return LocalIdentity(true)
        val profile = account.profiles.firstOrNull { it.profileId == store.activeProfileId }
            ?: account.profiles.firstOrNull { it.profileId == account.activeProfileId }
            ?: account.profiles.singleOrNull()
        val stable = (profile?.pageId?.takeIf { it.isNotBlank() } ?: profile?.dataSyncId)
            ?.takeIf { it.isNotBlank() && it.length <= 256 }
        LocalIdentity(true, stable)
    }.getOrDefault(LocalIdentity(false))

    fun install(context: android.content.Context? = null) {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            val appContext = context?.applicationContext
            val networkOnline = appContext?.let { DeviceNetworkMonitor.onlineFlow(it) } ?: flowOf(true)
            val accountUpdates = flow {
                var cachedIdentity: String? = null
                var cachedIn: String? = null
                var retryAt = 0L
                var refreshAt = 0L
                while (true) {
                    val online = appContext == null || DeviceNetworkMonitor.isCurrentlyOnline(appContext)
                    val allowed = online && session.value != null && AppSettings.shareUsageData.value
                    val local = if (allowed) withContext(Dispatchers.IO) { localIdentity() } else LocalIdentity(false)
                    if (cachedIdentity != local.stableId) {
                        cachedIdentity = local.stableId
                        cachedIn = null
                        retryAt = 0L
                        refreshAt = 0L
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (online && local.stableId != null && AppSettings.shareUsageData.value && now >= retryAt && now >= refreshAt) {
                        val result = withContext(Dispatchers.IO) { PrivateAccountIdentity.derive(client, local.stableId) }
                        cachedIn = result
                        retryAt = now + 60_000L
                        refreshAt = if (result != null) now + 15 * 60_000L else 0L
                    }
                    emit(AccountPresence(local.signedIn, cachedIn))
                    delay(10_000L)
                }
            }.distinctUntilChanged()
            combine(session, AppSettings.shareUsageData, networkOnline, accountUpdates) { id, enabled, online, candidate ->
                val activeId = id.takeIf { enabled && online }
                activeId to if (enabled && online) candidate else AccountPresence(false)
            }.distinctUntilChanged().collectLatest { (id, candidate) ->
                if (id == null) return@collectLatest

                val installation = withContext(Dispatchers.IO) { appContext?.let(::installationId) }
                var retryMs = INITIAL_RETRY_MS
                while (isActive && AppSettings.shareUsageData.value) {
                    if (appContext != null && !DeviceNetworkMonitor.isCurrentlyOnline(appContext)) {
                        return@collectLatest
                    }
                    val startedAt = SystemClock.elapsedRealtime()
                    val retryAfterMs = keepConnectionOpen(context, id, installation, candidate)
                    if (appContext != null && !DeviceNetworkMonitor.isCurrentlyOnline(appContext)) {
                        return@collectLatest
                    }
                    if (SystemClock.elapsedRealtime() - startedAt >= MAX_RETRY_MS) {
                        retryMs = INITIAL_RETRY_MS
                    }
                    delay(maxOf(retryMs, retryAfterMs) + Random.nextLong(1_000, 5_001))
                    retryMs = (retryMs * 2).coerceAtMost(MAX_RETRY_MS)
                }
            }
        }
    }

    private suspend fun keepConnectionOpen(
        context: android.content.Context?,
        id: String,
        installation: String?,
        candidate: AccountPresence,
    ): Long = coroutineScope {
        val reportCapability = CompletableDeferred<Unit>()
        val opened = CompletableDeferred<Unit>()
        val disconnected = CompletableDeferred<Long>()
        val pong = Channel<Unit>(Channel.CONFLATED)
        val appVersion = BuildConfig.VERSION_NAME.trim().takeIf { it.isNotEmpty() && it.length <= 32 }
        val appBuild = BuildConfig.VERSION_CODE.takeIf { it > 0 }?.toString()
        val socket = client.newWebSocket(
            Request.Builder().url(ENDPOINT).header(SESSION_HEADER, id).apply {
                if (installation != null) {
                    header(INSTALL_HEADER, installation)
                    appVersion?.let { header(VERSION_HEADER, it) }
                    appBuild?.let { header(BUILD_HEADER, it) }
                    if (candidate.signedIn) header(ACCOUNT_HEADER, "1")
                    candidate.accountIn?.let { header(ACCOUNT_IN_HEADER, it) }
                }
            }.build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.complete(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text == "pong") pong.trySend(Unit)
                    if (text == "intelligence-report-v1") reportCapability.complete(Unit)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    disconnected.complete(0L)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val retryAfterSeconds = response?.header("Retry-After")?.toLongOrNull() ?: 0L
                    disconnected.complete(retryAfterSeconds.coerceIn(0L, 300L) * 1_000L)
                }
            },
        )
        var checkedRankingRelease = false
        suspend fun sendIntelligenceReport() {
            if (!reportCapability.isCompleted || installation == null || context == null ||
                !AppSettings.shareUsageData.value
            ) return
            if (!checkedRankingRelease) {
                ApprovedRankingStore.refresh(context)
                checkedRankingRelease = true
            }
            val modelReady = ApprovedRankingStore.verifiedInstallation.value
            IntelligenceReports.snapshot(modelReady)?.let { socket.send(it) }
        }
        val keepalive = launch {
            opened.await()
            while (isActive) {
                delay(PING_INTERVAL_MS)
                if (!AppSettings.shareUsageData.value) break
                if (!socket.send("ping") || withTimeoutOrNull(PONG_TIMEOUT_MS) { pong.receive() } == null) {
                    socket.cancel()
                    disconnected.complete(0L)
                    break
                }
                sendIntelligenceReport()
            }
        }
        val initialReport = launch {
            reportCapability.await()
            sendIntelligenceReport()
        }
        try {
            disconnected.await()
        } finally {
            keepalive.cancel()
            initialReport.cancel()
            if (!AppSettings.shareUsageData.value || !opened.isCompleted || !socket.close(1000, null)) socket.cancel()
        }
    }
}
