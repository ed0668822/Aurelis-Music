// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import com.music.aurelis.streamintelligence.v21.ActualExecutionOutcome
import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.DeterministicDecision
import com.music.aurelis.streamintelligence.v21.PassiveDecisionObserver
import com.music.aurelis.streamintelligence.v21.PassiveObservationRecord

/**
 * Default-off bridge for the V2.1 P2 passive observer.
 *
 * While [V21FeatureFlags.isP2PassiveObserverEnabled] is `false` (default),
 * every method returns immediately with zero allocations or side effects.
 * Even when enabled in controlled testing, the legacy selector retains full
 * control and this bridge performs exactly 0 network requests and 0 mutations
 * to queue, cache, priorities, statistics, or provider health.
 */
internal object V21PassiveObserverBridge {
    private val observer = PassiveDecisionObserver()

    val ownNetworkRequests: Long get() = observer.ownNetworkRequests
    val ownNetworkBytes: Long get() = observer.ownNetworkBytes

    fun observeDecisionIfEnabled(snapshot: DecisionInputSnapshot): DeterministicDecision? {
        if (!V21FeatureFlags.isP2PassiveObserverEnabled()) return null
        return observer.observeDecision(snapshot)
    }

    fun recordOutcomeIfEnabled(outcome: ActualExecutionOutcome): PassiveObservationRecord? {
        if (!V21FeatureFlags.isP2PassiveObserverEnabled()) return null
        return observer.recordOutcome(outcome)
    }

    fun snapshotRecords(): List<PassiveObservationRecord> = observer.records()

    fun reset() {
        observer.clear()
    }
}
