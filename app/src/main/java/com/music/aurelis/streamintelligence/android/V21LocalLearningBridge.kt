// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.DeterministicRouteSelector
import com.music.aurelis.streamintelligence.v21.NetworkProfile
import com.music.aurelis.streamintelligence.v21.learning.LocalLearningDecision
import com.music.aurelis.streamintelligence.v21.learning.LocalRouteLearner

/**
 * Default-off Android bridge for strictly local V2.1 P6 route learning.
 *
 * Remote telemetry is explicitly excluded from V2.1 authorization: no network
 * calls, no endpoints, no remote counters, and no persistent user identifiers.
 */
internal object V21LocalLearningBridge {
    private val learner = LocalRouteLearner()

    fun rankIfEnabled(input: DecisionInputSnapshot): LocalLearningDecision {
        val base = DeterministicRouteSelector.select(input)
        return learner.rankPermitted(
            input = input,
            enabled = V21FeatureFlags.isP6LocalLearningEnabled(),
            baseDecision = base,
        )
    }

    fun recordLocalOutcomeIfEnabled(
        routeId: String,
        network: NetworkProfile,
        succeeded: Boolean,
        latencyMs: Long,
    ) {
        if (!V21FeatureFlags.isP6LocalLearningEnabled()) return
        learner.recordLocalOutcome(routeId, network, succeeded, latencyMs)
    }

    /** Immediately reverts P6 back to P2 fixed rules and clears local learning state. */
    fun revertToFixedRules() {
        V21FeatureFlags.update(V21FeatureFlags.snapshot().copy(p6LocalLearning = false))
        learner.reset()
    }
}
