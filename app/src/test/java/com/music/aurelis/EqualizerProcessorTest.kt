// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.music.aurelis.playback.EqualizerProcessor
import com.music.aurelis.playback.audio.AudioBlock
import com.music.aurelis.playback.equalizer.MornyeEqualizerFilter
import com.music.aurelis.playback.equalizer.MornyeEqualizerPreset
import com.music.aurelis.playback.equalizer.MornyeEqualizerSettings
import com.music.aurelis.playback.equalizer.MornyeFilterType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Acoustic & DSP verification of [EqualizerProcessor] powered by the unified Mornye engine.
 */
class EqualizerProcessorTest {

    @Test
    fun `graphic 5, 10, 15, and 31 band centers boost and cut accurately`() {
        for (bandCount in MornyeEqualizerSettings.BAND_COUNTS) {
            val freqs = MornyeEqualizerSettings.frequenciesOf(bandCount)
            val testIndices = listOf(0, bandCount / 2, bandCount - 1).distinct()
            for (idx in testIndices) {
                val hz = freqs[idx]
                if (hz >= 16000.0) continue // close to Nyquist at 44.1 kHz
                val boostGains = MutableList(bandCount) { 0.0 }.apply { this[idx] = 6.0 }
                val boostGain = measureFloat(
                    MornyeEqualizerSettings(
                        enabled = true,
                        gains = boostGains,
                        autoHeadroom = false,
                        limiter = false,
                    ),
                    hz,
                )
                assertEquals("bandCount=$bandCount idx=$idx (+6 dB @ $hz Hz)", 6.0, boostGain, 0.65)

                val cutGains = MutableList(bandCount) { 0.0 }.apply { this[idx] = -6.0 }
                val cutGain = measureFloat(
                    MornyeEqualizerSettings(
                        enabled = true,
                        gains = cutGains,
                        autoHeadroom = false,
                        limiter = false,
                    ),
                    hz,
                )
                assertEquals("bandCount=$bandCount idx=$idx (-6 dB @ $hz Hz)", -6.0, cutGain, 0.65)
            }
        }
    }

    @Test
    fun `parametric peak, low shelf, and high shelf match expected frequency response`() {
        val peak = MornyeEqualizerSettings(
            enabled = true,
            parametric = true,
            filters = listOf(MornyeEqualizerFilter(MornyeFilterType.PEAK, 1000.0, 6.0, 2.0)),
            autoHeadroom = false,
            limiter = false,
        )
        assertEquals(6.0, measureFloat(peak, 1000.0), 0.3)
        assertEquals(0.0, measureFloat(peak, 100.0), 0.3)

        val lowShelf = MornyeEqualizerSettings(
            enabled = true,
            parametric = true,
            filters = listOf(MornyeEqualizerFilter(MornyeFilterType.LOW_SHELF, 200.0, 6.0, 0.707)),
            autoHeadroom = false,
            limiter = false,
        )
        assertEquals(6.0, measureFloat(lowShelf, 40.0), 0.5)
        assertEquals(3.0, measureFloat(lowShelf, 200.0), 0.5)
        assertEquals(0.0, measureFloat(lowShelf, 4000.0), 0.3)

        val highShelf = MornyeEqualizerSettings(
            enabled = true,
            parametric = true,
            filters = listOf(MornyeEqualizerFilter(MornyeFilterType.HIGH_SHELF, 4000.0, -6.0, 0.707)),
            autoHeadroom = false,
            limiter = false,
        )
        assertEquals(0.0, measureFloat(highShelf, 200.0), 0.3)
        assertEquals(-3.0, measureFloat(highShelf, 4000.0), 0.5)
        assertEquals(-6.0, measureFloat(highShelf, 12000.0), 0.7)
    }

    @Test
    fun `bass and treble tone controls shape extremes while preserving 1 kHz vocals`() {
        val settings = MornyeEqualizerSettings(
            enabled = true,
            bass = 6.0,
            treble = 6.0,
            autoHeadroom = false,
            limiter = false,
        )
        val low = measureFloat(settings, 62.5)
        val vocal = measureFloat(settings, 1000.0)
        val high = measureFloat(settings, 8000.0)
        assertTrue("bass should lift 62.5 Hz (was $low dB)", low > 4.0)
        assertTrue("treble should lift 8 kHz (was $high dB)", high > 4.0)
        assertTrue("1 kHz vocal band must remain near 0 dB (was $vocal dB)", abs(vocal) < 1.5)
    }

    @Test
    fun `balance silences opposite channel at hard left and hard right`() {
        val leftOnly = EqualizerProcessor()
        leftOnly.setSettings(
            MornyeEqualizerSettings(enabled = true, balance = -1.0, autoHeadroom = false, limiter = false),
        )
        val out = runPcm16(leftOnly, stereoTonePcm16(1000.0))
        val maxLeft = (0 until out.size step 2).maxOf { abs(out[it].toInt()) }
        val maxRight = (1 until out.size step 2).maxOf { abs(out[it].toInt()) }
        assertEquals("hard left mutes right channel", 0, maxRight)
        assertTrue("hard left preserves left channel ($maxLeft)", maxLeft > 7000)
    }

