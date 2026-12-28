// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.learning

import com.music.aurelis.streamintelligence.v21.DecisionConstraints
import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.DeterministicRouteSelector
import com.music.aurelis.streamintelligence.v21.EffectiveCodecClass
import com.music.aurelis.streamintelligence.v21.NetworkProfile
import com.music.aurelis.streamintelligence.v21.RouteCandidateSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class P6LocalLearningTest {

    private fun snapshot() = DecisionInputSnapshot(
        decisionId = "p6-1",
        decidedAtMs = 1_000L,
        candidates = listOf(
            RouteCandidateSnapshot(
                routeId = "yt-a",
                providerId = "youtube",
                isOriginalSource = true,
                historicalSuccessRate = 0.90,
                expectedLatencyMs = 400,
                codecClass = EffectiveCodecClass.OPUS,
                declaredBitrateKbps = 160,
                rankHint = 0,
            ),
            RouteCandidateSnapshot(
                routeId = "yt-b",
                providerId = "youtube",
                isOriginalSource = true,
                historicalSuccessRate = 0.85,
                expectedLatencyMs = 600,
                codecClass = EffectiveCodecClass.OPUS,
                declaredBitrateKbps = 160,
                rankHint = 1,
            ),
            RouteCandidateSnapshot(
                routeId = "jiosaavn-blocked",
                providerId = "jiosaavn",
                isOriginalSource = false,
                hasValidVerification = true,
            ),
            RouteCandidateSnapshot(
                routeId = "unverified-cross",
                providerId = "other",
                isOriginalSource = false,
                hasValidVerification = false,
            ),
        ),
        constraints = DecisionConstraints(network = NetworkProfile.WIFI_UNMETERED),
    )

    @Test
    fun disabledAndInsufficientHistoryFallBackToExactP2Order() {
        val input = snapshot()
        val p2 = DeterministicRouteSelector.select(input)
        val learner = LocalRouteLearner(minSamplesPerArm = 5)

        val disabled = learner.rankPermitted(input, enabled = false, baseDecision = p2)
        assertFalse(disabled.usedLocalLearning)
        assertEquals("disabled", disabled.fallbackReason)
        assertEquals(p2.orderedRoutes, disabled.orderedRoutes)

        learner.recordLocalOutcome("yt-b", NetworkProfile.WIFI_UNMETERED, true, 100L)
        val insufficient = learner.rankPermitted(input, enabled = true, baseDecision = p2)
        assertFalse(insufficient.usedLocalLearning)
        assertEquals("insufficient_history", insufficient.fallbackReason)
        assertEquals(p2.orderedRoutes, insufficient.orderedRoutes)
    }

    @Test
    fun reordersOnlyPermittedRoutesAndDemonstratesHoldoutBenefit() {
        val input = snapshot()
        val p2 = DeterministicRouteSelector.select(input)
        assertEquals("yt-a", p2.recommendedRouteId)

        val learner = LocalRouteLearner(minSamplesPerArm = 5)
        repeat(5) {
            learner.recordLocalOutcome("yt-a", NetworkProfile.WIFI_UNMETERED, succeeded = false, latencyMs = 1_500L)
            learner.recordLocalOutcome("yt-b", NetworkProfile.WIFI_UNMETERED, succeeded = true, latencyMs = 250L)
            // Even if polluted with blocked/unverified IDs, they can never appear in output.
            learner.recordLocalOutcome("jiosaavn-blocked", NetworkProfile.WIFI_UNMETERED, succeeded = true, latencyMs = 50L)
            learner.recordLocalOutcome("unverified-cross", NetworkProfile.WIFI_UNMETERED, succeeded = true, latencyMs = 50L)
        }

        val learned = learner.rankPermitted(input, enabled = true, baseDecision = p2)
        assertTrue(learned.usedLocalLearning)
        assertEquals(listOf("yt-b", "yt-a"), learned.orderedRoutes.map { it.routeId })

        val holdout = List(10) {
            HoldoutSample(
                input = input,
                outcomesByRouteId = mapOf(
                    "yt-a" to HoldoutCaseOutcome(succeeded = it % 2 == 0, latencyMs = 900L),
                    "yt-b" to HoldoutCaseOutcome(succeeded = true, latencyMs = 250L),
                ),
            )
        }
        val report = HoldoutLearningEvaluator.evaluate(learner, holdout)
        assertEquals(HoldoutVerdict.BENEFIT_MEASURED, report.verdict)
        assertTrue(report.localSuccessRate > report.p2SuccessRate)
        assertFalse(learner.regressionGuardTripped)
    }

    @Test
    fun regressionInHoldoutTripsGuardAndRevertsToP2() {
        val input = snapshot()
        val p2 = DeterministicRouteSelector.select(input)
        val learner = LocalRouteLearner(minSamplesPerArm = 3)
        repeat(3) {
            learner.recordLocalOutcome("yt-a", NetworkProfile.WIFI_UNMETERED, succeeded = false, latencyMs = 1_200L)
            learner.recordLocalOutcome("yt-b", NetworkProfile.WIFI_UNMETERED, succeeded = true, latencyMs = 200L)
        }

        val regressingHoldout = List(6) {
            HoldoutSample(
                input = input,
                outcomesByRouteId = mapOf(
                    "yt-a" to HoldoutCaseOutcome(succeeded = true, latencyMs = 250L),
                    "yt-b" to HoldoutCaseOutcome(succeeded = false, latencyMs = 1_500L),
                ),
            )
        }
        val report = HoldoutLearningEvaluator.evaluate(learner, regressingHoldout)
        assertEquals(HoldoutVerdict.FALLBACK_TO_P2, report.verdict)
        assertTrue(learner.regressionGuardTripped)

        val afterGuard = learner.rankPermitted(input, enabled = true, baseDecision = p2)
        assertFalse(afterGuard.usedLocalLearning)
        assertEquals("regression_guard_tripped", afterGuard.fallbackReason)
        assertEquals(p2.orderedRoutes, afterGuard.orderedRoutes)
    }
}
