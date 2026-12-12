// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.intelligence.model.BalancedMusicRanker
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AipAndroidIntegrationTest {
    @Test
    fun bundledAui2CatalogAndRankerProbeWorkOffline() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalogState = Aui2RuntimeState.refresh(context, verifyAgain = true)
        assertTrue("AUI 2.0 specialists must verify offline", catalogState.verifiedCurrent)
        assertTrue(catalogState.rankerFile?.isFile == true)
        assertTrue(catalogState.encoderFile?.isFile == true)
        assertEquals(Aui2ModelCatalog.RANKER_SHA256, BalancedMusicRanker.SHA256)

        Aui2RuntimeState.checkOnnx()
        assertFalse(Aui2RuntimeState.onnxState.value.version.isNullOrBlank())

        Aui2RuntimeState.onPlaybackChanged(urgent = false)
        try {
            assertTrue("AUI 2.0 ranker diagnostic must pass", Aui2RuntimeState.runDiagnostic(context))
            assertTrue(Aui2RuntimeState.onnxState.value.sessionReady)
            assertNull(Aui2RuntimeState.onnxState.value.initializationFailure)
            assertNull(Aui2RuntimeState.onnxState.value.inferenceFailure)
            assertTrue((Aui2RuntimeState.latencyMs.value ?: 0.0) > 0.0)
            assertFalse(Aui2RuntimeState.isProcessing.value)

            Aui2RuntimeState.onPlaybackChanged(urgent = true)
            assertFalse("Probes must defer during urgent playback", Aui2RuntimeState.runReadinessProbe(context))
            assertEquals(Aui2RuntimeState.Deferred.PLAYBACK, Aui2RuntimeState.onnxState.value.deferred)
        } finally {
            Aui2RuntimeState.onPlaybackChanged(urgent = false)
        }

        ApprovedRankingStore.refresh(context)
        assertTrue(ApprovedRankingStore.verifiedInstallation.value)
    }
}
