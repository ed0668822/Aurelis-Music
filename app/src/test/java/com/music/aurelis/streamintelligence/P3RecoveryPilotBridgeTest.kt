// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import com.music.aurelis.streamintelligence.android.V21FeatureFlagSnapshot
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import com.music.aurelis.streamintelligence.android.V21RecoveryPilotBridge
import com.music.aurelis.streamintelligence.v21.NetworkProfile
import com.music.aurelis.streamintelligence.v21.RecoveryAttemptContext
import com.music.aurelis.streamintelligence.v21.RecoveryOutcomeKind
import com.music.aurelis.streamintelligence.v21.VerificationTtlDays
import com.music.aurelis.streamintelligence.v21.VerifiedEquivalenceEntry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class P3RecoveryPilotBridgeTest {

    @After
    fun tearDown() {
        V21FeatureFlags.disableAll()
    }

    @Test
    fun `bridge stays off by default and hard-blocks cross-platform switches`() {
        assertFalse(V21RecoveryPilotBridge.isCrossPlatformSwitchEnabled())
        assertNull(
            V21RecoveryPilotBridge.planIfEnabled(
                RecoveryAttemptContext(
                    trackId = "t-1",
                    sourceEditionId = "ed-1",
                    positionMs = 10_000L,
                    network = NetworkProfile.WIFI_UNMETERED,
                    originalWorking = false,
                    innerTubeXFailed = true,
                    newPipeSameIdAvailable = false,
                    crossPlatformVerifierValidated = true,
                    nowMs = 1_000L,
                ),
            ),
        )

        V21FeatureFlags.update(V21FeatureFlagSnapshot(p3RecoveryPilot = true))
        V21RecoveryPilotBridge.cache().putEquivalence(
            VerifiedEquivalenceEntry(
                trackId = "t-1",
                providerId = "sim",
                sourceEditionId = "ed-1",
                candidateEditionId = "ed-2",
                verifierVersion = "v1",
                passedMetadataAndAcoustic = true,
                passedVocalCheck = true,
                expiresAtMs = 1_000L + VerificationTtlDays.MEDIUM_30_DAYS.millis,
            ),
        )
        // Even if caller passes crossPlatformVerifierValidated=true, bridge enforces false.
        val plan = V21RecoveryPilotBridge.planIfEnabled(
            RecoveryAttemptContext(
                trackId = "t-1",
                sourceEditionId = "ed-1",
                positionMs = 10_000L,
                network = NetworkProfile.WIFI_UNMETERED,
                originalWorking = false,
                innerTubeXFailed = true,
                newPipeSameIdAvailable = false,
                crossPlatformVerifierValidated = true,
                nowMs = 1_000L,
            ),
        )
        assertNotNull(plan)
        assertEquals(RecoveryOutcomeKind.NO_VERIFIED_ALTERNATIVE, plan!!.kind)
    }
}
