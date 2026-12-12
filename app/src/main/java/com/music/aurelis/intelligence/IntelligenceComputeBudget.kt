// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

/** Shared by native track analysis and local preference training and inference. */
internal object IntelligenceComputeBudget {
    /** Application-wide cap: analysis must never reserve more than four compute slots. */
    const val MAX_THREADS = 4
    private var limit = 4
    private var held = 0
    private var lastActivityNanos = 0L

    @Synchronized fun configure(workers: Int) { limit = workers.coerceIn(2, MAX_THREADS) }
    @Synchronized fun workerLimit(): Int = limit

    /** Admission slots currently held by local analysis and learning. */
    @Synchronized fun reservedSlots(): Int = held

    /** Elapsed nanoseconds since all compute slots were last released. */
    @Synchronized
    fun idleForNanos(nowNanos: Long = System.nanoTime()): Long = when {
        held > 0 -> 0L
        lastActivityNanos == 0L -> Long.MAX_VALUE
        else -> (nowNanos - lastActivityNanos).coerceAtLeast(0L)
    }

    @Synchronized
    fun reserveUpTo(requested: Int): Int {
        val granted = requested.coerceIn(0, (limit - held).coerceAtLeast(0))
        if (granted > 0) {
            held += granted
            lastActivityNanos = System.nanoTime()
        }
        return granted
    }

    /** All-or-nothing admission: a rejected request never holds a partial reservation. */
    @Synchronized
    fun reserveExactly(requested: Int): Boolean {
        if (requested !in 1..MAX_THREADS) return false
        if (requested > (limit - held).coerceAtLeast(0)) return false
        held += requested
        lastActivityNanos = System.nanoTime()
        return true
    }

    @Synchronized
    fun release(reserved: Int) {
        check(reserved in 1..held)
        held -= reserved
        lastActivityNanos = System.nanoTime()
    }
}
