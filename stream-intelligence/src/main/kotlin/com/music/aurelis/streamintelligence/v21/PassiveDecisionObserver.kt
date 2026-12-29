// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

/**
 * Execution outcome observed strictly *after* the legacy selector finished.
 * Kept separate from [DecisionInputSnapshot] so future outcomes cannot leak
 * into candidate ordering.
 */
data class ActualExecutionOutcome(
    val decisionId: String,
    val selectedRouteId: String?,
    val succeeded: Boolean,
    val firstAudioMs: Int? = null,
    val failureCategory: String? = null,
)

enum class ExecutionVerdict {
    MATCH_SUCCEEDED,
    MATCH_FAILED,
    DISAGREEMENT_EXECUTED_ROUTE_SUCCEEDED,
    DISAGREEMENT_EXECUTED_ROUTE_FAILED,
    NO_RECOMMENDATION,
    /** Route recommended by the deterministic selector was never executed in playback. */
    UNKNOWN,
}

data class PassiveObservationRecord(
    val decisionId: String,
    val legacySelectedRouteId: String?,
    val deterministicRecommendedRouteId: String?,
    val agreed: Boolean,
    val recommendedRouteVerdict: ExecutionVerdict,
    val missingFields: Set<String>,
    val evaluationNanos: Long,
    val ownNetworkRequests: Long = 0L,
    val ownNetworkBytes: Long = 0L,
)

/**
 * Bounded, in-memory passive observer for V2.1 P2 (D34, D47).
 *
 * Architecturally incapable of making network calls, probes, downloads,
 * preloads, acoustic checks, retries, or mutating queue, cache, priorities,
 * statistics, or provider health.
 */
class PassiveDecisionObserver(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val nanoClock: () -> Long = System::nanoTime,
) {
    init {
        require(maxEntries in 1..10_000) { "maxEntries must be within 1..10_000" }
    }

    private data class PendingDecision(
        val snapshot: DecisionInputSnapshot,
        val decision: DeterministicDecision,
        val evaluationNanos: Long,
    )

    private val pending = LinkedHashMap<String, PendingDecision>()
    private val completed = ArrayDeque<PassiveObservationRecord>()

    /** Explicitly tracks observer-originated network activity; always 0. */
    val ownNetworkRequests: Long get() = 0L
    val ownNetworkBytes: Long get() = 0L

    @Synchronized
    fun observeDecision(snapshot: DecisionInputSnapshot): DeterministicDecision {
        // Defensive copy ensures the observer never shares mutable references with callers.
        val frozen = snapshot.defensiveCopy()
        val started = nanoClock()
        val decision = DeterministicRouteSelector.select(frozen)
        val elapsed = (nanoClock() - started).coerceAtLeast(0L)
        if (pending.size >= maxEntries) {
            val oldest = pending.entries.firstOrNull()?.key
            if (oldest != null) pending.remove(oldest)
        }
        pending[frozen.decisionId] = PendingDecision(frozen, decision, elapsed)
        return decision
    }

    @Synchronized
    fun recordOutcome(outcome: ActualExecutionOutcome): PassiveObservationRecord? {
        val entry = pending.remove(outcome.decisionId) ?: return null
        val recommended = entry.decision.recommendedRouteId
        val legacy = outcome.selectedRouteId
        val agreed = recommended == legacy

        val verdict = when {
            recommended == null -> ExecutionVerdict.NO_RECOMMENDATION
            recommended != legacy -> ExecutionVerdict.UNKNOWN
            outcome.succeeded -> ExecutionVerdict.MATCH_SUCCEEDED
            else -> ExecutionVerdict.MATCH_FAILED
        }

        val record = PassiveObservationRecord(
            decisionId = entry.snapshot.decisionId,
            legacySelectedRouteId = legacy,
            deterministicRecommendedRouteId = recommended,
            agreed = agreed,
            recommendedRouteVerdict = verdict,
            missingFields = entry.decision.missingFields,
            evaluationNanos = entry.evaluationNanos,
            ownNetworkRequests = 0L,
            ownNetworkBytes = 0L,
        )
        if (completed.size >= maxEntries) completed.removeFirst()
        completed.addLast(record)
        return record
    }

    @Synchronized
    fun records(): List<PassiveObservationRecord> = completed.toList()

    @Synchronized
    fun agreementCount(): Int = completed.count { it.agreed }

    @Synchronized
    fun disagreementCount(): Int = completed.count { !it.agreed }

    @Synchronized
    fun unknownRecommendedOutcomeCount(): Int =
        completed.count { it.recommendedRouteVerdict == ExecutionVerdict.UNKNOWN }

    @Synchronized
    fun clear() {
        pending.clear()
        completed.clear()
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 256
    }
}
