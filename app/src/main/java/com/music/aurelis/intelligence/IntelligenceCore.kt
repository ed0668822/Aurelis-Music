// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class IntelligenceWorker(val reportComponent: String? = null) {
    CORE, AUDIO("inference"), AUTOMIX("automix"), DISCOVERY, LEARNING("learning"),
    AUTOPLAY("autoplay"), HOME("recommendations"), SEARCH("recommendations"), LIBRARY, LYRICS("lyrics"),
}

internal enum class DecisionMode { NEURAL, LEARNING, RULES, FALLBACK }

/** Process-local counts from the real decision lanes. No track IDs or personal history. */
internal object IntelligenceCore {
    private val counters = MutableStateFlow<Map<IntelligenceWorker, Long>>(emptyMap())
    val activity = counters.asStateFlow()

    private val decisions = MutableStateFlow<Map<IntelligenceWorker, Map<DecisionMode, Long>>>(emptyMap())
    val decisionActivity = decisions.asStateFlow()

    fun decided(worker: IntelligenceWorker, mode: DecisionMode) {
        // Every lane reports here, so this is the one place that connects them all to Fusion Core.
        com.music.aurelis.fusion.AndroidFusionCore.consult(worker)
        decisions.update { previous ->
            val modes = previous[worker].orEmpty()
            val count = modes[mode] ?: 0L
            previous + (worker to (modes + (mode to increment(count))))
        }
    }

    private fun increment(count: Long) = if (count == Long.MAX_VALUE) count else count + 1L

    fun record(worker: IntelligenceWorker) {
        worker.reportComponent?.let { IntelligenceReports.record(it) }
        counters.update { previous ->
            val count = previous[worker] ?: 0L
            previous + (worker to increment(count))
        }
    }
}
