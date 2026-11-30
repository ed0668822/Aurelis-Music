// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.presence

import android.os.SystemClock
import android.util.AtomicFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.music.aurelis.data.settings.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.security.MessageDigest
import java.util.Locale
import com.music.aurelis.AurelisApplication
import okhttp3.ConnectionSpec
import okhttp3.TlsVersion
import kotlinx.coroutines.flow.flow
import kotlin.random.Random

internal object AndroidPresence {
    private const val ENDPOINT = "wss://aurelis-presence.ed0668822.workers.dev/v1/presence"
    private const val SESSION_HEADER = "X-Aurelis-Session"
    private const val INSTALL_HEADER = "X-Aurelis-Installation"
    private const val ACCOUNT_HEADER = "X-Aurelis-Account"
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

    private fun installationId(context: android.content.Context): String? = runCatching {
        val file = AtomicFile(File(context.noBackupFilesDir, "presence-installation-id"))
        val existing = runCatching { file.readFully().decodeToString() }.getOrNull()
        val valid = existing?.takeIf { runCatching { UUID.fromString(it).toString() == it && UUID.fromString(it).version() == 4 }.getOrDefault(false) }
        valid ?: UUID.randomUUID().toString().also { id ->
            val stream = file.startWrite()
            try { stream.write(id.encodeToByteArray()); file.finishWrite(stream) }
            catch (e: Exception) { file.failWrite(stream); throw e }
        }
    }.getOrNull()

    private fun accountCandidate(): String? = runCatching {
        val store = AurelisApplication.authStore
        if (!store.isSignedIn) return null
        val account = store.activeSession ?: return null
        val profile = account.profiles.firstOrNull { it.profileId == store.activeProfileId }
            ?: account.profiles.firstOrNull { it.profileId == account.activeProfileId }
            ?: account.profiles.singleOrNull() ?: return null
        val handle = profile.handle.trim().lowercase(Locale.ROOT)
        if (!handle.startsWith("@") || handle.length !in 3..128 || handle.any { it.isWhitespace() }) return null
        MessageDigest.getInstance("SHA-256").digest(("aurelis-public-handle-v1:" + handle).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }.getOrNull()

    fun install(context: android.content.Context? = null) {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            val accountUpdates = flow {
                while (true) {
                    emit(if (AppSettings.shareAccountPresence.value && AppSettings.shareLivePresence.value) withContext(Dispatchers.IO) { accountCandidate() } else null)
                    delay(10_000L)
                }
            }.distinctUntilChanged()
            combine(session, AppSettings.shareLivePresence, AppSettings.shareAccountPresence, accountUpdates) { id, enabled, consent, candidate ->
                id.takeIf { enabled } to candidate.takeIf { consent && enabled }
            }.distinctUntilChanged().collectLatest { (id, candidate) ->
                if (id == null) return@collectLatest

                val installation = withContext(Dispatchers.IO) { context?.applicationContext?.let(::installationId) }
                var retryMs = INITIAL_RETRY_MS
                while (isActive) {
                    val startedAt = SystemClock.elapsedRealtime()
                    val retryAfterMs = keepConnectionOpen(id, installation, candidate)
                    if (SystemClock.elapsedRealtime() - startedAt >= MAX_RETRY_MS) {
                        retryMs = INITIAL_RETRY_MS
                    }
                    delay(maxOf(retryMs, retryAfterMs) + Random.nextLong(1_000, 5_001))
                    retryMs = (retryMs * 2).coerceAtMost(MAX_RETRY_MS)
                }
            }
        }
    }

    private suspend fun keepConnectionOpen(id: String, installation: String?, candidate: String?): Long = coroutineScope {
        val opened = CompletableDeferred<Unit>()
        val disconnected = CompletableDeferred<Long>()
        val pong = Channel<Unit>(Channel.CONFLATED)
        val socket = client.newWebSocket(
            Request.Builder().url(ENDPOINT).header(SESSION_HEADER, id).apply {
                if (installation != null) {
                    header(INSTALL_HEADER, installation)
                    if (candidate != null) header(ACCOUNT_HEADER, candidate)
                }
            }.build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.complete(Unit)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text == "pong") pong.trySend(Unit)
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
        val keepalive = launch {
            opened.await()
            while (isActive) {
                delay(PING_INTERVAL_MS)
                if (!socket.send("ping") || withTimeoutOrNull(PONG_TIMEOUT_MS) { pong.receive() } == null) {
                    socket.cancel()
                    disconnected.complete(0L)
                    break
                }
            }
        }
        try {
            disconnected.await()
        } finally {
            keepalive.cancel()
            if (!opened.isCompleted || !socket.close(1000, null)) socket.cancel()
        }
    }
}
