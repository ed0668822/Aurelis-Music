// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates Aurelis Music's 3-tier cold-start pipeline so [AurelisApplication.onCreate]
 * returns to Android as fast as possible without blocking frame 1 on disk I/O or
 * non-critical subsystems:
 *
 * - **Tier 1 (Critical sync):** Runs inline in `Application.onCreate` (settings, auth
 *   cookie restore, lightweight state stores).
 * - **Tier 2 (Parallel core I/O):** Starts immediately on a background I/O dispatcher
 *   without calling `Thread.join()` on the main thread (encrypted `SourceRegistry`,
 *   `InnerTubeX`, `CanvasCache`). Callers can await readiness via [awaitCoreIoReady].
 * - **Tier 3 (Deferred post-first-frame):** Runs right after [MainActivity] draws its
 *   first frame via [onFirstFrameDrawn], with a bounded fallback timer so headless
 *   service launches (e.g. `PlaybackService`, Android Auto, widgets) still initialize
 *   every subsystem reliably.
 */
object StartupCoordinator {

    private const val HEADLESS_FALLBACK_DELAY_MS = 1_200L

    @Volatile
    private var coreIoLatch = CountDownLatch(1)

    @Volatile
    private var deferredWork: (() -> Unit)? = null

    private val deferredScheduled = AtomicBoolean(false)
    private val deferredExecuted = AtomicBoolean(false)

    /** Runs Tier 2 core I/O work immediately off the main thread. */
    fun startCoreIo(
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: () -> Unit,
    ) {
        val latch = CountDownLatch(1)
        coreIoLatch = latch
        CoroutineScope(SupervisorJob() + dispatcher).launch {
            try {
                block()
            } finally {
                latch.countDown()
            }
        }
    }

    /** Optional bounded wait for Tier 2 core I/O when a background caller needs it early. */
    fun awaitCoreIoReady(timeoutMs: Long = 5_000L): Boolean =
        runCatching { coreIoLatch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)

    /**
     * Registers Tier 3 post-first-frame work and arms a bounded fallback timer for
     * headless launches where [MainActivity] does not open.
     */
    fun registerDeferredStartup(
        fallbackDelayMs: Long = HEADLESS_FALLBACK_DELAY_MS,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: () -> Unit,
    ) {
        deferredWork = block
        deferredExecuted.set(false)
        if (deferredScheduled.compareAndSet(false, true)) {
            CoroutineScope(SupervisorJob() + dispatcher).launch {
                if (fallbackDelayMs > 0L) {
                    delay(fallbackDelayMs)
                }
                triggerDeferred(dispatcher)
            }
        }
    }

    /** Called by [MainActivity] right after the first Compose frame commits. */
    fun onFirstFrameDrawn(dispatcher: CoroutineDispatcher = Dispatchers.IO) {
        triggerDeferred(dispatcher)
    }

    private fun triggerDeferred(dispatcher: CoroutineDispatcher) {
        if (!deferredExecuted.compareAndSet(false, true)) return
        val work = deferredWork ?: return
        deferredWork = null
        CoroutineScope(SupervisorJob() + dispatcher).launch {
            work()
        }
    }

    /** Resets internal state for deterministic unit tests. */
    internal fun resetForTest() {
        coreIoLatch = CountDownLatch(0)
        deferredWork = null
        deferredScheduled.set(false)
        deferredExecuted.set(false)
    }
}
