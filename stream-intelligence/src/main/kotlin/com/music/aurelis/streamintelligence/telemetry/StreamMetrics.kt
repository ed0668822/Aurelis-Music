// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.telemetry

import com.music.aurelis.streamintelligence.learning.ProviderArm
import com.music.aurelis.streamintelligence.validation.FailureCode

data class StreamMetrics(val provider: ProviderArm, val attempts: Int, val successful: Int,
    val p50Ms: Int, val p95Ms: Int, val errorCounts: Map<FailureCode, Int>)

/** Consent-gated aggregate memory. No network or personal content fields. */
class TelemetryAggregator(private val maxSamples: Int = 10_000) {
    init { require(maxSamples in 1..10_000) }
    private data class Sample(val provider: ProviderArm, val latency: Int, val confirmed: Boolean, val failure: FailureCode?)
    private val rows = mutableListOf<Sample>()
    @Synchronized fun record(optIn: Boolean, provider: ProviderArm, latencyMs: Int,
        confirmed: Boolean, failure: FailureCode?): Boolean {
        if (!optIn) { rows.clear(); return false }
        if (failure == FailureCode.E018 || failure == FailureCode.E017) return false
        require(latencyMs in 0..60_000 && (!confirmed || failure == null))
        if (rows.size >= maxSamples) return false
        rows.add(Sample(provider, latencyMs, confirmed, failure))
        return true
    }
    @Synchronized fun drain(optIn: Boolean): List<StreamMetrics> {
        if (!optIn) { rows.clear(); return emptyList() }
        val output = rows.groupBy { it.provider }.map { (provider, group) ->
            val sorted = group.map { it.latency }.sorted()
            fun percentile(p: Int) = sorted[(sorted.size * p + 99)/100 - 1]
            StreamMetrics(provider, group.size, group.count { it.confirmed }, percentile(50),
                percentile(95), group.mapNotNull { it.failure }.groupingBy { it }.eachCount())
        }
        rows.clear()
        return output
    }
}
