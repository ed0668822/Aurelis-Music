// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import com.music.aurelis.streamintelligence.v21.AdaptiveRecoveryPolicy
import com.music.aurelis.streamintelligence.v21.AdaptiveTimeoutConfig
import com.music.aurelis.streamintelligence.v21.RecoveryAttemptContext
import com.music.aurelis.streamintelligence.v21.RecoveryPlan
import com.music.aurelis.streamintelligence.v21.RouteSuspensionSchedule
import com.music.aurelis.streamintelligence.v21.SeparatedVerificationCache

/**
 * Default-off bridge for the V2.1 P3 reversible recovery pilot.
 *
 * Cross-platform automatic switching remains hard-disabled (`false`) until a
 * validated P5 verifier is authorized. Same-ID YouTube fallback (InnerTubeX ->
 * NewPipe) remains unaffected by this pilot gate.
 */
internal object V21RecoveryPilotBridge {
    private const val CROSS_PLATFORM_VERIFIER_VALIDATED = false

    private val verificationCache = SeparatedVerificationCache()
    private val suspensions = RouteSuspensionSchedule()
    private val policy = AdaptiveRecoveryPolicy(
        timeouts = AdaptiveTimeoutConfig(),
        verificationCache = verificationCache,
    )

    fun isCrossPlatformSwitchEnabled(): Boolean = CROSS_PLATFORM_VERIFIER_VALIDATED

    fun planIfEnabled(context: RecoveryAttemptContext): RecoveryPlan? {
        if (!V21FeatureFlags.isP3RecoveryPilotEnabled()) return null
        return policy.plan(
            context.copy(crossPlatformVerifierValidated = CROSS_PLATFORM_VERIFIER_VALIDATED),
        )
    }

    fun cache(): SeparatedVerificationCache = verificationCache

    fun suspensionSchedule(): RouteSuspensionSchedule = suspensions
}
