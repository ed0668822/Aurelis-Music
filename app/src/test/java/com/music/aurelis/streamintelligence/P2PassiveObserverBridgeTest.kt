// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import com.music.aurelis.streamintelligence.android.V21FeatureFlagSnapshot
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import com.music.aurelis.streamintelligence.android.V21PassiveObserverBridge
import com.music.aurelis.streamintelligence.v21.ActualExecutionOutcome
import com.music.aurelis.streamintelligence.v21.DecisionConstraints
import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.NetworkProfile
import com.music.aurelis.streamintelligence.v21.RouteCandidateSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P2PassiveObserverBridgeTest {

    @After
    fun tearDown() {
        V21FeatureFlags.disableAll()
        V21PassiveObserverBridge.reset()
    }

    private fun sampleSnapshot() = DecisionInputSnapshot(
        decisionId = "bridge-1",
        decidedAtMs = 100L,
        candidates = listOf(
            RouteCandidateSnapshot(
                routeId = "yt-primary",
                providerId = "youtube",
                isOriginalSource = true,
                historicalSuccessRate = 0.9,
                expectedLatencyMs = 400,
            ),
        ),
        constraints = DecisionConstraints(network = NetworkProfile.WIFI_UNMETERED),
    )

    @Test
    fun `bridge is completely inactive while P2 observer flag is off`() {
        V21FeatureFlags.disableAll()
        assertNull(V21PassiveObserverBridge.observeDecisionIfEnabled(sampleSnapshot()))
        assertNull(
            V21PassiveObserverBridge.recordOutcomeIfEnabled(
                ActualExecutionOutcome("bridge-1", "yt-primary", true),
            ),
        )
        assertTrue(V21PassiveObserverBridge.snapshotRecords().isEmpty())
        assertEquals(0L, V21PassiveObserverBridge.ownNetworkRequests)
        assertEquals(0L, V21PassiveObserverBridge.ownNetworkBytes)
    }

    @Test
    fun `bridge records passively with zero network cost when enabled`() {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p2PassiveObserver = true))
        val decision = V21PassiveObserverBridge.observeDecisionIfEnabled(sampleSnapshot())
        assertNotNull(decision)
        val record = V21PassiveObserverBridge.recordOutcomeIfEnabled(
            ActualExecutionOutcome("bridge-1", "yt-primary", true),
        )
        assertNotNull(record)
        assertEquals(1, V21PassiveObserverBridge.snapshotRecords().size)
        assertEquals(0L, V21PassiveObserverBridge.ownNetworkRequests)
        assertEquals(0L, V21PassiveObserverBridge.ownNetworkBytes)
    }
}
