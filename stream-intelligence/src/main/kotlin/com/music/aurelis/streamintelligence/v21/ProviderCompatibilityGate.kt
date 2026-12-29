// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

/**
 * Metadata and measured evaluation criteria required before admitting or
 * updating a provider dependency (D20, D21, D27, D28, D30, D31, D36).
 */
data class ProviderCandidateAssessment(
    val providerId: String,
    val version: String,
    val licenseSpdx: String,
    val daysSinceLastActivity: Int,
    val usesDynamicRemoteCode: Boolean,
    val bypassesAccessControlsOrDrm: Boolean,
    val supportsArm64: Boolean,
    val supportsArm32: Boolean,
    val isNativeKotlinOrJava: Boolean,
    val baselineApkBytes: Long?,
    val candidateApkBytes: Long?,
    val measuredAdditionalRecoveryRate: Double?,
    val measuredCoverageDelta: Double?,
)

enum class ProviderGateRejection {
    INACTIVE_OVER_90_DAYS,
    INCOMPATIBLE_LICENSE,
    DYNAMIC_REMOTE_CODE_FORBIDDEN,
    ACCESS_OR_DRM_BYPASS_FORBIDDEN,
    MISSING_ARM64_OR_ARM32_SUPPORT,
    APK_BASELINE_MISSING,
    APK_SIZE_BUDGET_EXCEEDED,
    NO_DEMONSTRATED_IMPROVEMENT,
}

data class ProviderGateDecision(
    val providerId: String,
    val approvedForConsideration: Boolean,
    val rejections: List<ProviderGateRejection>,
)

object ProviderCompatibilityGate {
    const val MAX_INACTIVITY_DAYS = 90
    const val MAX_APK_SIZE_MULTIPLIER = 1.03

    private val ALLOWED_LICENSES = setOf(
        "Apache-2.0",
        "MIT",
        "BSD-2-Clause",
        "BSD-3-Clause",
        "LGPL-3.0-or-later",
        "GPL-3.0-or-later",
    )

    fun evaluate(candidate: ProviderCandidateAssessment): ProviderGateDecision {
        val rejections = mutableListOf<ProviderGateRejection>()

        if (candidate.daysSinceLastActivity > MAX_INACTIVITY_DAYS) {
            rejections += ProviderGateRejection.INACTIVE_OVER_90_DAYS
        }
        if (candidate.licenseSpdx !in ALLOWED_LICENSES) {
            rejections += ProviderGateRejection.INCOMPATIBLE_LICENSE
        }
        if (candidate.usesDynamicRemoteCode) {
            rejections += ProviderGateRejection.DYNAMIC_REMOTE_CODE_FORBIDDEN
        }
        if (candidate.bypassesAccessControlsOrDrm) {
            rejections += ProviderGateRejection.ACCESS_OR_DRM_BYPASS_FORBIDDEN
        }
        if (!candidate.supportsArm64 || !candidate.supportsArm32) {
            rejections += ProviderGateRejection.MISSING_ARM64_OR_ARM32_SUPPORT
        }
        if (candidate.baselineApkBytes == null || candidate.baselineApkBytes <= 0L || candidate.candidateApkBytes == null) {
            rejections += ProviderGateRejection.APK_BASELINE_MISSING
        } else if (candidate.candidateApkBytes.toDouble() > candidate.baselineApkBytes.toDouble() * MAX_APK_SIZE_MULTIPLIER) {
            rejections += ProviderGateRejection.APK_SIZE_BUDGET_EXCEEDED
        }

        val recoveryGain = candidate.measuredAdditionalRecoveryRate ?: 0.0
        val coverageGain = candidate.measuredCoverageDelta ?: 0.0
        if (recoveryGain <= 0.0 && coverageGain <= 0.0) {
            rejections += ProviderGateRejection.NO_DEMONSTRATED_IMPROVEMENT
        }

        return ProviderGateDecision(
            providerId = candidate.providerId,
            approvedForConsideration = rejections.isEmpty(),
            rejections = rejections,
        )
    }
}
