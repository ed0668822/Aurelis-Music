// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ReplaySpringAndModelsTest {

    @Test
    fun `evalSpring is bit-identical across repeated deterministic calls`() {
        val presets = listOf(
            ReplaySpringMath.ChapterHero,
            ReplaySpringMath.RankStagger,
            ReplaySpringMath.VinylReveal,
            ReplaySpringMath.GlassPill,
            ReplaySpringMath.BeatPulse,
            ReplaySpringMath.Effects,
            ReplaySpringMath.ReducedMotion,
        )
        val sampleTimes = floatArrayOf(-0.1f, 0f, 0.05f, 0.16f, 0.35f, 0.72f, 1.5f, 3.0f)
        for (preset in presets) {
            for (t in sampleTimes) {
                val first = ReplaySpringMath.evalSpring(t, preset.stiffness, preset.dampingRatio)
                val second = ReplaySpringMath.evalSpring(t, preset.stiffness, preset.dampingRatio)
                assertEquals(first, second, 0f)
            }
        }
    }

    @Test
    fun `underdamped presets start at 0, overshoot slightly, and settle to 1`() {
        val underdamped = listOf(
            ReplaySpringMath.ChapterHero,
            ReplaySpringMath.RankStagger,
            ReplaySpringMath.VinylReveal,
            ReplaySpringMath.GlassPill,
            ReplaySpringMath.BeatPulse,
        )
        for (preset in underdamped) {
            assertEquals(0f, ReplaySpringMath.evalSpring(0f, preset), 0f)
            var peak = 0f
            for (ms in 10..2_000 step 10) {
                val v = ReplaySpringMath.evalSpring(ms / 1_000f, preset)
                if (v > peak) peak = v
            }
            assertTrue("Expected slight overshoot for $preset, got peak=$peak", peak > 1.0f && peak < 1.15f)
            val settled = ReplaySpringMath.evalSpring(2.5f, preset)
            assertTrue("Expected settlement near 1f for $preset, got $settled", abs(1f - settled) < 0.01f)
            assertEquals(1f, ReplaySpringMath.evalSpring(10f, preset), 0f)
        }
    }

    @Test
    fun `critically damped presets settle monotonically without overshoot`() {
        val critical = listOf(ReplaySpringMath.Effects, ReplaySpringMath.ReducedMotion)
        for (preset in critical) {
            assertEquals(0f, ReplaySpringMath.evalSpring(0f, preset), 0f)
            var prev = 0f
            for (ms in 5..1_000 step 5) {
                val v = ReplaySpringMath.evalSpring(ms / 1_000f, preset)
                assertTrue("Expected monotonic rise for $preset at ${ms}ms: $v < $prev", v >= prev - 1e-6f)
                assertTrue("Expected no overshoot for $preset at ${ms}ms: $v", v <= 1.0001f)
                prev = v
            }
            assertTrue("Expected fast settlement for $preset", abs(1f - ReplaySpringMath.evalSpring(0.5f, preset)) < 0.01f)
        }
    }

    @Test
    fun `cubicBezier minutes curve starts at 0, rises fast, is monotonic, and ends at 1`() {
        assertEquals(0f, ReplaySpringMath.easeOutExpoCubic(0f), 0f)
        assertEquals(1f, ReplaySpringMath.easeOutExpoCubic(1f), 0f)
        var prev = 0f
        for (i in 1..100) {
            val t = i / 100f
            val v = ReplaySpringMath.easeOutExpoCubic(t)
            assertTrue("Expected monotonic curve at t=$t: $v < $prev", v >= prev - 1e-5f)
            prev = v
        }
        assertTrue("Expected fast initial rise at t=0.25", ReplaySpringMath.easeOutExpoCubic(0.25f) > 0.55f)
    }

    @Test
    fun `heroHoldMillis matches plan specification for all 10 chapters`() {
        assertEquals(3_200L, ReplayChapterId.INTRO.heroHoldMillis())
        assertEquals(3_800L, ReplayChapterId.MINUTES.heroHoldMillis())
        assertEquals(4_600L, ReplayChapterId.ARTISTS.heroHoldMillis())
        assertEquals(4_600L, ReplayChapterId.SONGS.heroHoldMillis())
        assertEquals(4_000L, ReplayChapterId.ALBUMS.heroHoldMillis())
        assertEquals(4_200L, ReplayChapterId.GENRES.heroHoldMillis())
        assertEquals(4_600L, ReplayChapterId.MOMENTS.heroHoldMillis())
        assertEquals(4_300L, ReplayChapterId.PERSONALITY.heroHoldMillis())
        assertEquals(4_000L, ReplayChapterId.DISCOVERIES.heroHoldMillis())
        assertEquals(1_600L, ReplayChapterId.SUMMARY.heroHoldMillis())

        for (chapter in ReplayChapterId.entries) {
            assertTrue(
                "holdMs (${chapter.holdMs}) must be <= durationMs (${chapter.durationMs}) for $chapter",
                chapter.holdMs <= chapter.durationMs,
            )
        }
    }

    @Test
    fun `adaptive palette falls back to exact spec tokens and builds high-contrast cover palettes`() {
        val fallback = ReplayAdaptivePalette.fromCoverSwatches(emptyList(), chapterIndex = 0)
        assertEquals(0xFF121218.toInt(), fallback.baseBgArgb)
        assertEquals(0xFF9E0B2B.toInt(), fallback.accentArgb)
        assertEquals(0xFFF8F7F4.toInt(), fallback.inkArgb)

        val covers = listOf(0xFF1D4ED8.toInt(), 0xFF059669.toInt(), 0xFFD97706.toInt())
        val p0 = ReplayAdaptivePalette.fromCoverSwatches(covers, chapterIndex = 0)
        val p1 = ReplayAdaptivePalette.fromCoverSwatches(covers, chapterIndex = 1)
        assertEquals(p0, ReplayAdaptivePalette.fromCoverSwatches(covers, chapterIndex = 0))
        assertTrue(p0.baseBgArgb != p1.baseBgArgb)
        assertTrue(ReplayAdaptivePalette.contrastRatio(p0.inkArgb, p0.baseBgArgb) >= 7.0)
        assertTrue(ReplayAdaptivePalette.contrastRatio(p0.accentArgb, p0.baseBgArgb) >= 4.5)
    }
}
