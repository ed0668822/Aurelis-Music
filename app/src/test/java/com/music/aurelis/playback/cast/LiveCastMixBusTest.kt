// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class LiveCastMixBusTest {

    @Test
    fun wavHeaderEncodes48kHzStereoPcm16WithSignedSafeLiveSizes() {
        val header = LiveCastMixBus.buildWavHeader()
        assertEquals(44, header.size)
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(header, 0, 4, Charsets.US_ASCII))
        assertEquals(LiveCastMixBus.WAV_RIFF_SIZE, buf.getInt(4))
        assertEquals("WAVE", String(header, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(header, 12, 4, Charsets.US_ASCII))
        assertEquals(16, buf.getInt(16))
        assertEquals(1.toShort(), buf.getShort(20)) // PCM
        assertEquals(2.toShort(), buf.getShort(22)) // Stereo
        assertEquals(48_000, buf.getInt(24))
        assertEquals(48_000 * 4, buf.getInt(28)) // ByteRate
        assertEquals(4.toShort(), buf.getShort(32)) // BlockAlign
        assertEquals(16.toShort(), buf.getShort(34)) // BitsPerSample
        assertEquals("data", String(header, 36, 4, Charsets.US_ASCII))
        assertEquals(LiveCastMixBus.WAV_DATA_SIZE, buf.getInt(40))
        assertTrue(buf.getInt(40) > 0)
    }

    @Test
    fun sumsDualDecksWithAutoMixGainAndStopsCleanly() {
        val bus = LiveCastMixBus()
        bus.start()
        val frames = 16
        val deckA = FloatArray(frames * 2) { idx -> if (idx % 2 == 0) 0.5f else -0.5f }
        val deckB = FloatArray(frames * 2) { idx -> if (idx % 2 == 0) 0.25f else 0.25f }

        bus.writeDeck(LiveCastMixBus.DECK_A, deckA, frames, channelCount = 2, sampleRate = 48_000, gain = 0.6f)
        bus.writeDeck(LiveCastMixBus.DECK_B, deckB, frames, channelCount = 2, sampleRate = 48_000, gain = 0.4f)

        val stream = bus.openWavStream()
        val header = ByteArray(44)
        assertEquals(44, stream.read(header))

        val pcm = ByteArray(frames * 4)
        val read = stream.read(pcm)
        assertEquals(frames * 4, read)

        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val left0 = samples.getShort(0).toInt()
        val right0 = samples.getShort(2).toInt()
        // Expected L = 0.5*0.6 + 0.25*0.4 = 0.40 -> ~13107
        // Expected R = -0.5*0.6 + 0.25*0.4 = -0.20 -> ~-6553
        assertTrue("Unexpected left sample: $left0", abs(left0 - 13107) <= 2)
        assertTrue("Unexpected right sample: $right0", abs(right0 + 6553) <= 2)

        bus.stop()
        assertEquals(-1, stream.read(ByteArray(16)))
    }

    @Test
    fun softLimiterPreservesNormalRangeAndPreventsClipping() {
        assertEquals(0.5f, LiveCastMixBus.softLimit(0.5f), 1e-6f)
        assertEquals(-0.92f, LiveCastMixBus.softLimit(-0.92f), 1e-6f)

        val hotPos = LiveCastMixBus.softLimit(1.85f)
        val hotNeg = LiveCastMixBus.softLimit(-1.85f)
        assertTrue(hotPos in 0.92f..1.0f)
        assertTrue(hotNeg in -1.0f..-0.92f)
        assertEquals(0f, LiveCastMixBus.softLimit(Float.NaN), 0f)
        assertEquals(0f, LiveCastMixBus.softLimit(Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun resamples44100HzMonoTo48kHzStereo() {
        val bus = LiveCastMixBus()
        bus.start()
        val inFrames = 441
        val mono = FloatArray(inFrames) { 0.5f }
        bus.writeDeck(LiveCastMixBus.DECK_A, mono, inFrames, channelCount = 1, sampleRate = 44_100, gain = 1f)

        val stream = bus.openWavStream()
        assertEquals(44, stream.read(ByteArray(44)))

        val pcm = ByteArray(480 * 4)
        val read = stream.read(pcm)
        assertEquals(480 * 4, read)
        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(abs(samples.getShort(0).toInt() - 16384) <= 2)
        assertTrue(abs(samples.getShort(2).toInt() - 16384) <= 2)
        bus.stop()
    }
}
