// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import com.music.aurelis.streamintelligence.android.ActiveSelectorMode
import com.music.aurelis.streamintelligence.android.V21FeatureFlagSnapshot
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import com.music.aurelis.streamintelligence.android.V21SelectorCutoverController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class P7RollbackControllerTest {

    @After
    fun tearDown() {
        V21SelectorCutoverController.rollbackToLegacy()
    }

    @Test
    fun `default selector remains LEGACY and cutover is not performed`() {
        assertEquals(ActiveSelectorMode.LEGACY, V21SelectorCutoverController.currentMode())
        assertFalse(V21SelectorCutoverController.canRetireLegacySelector())
        assertTrue(V21FeatureFlags.snapshot().allDisabled)
    }

    @Test
    fun `rollbackToLegacy resets every V21 flag back to false`() {
        V21FeatureFlags.update(
            V21FeatureFlagSnapshot(
                p0DiagnosticCapture = true,
                p1StrictMetadataIdentity = true,
                p2DeterministicSelector = true,
                p2PassiveObserver = true,
                p3RecoveryPilot = true,
                p5AcousticPrototype = true,
                p6LocalLearning = true,
                p7DualSelectorRollbackReady = true,
            ),
        )
        assertFalse(V21FeatureFlags.snapshot().allDisabled)

        V21SelectorCutoverController.rollbackToLegacy()

        assertEquals(ActiveSelectorMode.LEGACY, V21SelectorCutoverController.currentMode())
        assertFalse(V21SelectorCutoverController.canRetireLegacySelector())
        assertTrue(V21FeatureFlags.snapshot().allDisabled)
    }
}
