// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

/** Shared by native track analysis and local preference training and inference. */
internal object IntelligenceComputeBudget {
    const val MAX_THREADS = 6
    private var limit = 4
    private var held = 0

    @Synchronized fun configure(workers: Int) { limit = workers.coerceIn(2, MAX_THREADS) }
    @Synchronized fun workerLimit(): Int = limit

    /** Admission slots currently held by local analysis and learning. */
    @Synchronized fun reservedSlots(): Int = held

    @Synchronized
    fun reserveUpTo(requested: Int): Int {
        val granted = requested.coerceIn(0, (limit - held).coerceAtLeast(0))
        held += granted
        return granted
    }

    @Synchronized
    fun release(reserved: Int) {
        check(reserved in 1..held)
        held -= reserved
    }
}
