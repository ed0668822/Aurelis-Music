// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import com.music.aurelis.streamintelligence.android.V21FeatureFlagSnapshot
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import com.music.aurelis.streamintelligence.android.V21LocalLearningBridge
import com.music.aurelis.streamintelligence.v21.DecisionConstraints
import com.music.aurelis.streamintelligence.v21.DecisionInputSnapshot
import com.music.aurelis.streamintelligence.v21.NetworkProfile
import com.music.aurelis.streamintelligence.v21.RouteCandidateSnapshot
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P6LocalLearningBridgeTest {

    @After
    fun tearDown() {
        V21LocalLearningBridge.revertToFixedRules()
    }

    @Test
    fun `local learning bridge stays off by default and reverts cleanly`() {
        assertFalse(V21FeatureFlags.isP6LocalLearningEnabled())
        val input = DecisionInputSnapshot(
            decisionId = "d1",
            decidedAtMs = 1L,
            candidates = listOf(
                RouteCandidateSnapshot("yt-1", "youtube", isOriginalSource = true),
                RouteCandidateSnapshot("yt-2", "youtube", isOriginalSource = true),
            ),
            constraints = DecisionConstraints(network = NetworkProfile.WIFI_UNMETERED),
        )
        val decision = V21LocalLearningBridge.rankIfEnabled(input)
        assertFalse(decision.usedLocalLearning)

        V21FeatureFlags.update(V21FeatureFlagSnapshot(p6LocalLearning = true))
        assertTrue(V21FeatureFlags.isP6LocalLearningEnabled())
        V21LocalLearningBridge.revertToFixedRules()
        assertFalse(V21FeatureFlags.isP6LocalLearningEnabled())
    }
}
