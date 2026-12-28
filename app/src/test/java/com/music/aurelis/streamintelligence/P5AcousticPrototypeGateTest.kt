// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence

import com.music.aurelis.streamintelligence.android.V21AcousticPrototypeGate
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import com.music.aurelis.streamintelligence.v21.acoustic.PcmBuffer
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class P5AcousticPrototypeGateTest {

    @After
    fun tearDown() {
        V21FeatureFlags.disableAll()
    }

    @Test
    fun `acoustic prototype gate defaults to off and blocks live cross-platform switches`() {
        assertFalse(V21FeatureFlags.isP5AcousticPrototypeEnabled())
        assertFalse(V21AcousticPrototypeGate.isLiveCrossPlatformSwitchAllowed())
        val empty = PcmBuffer(16_000, FloatArray(0))
        assertNull(
            V21AcousticPrototypeGate.verifyIsolatedIfEnabled(
                trackId = "t",
                providerId = "sim",
                sourceEditionId = "e1",
                candidateEditionId = "e2",
                metadataPassed = true,
                original = empty,
                candidate = empty,
                nowMs = 0L,
            ),
        )
    }
}
