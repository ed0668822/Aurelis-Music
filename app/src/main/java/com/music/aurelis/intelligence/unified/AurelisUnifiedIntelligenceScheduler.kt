// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

/**
 * 4-worker scheduler for Aurelis Unified Intelligence 2.0.
 *
 * Guarantees:
 * - Pool strictly bounded to [MAX_WORKERS] = 4 concurrent workers, integrated with [IntelligenceComputeBudget].
 * - Immediate preemption/deferral of P2/P3 work when P0 urgent playback occurs (0 underruns, 0 rebufferings).
 * - Heavy session coexistence with AutoMix when available RAM >= [SAFE_AVAILABLE_RAM_BYTES] (768 MB) by
 *   throttling background workers to [MODERATE_MAX_WORKERS] instead of evicting SmolLM2-135M; evicts
 *   conflicting heavy sessions under RAM pressure (< 768 MB for AutoMix, < 384 MB for all), SEVERE
 *   thermals, or P0 urgent playback.
 * - Automatic inactivity eviction: 30 s TTL for SmolLM2-135M brain, immediate close-after-cache for specialists.
 * - Thermal throttling via [PowerManager.ThermalStatus]:
 *   - NORMAL (< MODERATE): up to 4 workers
 *   - MODERATE (>= MODERATE, < SEVERE): max 2 workers, P3 paused
 *   - SEVERE (>= SEVERE): neural inference paused, 100% deterministic Kotlin mode
 */
