// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class P4ProviderCompatibilityGateTest {

    private fun validCandidate() = ProviderCandidateAssessment(
        providerId = "newpipe-eval",
        version = "0.27.2",
        licenseSpdx = "GPL-3.0-or-later",
        daysSinceLastActivity = 15,
        usesDynamicRemoteCode = false,
        bypassesAccessControlsOrDrm = false,
        supportsArm64 = true,
        supportsArm32 = true,
        isNativeKotlinOrJava = true,
        baselineApkBytes = 100_000_000L,
        candidateApkBytes = 101_000_000L,
        measuredAdditionalRecoveryRate = 0.04,
        measuredCoverageDelta = 0.02,
    )

    @Test
    fun approvesCandidateMeetingAllCriteria() {
        val result = ProviderCompatibilityGate.evaluate(validCandidate())
        assertTrue(result.approvedForConsideration)
        assertTrue(result.rejections.isEmpty())
    }

    @Test
    fun rejectsStaleIncompatibleBypassRemoteArm32MissingAndNoGainCandidates() {
        val bad = validCandidate().copy(
            daysSinceLastActivity = 120,
            licenseSpdx = "PROPRIETARY",
            usesDynamicRemoteCode = true,
            bypassesAccessControlsOrDrm = true,
            supportsArm32 = false,
            candidateApkBytes = 105_000_000L,
            measuredAdditionalRecoveryRate = 0.0,
            measuredCoverageDelta = 0.0,
        )
        val result = ProviderCompatibilityGate.evaluate(bad)
        assertFalse(result.approvedForConsideration)
        assertTrue(ProviderGateRejection.INACTIVE_OVER_90_DAYS in result.rejections)
        assertTrue(ProviderGateRejection.INCOMPATIBLE_LICENSE in result.rejections)
        assertTrue(ProviderGateRejection.DYNAMIC_REMOTE_CODE_FORBIDDEN in result.rejections)
        assertTrue(ProviderGateRejection.ACCESS_OR_DRM_BYPASS_FORBIDDEN in result.rejections)
        assertTrue(ProviderGateRejection.MISSING_ARM64_OR_ARM32_SUPPORT in result.rejections)
        assertTrue(ProviderGateRejection.APK_SIZE_BUDGET_EXCEEDED in result.rejections)
        assertTrue(ProviderGateRejection.NO_DEMONSTRATED_IMPROVEMENT in result.rejections)
    }

    @Test
    fun rejectsWhenApkBaselineIsMissing() {
        val result = ProviderCompatibilityGate.evaluate(
            validCandidate().copy(baselineApkBytes = null),
        )
        assertFalse(result.approvedForConsideration)
        assertTrue(ProviderGateRejection.APK_BASELINE_MISSING in result.rejections)
    }
}
