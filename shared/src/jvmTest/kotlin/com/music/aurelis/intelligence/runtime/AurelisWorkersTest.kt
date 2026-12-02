// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.intelligence.runtime

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AurelisWorkersTest {
    @Test
    fun eightRolesCanRunWithoutOverlappingTasksInTheSameRole() = runBlocking {
        val workers = IntelligenceWorker.entries
        assertEquals(8, AurelisWorkers.MAX_WORKERS)
        assertEquals(AurelisWorkers.MAX_WORKERS, workers.size)
        val allFirstTasksEntered = CountDownLatch(workers.size)
        val release = CountDownLatch(1)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val perRole = workers.associateWith { AtomicInteger() }
        val tasks = workers.flatMap { worker ->
            List(2) {
                async {
                    AurelisWorkers.run(worker) {
                        val count = active.incrementAndGet()
                        peak.updateAndGet { maxOf(it, count) }
                        val lane = perRole.getValue(worker)
                        val concurrentInLane = lane.incrementAndGet()
                        try {
                            allFirstTasksEntered.countDown()
                            assertTrue(release.await(4, TimeUnit.SECONDS))
                            assertEquals(1, concurrentInLane)
                            assertTrue(Thread.currentThread().name.startsWith("Aurelis-IA-"))
                        } finally {
                            lane.decrementAndGet()
                            active.decrementAndGet()
                        }
                    }
                }
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { allFirstTasksEntered.await(3, TimeUnit.SECONDS) })
            assertEquals(8, active.get())
        } finally {
            release.countDown()
        }
        tasks.forEach { it.await() }
        assertEquals(8, peak.get())
    }

    @Test
    fun cancellationAndFailureDoNotBlockTheNextTask() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = async {
            AurelisWorkers.run(IntelligenceWorker.LEARNING) {
                entered.countDown()
                assertTrue(release.await(4, TimeUnit.SECONDS))
            }
        }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(3, TimeUnit.SECONDS) })
            var secondRan = false
            val queued = async(start = CoroutineStart.UNDISPATCHED) {
                AurelisWorkers.run(IntelligenceWorker.LEARNING) { secondRan = true }
            }
            queued.cancelAndJoin()
            assertFalse(secondRan)
        } finally {
            release.countDown()
        }
        first.await()
        val failure = runCatching {
            AurelisWorkers.run(IntelligenceWorker.LEARNING) { error("test failure") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(42, AurelisWorkers.run(IntelligenceWorker.LEARNING) { 42 })
    }
}
