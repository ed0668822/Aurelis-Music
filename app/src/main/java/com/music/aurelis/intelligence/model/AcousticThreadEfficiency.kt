// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

internal object AcousticThreadEfficiency {
    /** Prefer the smallest allocation within ten percent of the fastest measured median. */
    fun choose(latencyNs: Map<Int, Long>): Int {
        val fastest = latencyNs.values.minOrNull() ?: return 2
        return latencyNs.filterValues { it <= fastest + fastest / 10 }.keys.min()
    }
}
