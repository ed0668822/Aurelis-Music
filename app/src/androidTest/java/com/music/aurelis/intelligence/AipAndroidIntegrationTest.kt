// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.fusion.Evidence
import com.music.aurelis.fusion.Task
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AipAndroidIntegrationTest {
    @Test
    fun usesTheVerifiedPackageAndRunsEqWithoutTakingOverPlayback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val verified = checkNotNull(AndroidFusionCore.refresh(context, verifyAgain = true).verifiedRoot) {
            "Bundled AIP installation failed; see AurelisAip logcat"
        }
        assertEquals(verified, AndroidFusionCore.refresh(context).verifiedRoot)
        val layout = listOf("beat/beat.onnx", "yamnet/yamnet.onnx", "pitch/nmp.onnx", "musicnn/musicnn.onnx",
            "whisper/encoder.onnx", "whisper/decoder.onnx", "ced/ced.onnx", "ranker/ranker.onnx",
            "fusion/fusion.onnx", "eq/eq.onnx")
        assertTrue(layout.all { verified.resolve(it).toFile().isFile })
        assertTrue(ApprovedRankingStore.file(context).isFile)
        AndroidFusionCore.playback(context, false)
        val rate = 16_000
        val pcm = FloatArray(rate) { (0.2 * sin(2 * PI * 440 * it / rate)).toFloat() }
        val eq = AndroidFusionCore.analyze(context, pcm, rate, Task.EQ) as Evidence.Equalization
        assertEquals("Aurelis Neural EQ FP32", eq.method)
        assertTrue(eq.gainsDb.size == 7 && eq.gainsDb.all { it.isFinite() && it in -6.0..6.0 })
        assertTrue(eq.preampDb <= 0.0)
        assertTrue(AndroidFusionCore.residentParameters() >= 503_303L)
        AndroidFusionCore.playback(context, true)
        assertEquals(null, AndroidFusionCore.analyze(context, pcm, rate, Task.EQ))
        assertFalse(verified.resolve("configuration.json").toFile().readText()
            .contains(Regex("\"neural_ranking_enabled\"\\s*:\\s*true")))
    }
}