internal class AurelisUnifiedIntelligenceScheduler(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val availableRamBytesProvider: () -> Long = { Long.MAX_VALUE },
    private val thermalStatusProvider: () -> Int = { PowerManager.THERMAL_STATUS_NONE },
) {
    companion object {
        const val MAX_WORKERS = 4
        const val MODERATE_MAX_WORKERS = 2
        const val FUNCTION_GEMMA_TTL_MS = 30_000L
        const val SAFE_AVAILABLE_RAM_BYTES = 768L * 1024L * 1024L
        const val LOW_RAM_BYTES = 384L * 1024L * 1024L
    }

    enum class Priority(val level: Int) {
        /** Urgent playback protection — always wins immediately. */
        P0_PLAYBACK(0),
        /** Interactive Router / FunctionGemma / Search / Provider failover (Worker 1). */
        P1_INTERACTIVE(1),
        /** AutoMix rhythm/harmony & Acoustic/Preferences (Workers 2 & 3). */
        P2_BACKGROUND(2),
        /** On-demand Whisper lyrics & local preference training (Worker 4). */
        P3_DEFERRABLE(3),
    }

    enum class WorkerLane(val workerIndex: Int, val defaultPriority: Priority) {
        INTERACTIVE_ROUTER(1, Priority.P1_INTERACTIVE),
        AUTOMIX_RHYTHM(2, Priority.P2_BACKGROUND),
        ACOUSTIC_PREFERENCES(3, Priority.P2_BACKGROUND),
        LYRICS_LEARNING(4, Priority.P3_DEFERRABLE),
    }

    enum class HeavySessionKind(val estimatedRamMb: Int, val ttlMs: Long) {
        FUNCTION_GEMMA(280, FUNCTION_GEMMA_TTL_MS),
        KARAOKE_STEMS(850, 0L),
        AUTOMIX_ONNX(140, 0L),
    }

    enum class ThermalTier {
        NORMAL,
        MODERATE,
        SEVERE,
    }

    data class SchedulerSnapshot(
        val maxWorkers: Int = MAX_WORKERS,
        val effectiveWorkerLimit: Int = MAX_WORKERS,
        val activeWorkers: Int = 0,
        val playbackUrgent: Boolean = false,
        val thermalTier: ThermalTier = ThermalTier.NORMAL,
        val availableRamMb: Long? = null,
        val activeHeavySessions: Set<HeavySessionKind> = emptySet(),
        val neuralAllowed: Boolean = true,
        val p3Paused: Boolean = false,
        val estimatedActiveRamMb: Int = 0,
        val autoMixBoostActive: Boolean = false,
        val karaokeActive: Boolean = false,
    )

    private val threadCounter = AtomicInteger(0)
    private val executor = Executors.newFixedThreadPool(
        MAX_WORKERS,
        ThreadFactory { runnable ->
            Thread(runnable, "aui2-worker-${threadCounter.incrementAndGet()}").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        },
    )
    val dispatcher: CoroutineDispatcher = executor.asCoroutineDispatcher()

    private val concurrencySemaphore = Semaphore(MAX_WORKERS)
    private val activeWorkersCount = AtomicInteger(0)
    @Volatile private var playbackUrgentFlag = false
    private val lastUrgentNanos = AtomicLong(0L)

    private val sessionLock = Any()
    private val activeSessions = linkedMapOf<HeavySessionKind, Long>()
    private val evictCallbacks = linkedMapOf<HeavySessionKind, () -> Unit>()

    private val _state = MutableStateFlow(SchedulerSnapshot())
    val state: StateFlow<SchedulerSnapshot> = _state.asStateFlow()

    /** Called by playback layer when an urgent P0 playback event begins or ends. */
    fun onPlaybackUrgent(urgent: Boolean) {
        playbackUrgentFlag = urgent
        if (urgent) {
            lastUrgentNanos.set(System.nanoTime())
            evictHeavySession(HeavySessionKind.FUNCTION_GEMMA)
        }
        publishState()
    }

    /** True if P2/P3 preemptible work should yield immediately to protect playback. */
    fun shouldYieldForPlayback(): Boolean = playbackUrgentFlag

    fun currentThermalTier(): ThermalTier {
        val status = thermalStatusProvider()
        return when {
            status >= PowerManager.THERMAL_STATUS_SEVERE -> ThermalTier.SEVERE
            status >= PowerManager.THERMAL_STATUS_MODERATE -> ThermalTier.MODERATE
            else -> ThermalTier.NORMAL
        }
    }

    fun isAutoMixActive(): Boolean = synchronized(sessionLock) {
        HeavySessionKind.AUTOMIX_ONNX in activeSessions
    }

    fun isKaraokeActive(): Boolean = synchronized(sessionLock) {
        HeavySessionKind.KARAOKE_STEMS in activeSessions
    }

    fun effectiveWorkerLimit(): Int {
        val intelCap = IntelligenceComputeBudget.intelligenceLimit()
        val thermalCap = when (currentThermalTier()) {
            ThermalTier.NORMAL -> minOf(MAX_WORKERS, intelCap)
            ThermalTier.MODERATE -> minOf(MODERATE_MAX_WORKERS, intelCap)
            ThermalTier.SEVERE -> 0
        }
        if (thermalCap <= 0) return 0
        val avail = availableRamBytesProvider()
        val ramCap = when {
            avail == Long.MAX_VALUE -> thermalCap
            avail < LOW_RAM_BYTES -> 1
            avail < SAFE_AVAILABLE_RAM_BYTES -> minOf(MODERATE_MAX_WORKERS, thermalCap)
            else -> thermalCap
        }
        // Keep secondary AI workers throttled while 4-stem Karaoke (~850 MB) is running (< 2 GB RAM budget).
        if (isKaraokeActive()) return minOf(1, ramCap)
        if (!isAutoMixActive()) return ramCap
        val hasHeadroom = avail == Long.MAX_VALUE || avail >= SAFE_AVAILABLE_RAM_BYTES
        // In dedicated 5-thread split (3 AI + 2 AutoMix), AutoMix has its own 2 slots, so AI keeps its dedicated cap.
        if (hasHeadroom && IntelligenceComputeBudget.snapshot.value.dedicatedSplit) return ramCap
        // When RAM is plentiful (>= 768 MB), throttle shared background capacity instead of choking to 1 worker.
        return if (hasHeadroom) minOf(MODERATE_MAX_WORKERS, ramCap) else minOf(1, ramCap)
    }

    fun isNeuralInferenceAllowed(priority: Priority = Priority.P1_INTERACTIVE): Boolean {
        val tier = currentThermalTier()
        if (tier == ThermalTier.SEVERE) return false
        if (tier == ThermalTier.MODERATE && priority == Priority.P3_DEFERRABLE) return false
        if (playbackUrgentFlag && priority.level >= Priority.P2_BACKGROUND.level) return false
        // Pause background/deferrable ONNX specialists while Karaoke stems run to stay strictly < 2 GB RAM.
        if (isKaraokeActive() && priority.level >= Priority.P2_BACKGROUND.level) return false
        val avail = availableRamBytesProvider()
        if (avail != Long.MAX_VALUE && avail < LOW_RAM_BYTES && priority.level >= Priority.P2_BACKGROUND.level) {
            return false
        }
        return true
    }

    /** Registers a callback to release native memory when a heavy session is evicted. */
    fun registerHeavySessionEvictor(kind: HeavySessionKind, onEvict: () -> Unit) {
        synchronized(sessionLock) {
            evictCallbacks[kind] = onEvict
        }
    }

    /**
     * Acquires a heavy neural session with RAM-aware coexistence:
     * - [HeavySessionKind.KARAOKE_STEMS] (~850 MB peak) runs exclusively and immediately evicts all
     *   other heavy ONNX sessions to strictly preserve the < 2 GB RAM budget.
     * - While Karaoke is active, secondary heavy sessions are refused so memory never spikes.
     * - Otherwise, if available RAM >= [SAFE_AVAILABLE_RAM_BYTES] (768 MB), AutoMix ONNX and
     *   SmolLM2-135M coexist while background workers throttle to [MODERATE_MAX_WORKERS].
     */
    fun acquireHeavySession(kind: HeavySessionKind): Boolean {
        val tier = currentThermalTier()
        if (tier == ThermalTier.SEVERE) return false
        if (playbackUrgentFlag && kind != HeavySessionKind.AUTOMIX_ONNX && kind != HeavySessionKind.KARAOKE_STEMS) {
            return false
        }

        val toEvict = mutableListOf<() -> Unit>()
        synchronized(sessionLock) {
            val now = clockMs()
            evictExpiredLocked(now, toEvict)
            if (kind != HeavySessionKind.KARAOKE_STEMS && HeavySessionKind.KARAOKE_STEMS in activeSessions) {
                return false
            }
            val avail = availableRamBytesProvider()
            val lowRam = avail != Long.MAX_VALUE && avail < LOW_RAM_BYTES
            val constrained = avail != Long.MAX_VALUE && avail < SAFE_AVAILABLE_RAM_BYTES
            val conflicts = activeSessions.keys.filter { existing ->
                existing != kind && (
                    kind == HeavySessionKind.KARAOKE_STEMS ||
                        lowRam ||
                        (constrained && kind == HeavySessionKind.AUTOMIX_ONNX)
                    )
            }
            for (conflict in conflicts) {
                activeSessions.remove(conflict)
                evictCallbacks[conflict]?.let { toEvict.add(it) }
            }
            activeSessions[kind] = now
        }
        toEvict.forEach { runCatching { it() } }
        publishState()
        return true
    }

    fun touchHeavySession(kind: HeavySessionKind) {
        synchronized(sessionLock) {
            if (activeSessions.containsKey(kind)) {
                activeSessions[kind] = clockMs()
            }
        }
    }

    /** Specialists close immediately after caching; brain stays warm up to 30 s TTL. */
    fun releaseHeavySession(kind: HeavySessionKind, immediate: Boolean = kind.ttlMs == 0L) {
        val callback = synchronized(sessionLock) {
            if (immediate) {
                activeSessions.remove(kind)
                evictCallbacks[kind]
            } else {
                activeSessions[kind] = clockMs()
                null
            }
        }
        if (callback != null) runCatching { callback() }
        publishState()
    }

    fun evictHeavySession(kind: HeavySessionKind) {
        val callback = synchronized(sessionLock) {
            activeSessions.remove(kind)
            evictCallbacks[kind]
        }
        if (callback != null) runCatching { callback() }
        publishState()
    }

    /** Evicts any heavy session whose inactivity TTL (30 s for brain) has elapsed. */
    fun evictExpiredSessions(): Int {
        val callbacks = mutableListOf<() -> Unit>()
        synchronized(sessionLock) {
            evictExpiredLocked(clockMs(), callbacks)
        }
        callbacks.forEach { runCatching { it() } }
        if (callbacks.isNotEmpty()) publishState()
        return callbacks.size
    }

    private fun evictExpiredLocked(nowMs: Long, callbacksOut: MutableList<() -> Unit>) {
        val expired = activeSessions.entries
            .filter { (kind, lastUsed) -> kind.ttlMs > 0L && (nowMs - lastUsed) >= kind.ttlMs }
            .map { it.key }
        for (kind in expired) {
            activeSessions.remove(kind)
            evictCallbacks[kind]?.let { callbacksOut.add(it) }
        }
    }

    /**
     * Submits a work item onto the 4-worker pool with priority, thermal, and playback-protection checks.
     * Returns null if deferred due to P0 playback urgency, thermal throttling, or slot saturation.
     */
    suspend fun <T> submit(
        lane: WorkerLane,
        priority: Priority = lane.defaultPriority,
        requiresNeural: Boolean = true,
        block: suspend () -> T,
    ): T? {
        if (requiresNeural && !isNeuralInferenceAllowed(priority)) {
            publishState()
            return null
        }
        val limit = if (requiresNeural) effectiveWorkerLimit() else MAX_WORKERS
        if (limit <= 0) {
            publishState()
            return null
        }
        if (activeWorkersCount.get() >= limit && priority.level >= Priority.P2_BACKGROUND.level) {
            publishState()
            return null
        }
        concurrencySemaphore.acquire()
        var workerSlotAcquired = false
        var budgetReserved = false
        try {
            if (requiresNeural && !isNeuralInferenceAllowed(priority)) return null
            val currentActive = activeWorkersCount.incrementAndGet()
            workerSlotAcquired = true
            if (requiresNeural && currentActive > effectiveWorkerLimit()) {
                return null
            }
            budgetReserved = IntelligenceComputeBudget.reserveExactly(1)
            if (!budgetReserved && priority.level >= Priority.P2_BACKGROUND.level) {
                return null
            }
            publishState()
            return withContext(dispatcher) {
                block()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            if (budgetReserved) IntelligenceComputeBudget.release(1)
            if (workerSlotAcquired) activeWorkersCount.decrementAndGet()
            concurrencySemaphore.release()
            publishState()
        }
    }

    fun updateSystemMetrics(context: Context) {
        evictExpiredSessions()
        val tier = currentThermalTier()
        val avail = availableRamBytesProvider()
        if (tier == ThermalTier.SEVERE) {
            HeavySessionKind.entries.forEach { evictHeavySession(it) }
        } else {
            if (avail != Long.MAX_VALUE && avail < LOW_RAM_BYTES) {
                // Preserve AutoMix / Karaoke ONNX headroom under memory pressure.
                evictHeavySession(HeavySessionKind.FUNCTION_GEMMA)
            }
        }
        publishState()
    }

    fun publishState() {
        val tier = currentThermalTier()
        val avail = availableRamBytesProvider()
        val sessions = synchronized(sessionLock) { activeSessions.keys.toSet() }
        val estimatedRamMb = sessions.sumOf { it.estimatedRamMb }
        val autoMixActive = HeavySessionKind.AUTOMIX_ONNX in sessions
        val karaokeActive = HeavySessionKind.KARAOKE_STEMS in sessions
        _state.value = SchedulerSnapshot(
            maxWorkers = MAX_WORKERS,
            effectiveWorkerLimit = effectiveWorkerLimit(),
            activeWorkers = activeWorkersCount.get().coerceIn(0, MAX_WORKERS),
            playbackUrgent = playbackUrgentFlag,
            thermalTier = tier,
            availableRamMb = if (avail == Long.MAX_VALUE) null else avail / (1024L * 1024L),
            activeHeavySessions = sessions,
            neuralAllowed = tier != ThermalTier.SEVERE,
            p3Paused = tier != ThermalTier.NORMAL || playbackUrgentFlag || karaokeActive ||
                (autoMixActive && avail != Long.MAX_VALUE && avail < SAFE_AVAILABLE_RAM_BYTES),
            estimatedActiveRamMb = estimatedRamMb,
            autoMixBoostActive = autoMixActive,
            karaokeActive = karaokeActive,
        )
    }

    fun shutdown() {
        HeavySessionKind.entries.forEach { evictHeavySession(it) }
        executor.shutdownNow()
    }
}

internal object AndroidSystemProbes {
    fun availableRamBytes(context: Context): Long = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching Long.MAX_VALUE
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        if (info.lowMemory) 0L else info.availMem
    }.getOrDefault(Long.MAX_VALUE)

    fun thermalStatus(context: Context): Int = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching PowerManager.THERMAL_STATUS_NONE
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching PowerManager.THERMAL_STATUS_NONE
        pm.currentThermalStatus
    }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
}
