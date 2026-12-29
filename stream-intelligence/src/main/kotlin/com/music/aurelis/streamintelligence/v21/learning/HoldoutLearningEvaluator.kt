// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.learning

import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.DeterministicRouteSelector

data class HoldoutCaseOutcome(
    val succeeded: Boolean,
    val latencyMs: Long,
)

data class HoldoutSample(
    val input: DecisionInputSnapshot,
    val outcomesByRouteId: Map<String, HoldoutCaseOutcome>,
)

enum class HoldoutVerdict {
    BENEFIT_MEASURED,
    FALLBACK_TO_P2,
}

data class HoldoutEvaluationReport(
    val totalSamples: Int,
    val p2SuccessRate: Double,
    val localSuccessRate: Double,
    val p2MeanLatencyMs: Double,
    val localMeanLatencyMs: Double,
    val verdict: HoldoutVerdict,
)

/**
 * Offline holdout evaluator comparing [LocalRouteLearner] against P2 fixed rules.
 * Trips [LocalRouteLearner.regressionGuardTripped] if regression is detected.
 */
object HoldoutLearningEvaluator {
    fun evaluate(
        learner: LocalRouteLearner,
        holdout: List<HoldoutSample>,
    ): HoldoutEvaluationReport {
        if (holdout.isEmpty()) {
            return HoldoutEvaluationReport(0, 0.0, 0.0, 0.0, 0.0, HoldoutVerdict.FALLBACK_TO_P2)
        }

        var p2Successes = 0
        var localSuccesses = 0
        var p2LatencySum = 0L
        var localLatencySum = 0L
        var evaluated = 0

        for (sample in holdout) {
            val base = DeterministicRouteSelector.select(sample.input)
            val p2Pick = base.recommendedRouteId ?: continue
            val localPick = learner.rankPermitted(sample.input, enabled = true, baseDecision = base)
                .orderedRoutes.firstOrNull()?.routeId ?: continue

            val p2Outcome = sample.outcomesByRouteId[p2Pick] ?: continue
            val localOutcome = sample.outcomesByRouteId[localPick] ?: continue
            evaluated++
            if (p2Outcome.succeeded) p2Successes++
            if (localOutcome.succeeded) localSuccesses++
            p2LatencySum += p2Outcome.latencyMs
            localLatencySum += localOutcome.latencyMs
        }

        if (evaluated == 0) {
            return HoldoutEvaluationReport(0, 0.0, 0.0, 0.0, 0.0, HoldoutVerdict.FALLBACK_TO_P2)
        }

        val p2Rate = p2Successes.toDouble() / evaluated
        val localRate = localSuccesses.toDouble() / evaluated
        val p2Lat = p2LatencySum.toDouble() / evaluated
        val localLat = localLatencySum.toDouble() / evaluated

        val regressed = localRate < p2Rate || (localRate == p2Rate && localLat > p2Lat)
        val improved = localRate > p2Rate || (localRate == p2Rate && localLat < p2Lat)

        if (regressed) {
            learner.regressionGuardTripped = true
        }

        return HoldoutEvaluationReport(
            totalSamples = evaluated,
            p2SuccessRate = p2Rate,
            localSuccessRate = localRate,
            p2MeanLatencyMs = p2Lat,
            localMeanLatencyMs = localLat,
            verdict = if (improved && !regressed) HoldoutVerdict.BENEFIT_MEASURED else HoldoutVerdict.FALLBACK_TO_P2,
        )
    }
}
