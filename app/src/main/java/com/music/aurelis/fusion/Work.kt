// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import ai.onnxruntime.OrtSession
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException

internal class WorkContext(
    private val deadline: Long,
    val onSession: () -> Unit = {},
    private val onInference: () -> Unit = {},
) {
    private var cancelled = false
    private var running: OrtSession.RunOptions? = null

    fun remaining() = deadline - System.nanoTime()

    @Synchronized
    fun check() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException()
        if (remaining() <= 0) throw TimeoutException()
    }

    @Synchronized
    fun cancel() {
        cancelled = true
        running?.let { runCatching { it.setTerminate(true) } }
    }

    fun <T> inference(action: (OrtSession.RunOptions) -> T): T {
        return OrtSession.RunOptions().use { options ->
            synchronized(this) {
                check()
                running = options
            }
            try {
                action(options).also {
                    check()
                    onInference()
                }
            } finally {
                synchronized(this) { running = null }
            }
        }
    }

    companion object {
        private val worker = ThreadLocal<Boolean>()
        fun onWorker(): Boolean = worker.get() == true
        fun enter() = worker.set(true)
        fun leave() = worker.remove()
    }
}
