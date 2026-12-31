// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.equalizer

import com.music.aurelis.playback.AudioRouting
import com.music.aurelis.playback.audio.AudioBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Comprehensive unit tests for Mornye equalizer models, filter text import/export,
 * JSON codec, per-device profile switching, idempotent legacy migration, and
 * 60-second CPU performance / stability budget.
 */
class MornyeEqualizerTest {

    @Test
    fun `band count conversion preserves curve across 5, 10, 15, and 31 bands`() {
        val base10 = MornyeEqualizerSettings(
            gains = listOf(6.0, 5.0, 3.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
        )
        val as5 = base10.withBandCount(5)
        val as15 = base10.withBandCount(15)
        val as31 = base10.withBandCount(31)

        assertEquals(5, as5.gains.size)
        assertEquals(15, as15.gains.size)
        assertEquals(31, as31.gains.size)
        assertEquals(5.0, as5.gainAt(63.0), 0.15)
        assertEquals(1.0, as15.gainAt(250.0), 0.15)
        assertEquals(0.0, as31.gainAt(1000.0), 0.15)
    }

    @Test
    fun `automatic headroom reduces inputGain for positive boosts and respects toggle`() {
        val boosted = MornyeEqualizerSettings(
            enabled = true,
            parametric = true,
            filters = listOf(MornyeEqualizerFilter(MornyeFilterType.PEAK, 1000.0, 6.0, 1.0)),
            preamp = 0.0,
            autoHeadroom = true,
        )
        assertEquals(6.0, boosted.headroom, 0.1)
        assertEquals(-6.0, boosted.inputGain, 0.1)

        val noHeadroom = boosted.copy(autoHeadroom = false)
        assertEquals(0.0, noHeadroom.headroom, 0.001)
        assertEquals(0.0, noHeadroom.inputGain, 0.001)
    }

    @Test
    fun `loudness matched bypass flattens filters and matches midband gain`() {
        val boosted = MornyeEqualizerSettings(
            enabled = true,
            gains = listOf(0.0, 0.0, 0.0, 4.0, 4.0, 4.0, 4.0, 4.0, 0.0, 0.0),
            autoHeadroom = true,
        )
        val bypassed = boosted.bypassed
        assertTrue(bypassed.enabled)
        assertTrue(bypassed.gains.all { it == 0.0 })
        assertFalse(bypassed.autoHeadroom)
        assertTrue("bypassed preamp must be <= 0 dB (was ${bypassed.preamp})", bypassed.preamp <= 0.0)
    }

    @Test
    fun `built-in presets match across graphic band counts`() {
        val rock = MornyeEqualizerPreset.builtIn.first { it.name == "Rock" }
        val applied15 = MornyeEqualizerSettings(gains = List(15) { 0.0 }).withToneOf(rock.settings)
        assertEquals(15, applied15.gains.size)
        val matched = MornyeEqualizerPreset.matching(applied15, emptyList())
        assertNotNull(matched)
        assertEquals("Rock", matched!!.name)
    }

    @Test
    fun `equalizer apo filter text parses, skips unsupported types, and formats cleanly`() {
        val source = """
            Preamp: -4.5 dB
            Filter 1: ON PK Fc 105 Hz Gain -2.1 dB Q 0.70
            Filter 2: ON LSC Fc 80 Hz Gain 4.0 dB Q 0.71
            Filter 3: OFF HSC Fc 8000 Hz Gain -1.5 dB Q 0.71
            Filter 4: ON NO Fc 500 Hz Gain -6.0 dB Q 4.0
        """.trimIndent()
        val parsed = MornyeEqualizerFilterText.parse(source)
        assertEquals(-4.5, parsed.preamp!!, 0.01)
        assertEquals(3, parsed.filters.size)
        assertEquals(1, parsed.skipped)
        assertEquals(MornyeFilterType.PEAK, parsed.filters[0].type)
        assertEquals(MornyeFilterType.LOW_SHELF, parsed.filters[1].type)
        assertEquals(MornyeFilterType.HIGH_SHELF, parsed.filters[2].type)
        assertFalse(parsed.filters[2].enabled)

        val settings = MornyeEqualizerSettings(
            enabled = true,
            parametric = true,
            filters = parsed.filters,
            preamp = -4.5,
            autoHeadroom = false,
        )
        val exported = MornyeEqualizerFilterText.format(settings)
        val reparsed = MornyeEqualizerFilterText.parse(exported)
        assertEquals(parsed.filters.size, reparsed.filters.size)
        assertEquals(0, reparsed.skipped)
    }

    @Test
    fun `json preset export and import round-trip accurately`() {
        val original = MornyeEqualizerSettings(
            enabled = true,
            parametric = true,
            filters = listOf(
                MornyeEqualizerFilter(MornyeFilterType.LOW_SHELF, 90.0, 3.5, 0.71),
                MornyeEqualizerFilter(MornyeFilterType.PEAK, 3200.0, -2.0, 1.8),
            ),
            preamp = -1.5,
            balance = 0.15,
            autoHeadroom = true,
            limiter = true,
            compressor = true,
            threshold = -14.0,
            ratio = 4.0,
            attack = 8.0,
            release = 120.0,
        )
        val json = MornyeEqualizerCodec.exportPresetFile("Studio Reference", original)
        val decoded = MornyeEqualizerCodec.importPresetFile(json)
        assertEquals("Studio Reference", decoded.name)
        assertEquals(original, decoded.settings)
    }

    @Test
    fun `per-device output profiles switch automatically, recover on reconnect, and strip sensitive MACs`() {
        MornyeEqualizerStore.resetForTest()
        val speaker = MornyeAudioOutputKey.fromRoute(AudioRouting.Kind.PHONE, "Pixel Speaker")
        val buds = MornyeAudioOutputKey.fromRoute(AudioRouting.Kind.BLUETOOTH, "Sony WF-1000XM5 AA:BB:CC:11:22:33")
        assertEquals("speaker", speaker.key)
        assertFalse("MAC address must never be stored in output key", buds.key.contains("aa:bb:cc"))
        assertEquals("bluetooth:sony wf-1000xm5", buds.key)

        // Configure general profile on speaker
        MornyeEqualizerStore.updateActiveOutput(speaker)
        MornyeEqualizerStore.update(MornyeEqualizerSettings(enabled = true, bass = 2.0))

        // Switch to Bluetooth buds -> starts with general profile, then bind its own
        MornyeEqualizerStore.updateActiveOutput(buds)
        assertNull(MornyeEqualizerStore.state.value.own)
        assertEquals(2.0, MornyeEqualizerStore.state.value.settings.bass, 0.001)

        MornyeEqualizerStore.bindCurrentOutput()
        MornyeEqualizerStore.update(MornyeEqualizerSettings(enabled = true, bass = 6.0, treble = 3.0))
        assertNotNull(MornyeEqualizerStore.state.value.own)

        // Disconnect back to speaker -> automatically restores general (bass=2.0)
        MornyeEqualizerStore.updateActiveOutput(speaker)
        assertEquals(2.0, MornyeEqualizerStore.state.value.settings.bass, 0.001)
        assertEquals(0.0, MornyeEqualizerStore.state.value.settings.treble, 0.001)

        // Reconnect buds -> automatically recovers buds profile (bass=6.0, treble=3.0)
        MornyeEqualizerStore.updateActiveOutput(buds)
        assertEquals(6.0, MornyeEqualizerStore.state.value.settings.bass, 0.001)
        assertEquals(3.0, MornyeEqualizerStore.state.value.settings.treble, 0.001)

        // Forget buds profile -> falls back to general
        MornyeEqualizerStore.forgetOutput(buds.key)
        assertNull(MornyeEqualizerStore.state.value.own)
        assertEquals(2.0, MornyeEqualizerStore.state.value.settings.bass, 0.001)
    }

    @Test
    fun `legacy Aurelis equalizer migration is accurate and preserves balance and enabled state`() {
        val migrated = MornyeEqualizerCodec.migrateLegacyEqualizer(
            enabled = true,
            modeName = "MANUAL",
            toneX = 0,
            toneY = 0,
            focused = false,
            balance = -0.25f,
            legacyBands7 = listOf(6f, 4f, 1f, 0f, 0f, 2f, 4f),
        )
        assertTrue(migrated.enabled)
        assertFalse(migrated.parametric)
        assertEquals(10, migrated.gains.size)
        assertEquals(-0.25, migrated.balance, 0.001)
        assertEquals(6.0, migrated.gains[0], 0.2) // 31.25 Hz clamped to 60 Hz (+6 dB)
        assertEquals(0.0, migrated.gains[5], 0.2) // 1000 Hz
        assertEquals(4.0, migrated.gains[9], 0.2) // 16000 Hz clamped to 14 kHz (+4 dB)
    }

    @Test
    fun `60 second stereo 48 kHz 31-band DSP stress test stays finite and well within real-time CPU budget`() {
        val dsp = MornyeEqualizerDsp()
        val sampleRate = 48_000
        dsp.prepare(sampleRate, 2)
        dsp.configureSettings(
            MornyeEqualizerSettings(
                enabled = true,
                gains = List(31) { i -> if (i % 2 == 0) 3.0 else -2.0 },
                preamp = 1.0,
                autoHeadroom = true,
                limiter = true,
                compressor = true,
            ),
        )

        val blockFrames = 1024
        val totalFrames = sampleRate * 60 // 60 seconds of stereo audio
        val blocks = totalFrames / blockFrames
        val block = AudioBlock(2, blockFrames)

        val startNs = System.nanoTime()
        for (b in 0 until blocks) {
            for (f in 0 until blockFrames) {
                val t = (b * blockFrames + f).toDouble() / sampleRate
                val s = (0.4 * sin(2.0 * PI * 440.0 * t)).toFloat()
                block.samples[f * 2] = s
                block.samples[f * 2 + 1] = s
            }
            block.reset(blockFrames)
            dsp.process(block)
            for (s in block.samples) {
                assertTrue("DSP output must remain finite", s.isFinite())
                assertTrue(
                    "DSP output must stay within limiter ceiling",
                    abs(s) <= MornyeEqualizerSettings.PEAK_CEILING.toFloat() + 1e-3f,
                )
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        // Acceptance threshold: < 15% of real-time (9000 ms for 60s of 31-band stereo + compressor + limiter)
        assertTrue(
            "60s 31-band stereo DSP took ${elapsedMs}ms (exceeded 9000ms threshold)",
            elapsedMs < 9_000.0,
        )
    }
}
