// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.presence

import android.os.SystemClock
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
import kotlin.random.Random

internal object AndroidPresence {
    private const val ENDPOINT = "wss://aurelis-presence.ed0668822.workers.dev/v1/presence"
    private const val SESSION_HEADER = "X-Aurelis-Session"
    private const val PING_INTERVAL_MS = 90_000L
    private const val PONG_TIMEOUT_MS = 20_000L
    private const val INITIAL_RETRY_MS = 5_000L
    private const val MAX_RETRY_MS = 120_000L

    private val session = MutableStateFlow<String?>(null)

    // The ID is kept in memory across network changes and backgrounding.
    fun startSession() {
        if (session.value == null) session.value = UUID.randomUUID().toString()
    }

    fun endSession() {
        session.value = null
    }

    // This client deliberately has no account cookies or auth interceptors.
    private val client by lazy { OkHttpClient.Builder().followRedirects(false).build() }

    fun install() {
        ProcessLifecycleOwner.get().lifecycleScope.launch {
            combine(session, AppSettings.shareLivePresence) { id, enabled ->
                id.takeIf { enabled }
            }.distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest

                var retryMs = INITIAL_RETRY_MS
                while (isActive) {
                    val startedAt = SystemClock.elapsedRealtime()
                    val retryAfterMs = keepConnectionOpen(id)
                    if (SystemClock.elapsedRealtime() - startedAt >= MAX_RETRY_MS) {
                        retryMs = INITIAL_RETRY_MS
                    }
                    delay(maxOf(retryMs, retryAfterMs) + Random.nextLong(1_000, 5_001))
                    retryMs = (retryMs * 2).coerceAtMost(MAX_RETRY_MS)
                }
            }
        }
    }

    private suspend fun keepConnectionOpen(id: String): Long = coroutineScope {
        val opened = CompletableDeferred<Unit>()
        val disconnected = CompletableDeferred<Long>()
        val pong = Channel<Unit>(Channel.CONFLATED)
        val socket = client.newWebSocket(
            Request.Builder().url(ENDPOINT).header(SESSION_HEADER, id).build(),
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