    @Test
    fun `peak limiter keeps heavy boost below minus half dBFS ceiling without clipping`() {
        val processor = EqualizerProcessor()
        processor.configure(SAMPLE_RATE, 2)
        processor.setSettings(
            MornyeEqualizerSettings(
                enabled = true,
                gains = List(10) { 12.0 },
                preamp = 6.0,
                autoHeadroom = false,
                limiter = true,
            ),
        )
        val frames = 4096
        val block = AudioBlock(2, frames)
        for (f in 0 until frames) {
            val s = (0.75 * sin(2.0 * PI * 400.0 * f / SAMPLE_RATE)).toFloat()
            block.samples[f * 2] = s
            block.samples[f * 2 + 1] = s
        }
        block.reset(frames)
        processor.process(block)
        val peak = block.samples.maxOf { abs(it) }
        assertTrue(
            "limiter must keep peak <= ${MornyeEqualizerSettings.PEAK_CEILING} (was $peak)",
            peak <= MornyeEqualizerSettings.PEAK_CEILING.toFloat() + 1e-4f,
        )
    }

    @Test
    fun `compressor reduces dynamic level above threshold`() {
        val processor = EqualizerProcessor()
        processor.configure(SAMPLE_RATE, 2)
        processor.setSettings(
            MornyeEqualizerSettings(
                enabled = true,
                compressor = true,
                threshold = -20.0,
                ratio = 6.0,
                attack = 1.0,
                release = 50.0,
                autoHeadroom = false,
                limiter = false,
            ),
        )
        val frames = 8192
        val block = AudioBlock(2, frames)
        val amp = 0.5f // -6 dBFS, 14 dB above -20 dB threshold
        for (f in 0 until frames) {
            val s = (amp * sin(2.0 * PI * 1000.0 * f / SAMPLE_RATE)).toFloat()
            block.samples[f * 2] = s
            block.samples[f * 2 + 1] = s
        }
        block.reset(frames)
        processor.process(block)
        var steadyPeak = 0f
        for (f in 4096 until frames) {
            val a = abs(block.samples[f * 2])
            if (a > steadyPeak) steadyPeak = a
        }
        assertTrue("compressor must attenuate signal above threshold (was $steadyPeak vs $amp)", steadyPeak < amp * 0.65f)
    }

    @Test
    fun `disabled equalizer is 100 percent transparent and mid-stream disable settles back to exact passthrough`() {
        val processor = EqualizerProcessor()
        processor.configure(SAMPLE_RATE, 2)
        processor.setSettings(MornyeEqualizerSettings(enabled = false, gains = MornyeEqualizerPreset.builtIn[4].settings.gains))

        val frames = 1024
        val original = FloatArray(frames * 2) { i -> (0.25 * sin(2.0 * PI * 1000.0 * (i / 2) / SAMPLE_RATE)).toFloat() }
        val block = AudioBlock(2, frames)
        original.copyInto(block.samples)
        block.reset(frames)
        processor.process(block)
        assertFalse(processor.isShaping)
        for (i in original.indices) {
            assertEquals(original[i], block.samples[i], 0.0f)
        }

        // Enable mid-stream, process, then disable and verify exact passthrough once 5ms ramp finishes.
        processor.setSettings(MornyeEqualizerSettings(enabled = true, gains = MornyeEqualizerPreset.builtIn[1].settings.gains))
        processor.process(block)
        assertTrue(processor.isShaping)

        processor.setSettings(MornyeEqualizerSettings(enabled = false))
        // Process 2 blocks (> 5 ms ramp) so ramp settles to 0
        repeat(2) {
            original.copyInto(block.samples)
            block.reset(frames)
            processor.process(block)
        }
        original.copyInto(block.samples)
        block.reset(frames)
        processor.process(block)
        assertFalse("after ramp settles, isShaping must be false", processor.isShaping)
        for (i in original.indices) {
            assertEquals("post-disable passthrough must be bit-exact", original[i], block.samples[i], 0.0f)
        }
    }

    private fun measureFloat(settings: MornyeEqualizerSettings, hz: Double): Double {
        val processor = EqualizerProcessor()
        processor.configure(SAMPLE_RATE, 2)
        processor.setSettings(settings)
        val frames = 16384
        val block = AudioBlock(2, frames)
        val amp = 0.25
        for (f in 0 until frames) {
            val s = (amp * sin(2.0 * PI * hz * f / SAMPLE_RATE)).toFloat()
            block.samples[f * 2] = s
            block.samples[f * 2 + 1] = s
        }
        block.reset(frames)
        processor.process(block)

        // Correlate second half (steady state) at hz
        val start = frames / 2
        val n = frames - start
        var cosSum = 0.0
        var sinSum = 0.0
        for (f in start until frames) {
            val s = block.samples[f * 2].toDouble()
            val phase = 2.0 * PI * hz * f / SAMPLE_RATE
            cosSum += s * cos(phase)
            sinSum += s * sin(phase)
        }
        val measuredAmp = 2.0 * sqrt(cosSum * cosSum + sinSum * sinSum) / n
        return 20.0 * log10(measuredAmp / amp)
    }

    private fun stereoTonePcm16(hz: Double, frames: Int = 4096): ShortArray {
        val out = ShortArray(frames * 2)
        for (f in 0 until frames) {
            val s = (10_000.0 * sin(2.0 * PI * hz * f / SAMPLE_RATE)).toInt().toShort()
            out[f * 2] = s
            out[f * 2 + 1] = s
        }
        return out
    }

    private fun runPcm16(processor: EqualizerProcessor, input: ShortArray): ShortArray {
        val format = AudioProcessor.AudioFormat(SAMPLE_RATE, 2, C.ENCODING_PCM_16BIT)
        processor.configure(format)
        processor.flush()
        val buf = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        for (s in input) buf.putShort(s)
        buf.flip()
        processor.queueInput(buf)
        val outBuf = processor.output.order(ByteOrder.nativeOrder())
        val out = ShortArray(outBuf.remaining() / 2)
        for (i in out.indices) out[i] = outBuf.short
        return out
    }

    companion object {
        private const val SAMPLE_RATE = 44_100
    }
}
