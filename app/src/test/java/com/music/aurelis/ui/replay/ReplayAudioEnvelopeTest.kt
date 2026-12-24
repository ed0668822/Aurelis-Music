// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class ReplayAudioEnvelopeTest {

    private fun pcm16SineBuffer(
        sampleRate: Int,
        channels: Int,
        durationMs: Int,
        freqHz: Double,
        amplitude: Double,
    ): ByteBuffer {
        val frames = (sampleRate * durationMs) / 1000
        val buf = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = (sin(2.0 * PI * freqHz * i.toDouble() / sampleRate.toDouble()) * amplitude * 32767.0)
                .toInt()
                .coerceIn(-32768, 32767)
                .toShort()
            for (c in 0 until channels) {
                buf.putShort(sample)
            }
        }
        buf.flip()
        return buf
    }

    private fun pcmFloatSineBuffer(
        sampleRate: Int,
        channels: Int,
        durationMs: Int,
        freqHz: Double,
        amplitude: Float,
    ): ByteBuffer {
        val frames = (sampleRate * durationMs) / 1000
        val buf = ByteBuffer.allocateDirect(frames * channels * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = (sin(2.0 * PI * freqHz * i.toDouble() / sampleRate.toDouble()) * amplitude).toFloat()
            for (c in 0 until channels) {
                buf.putFloat(sample)
            }
        }
        buf.flip()
        return buf
    }

    @Test
    fun syntheticPcm16_raisesRmsAndBassHitAndDecaysOnSilence() {
        var clockNanos = 1_000_000_000L
        val processor = ReplayAudioEnvelopeProcessor(nanoTimeProvider = { clockNanos })
        val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        val outFormat = processor.configure(format)
        assertEquals(format, outFormat)
        processor.flush()

        // Feed quiet baseline first, then an 80 Hz bass burst
        val quiet = pcm16SineBuffer(44_100, 2, durationMs = 40, freqHz = 80.0, amplitude = 0.05)
        processor.queueInput(quiet)
        val quietOut = processor.output
        assertEquals(44_100 * 40 / 1000 * 2 * 2, quietOut.remaining())
        quietOut.position(quietOut.limit())

        clockNanos += 40_000_000L
        val bassBurst = pcm16SineBuffer(44_100, 2, durationMs = 40, freqHz = 80.0, amplitude = 0.85)
        processor.queueInput(bassBurst)
        val peakRms = processor.rmsEnv
        val peakBass = processor.bassHit
        assertTrue("Expected non-zero rmsEnv on bass burst, got $peakRms", peakRms > 0.30f)
        assertTrue("Expected bassHit > 0 on sub-150Hz burst, got $peakBass", peakBass > 0.15f)

        // Feed silence and verify envelope decays smoothly
        var lastRms = peakRms
        repeat(6) {
            clockNanos += 60_000_000L
            val silence = pcm16SineBuffer(44_100, 2, durationMs = 60, freqHz = 80.0, amplitude = 0.0)
            processor.queueInput(silence)
            val out = processor.output
            out.position(out.limit())
            assertTrue("Expected rmsEnv to decay on silence", processor.rmsEnv <= lastRms)
            lastRms = processor.rmsEnv
        }
        assertTrue("Expected rmsEnv near zero after extended silence, got $lastRms", lastRms < 0.15f)
    }

    @Test
    fun formatChanges_handleFloat32AndUnsupportedFormatsSafely() {
        var clockNanos = 2_000_000_000L
        val processor = ReplayAudioEnvelopeProcessor(nanoTimeProvider = { clockNanos })

        // Switch to 48 kHz mono Float32 PCM
        val floatFormat = AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT)
        assertEquals(floatFormat, processor.configure(floatFormat))
        processor.flush()
        assertTrue(processor.isActive())

        val floatTone = pcmFloatSineBuffer(48_000, 1, durationMs = 30, freqHz = 100.0, amplitude = 0.7f)
        processor.queueInput(floatTone)
        assertTrue("Expected rmsEnv > 0 for Float32 PCM", processor.rmsEnv > 0.25f)
        assertTrue(processor.hasFreshPcm(clockNanos))

        // Unsupported 8-bit PCM returns NOT_SET and deactivates cleanly
        val unsupported = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_8BIT)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, processor.configure(unsupported))
        assertFalse(processor.isActive())
        assertEquals(0f, processor.rmsEnv, 0.0001f)
    }

    @Test
    fun noPcmOrStalePcm_fallsBackToDeterministicBpmPulse() {
        var clockNanos = 5_000_000_000L
        val processor = ReplayAudioEnvelopeProcessor(nanoTimeProvider = { clockNanos })

        // Not playing -> neutral frame
        assertEquals(
            ReplayAudioFrame.NEUTRAL,
            processor.snapshotFrame(playing = false, audioPositionMs = 500L, bpm = 120.0),
        )

        // Playing with no PCM -> deterministic BPM fallback
        val f1 = processor.snapshotFrame(playing = true, audioPositionMs = 0L, bpm = 120.0)
        val f2 = processor.snapshotFrame(playing = true, audioPositionMs = 0L, bpm = 120.0)
        assertEquals(f1, f2)
        assertTrue(f1.playing)
        assertTrue("Fallback beat should pulse on downbeat, got ${f1.rmsEnv}", f1.rmsEnv > 0.5f)
        assertTrue("Fallback bassHit should fire on downbeat, got ${f1.bassHit}", f1.bassHit > 0.4f)

        // Mid-beat has lower energy than downbeat
        val midBeat = processor.snapshotFrame(playing = true, audioPositionMs = 250L, bpm = 120.0)
        assertTrue(midBeat.rmsEnv < f1.rmsEnv)
        assertEquals(0f, midBeat.bassHit, 0.0001f)

        // Stale PCM also falls back to BPM
        val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        processor.configure(format)
        processor.flush()
        processor.queueInput(pcm16SineBuffer(44_100, 2, durationMs = 20, freqHz = 200.0, amplitude = 0.0))
        assertTrue(processor.hasFreshPcm(clockNanos))
        clockNanos += ReplayAudioEnvelopeMath.PCM_STALE_TIMEOUT_NANOS + 10_000_000L
        assertFalse(processor.hasFreshPcm(clockNanos))
        val staleFallback = processor.snapshotFrame(playing = true, audioPositionMs = 0L, bpm = 120.0, nowNanos = clockNanos)
        assertEquals(f1, staleFallback)
    }

    @Test
    fun equalPowerCrossfadeAndPauseDuckMathMatchSpec() {
        for (step in 0..10) {
            val t = step / 10f
            val gIn = ReplayAudioEnvelopeMath.equalPowerIn(t)
            val gOut = ReplayAudioEnvelopeMath.equalPowerOut(t)
            val powerSum = gIn * gIn + gOut * gOut
            assertEquals("Equal-power sum must stay 1.0 at t=$t", 1.0f, powerSum, 0.0005f)
        }
        assertEquals(450f, ReplayAudioEnvelopeMath.CROSSFADE_DURATION_MS, 0.001f)
        assertEquals(180f, ReplayAudioEnvelopeMath.PAUSE_DUCK_DURATION_MS, 0.001f)
        assertEquals(1.0f, ReplayAudioEnvelopeMath.pauseDuckMultiplier(0f), 0.0001f)
        assertEquals(0.5011872f, ReplayAudioEnvelopeMath.pauseDuckMultiplier(1f), 0.0005f)
    }
}
