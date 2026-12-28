// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21.validation

data class FrozenP0Budgets(
    val p50BaselineMs: Double,
    val p95BaselineMs: Double,
    val cpuBaselineMsPerMin: Double,
    val energyBaselineMwhPer30Min: Double,
    val pssBaselineMiB: Double,
    val apkBaselineBytes: Long,
    val mobileDataBaselineBytesPerTrack: Double,
)

data class ObservedBudgetMetrics(
    val p50Ms: Double,
    val p95Ms: Double,
    val cpuMsPerMin: Double,
    val energyMwhPer30Min: Double,
    val pssMaxMiB: Double,
    val apkBytes: Long,
    val mobileDataBytesPerTrack: Double,
)

data class CutoverEvidence(
    val wrongSubstitutions: Int,
    val unintendedVoiceLossEpisodes: Int,
    val duplicateSeconds: Long,
    val preloadAttributedSeconds: Long,
    val p2ObserverRequests: Long,
    val p2ObserverBytes: Long,
    val eligibleTrials: Int,
    val eligibleSuccesses: Int,
    val requireConfirmatoryWilsonAbove90: Boolean,
    val frozenBudgets: FrozenP0Budgets?,
    val observedMetrics: ObservedBudgetMetrics?,
    val rollbackRehearsed: Boolean,
    val ownerApprovedCutover: Boolean,
)

enum class CutoverBlocker {
    IDENTITY_FAILURE,
    UNINTENDED_VOICE_LOSS,
    DUPLICATE_SECONDS,
    PRELOAD_ATTRIBUTED_SECONDS,
    OBSERVER_NETWORK_OVERHEAD,
    BUDGETS_NOT_FROZEN_OR_MEASURED,
    BUDGET_P50_EXCEEDED,
    BUDGET_P95_EXCEEDED,
    BUDGET_CPU_EXCEEDED,
    BUDGET_ENERGY_EXCEEDED,
    BUDGET_PSS_EXCEEDED,
    BUDGET_APK_EXCEEDED,
    BUDGET_MOBILE_DATA_EXCEEDED,
    NO_ELIGIBLE_TRIALS,
    OBSERVED_RATE_BELOW_90,
    WILSON_LOWER_BOUND_NOT_ABOVE_90,
    ROLLBACK_NOT_REHEARSED,
    OWNER_APPROVAL_MISSING,
}

enum class CutoverReadinessStatus {
    BLOCKED,
    READY_FOR_OWNER_APPROVAL,
}

data class CutoverReadinessResult(
    val status: CutoverReadinessStatus,
    val blockers: List<CutoverBlocker>,
    val wilson95: ConfidenceInterval?,
)

/**
 * Deterministic P7 cutover readiness gate (D20, D38, D39, D49).
 *
 * Does NOT execute the cutover — it only evaluates whether every safety,
 * identity, voice, attribution, observer, statistical, budget, and rollback
 * precondition has been met.
 */
object CutoverReadinessGate {
    const val TARGET_RATE = 0.90
    const val LATENCY_MULTIPLIER = 1.05
    const val CPU_MULTIPLIER = 1.05
    const val ENERGY_MULTIPLIER = 1.05
    const val PSS_MAX_DELTA_MIB = 10.0
    const val APK_MULTIPLIER = 1.03
    const val MOBILE_DATA_MULTIPLIER = 1.02

    fun evaluate(evidence: CutoverEvidence): CutoverReadinessResult {
        val blockers = mutableListOf<CutoverBlocker>()

        if (evidence.wrongSubstitutions > 0) blockers += CutoverBlocker.IDENTITY_FAILURE
        if (evidence.unintendedVoiceLossEpisodes > 0) blockers += CutoverBlocker.UNINTENDED_VOICE_LOSS
        if (evidence.duplicateSeconds > 0L) blockers += CutoverBlocker.DUPLICATE_SECONDS
        if (evidence.preloadAttributedSeconds > 0L) blockers += CutoverBlocker.PRELOAD_ATTRIBUTED_SECONDS
        if (evidence.p2ObserverRequests > 0L || evidence.p2ObserverBytes > 0L) {
            blockers += CutoverBlocker.OBSERVER_NETWORK_OVERHEAD
        }

        val budgets = evidence.frozenBudgets
        val observed = evidence.observedMetrics
        if (budgets == null || observed == null) {
            blockers += CutoverBlocker.BUDGETS_NOT_FROZEN_OR_MEASURED
        } else {
            if (observed.p50Ms > budgets.p50BaselineMs * LATENCY_MULTIPLIER) blockers += CutoverBlocker.BUDGET_P50_EXCEEDED
            if (observed.p95Ms > budgets.p95BaselineMs * LATENCY_MULTIPLIER) blockers += CutoverBlocker.BUDGET_P95_EXCEEDED
            if (observed.cpuMsPerMin > budgets.cpuBaselineMsPerMin * CPU_MULTIPLIER) blockers += CutoverBlocker.BUDGET_CPU_EXCEEDED
            if (observed.energyMwhPer30Min > budgets.energyBaselineMwhPer30Min * ENERGY_MULTIPLIER) blockers += CutoverBlocker.BUDGET_ENERGY_EXCEEDED
            if (observed.pssMaxMiB > budgets.pssBaselineMiB + PSS_MAX_DELTA_MIB) blockers += CutoverBlocker.BUDGET_PSS_EXCEEDED
            if (observed.apkBytes.toDouble() > budgets.apkBaselineBytes.toDouble() * APK_MULTIPLIER) blockers += CutoverBlocker.BUDGET_APK_EXCEEDED
            if (observed.mobileDataBytesPerTrack > budgets.mobileDataBaselineBytesPerTrack * MOBILE_DATA_MULTIPLIER) {
                blockers += CutoverBlocker.BUDGET_MOBILE_DATA_EXCEEDED
            }
        }

        val wilson = if (evidence.eligibleTrials > 0) {
            WilsonInterval.compute(evidence.eligibleSuccesses, evidence.eligibleTrials)
        } else {
            blockers += CutoverBlocker.NO_ELIGIBLE_TRIALS
            null
        }

        if (wilson != null) {
            if (wilson.pointEstimate < TARGET_RATE) {
                blockers += CutoverBlocker.OBSERVED_RATE_BELOW_90
            }
            if (evidence.requireConfirmatoryWilsonAbove90 && wilson.lower <= TARGET_RATE) {
                blockers += CutoverBlocker.WILSON_LOWER_BOUND_NOT_ABOVE_90
            }
        }

        if (!evidence.rollbackRehearsed) blockers += CutoverBlocker.ROLLBACK_NOT_REHEARSED
        if (!evidence.ownerApprovedCutover) blockers += CutoverBlocker.OWNER_APPROVAL_MISSING

        return CutoverReadinessResult(
            status = if (blockers.isEmpty()) {
                CutoverReadinessStatus.READY_FOR_OWNER_APPROVAL
            } else {
                CutoverReadinessStatus.BLOCKED
            },
            blockers = blockers,
            wilson95 = wilson,
        )
    }
}
