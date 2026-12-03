// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class IntelligenceWorker(val reportComponent: String? = null) {
    CORE, AUDIO("inference"), AUTOMIX("automix"), DISCOVERY, LEARNING("learning"),
    AUTOPLAY("autoplay"), HOME("recommendations"), SEARCH("recommendations"), LYRICS("lyrics"),
}

/** Process-local counts from the real decision lanes. No track IDs or personal history. */
internal object IntelligenceCore {
    private val counters = MutableStateFlow<Map<IntelligenceWorker, Long>>(emptyMap())
    val activity = counters.asStateFlow()

    fun record(worker: IntelligenceWorker) {
        worker.reportComponent?.let { IntelligenceReports.record(it) }
        counters.update { previous ->
            val count = previous[worker] ?: 0L
            previous + (worker to if (count == Long.MAX_VALUE) count else count + 1L)
        }
    }
}
