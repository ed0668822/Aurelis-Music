// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

/** Separated TTL policy options for verified equivalences (7, 30, 90 days — D16). */
enum class VerificationTtlDays(val days: Long) {
    SHORT_7_DAYS(7L),
    MEDIUM_30_DAYS(30L),
    LONG_90_DAYS(90L);

    val millis: Long get() = days * 86_400_000L
}

/** Separated suspension durations after repeated technical failures (5, 30, 120 min — D25). */
enum class SuspensionStepMinutes(val minutes: Long) {
    FIRST_5_MIN(5L),
    SECOND_30_MIN(30L),
    THIRD_120_MIN(120L);

    val millis: Long get() = minutes * 60_000L
}

/** Granular health scope separating extractor, service, network, and operation (D26). */
data class ScopedRouteKey(
    val extractorId: String,
    val serviceId: String,
    val network: NetworkProfile,
    val operation: String,
)

data class TemporaryUrlEntry(
    val routeId: String,
    val expiresAtMs: Long,
)

/**
 * Persisted/cached equivalence record issued only by a validated local verifier.
 * Carries both edition IDs, verifier version, verdict, and expiry (D02, D15, D16).
 */
data class VerifiedEquivalenceEntry(
    val trackId: String,
    val providerId: String,
    val sourceEditionId: String,
    val candidateEditionId: String,
    val verifierVersion: String?,
    val passedMetadataAndAcoustic: Boolean,
    val passedVocalCheck: Boolean,
    val expiresAtMs: Long,
    val revoked: Boolean = false,
) {
    fun isValidFor(sourceEditionId: String, nowMs: Long): Boolean =
        !revoked &&
            verifierVersion != null &&
            verifierVersion.isNotBlank() &&
            passedMetadataAndAcoustic &&
            passedVocalCheck &&
            this.sourceEditionId == sourceEditionId &&
            candidateEditionId.isNotBlank() &&
            nowMs < expiresAtMs
}

data class ManualRejectionKey(
    val trackId: String,
    val providerId: String,
)

/**
 * Strictly separated cache keeping temporary URLs, verified equivalences, and
 * manual rejections independent from listening statistics / Replay (D10, D14, D16).
 */
class SeparatedVerificationCache {
    private val temporaryUrls = LinkedHashMap<String, TemporaryUrlEntry>()
    private val equivalences = LinkedHashMap<Pair<String, String>, VerifiedEquivalenceEntry>()
    private val manualRejections = LinkedHashSet<ManualRejectionKey>()

    @Synchronized
    fun putTemporaryUrl(trackId: String, entry: TemporaryUrlEntry) {
        temporaryUrls[trackId] = entry
    }

    @Synchronized
    fun getTemporaryUrl(trackId: String, nowMs: Long): TemporaryUrlEntry? {
        val entry = temporaryUrls[trackId] ?: return null
        if (nowMs >= entry.expiresAtMs) {
            temporaryUrls.remove(trackId)
            return null
        }
        return entry
    }

    @Synchronized
    fun putEquivalence(entry: VerifiedEquivalenceEntry): Boolean {
        // Drop legacy/unverified entries lacking verifier version or passing evidence.
        if (entry.verifierVersion.isNullOrBlank() ||
            !entry.passedMetadataAndAcoustic ||
            !entry.passedVocalCheck ||
            entry.revoked
        ) {
            return false
        }
        equivalences[entry.trackId to entry.providerId] = entry
        return true
    }

    @Synchronized
    fun revokeEquivalence(trackId: String, providerId: String) {
        val key = trackId to providerId
        val existing = equivalences[key] ?: return
        equivalences[key] = existing.copy(revoked = true)
    }

    @Synchronized
    fun recordManualRejection(trackId: String, providerId: String) {
        manualRejections += ManualRejectionKey(trackId, providerId)
    }

    @Synchronized
    fun clearManualRejectionForManualRetry(trackId: String, providerId: String) {
        manualRejections.remove(ManualRejectionKey(trackId, providerId))
        // D14: manual retry requires a fresh verification.
        equivalences.remove(trackId to providerId)
    }

    @Synchronized
    fun isManuallyRejected(trackId: String, providerId: String): Boolean =
        ManualRejectionKey(trackId, providerId) in manualRejections

    @Synchronized
    fun findValidEquivalence(
        trackId: String,
        sourceEditionId: String,
        nowMs: Long,
    ): VerifiedEquivalenceEntry? {
        val iterator = equivalences.entries.iterator()
        while (iterator.hasNext()) {
            val (_, entry) = iterator.next()
            if (entry.trackId != trackId) continue
            if (isManuallyRejected(trackId, entry.providerId)) continue
            if (!entry.isValidFor(sourceEditionId, nowMs)) {
                // Invalidate expired, revoked, or edition-mismatched records.
                if (nowMs >= entry.expiresAtMs || entry.revoked || entry.sourceEditionId != sourceEditionId) {
                    iterator.remove()
                }
                continue
            }
            return entry
        }
        return null
    }
}

/**
 * Progressive suspension schedule (5 -> 30 -> 120 minutes) scoped separately
 * by extractor, service, network, and operation (D25, D26).
 */
class RouteSuspensionSchedule(
    private val repeatedFailureThreshold: Int = 3,
) {
    private data class State(
        var consecutiveFailures: Int = 0,
        var suspensionLevel: Int = 0,
        var suspendedUntilMs: Long = 0L,
    )

    private val states = LinkedHashMap<ScopedRouteKey, State>()
    private val steps = SuspensionStepMinutes.entries

    @Synchronized
    fun canAttempt(key: ScopedRouteKey, nowMs: Long): Boolean {
        val state = states[key] ?: return true
        return nowMs >= state.suspendedUntilMs
    }

    @Synchronized
    fun recordFailure(key: ScopedRouteKey, nowMs: Long): Long? {
        val state = states.getOrPut(key) { State() }
        state.consecutiveFailures++
        if (state.consecutiveFailures < repeatedFailureThreshold) return null
        val step = steps[state.suspensionLevel.coerceAtMost(steps.lastIndex)]
        state.suspendedUntilMs = nowMs + step.millis
        state.suspensionLevel = (state.suspensionLevel + 1).coerceAtMost(steps.lastIndex)
        state.consecutiveFailures = 0
        return state.suspendedUntilMs
    }

    @Synchronized
    fun recordSuccess(key: ScopedRouteKey) {
        val state = states[key] ?: return
        state.consecutiveFailures = 0
        state.suspensionLevel = 0
        state.suspendedUntilMs = 0L
    }

    @Synchronized
    fun suspendedUntil(key: ScopedRouteKey): Long? =
        states[key]?.suspendedUntilMs?.takeIf { it > 0L }
}
