// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.learning

import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.DeterministicDecision
import com.music.aurelis.streamintelligence.v21.DeterministicRouteSelector
import com.music.aurelis.streamintelligence.v21.NetworkProfile
import com.music.aurelis.streamintelligence.v21.RankedRouteDecision

/**
 * Strictly local, bounded route statistics keyed only by (routeId, network).
 *
 * Contains NO user IDs, NO titles, NO queries, NO URLs, NO fingerprints, and
 * NO remote telemetry fields or senders (D34, D35, D48).
 */
data class LocalArmStats(
    val attempts: Int = 0,
    val successes: Int = 0,
    val totalLatencyMs: Long = 0L,
) {
    val successRate: Double
        get() = if (attempts == 0) 0.5 else successes.toDouble() / attempts.toDouble()

    val meanLatencyMs: Double
        get() = if (attempts == 0) 1_000.0 else totalLatencyMs.toDouble() / attempts.toDouble()
}

data class LocalLearningDecision(
    val orderedRoutes: List<RankedRouteDecision>,
    val usedLocalLearning: Boolean,
    val fallbackReason: String?,
)

/**
 * Local-only route re-ranker layered strictly on top of P2 fixed rules (D24, D48).
 *
 * Safety invariants:
 * - Off by default (`enabled = false`).
 * - Can ONLY permute routes already permitted by [DeterministicRouteSelector] (P2).
 * - Automatically reverts to exact P2 fixed order when disabled, when history
 *   is insufficient, or when [regressionGuardTripped] is true.
 */
class LocalRouteLearner(
    private val minSamplesPerArm: Int = 5,
    private val maxKeys: Int = 128,
) {
    init {
        require(minSamplesPerArm >= 1) { "minSamplesPerArm must be >= 1" }
        require(maxKeys in 1..2_048) { "maxKeys must be within 1..2048" }
    }

    private val stats = LinkedHashMap<Pair<String, NetworkProfile>, LocalArmStats>()

    @Volatile
    var regressionGuardTripped: Boolean = false

    @Synchronized
    fun recordLocalOutcome(
        routeId: String,
        network: NetworkProfile,
        succeeded: Boolean,
        latencyMs: Long,
    ) {
        val key = routeId to network
        if (key !in stats && stats.size >= maxKeys) {
            val oldest = stats.entries.firstOrNull()?.key
            if (oldest != null) stats.remove(oldest)
        }
        val current = stats[key] ?: LocalArmStats()
        stats[key] = LocalArmStats(
            attempts = current.attempts + 1,
            successes = current.successes + if (succeeded) 1 else 0,
            totalLatencyMs = current.totalLatencyMs + latencyMs.coerceAtLeast(0L),
        )
    }

    @Synchronized
    fun rankPermitted(
        input: DecisionInputSnapshot,
        enabled: Boolean,
        baseDecision: DeterministicDecision = DeterministicRouteSelector.select(input),
    ): LocalLearningDecision {
        val permitted = baseDecision.orderedRoutes
        if (!enabled) {
            return LocalLearningDecision(permitted, usedLocalLearning = false, fallbackReason = "disabled")
        }
        if (regressionGuardTripped) {
            return LocalLearningDecision(permitted, usedLocalLearning = false, fallbackReason = "regression_guard_tripped")
        }
        if (permitted.size < 2) {
            return LocalLearningDecision(permitted, usedLocalLearning = false, fallbackReason = "single_or_empty_candidate_set")
        }

        val network = input.constraints.network
        val hasEnoughHistory = permitted.all { (stats[it.routeId to network]?.attempts ?: 0) >= minSamplesPerArm }
        if (!hasEnoughHistory) {
            return LocalLearningDecision(permitted, usedLocalLearning = false, fallbackReason = "insufficient_history")
        }

        // Only permute the exact permitted route IDs produced by P2.
        val reordered = permitted.sortedWith(
            compareByDescending<RankedRouteDecision> { route ->
                val arm = stats.getValue(route.routeId to network)
                val speed = (1.0 - (arm.meanLatencyMs / 4_000.0)).coerceIn(0.0, 1.0)
                0.70 * arm.successRate + 0.30 * speed
            }.thenBy { permitted.indexOf(it) },
        )

        return LocalLearningDecision(
            orderedRoutes = reordered,
            usedLocalLearning = true,
            fallbackReason = null,
        )
    }

    @Synchronized
    fun snapshotStats(): Map<Pair<String, NetworkProfile>, LocalArmStats> = stats.toMap()

    @Synchronized
    fun reset() {
        stats.clear()
        regressionGuardTripped = false
    }
}
