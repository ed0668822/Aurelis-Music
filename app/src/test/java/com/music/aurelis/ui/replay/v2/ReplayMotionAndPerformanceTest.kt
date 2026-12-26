// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.motion

import com.music.aurelis.ui.haptics.Haptic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayMotionAndPerformanceTest {

    private fun caps(
        api: Int = 35,
        ramMb: Long = 8_192L,
        refreshHz: Float = 120f,
        lowRam: Boolean = false,
        powerSave: Boolean = false,
        thermal: ReplayThermalLevel = ReplayThermalLevel.NONE,
        is32Bit: Boolean = false,
        animScale: Float = 1f,
        userReduced: Boolean = false,
    ) = ReplayDeviceCapabilities(
        apiLevel = api,
        totalRamMb = ramMb,
        refreshRateHz = refreshHz,
        isLowRam = lowRam,
        isPowerSave = powerSave,
        thermalLevel = thermal,
        is32Bit = is32Bit,
        animatorDurationScale = animScale,
        userReducedMotion = userReduced,
    )

    @Test
    fun resolvesUltraBalancedAndLiteProfilesAccurately() {
        assertEquals(ReplayMotionProfile.ULTRA, resolveMotionProfile(caps()))
        assertEquals(ReplayMotionProfile.BALANCED, resolveMotionProfile(caps(api = 31, refreshHz = 60f)))
        assertEquals(ReplayMotionProfile.BALANCED, resolveMotionProfile(caps(ramMb = 4_096L, is32Bit = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(ramMb = 2_048L)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(lowRam = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(powerSave = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(thermal = ReplayThermalLevel.MODERATE)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(ramMb = 3_072L, is32Bit = true)))
    }

    @Test
    fun hysteresisDegradesImmediatelyAndRecoversOnlyAfter30sAndNeverWhileExporting() {
        val h = ReplayProfileHysteresis(ReplayMotionProfile.ULTRA)
        assertEquals(ReplayMotionProfile.LITE, h.update(ReplayMotionProfile.LITE, nowMs = 1_000L))
        // Requesting ULTRA immediately does not jump.
        assertEquals(ReplayMotionProfile.LITE, h.update(ReplayMotionProfile.ULTRA, nowMs = 2_000L))
        assertEquals(ReplayMotionProfile.LITE, h.update(ReplayMotionProfile.ULTRA, nowMs = 31_999L))
        // Blocked during export.
        assertEquals(ReplayMotionProfile.LITE, h.update(ReplayMotionProfile.ULTRA, nowMs = 40_000L, exporting = true))
        // Starts a fresh 30s stability window after export finishes.
        assertEquals(ReplayMotionProfile.LITE, h.update(ReplayMotionProfile.ULTRA, nowMs = 41_000L))
        assertEquals(ReplayMotionProfile.ULTRA, h.update(ReplayMotionProfile.ULTRA, nowMs = 71_000L))
    }

    @Test
    fun reducedMotionOverridesUltraAndEliminatesParallaxAndScale() {
        val reduced = ReplayAnimationEngine.evaluateSceneMotion(
            elapsedUs = 75_000L,
            durationUs = 5_000_000L,
            profile = ReplayMotionProfile.ULTRA,
            reducedMotion = true,
        )
        assertEquals(1f, reduced.artworkScale, 0.0001f)
        assertEquals(0f, reduced.parallaxDp, 0.0001f)
        assertEquals(0f, reduced.parallaxRotationDeg, 0.0001f)
        assertEquals(0f, reduced.secondaryTranslateDp, 0.0001f)
        assertEquals(1f, reduced.figureProgress, 0.0001f)
        assertEquals(500L, reduced.interpolatedCount(500L))
        assertEquals(1f, reduced.barProgress(2, 0f, reducedMotion = true), 0.0001f)

        val settled = ReplayAnimationEngine.evaluateSceneMotion(
            elapsedUs = 1_200_000L,
            durationUs = 5_000_000L,
            profile = ReplayMotionProfile.ULTRA,
            reducedMotion = false,
        )
        assertEquals(1f, settled.artworkScale, 0.001f)
        assertEquals(1f, settled.figureProgress, 0.001f)
        assertEquals(500L, settled.interpolatedCount(500L))
        assertTrue(caps(animScale = 0f).effectiveReducedMotion)
    }

    @Test
    fun hapticsCoalescerPicksHighestPriorityEnforces80msAndSuppressesDuringExport() {
        val c = ReplayHapticsCoalescer(minIntervalMs = 80L)
        c.enqueue(ReplayHapticPriority.TICK, Haptic.Tick)
        c.enqueue(ReplayHapticPriority.IMPACT, Haptic.Slam)
        c.enqueue(ReplayHapticPriority.TAP, Haptic.Tap)

        val emitted = mutableListOf<Haptic>()
        assertEquals(Haptic.Slam, c.flushFrame(1_000L) { emitted += it })
        assertEquals(listOf(Haptic.Slam), emitted)

        // Within 80ms cooldown -> suppressed.
        c.enqueue(ReplayHapticPriority.TAP, Haptic.Tap)
        assertNull(c.flushFrame(1_050L) { emitted += it })

        // After cooldown -> allowed.
        c.enqueue(ReplayHapticPriority.TAP, Haptic.Tap)
        assertEquals(Haptic.Tap, c.flushFrame(1_100L) { emitted += it })

        // Tick suppressed under reduced motion; all suppressed during export or seek.
        c.enqueue(ReplayHapticPriority.TICK, Haptic.Tick, reducedMotion = true)
        assertNull(c.flushFrame(2_000L))
        c.enqueue(ReplayHapticPriority.IMPACT, Haptic.Slam, exporting = true)
        assertNull(c.flushFrame(2_100L))
        c.enqueue(ReplayHapticPriority.IMPACT, Haptic.Slam, seekingOrRestoring = true)
        assertNull(c.flushFrame(2_200L))
    }
}
