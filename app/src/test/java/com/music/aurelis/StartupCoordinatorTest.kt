// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class StartupCoordinatorTest {

    @Before
    fun setUp() {
        StartupCoordinator.resetForTest()
    }

    @Test
    fun deferredStartup_runsOnceWhenTriggeredByFirstFrameAndFallback() {
        val runs = AtomicInteger(0)
        val done = CountDownLatch(1)

        StartupCoordinator.registerDeferredStartup(
            fallbackDelayMs = 80L,
            dispatcher = Dispatchers.Unconfined,
        ) {
            runs.incrementAndGet()
            done.countDown()
        }

        StartupCoordinator.onFirstFrameDrawn(Dispatchers.Unconfined)
        StartupCoordinator.onFirstFrameDrawn(Dispatchers.Unconfined)

        assertTrue(done.await(2, TimeUnit.SECONDS))
        Thread.sleep(150L)
        assertEquals(1, runs.get())
    }

    @Test
    fun deferredStartup_runsViaFallbackForHeadlessLaunches() {
        val runs = AtomicInteger(0)
        val done = CountDownLatch(1)

        StartupCoordinator.registerDeferredStartup(
            fallbackDelayMs = 40L,
            dispatcher = Dispatchers.Default,
        ) {
            runs.incrementAndGet()
            done.countDown()
        }

        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(1, runs.get())
    }

    @Test
    fun coreIo_signalsCompletionToAwaiters() {
        val executed = AtomicInteger(0)

        StartupCoordinator.startCoreIo(dispatcher = Dispatchers.Default) {
            executed.incrementAndGet()
        }

        assertTrue(StartupCoordinator.awaitCoreIoReady(2_000L))
        assertEquals(1, executed.get())
    }
}
