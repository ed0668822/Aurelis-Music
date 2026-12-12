// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.playback.smart.Aui2AudioPcmBridge
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Aui2AudioPcmBridgeTest {

    @Test
    fun resampleLinearProducesFiniteBoundedSamplesForWhisperAndBasicPitch() {
        val inputRate = 44_100.0
        val input = FloatArray(44_100) { i ->
            (sin(2.0 * PI * 440.0 * i / inputRate) * 0.5).toFloat()
        }

        val whisper16k = Aui2AudioPcmBridge.resampleLinear(
            samples = input,
            fromRate = inputRate,
            toRate = Aui2AudioPcmBridge.WHISPER_SAMPLE_RATE,
        )
        assertEquals(16_000, whisper16k.size)
        assertTrue(whisper16k.all { it.isFinite() && it in -1f..1f })

        val pitch22k = Aui2AudioPcmBridge.resampleLinear(
            samples = input,
            fromRate = inputRate,
            toRate = Aui2AudioPcmBridge.BASIC_PITCH_SAMPLE_RATE,
        )
        assertEquals(22_050, pitch22k.size)
        assertTrue(pitch22k.all { it.isFinite() && it in -1f..1f })
    }

    @Test
    fun resampleLinearHandlesEmptyAndInvalidInputsSafely() {
        assertEquals(0, Aui2AudioPcmBridge.resampleLinear(FloatArray(0), 44_100.0, 16_000).size)
        assertEquals(0, Aui2AudioPcmBridge.resampleLinear(FloatArray(10), 0.0, 16_000).size)
        assertEquals(0, Aui2AudioPcmBridge.resampleLinear(FloatArray(10), 44_100.0, 0).size)
    }
}
