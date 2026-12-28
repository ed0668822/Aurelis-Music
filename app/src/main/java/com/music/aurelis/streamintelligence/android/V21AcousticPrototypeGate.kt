// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import com.music.aurelis.streamintelligence.v21.acoustic.AcousticVerificationReport
import com.music.aurelis.streamintelligence.v21.acoustic.IsolatedAcousticPrototype
import com.music.aurelis.streamintelligence.v21.acoustic.PcmBuffer

/**
 * Default-off gate for the isolated P5 acoustic verification prototype.
 *
 * Guarantees zero live cross-platform switching until the prototype is
 * validated against labeled real pairs inside frozen P0 budgets and
 * explicitly authorized by the owner.
 */
internal object V21AcousticPrototypeGate {
    private const val ALLOW_LIVE_CROSS_PLATFORM_SWITCH = false

    private val prototype = IsolatedAcousticPrototype()

    fun isLiveCrossPlatformSwitchAllowed(): Boolean = ALLOW_LIVE_CROSS_PLATFORM_SWITCH

    fun verifyIsolatedIfEnabled(
        trackId: String,
        providerId: String,
        sourceEditionId: String,
        candidateEditionId: String,
        metadataPassed: Boolean,
        original: PcmBuffer,
        candidate: PcmBuffer,
        nowMs: Long,
    ): AcousticVerificationReport? {
        if (!V21FeatureFlags.isP5AcousticPrototypeEnabled()) return null
        return prototype.verify(
            trackId = trackId,
            providerId = providerId,
            sourceEditionId = sourceEditionId,
            candidateEditionId = candidateEditionId,
            metadataPassed = metadataPassed,
            original = original,
            candidate = candidate,
            nowMs = nowMs,
        )
    }
}
