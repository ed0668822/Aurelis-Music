// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayMotionMathTest {

    @Test
    fun easeOutCubicRespectsBoundsAndMonotonicity() {
        assertEquals(0f, ReplayMotionMath.easeOutCubic(-0.5f), 0.0001f)
        assertEquals(0f, ReplayMotionMath.easeOutCubic(0f), 0.0001f)
        assertEquals(1f, ReplayMotionMath.easeOutCubic(1f), 0.0001f)
        assertEquals(1f, ReplayMotionMath.easeOutCubic(2f), 0.0001f)

        var prev = 0f
        for (step in 1..100) {
            val cur = ReplayMotionMath.easeOutCubic(step / 100f)
            assertTrue("Expected monotonic easeOutCubic at step $step", cur >= prev)
            prev = cur
        }
    }

    @Test
    fun easeInOutCubicAndQuartAreMonotonicAndBounded() {
        assertEquals(0f, ReplayMotionMath.easeInOutCubic(0f), 0.0001f)
        assertEquals(0.5f, ReplayMotionMath.easeInOutCubic(0.5f), 0.0001f)
        assertEquals(1f, ReplayMotionMath.easeInOutCubic(1f), 0.0001f)
        assertEquals(0f, ReplayMotionMath.easeOutQuart(0f), 0.0001f)
        assertEquals(1f, ReplayMotionMath.easeOutQuart(1f), 0.0001f)

        var prevInOut = 0f
        var prevQuart = 0f
        for (step in 1..100) {
            val t = step / 100f
            val curInOut = ReplayMotionMath.easeInOutCubic(t)
            val curQuart = ReplayMotionMath.easeOutQuart(t)
            assertTrue(curInOut >= prevInOut)
            assertTrue(curQuart >= prevQuart)
            prevInOut = curInOut
            prevQuart = curQuart
        }
    }

    @Test
    fun staggerProgressRespectsIndexOrdering() {
        val t = 240L
        val p0 = ReplayMotionMath.staggerProgress(t, index = 0)
        val p1 = ReplayMotionMath.staggerProgress(t, index = 1)
        val p2 = ReplayMotionMath.staggerProgress(t, index = 2)
        val p3 = ReplayMotionMath.staggerProgress(t, index = 3)
        assertTrue(p0 >= p1 && p1 >= p2 && p2 >= p3)
        assertEquals(0f, ReplayMotionMath.staggerProgress(0L, index = 2), 0.0001f)
        assertEquals(1f, ReplayMotionMath.staggerProgress(5_000L, index = 4), 0.0001f)
    }

    @Test
    fun dampedSpringSettlesCleanlyAndHasMildOvershootForCardDeal() {
        assertEquals(0f, ReplayMotionMath.dampedSpring(0f), 0.0001f)
        assertEquals(1f, ReplayMotionMath.dampedSpring(1f), 0.0001f)
        assertEquals(1f, ReplayMotionMath.dampedSpring(1.5f), 0.0001f)

        var peakUnderdamped = 0f
        var peakCritical = 0f
        for (step in 1..100) {
            val t = step / 100f
            peakUnderdamped = maxOf(peakUnderdamped, ReplayMotionMath.dampedSpring(t, dampingRatio = 0.80f))
            peakCritical = maxOf(peakCritical, ReplayMotionMath.dampedSpring(t, dampingRatio = 1.0f))
        }
        assertTrue("Underdamped card spring should gently overshoot 1.0 (got $peakUnderdamped)", peakUnderdamped in 1.001f..1.08f)
        assertTrue("Critically damped spring should not overshoot (got $peakCritical)", peakCritical <= 1.001f)
    }

    @Test
    fun lerpArgbInterpolatesEndpointsAndMidpoint() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        assertEquals(black, ReplayMotionMath.lerpArgb(black, white, 0f))
        assertEquals(white, ReplayMotionMath.lerpArgb(black, white, 1f))
        val mid = ReplayMotionMath.lerpArgb(black, white, 0.5f)
        val r = (mid ushr 16) and 0xFF
        val g = (mid ushr 8) and 0xFF
        val b = mid and 0xFF
        assertTrue(r in 127..128 && g in 127..128 && b in 127..128)
    }

    @Test
    fun odometerSlotsSettleExactTargetAndPreserveGrouping() {
        val settled = ReplayMotionMath.odometerSlots(12_345L, progress = 1f)
        assertEquals("12,345", settled.map { it.symbol }.joinToString(""))
        assertTrue(settled.all { it.fraction == 0f })

        val zero = ReplayMotionMath.odometerSlots(0L, progress = 0.5f)
        assertEquals(1, zero.size)
        assertEquals(0, zero.first().currentDigit)
        assertFalse(zero.first().isSeparator)

        val midA = ReplayMotionMath.odometerSlots(1_250L, progress = 0.42f)
        val midB = ReplayMotionMath.odometerSlots(1_250L, progress = 0.42f)
        assertEquals("Odometer must be deterministic for identical inputs", midA, midB)
    }

    @Test
    fun counterValueIsDeterministicAndReachesExactTarget() {
        assertEquals(0L, ReplayMotionMath.counterValue(4_820L, elapsedMs = 0L, delayMs = 120, durationMs = 1_200))
        val mid = ReplayMotionMath.counterValue(4_820L, elapsedMs = 720L, delayMs = 120, durationMs = 1_200)
        assertTrue(mid in 1L..4_819L)
        assertEquals(4_820L, ReplayMotionMath.counterValue(4_820L, elapsedMs = 1_320L, delayMs = 120, durationMs = 1_200))
        assertEquals(4_820L, ReplayMotionMath.counterValue(4_820L, elapsedMs = 9_000L, delayMs = 120, durationMs = 1_200))
    }

    @Test
    fun contrastRatioValidatesLegibilityOnObsidian() {
        val whiteOnObsidian = ReplayMotionMath.contrastRatio(ReplayDesign.PURE_WHITE, ReplayDesign.OBSIDIAN)
        assertTrue("White on Obsidian must exceed WCAG AAA (7:1), got $whiteOnObsidian", whiteOnObsidian > 15.0)
        val sameColor = ReplayMotionMath.contrastRatio(ReplayDesign.OBSIDIAN, ReplayDesign.OBSIDIAN)
        assertEquals(1.0, sameColor, 0.0001)
    }

    @Test
    fun beatPulseIsZeroWhenPausedOrMotionDisabledAndDeterministicWhenActive() {
        assertEquals(0f, ReplayMotionMath.beatPulse(500L, 120.0, playing = false, motion = true), 0.0001f)
        assertEquals(0f, ReplayMotionMath.beatPulse(500L, 120.0, playing = true, motion = false), 0.0001f)
        val a = ReplayMotionMath.beatPulse(1_250L, 124.0, playing = true, motion = true)
        val b = ReplayMotionMath.beatPulse(1_250L, 124.0, playing = true, motion = true)
        assertEquals(a, b, 0.00001f)
        assertTrue(a in 0f..ReplayMotionMath.BEAT_PULSE_GAIN + 0.001f)
    }

    @Test
    fun allChapterFallbackAccentsMeetWcagContrastOnObsidian() {
        for (period in com.music.aurelis.data.stats.ReplayPeriod.entries) {
            for (page in ReplayStoryPage.ordered) {
                val palette = ReplayDesign.fallbackPalette(page, period)
                val ratio = ReplayMotionMath.contrastRatio(palette.accent, ReplayDesign.OBSIDIAN)
                assertTrue(
                    "Fallback accent for $page/$period has low contrast on Obsidian: $ratio",
                    ratio >= 4.5,
                )
            }
        }
        for (theme in ReplaySummaryTheme.entries) {
            val inkRatio = ReplayMotionMath.contrastRatio(theme.ink, theme.bg)
            val accentRatio = ReplayMotionMath.contrastRatio(theme.accent, theme.bg)
            assertTrue("Theme ${theme.name} ink contrast too low: $inkRatio", inkRatio >= 7.0)
            assertTrue("Theme ${theme.name} accent contrast too low: $accentRatio", accentRatio >= 4.5)
        }
    }
}
