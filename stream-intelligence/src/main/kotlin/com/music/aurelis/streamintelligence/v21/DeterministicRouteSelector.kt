// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

/** Network condition known at decision time (never future measurements). */
enum class NetworkProfile {
    WIFI_UNMETERED,
    CELLULAR_FAST,
    CELLULAR_METERED_OR_SLOW,
    OFFLINE,
}

/** Codec quality class used to evaluate effective quality beyond raw bitrate (D23). */
enum class EffectiveCodecClass(val qualityWeight: Double) {
    LOSSLESS(1.00),
    DOLBY_ATMOS(1.00),
    OPUS(0.88),
    AAC(0.80),
    VORBIS(0.75),
    MP3(0.60),
    UNKNOWN(0.50),
}

/** Immutable view of a candidate route already known when deciding. */
data class RouteCandidateSnapshot(
    val routeId: String,
    val providerId: String,
    val isOriginalSource: Boolean,
    val isRetiredOrBlocked: Boolean = false,
    val hasValidVerification: Boolean = false,
    val manuallyRejected: Boolean = false,
    val isHealthy: Boolean = true,
    val historicalSuccessRate: Double? = null,
    val expectedLatencyMs: Int? = null,
    val codecClass: EffectiveCodecClass = EffectiveCodecClass.UNKNOWN,
    val declaredBitrateKbps: Int? = null,
    val rankHint: Int = 0,
) {
    init {
        require(routeId.isNotBlank()) { "routeId must not be blank" }
        require(providerId.isNotBlank()) { "providerId must not be blank" }
        require(historicalSuccessRate == null || historicalSuccessRate in 0.0..1.0) {
            "historicalSuccessRate must be in 0..1"
        }
        require(expectedLatencyMs == null || expectedLatencyMs >= 0) {
            "expectedLatencyMs must be non-negative"
        }
    }

    /** Defensive copy guaranteeing snapshot immutability. */
    fun immutableCopy(): RouteCandidateSnapshot = copy()
}

/** Constraints and preferences already available at decision time. */
data class DecisionConstraints(
    val network: NetworkProfile,
    val lowBattery: Boolean = false,
    val lowMemory: Boolean = false,
    val preferLossless: Boolean = false,
    val maxBitrateKbps: Int? = null,
    val crossPlatformAllowedByVerifier: Boolean = false,
)

/**
 * Immutable input snapshot handed to the deterministic selector and passive observer.
 *
 * Carries strictly past/present data available at the moment the legacy selector
 * makes its decision — never future outcomes or mutable live references.
 */
data class DecisionInputSnapshot(
    val decisionId: String,
    val decidedAtMs: Long,
    val candidates: List<RouteCandidateSnapshot>,
    val constraints: DecisionConstraints,
    val missingFields: Set<String> = emptySet(),
) {
    /** Returns a deeply copied snapshot with immutable collections. */
    fun defensiveCopy(): DecisionInputSnapshot = copy(
        candidates = candidates.map { it.immutableCopy() }.toList(),
        missingFields = missingFields.toSet(),
    )
}

data class RankedRouteDecision(
    val routeId: String,
    val providerId: String,
    val score: Double,
    val rationale: String,
)

data class DeterministicDecision(
    val decisionId: String,
    val recommendedRouteId: String?,
    val orderedRoutes: List<RankedRouteDecision>,
    val excludedReasons: Map<String, String>,
    val missingFields: Set<String>,
)

/**
 * Fixed-rule deterministic route selector for V2.1 P2 (D03, D23, D24, D44).
 *
 * Zero network calls, zero mutable state, zero side effects. Always balances
 * provenance, stability, effective codec quality (not bitrate alone), and
 * expected latency while refusing retired, rejected, or unverified routes.
 */
object DeterministicRouteSelector {
    private val RETIRED_PROVIDERS = setOf("jiosaavn")

