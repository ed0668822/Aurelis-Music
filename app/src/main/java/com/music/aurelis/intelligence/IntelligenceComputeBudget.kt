// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared by native track analysis (AutoMix) and local Aurelis Intelligence training/inference. */
internal object IntelligenceComputeBudget {
    /** Application-wide cap: 5 threads max (up to 3 Intelligence + 2 dedicated AutoMix). */
    const val MAX_THREADS = 5
    const val MIN_THREADS = 3
    const val DEFAULT_THREADS = 4
    const val MAX_INTELLIGENCE_DEDICATED = 3
    const val MAX_AUTOMIX_DEDICATED = 2

    enum class Pool { INTELLIGENCE, AUTOMIX }

    data class BudgetSnapshot(
        val totalLimit: Int = DEFAULT_THREADS,
        val intelligenceLimit: Int = DEFAULT_THREADS,
        val automixLimit: Int = MAX_AUTOMIX_DEDICATED,
        val intelligenceActive: Int = 0,
        val automixActive: Int = 0,
        val dedicatedSplit: Boolean = false,
        val throttledByLoad: Boolean = false,
    ) {
        val totalActive: Int get() = (intelligenceActive + automixActive).coerceAtMost(totalLimit)
    }

    private var limit = DEFAULT_THREADS
    private var intelLimit = DEFAULT_THREADS
    private var automixCap = MAX_AUTOMIX_DEDICATED
    private var dedicatedSplit = false
    private var throttledByLoad = false
    private var intelHeld = 0
    private var automixHeld = 0
    private var automixInferenceActiveCount = 0
    private var lastActivityNanos = 0L

    private val _snapshot = MutableStateFlow(BudgetSnapshot())
    val snapshot: StateFlow<BudgetSnapshot> = _snapshot.asStateFlow()

    private fun publishLocked() {
        val effectiveAutomixActive = if (automixHeld > 0) {
            automixHeld
        } else if (automixInferenceActiveCount > 0) {
            automixCap
        } else {
            0
        }
        _snapshot.value = BudgetSnapshot(
            totalLimit = limit,
            intelligenceLimit = intelLimit,
            automixLimit = automixCap,
            intelligenceActive = intelHeld,
            automixActive = effectiveAutomixActive,
            dedicatedSplit = dedicatedSplit,
            throttledByLoad = throttledByLoad,
        )
    }

    @Synchronized
    fun configure(workers: Int) {
        val clamped = workers.coerceIn(2, MAX_THREADS)
        limit = clamped
        intelLimit = clamped
        automixCap = minOf(clamped, MAX_AUTOMIX_DEDICATED)
        dedicatedSplit = false
        throttledByLoad = false
        publishLocked()
    }

    @Synchronized
    fun configureProfile(
        totalWorkers: Int,
        intelligenceLimit: Int,
        automixLimit: Int,
        dedicatedSplit: Boolean,
        throttledByLoad: Boolean = false,
    ) {
        val clampedTotal = totalWorkers.coerceIn(2, MAX_THREADS)
        limit = clampedTotal
        intelLimit = intelligenceLimit.coerceIn(1, clampedTotal)
        automixCap = automixLimit.coerceIn(1, minOf(clampedTotal, MAX_AUTOMIX_DEDICATED))
        this.dedicatedSplit = dedicatedSplit
        this.throttledByLoad = throttledByLoad
        publishLocked()
    }

    /** Tracks live AutoMix ONNX inference so dedicated AutoMix threads drop to 0 once analysis finishes. */
    @Synchronized
    fun onAutomixInferenceChanged(active: Boolean) {
        automixInferenceActiveCount = if (active) {
            automixInferenceActiveCount + 1
        } else {
            (automixInferenceActiveCount - 1).coerceAtLeast(0)
        }
        lastActivityNanos = System.nanoTime()
        publishLocked()
    }

    @Synchronized fun workerLimit(): Int = limit
    @Synchronized fun intelligenceLimit(): Int = intelLimit
    @Synchronized fun automixLimit(): Int = automixCap

    /** Admission slots currently held by local analysis and learning. */
    @Synchronized fun reservedSlots(): Int = intelHeld + automixHeld
    @Synchronized fun reservedSlots(pool: Pool): Int = when (pool) {
        Pool.INTELLIGENCE -> intelHeld
        Pool.AUTOMIX -> automixHeld
    }

    /** Elapsed nanoseconds since all compute slots were last released. */
    @Synchronized
    fun idleForNanos(nowNanos: Long = System.nanoTime()): Long = when {
        intelHeld + automixHeld > 0 -> 0L
        lastActivityNanos == 0L -> Long.MAX_VALUE
        else -> (nowNanos - lastActivityNanos).coerceAtLeast(0L)
    }

    private fun availableForLocked(pool: Pool): Int {
        val totalFree = (limit - (intelHeld + automixHeld)).coerceAtLeast(0)
        val poolFree = when (pool) {
            Pool.INTELLIGENCE -> (intelLimit - intelHeld).coerceAtLeast(0)
            Pool.AUTOMIX -> (automixCap - automixHeld).coerceAtLeast(0)
        }
        return minOf(totalFree, poolFree)
    }

    @Synchronized
    fun reserveUpTo(requested: Int, pool: Pool = Pool.INTELLIGENCE): Int {
        val granted = requested.coerceIn(0, availableForLocked(pool))
        if (granted > 0) {
            when (pool) {
                Pool.INTELLIGENCE -> intelHeld += granted
                Pool.AUTOMIX -> automixHeld += granted
            }
            lastActivityNanos = System.nanoTime()
            publishLocked()
        }
        return granted
    }

    /** All-or-nothing admission: a rejected request never holds a partial reservation. */
    @Synchronized
    fun reserveExactly(requested: Int, pool: Pool = Pool.INTELLIGENCE): Boolean {
        if (requested !in 1..MAX_THREADS) return false
        if (requested > availableForLocked(pool)) return false
        when (pool) {
            Pool.INTELLIGENCE -> intelHeld += requested
            Pool.AUTOMIX -> automixHeld += requested
        }
        lastActivityNanos = System.nanoTime()
        publishLocked()
        return true
    }

    @Synchronized
    fun release(reserved: Int, pool: Pool = Pool.INTELLIGENCE) {
        when (pool) {
            Pool.INTELLIGENCE -> {
                check(reserved in 1..intelHeld)
                intelHeld -= reserved
            }
            Pool.AUTOMIX -> {
                check(reserved in 1..automixHeld)
                automixHeld -= reserved
            }
        }
        lastActivityNanos = System.nanoTime()
        publishLocked()
    }
}
