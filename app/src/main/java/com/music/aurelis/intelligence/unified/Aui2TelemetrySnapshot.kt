// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

/**
 * Live, local-only observability snapshot for AUI 2.0 (Phase 5).
 *
 * Exposes scheduler worker utilization, thermal/RAM state, router hit ratios, and active
 * adaptive EQ preset without containing any user prompts, track IDs, or personal data.
 */
internal data class Aui2LiveTelemetry(
    val scheduler: AurelisUnifiedIntelligenceScheduler.SchedulerSnapshot,
    val router: Aui2RouterMetrics,
    val adaptiveEqPreset: EqPresetId,
    val neuralHitRate: Float,
    val fallbackRate: Float,
)

internal object Aui2TelemetryCollector {

    fun capture(): Aui2LiveTelemetry = captureFrom(
        scheduler = AurelisUnifiedIntelligence.scheduler.state.value,
        router = AurelisUnifiedIntelligence.routerMetrics(),
        adaptiveEqPreset = AurelisUnifiedIntelligence.adaptiveEqPreset,
    )

    fun captureFrom(
        scheduler: AurelisUnifiedIntelligenceScheduler.SchedulerSnapshot,
        router: Aui2RouterMetrics,
        adaptiveEqPreset: EqPresetId,
    ): Aui2LiveTelemetry {
        val total = router.totalRequests.coerceAtLeast(0L)
        val neuralRate = if (total == 0L) {
            0f
        } else {
            ((router.neuralHits + router.cacheHits).toDouble() / total.toDouble())
                .coerceIn(0.0, 1.0)
                .toFloat()
        }
        val fallbackRate = if (total == 0L) {
            0f
        } else {
            (router.deterministicFallbacks.toDouble() / total.toDouble())
                .coerceIn(0.0, 1.0)
                .toFloat()
        }
        return Aui2LiveTelemetry(
            scheduler = scheduler,
            router = router,
            adaptiveEqPreset = adaptiveEqPreset,
            neuralHitRate = neuralRate,
            fallbackRate = fallbackRate,
        )
    }
}