    fun select(rawInput: DecisionInputSnapshot): DeterministicDecision {
        val input = rawInput.defensiveCopy()
        val excluded = linkedMapOf<String, String>()
        val scored = mutableListOf<RankedRouteDecision>()
        val detectedMissing = linkedSetOf<String>().apply { addAll(input.missingFields) }

        if (input.constraints.network == NetworkProfile.OFFLINE) {
            input.candidates.forEach { excluded[it.routeId] = "network_offline" }
            return DeterministicDecision(
                decisionId = input.decisionId,
                recommendedRouteId = null,
                orderedRoutes = emptyList(),
                excludedReasons = excluded.toMap(),
                missingFields = detectedMissing.toSet(),
            )
        }

        for (candidate in input.candidates) {
            val normalizedProvider = candidate.providerId.lowercase()
            val rejection = when {
                normalizedProvider in RETIRED_PROVIDERS -> "retired_provider"
                candidate.isRetiredOrBlocked -> "retired_or_blocked"
                candidate.manuallyRejected -> "manual_rejection"
                !candidate.isHealthy -> "route_unhealthy"
                !candidate.isOriginalSource && !input.constraints.crossPlatformAllowedByVerifier ->
                    "cross_platform_verifier_unvalidated"
                !candidate.isOriginalSource && !candidate.hasValidVerification ->
                    "missing_valid_verification"
                else -> null
            }
            if (rejection != null) {
                excluded[candidate.routeId] = rejection
                continue
            }

            if (candidate.historicalSuccessRate == null) detectedMissing += "${candidate.routeId}:success_rate"
            if (candidate.expectedLatencyMs == null) detectedMissing += "${candidate.routeId}:latency_ms"
            if (candidate.declaredBitrateKbps == null) detectedMissing += "${candidate.routeId}:bitrate_kbps"

            val stabilityScore = candidate.historicalSuccessRate ?: 0.50
            val speedScore = candidate.expectedLatencyMs?.let { latency ->
                (1.0 - (latency / 4_000.0)).coerceIn(0.0, 1.0)
            } ?: 0.50
            val codecScore = effectiveQualityScore(candidate, input.constraints)
            val provenanceBonus = if (candidate.isOriginalSource) 0.05 else 0.0
            val constrainedPenalty = if (
                (input.constraints.lowBattery || input.constraints.lowMemory ||
                    input.constraints.network == NetworkProfile.CELLULAR_METERED_OR_SLOW) &&
                candidate.codecClass == EffectiveCodecClass.LOSSLESS &&
                !input.constraints.preferLossless
            ) {
                0.15
            } else {
                0.0
            }

            val total = (
                0.45 * stabilityScore +
                    0.30 * codecScore +
                    0.25 * speedScore +
                    provenanceBonus -
                    constrainedPenalty
                ).coerceIn(0.0, 1.1)

            val rationale = buildString {
                append("stability=").append(round3(stabilityScore))
                append(",quality=").append(round3(codecScore))
                append(",speed=").append(round3(speedScore))
                if (candidate.isOriginalSource) append(",original")
                if (constrainedPenalty > 0.0) append(",resource_penalty")
            }

            scored += RankedRouteDecision(
                routeId = candidate.routeId,
                providerId = candidate.providerId,
                score = total,
                rationale = rationale,
            )
        }

        val ordered = scored.sortedWith(
            compareByDescending<RankedRouteDecision> { it.score }
                .thenBy { decision -> input.candidates.first { it.routeId == decision.routeId }.rankHint }
                .thenBy { it.routeId },
        )

        return DeterministicDecision(
            decisionId = input.decisionId,
            recommendedRouteId = ordered.firstOrNull()?.routeId,
            orderedRoutes = ordered,
            excludedReasons = excluded.toMap(),
            missingFields = detectedMissing.toSet(),
        )
    }

    private fun effectiveQualityScore(
        candidate: RouteCandidateSnapshot,
        constraints: DecisionConstraints,
    ): Double {
        val baseCodec = candidate.codecClass.qualityWeight
        val bitrate = candidate.declaredBitrateKbps
        if (constraints.preferLossless && candidate.codecClass == EffectiveCodecClass.LOSSLESS) {
            return 1.0
        }
        val cap = constraints.maxBitrateKbps
        if (cap != null && bitrate != null && bitrate > cap) {
            // Respect user/network ceiling instead of rewarding excessive bitrate (D23).
            return (baseCodec * 0.65).coerceIn(0.0, 1.0)
        }
        val bitrateNorm = when {
            candidate.codecClass == EffectiveCodecClass.LOSSLESS -> 1.0
            bitrate == null -> 0.5
            bitrate >= 320 -> 0.95
            bitrate >= 256 -> 0.85
            bitrate >= 160 -> 0.72
            bitrate >= 128 -> 0.60
            else -> 0.40
        }
        // Effective codec weight takes priority over raw bitrate (D23).
        return (0.65 * baseCodec + 0.35 * bitrateNorm).coerceIn(0.0, 1.0)
    }

    private fun round3(value: Double): String = "%.3f".format(java.util.Locale.ROOT, value)
}
