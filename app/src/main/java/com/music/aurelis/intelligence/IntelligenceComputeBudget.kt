// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

/** Shared by native track analysis and local preference training and inference. */
internal object IntelligenceComputeBudget {
    const val MAX_THREADS = 4
    private var available = MAX_THREADS

    /** Read-only snapshot of reserved slots, not actual running CPU threads. */
    @Synchronized
    fun reservedSlots(): Int = MAX_THREADS - available

    @Synchronized
    fun reserveUpTo(requested: Int): Int {
        val reserved = requested.coerceIn(0, available)
        available -= reserved
        return reserved
    }

    @Synchronized
    fun release(reserved: Int) {
        check(reserved in 1..(MAX_THREADS - available))
        available += reserved
    }
}
