// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.os.PowerManager
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AurelisUnifiedIntelligenceSchedulerTest {

    @Test
    fun concurrencyNeverExceedsFourWorkers() = runBlocking {
        val scheduler = AurelisUnifiedIntelligenceScheduler()
        val concurrent = AtomicInteger(0)
        val peak = AtomicInteger(0)
        try {
            val jobs = (1..12).map { idx ->
                async {
                    scheduler.submit(
                        lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.INTERACTIVE_ROUTER,
                        priority = AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE,
                        requiresNeural = true,
                    ) {
                        val now = concurrent.incrementAndGet()
                        peak.accumulateAndGet(now, ::maxOf)
                        delay(30L)
                        concurrent.decrementAndGet()
                        idx
                    }
                }
            }
            val results = jobs.awaitAll()
            assertEquals(12, results.filterNotNull().size)
            assertTrue("Peak concurrency ${peak.get()} must be <= 4", peak.get() <= AurelisUnifiedIntelligenceScheduler.MAX_WORKERS)
            assertTrue("Should utilize worker pool", peak.get() >= 2)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun p0UrgentPlaybackPreemptsBackgroundWorkImmediately() = runBlocking {
        val scheduler = AurelisUnifiedIntelligenceScheduler()
        try {
            scheduler.onPlaybackUrgent(true)
            assertTrue(scheduler.shouldYieldForPlayback())
            val p2Result = scheduler.submit(
                lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.ACOUSTIC_PREFERENCES,
                priority = AurelisUnifiedIntelligenceScheduler.Priority.P2_BACKGROUND,
                requiresNeural = true,
            ) { "should_not_run" }
            assertNull("P2 background work must yield during urgent P0 playback", p2Result)

            scheduler.onPlaybackUrgent(false)
            val afterRelease = scheduler.submit(
                lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.ACOUSTIC_PREFERENCES,
                priority = AurelisUnifiedIntelligenceScheduler.Priority.P2_BACKGROUND,
                requiresNeural = true,
            ) { "ok" }
            assertEquals("ok", afterRelease)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun heavySessionsEnforceKaraokeExclusionAndBrainTtl() {
        val nowMs = AtomicLong(1_000L)
        val ramBytes = AtomicLong(512L * 1024L * 1024L) // Below 768 MB safe threshold
        val scheduler = AurelisUnifiedIntelligenceScheduler(
            clockMs = { nowMs.get() },
            availableRamBytesProvider = { ramBytes.get() },
        )
        var gemmaEvictions = 0
        var karaokeEvictions = 0
        try {
            scheduler.registerHeavySessionEvictor(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA) {
                gemmaEvictions++
            }
            scheduler.registerHeavySessionEvictor(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS) {
                karaokeEvictions++
            }

            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA))
            // Acquiring Karaoke must evict FunctionGemma to preserve < 2 GB RAM budget
            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS))
            assertEquals(1, gemmaEvictions)
            assertTrue(scheduler.isKaraokeActive())
            assertFalse(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA in scheduler.state.value.activeHeavySessions)
            assertFalse(scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P2_BACKGROUND))
            // While Karaoke is active, secondary heavy sessions must be rejected
            assertFalse(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA))

            // Releasing Karaoke closes immediately (TTL == 0)
            scheduler.releaseHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS)
            assertEquals(1, karaokeEvictions)
            assertFalse(scheduler.isKaraokeActive())

            // Re-acquire FunctionGemma and advance clock past TTL
            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA))
            scheduler.releaseHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA, immediate = false)
            nowMs.addAndGet(AurelisUnifiedIntelligenceScheduler.FUNCTION_GEMMA_TTL_MS + 1L)
            val evicted = scheduler.evictExpiredSessions()
            assertEquals(1, evicted)
            assertEquals(2, gemmaEvictions)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun thermalStatusLimitsWorkersAtModerateAndDisablesNeuralAtSevere() {
        val thermal = AtomicInteger(PowerManager.THERMAL_STATUS_NONE)
        val scheduler = AurelisUnifiedIntelligenceScheduler(
            thermalStatusProvider = { thermal.get() },
        )
        try {
            assertEquals(4, scheduler.effectiveWorkerLimit())
            assertTrue(scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P3_DEFERRABLE))

            thermal.set(PowerManager.THERMAL_STATUS_MODERATE)
            assertEquals(AurelisUnifiedIntelligenceScheduler.ThermalTier.MODERATE, scheduler.currentThermalTier())
            assertEquals(2, scheduler.effectiveWorkerLimit())
            assertFalse(scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P3_DEFERRABLE))
            assertTrue(scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE))

            thermal.set(PowerManager.THERMAL_STATUS_SEVERE)
            assertEquals(AurelisUnifiedIntelligenceScheduler.ThermalTier.SEVERE, scheduler.currentThermalTier())
            assertEquals(0, scheduler.effectiveWorkerLimit())
            assertFalse(scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE))
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun rejectedNeuralSubmitDoesNotCorruptActiveWorkerCount() = runBlocking {
        val thermal = AtomicInteger(PowerManager.THERMAL_STATUS_MODERATE)
        val scheduler = AurelisUnifiedIntelligenceScheduler(
            thermalStatusProvider = { thermal.get() },
        )
        val started1 = CompletableDeferred<Unit>()
        val started2 = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        try {
            val job1 = async {
                scheduler.submit(
                    lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.INTERACTIVE_ROUTER,
                    priority = AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE,
                    requiresNeural = true,
                ) {
                    started1.complete(Unit)
                    release.await()
                    "done1"
                }
            }
            val job2 = async {
                scheduler.submit(
                    lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.INTERACTIVE_ROUTER,
                    priority = AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE,
                    requiresNeural = true,
                ) {
                    started2.complete(Unit)
                    release.await()
                    "done2"
                }
            }
            started1.await()
            started2.await()
            assertEquals(2, scheduler.state.value.activeWorkers)

            // Under MODERATE (limit = 2), a 3rd P1 job acquires semaphore, exceeds limit, and returns null.
            // It must only decrement its own slot once and preserve activeWorkers == 2.
            val rejectedP1 = scheduler.submit(
                lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.INTERACTIVE_ROUTER,
                priority = AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE,
                requiresNeural = true,
            ) { "should_not_run" }
            assertNull(rejectedP1)
            assertEquals(
                "Rejected submit must not double-decrement activeWorkers",
                2,
                scheduler.state.value.activeWorkers,
            )

            release.complete(Unit)
            assertEquals("done1", job1.await())
            assertEquals("done2", job2.await())
            assertEquals(0, scheduler.state.value.activeWorkers)
        } finally {
            if (!release.isCompleted) release.complete(Unit)
            scheduler.shutdown()
        }
    }

    @Test
    fun automixCoexistsWhenRamIsPlentifulAndEvictsUnderMemoryPressureOrUrgentPlayback() {
        val ramBytes = AtomicLong(1_536L * 1024L * 1024L) // 1.5 GB free (>= 768 MB)
        val scheduler = AurelisUnifiedIntelligenceScheduler(
            availableRamBytesProvider = { ramBytes.get() },
        )
        var brainEvictions = 0
        try {
            scheduler.registerHeavySessionEvictor(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA) {
                brainEvictions++
            }
            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA))
            // With plentiful RAM, AutoMix coexists with SmolLM2-135M and throttles workers to 2 instead of evicting.
            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.AUTOMIX_ONNX))
            assertEquals(0, brainEvictions)
            assertTrue(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA in scheduler.state.value.activeHeavySessions)
            assertTrue(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.AUTOMIX_ONNX in scheduler.state.value.activeHeavySessions)
            assertEquals(2, scheduler.effectiveWorkerLimit())
            scheduler.releaseHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.AUTOMIX_ONNX, immediate = true)
            assertEquals(4, scheduler.effectiveWorkerLimit())

            // Under RAM pressure (< 768 MB), AutoMix evicts the brain session to protect mix headroom.
            ramBytes.set(512L * 1024L * 1024L)
            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.AUTOMIX_ONNX))
            assertEquals(1, brainEvictions)
            assertFalse(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA in scheduler.state.value.activeHeavySessions)
            scheduler.releaseHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.AUTOMIX_ONNX, immediate = true)

            // Urgent P0 playback always evicts the brain session to protect transitions.
            ramBytes.set(1_536L * 1024L * 1024L)
            assertTrue(scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA))
            scheduler.onPlaybackUrgent(true)
            assertEquals(2, brainEvictions)
            assertFalse(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA in scheduler.state.value.activeHeavySessions)
        } finally {
            scheduler.shutdown()
        }
    }
}
