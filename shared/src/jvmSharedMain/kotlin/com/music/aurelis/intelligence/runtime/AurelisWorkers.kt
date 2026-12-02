// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.intelligence.runtime

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Separate queues for pure CPU work. Fetching, decoding and realtime audio do not run here. */
enum class IntelligenceWorker {
    LEARNING,
    RECOMMENDATIONS, // Inicio, Explorar and Biblioteca share ranking capacity.
    AUTOPLAY,
    AUTOMIX, // Mix preference and cached acoustic features; no audio decoding.
    LYRICS,
    PROVIDERS,
}

object AurelisWorkers {
    const val MAX_WORKERS = 6

    private val nextThread = AtomicInteger()
    private val dispatcher = ThreadPoolExecutor(
        MAX_WORKERS, MAX_WORKERS, 30L, TimeUnit.SECONDS, LinkedBlockingQueue(),
    ) { task ->
        Thread(task, "Aurelis-IA-${nextThread.incrementAndGet()}").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()

    private val lanes = IntelligenceWorker.entries.associateWith { Mutex() }

    /**
     * Only one task per role can enter the pool. A queued coroutine can be
     * cancelled without occupying a thread. Blocks cannot suspend or nest.
     */
    suspend fun <T> run(worker: IntelligenceWorker, block: CoroutineScope.() -> T): T =
        lanes.getValue(worker).withLock {
            withContext(dispatcher, block = { block() })
        }
}
