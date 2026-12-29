// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

/** Configurable adaptive fallback deadlines (ms) per connection profile (D05). */
data class AdaptiveTimeoutConfig(
    val fastWifiMs: Long = 800L,
    val normalCellularMs: Long = 1_200L,
    val slowOrRestrictedMs: Long = 2_000L,
) {
    init {
        require(fastWifiMs > 0L && normalCellularMs > 0L && slowOrRestrictedMs > 0L)
    }

    fun deadlineFor(network: NetworkProfile): Long = when (network) {
        NetworkProfile.WIFI_UNMETERED -> fastWifiMs
        NetworkProfile.CELLULAR_FAST -> normalCellularMs
        NetworkProfile.CELLULAR_METERED_OR_SLOW -> slowOrRestrictedMs
        NetworkProfile.OFFLINE -> 0L
    }
}

enum class RecoveryOutcomeKind {
    KEEP_ORIGINAL,
    USE_YOUTUBE_NEWPIPE_SAME_ID,
    USE_VERIFIED_CROSS_PLATFORM,
    NO_VERIFIED_ALTERNATIVE,
    TECHNICAL_ERROR,
}

data class RecoveryPlan(
    val kind: RecoveryOutcomeKind,
    val selectedRouteId: String?,
    val deadlineMs: Long,
    val cancelRedundantInFlight: Boolean,
    val allowPreload: Boolean,
    val preservePositionMs: Long,
    val serviceDeclaredDown: Boolean,
    val reason: String,
)

data class RecoveryAttemptContext(
    val trackId: String,
    val sourceEditionId: String,
    val positionMs: Long,
    val network: NetworkProfile,
    val lowBattery: Boolean = false,
    val lowMemory: Boolean = false,
    val originalWorking: Boolean,
    val innerTubeXFailed: Boolean,
    val newPipeSameIdAvailable: Boolean,
    val newPipeSameIdRouteId: String = "youtube-newpipe",
    val alternativeSlowOrAmbiguous: Boolean = false,
    val crossPlatformVerifierValidated: Boolean = false,
    val nowMs: Long,
)

/**
 * Reversible P3 recovery planner (D04–D08, D15, D18, D25, D26, D32, D33).
 *
 * Guarantees:
 * - Same-ID YouTube fallback (InnerTubeX -> NewPipe) remains available while
 *   keeping availability, permission, and audio checks intact.
 * - A single extractor failure never declares the entire YouTube service down.
 * - Without a validated P5 verifier, zero new automatic cross-platform switches.
 * - When no valid verified alternative exists, preserves playback position and
 *   reports [RecoveryOutcomeKind.NO_VERIFIED_ALTERNATIVE] distinctly from errors.
 * - Data/battery/memory caps restrict optional preload only — never identity checks.
 */
class AdaptiveRecoveryPolicy(
    private val timeouts: AdaptiveTimeoutConfig = AdaptiveTimeoutConfig(),
    private val verificationCache: SeparatedVerificationCache,
) {
    fun plan(context: RecoveryAttemptContext): RecoveryPlan {
        val deadlineMs = timeouts.deadlineFor(context.network)
        val allowPreload = context.network == NetworkProfile.WIFI_UNMETERED &&
            !context.lowBattery &&
            !context.lowMemory

        if (context.originalWorking) {
            return RecoveryPlan(
                kind = RecoveryOutcomeKind.KEEP_ORIGINAL,
                selectedRouteId = "youtube-innertubex",
                deadlineMs = deadlineMs,
                cancelRedundantInFlight = true,
                allowPreload = allowPreload,
                preservePositionMs = context.positionMs,
                serviceDeclaredDown = false,
                reason = if (context.alternativeSlowOrAmbiguous) {
                    "original_healthy_alternative_slow_or_ambiguous"
                } else {
                    "original_healthy"
                },
            )
        }

        if (context.network == NetworkProfile.OFFLINE) {
            return RecoveryPlan(
                kind = RecoveryOutcomeKind.TECHNICAL_ERROR,
                selectedRouteId = null,
                deadlineMs = 0L,
                cancelRedundantInFlight = true,
                allowPreload = false,
                preservePositionMs = context.positionMs,
                serviceDeclaredDown = false,
                reason = "network_offline",
            )
        }

        // Same-ID YouTube fallback (InnerTubeX -> NewPipe). Extractor failure != service outage.
        if (context.innerTubeXFailed && context.newPipeSameIdAvailable) {
            return RecoveryPlan(
                kind = RecoveryOutcomeKind.USE_YOUTUBE_NEWPIPE_SAME_ID,
                selectedRouteId = context.newPipeSameIdRouteId,
                deadlineMs = deadlineMs,
                cancelRedundantInFlight = true,
                allowPreload = allowPreload,
                preservePositionMs = context.positionMs,
                serviceDeclaredDown = false,
                reason = "same_id_youtube_newpipe_fallback",
            )
        }

        // Both YouTube paths failed for this track. Only admit verified cross-platform
        // equivalence if the P5 verifier is validated, unexpired, unrevoked, and not rejected.
        if (context.crossPlatformVerifierValidated) {
            val verified = verificationCache.findValidEquivalence(
                trackId = context.trackId,
                sourceEditionId = context.sourceEditionId,
                nowMs = context.nowMs,
            )
            if (verified != null) {
                return RecoveryPlan(
                    kind = RecoveryOutcomeKind.USE_VERIFIED_CROSS_PLATFORM,
                    selectedRouteId = "${verified.providerId}:${verified.candidateEditionId}",
                    deadlineMs = deadlineMs,
                    cancelRedundantInFlight = true,
                    allowPreload = allowPreload,
                    preservePositionMs = context.positionMs,
                    serviceDeclaredDown = false,
                    reason = "verified_equivalence_cache_hit",
                )
            }
        }

        return RecoveryPlan(
            kind = RecoveryOutcomeKind.NO_VERIFIED_ALTERNATIVE,
            selectedRouteId = null,
            deadlineMs = deadlineMs,
            cancelRedundantInFlight = true,
            allowPreload = allowPreload,
            preservePositionMs = context.positionMs,
            serviceDeclaredDown = false,
            reason = if (context.crossPlatformVerifierValidated) {
                "no_valid_verified_equivalence_in_cache"
            } else {
                "cross_platform_verifier_not_validated"
            },
        )
    }
}
