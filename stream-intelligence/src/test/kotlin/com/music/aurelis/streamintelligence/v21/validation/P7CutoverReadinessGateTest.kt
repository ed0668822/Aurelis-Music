// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.validation

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class P7CutoverReadinessGateTest {

    private fun passingEvidence() = CutoverEvidence(
        wrongSubstitutions = 0,
        unintendedVoiceLossEpisodes = 0,
        duplicateSeconds = 0L,
        preloadAttributedSeconds = 0L,
        p2ObserverRequests = 0L,
        p2ObserverBytes = 0L,
        eligibleTrials = 300,
        eligibleSuccesses = 281,
        requireConfirmatoryWilsonAbove90 = true,
        frozenBudgets = FrozenP0Budgets(
            p50BaselineMs = 500.0,
            p95BaselineMs = 1_200.0,
            cpuBaselineMsPerMin = 100.0,
            energyBaselineMwhPer30Min = 200.0,
            pssBaselineMiB = 180.0,
            apkBaselineBytes = 100_000_000L,
            mobileDataBaselineBytesPerTrack = 5_000_000.0,
        ),
        observedMetrics = ObservedBudgetMetrics(
            p50Ms = 510.0,
            p95Ms = 1_240.0,
            cpuMsPerMin = 104.0,
            energyMwhPer30Min = 205.0,
            pssMaxMiB = 188.0,
            apkBytes = 101_000_000L,
            mobileDataBytesPerTrack = 5_050_000.0,
        ),
        rollbackRehearsed = true,
        ownerApprovedCutover = true,
    )

    @Test
    fun wilson95MatchesPlanReferenceExamples() {
        val w279 = WilsonInterval.compute(279, 300)
        assertTrue(abs(w279.lower - 0.8954) < 0.0002, "Expected ~0.8954, got ${w279.lower}")
        assertTrue(abs(w279.upper - 0.9538) < 0.0002, "Expected ~0.9538, got ${w279.upper}")

        val w280 = WilsonInterval.compute(280, 300)
        assertTrue(abs(w280.lower - 0.8993) < 0.0002, "Expected ~0.8993, got ${w280.lower}")
        assertTrue(w280.lower <= 0.90)

        val w281 = WilsonInterval.compute(281, 300)
        assertTrue(abs(w281.lower - 0.9032) < 0.0002, "Expected ~0.9032, got ${w281.lower}")
        assertTrue(w281.lower > 0.90)
    }

    @Test
    fun approvesOnlyWhenEveryConditionPasses() {
        val result = CutoverReadinessGate.evaluate(passingEvidence())
        assertEquals(CutoverReadinessStatus.READY_FOR_OWNER_APPROVAL, result.status)
        assertTrue(result.blockers.isEmpty())
    }

    @Test
    fun blocksOnEverySafetyBudgetStatisticalAndGovernanceViolation() {
        val blocked = CutoverReadinessGate.evaluate(
            passingEvidence().copy(
                wrongSubstitutions = 1,
                unintendedVoiceLossEpisodes = 1,
                duplicateSeconds = 2L,
                preloadAttributedSeconds = 1L,
                p2ObserverRequests = 1L,
                p2ObserverBytes = 128L,
                eligibleSuccesses = 280,
                observedMetrics = ObservedBudgetMetrics(
                    p50Ms = 600.0,
                    p95Ms = 1_400.0,
                    cpuMsPerMin = 120.0,
                    energyMwhPer30Min = 230.0,
                    pssMaxMiB = 195.0,
                    apkBytes = 104_000_000L,
                    mobileDataBytesPerTrack = 5_200_000.0,
                ),
                rollbackRehearsed = false,
                ownerApprovedCutover = false,
            ),
        )
        assertEquals(CutoverReadinessStatus.BLOCKED, blocked.status)
        val expected = listOf(
            CutoverBlocker.IDENTITY_FAILURE,
            CutoverBlocker.UNINTENDED_VOICE_LOSS,
            CutoverBlocker.DUPLICATE_SECONDS,
            CutoverBlocker.PRELOAD_ATTRIBUTED_SECONDS,
            CutoverBlocker.OBSERVER_NETWORK_OVERHEAD,
            CutoverBlocker.BUDGET_P50_EXCEEDED,
            CutoverBlocker.BUDGET_P95_EXCEEDED,
            CutoverBlocker.BUDGET_CPU_EXCEEDED,
            CutoverBlocker.BUDGET_ENERGY_EXCEEDED,
            CutoverBlocker.BUDGET_PSS_EXCEEDED,
            CutoverBlocker.BUDGET_APK_EXCEEDED,
            CutoverBlocker.BUDGET_MOBILE_DATA_EXCEEDED,
            CutoverBlocker.WILSON_LOWER_BOUND_NOT_ABOVE_90,
            CutoverBlocker.ROLLBACK_NOT_REHEARSED,
            CutoverBlocker.OWNER_APPROVAL_MISSING,
        )
        assertTrue(blocked.blockers.containsAll(expected))
    }

    @Test
    fun blocksWhenBudgetsAreNotFrozenOrMeasured() {
        val result = CutoverReadinessGate.evaluate(
            passingEvidence().copy(frozenBudgets = null, observedMetrics = null),
        )
        assertEquals(CutoverReadinessStatus.BLOCKED, result.status)
        assertTrue(CutoverBlocker.BUDGETS_NOT_FROZEN_OR_MEASURED in result.blockers)
    }
}
