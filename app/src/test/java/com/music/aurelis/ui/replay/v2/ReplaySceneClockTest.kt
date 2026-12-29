// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.motion

import com.music.aurelis.ui.haptics.Haptic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaySceneClockTest {
    @Test fun rateChangesOnlyFutureTicksAndResumesWithoutCatchUp() {
        val clock = MonotonicReplaySceneClock(initialDurationUs = 2_000_000L)
        clock.onFrame(0L)
        clock.setStoryRate(1.25f)
        assertEquals(125_000L, clock.onFrame(100_000_000L))
        clock.pause()
        clock.setStoryRate(0.75f)
        clock.resume()
        assertEquals(125_000L, clock.onFrame(9_000_000_000L))
        assertEquals(200_000L, clock.onFrame(9_100_000_000L))
    }


    @Test
    fun advancesMonotonicallyAndReportsCompletion() {
        val clock = MonotonicReplaySceneClock(initialDurationUs = 100_000L)
        assertEquals(0L, clock.elapsedUs)
        assertEquals(0f, clock.progress, 0.0001f)
        assertFalse(clock.isCompleted)

        // First frame anchors without advancing.
        assertEquals(0L, clock.onFrame(1_000_000_000L))
        // +40ms
        assertEquals(40_000L, clock.onFrame(1_040_000_000L))
        assertEquals(0.4f, clock.progress, 0.0001f)
        assertFalse(clock.isCompleted)

        // +80ms clamps to duration 100ms.
        assertEquals(100_000L, clock.onFrame(1_120_000_000L))
        assertEquals(1f, clock.progress, 0.0001f)
        assertTrue(clock.isCompleted)
    }

    @Test
    fun pauseAndResumeDoNotJumpElapsedTime() {
        val clock = MonotonicReplaySceneClock(initialDurationUs = 1_000_000L)
        clock.onFrame(1_000_000_000L)
        clock.onFrame(1_100_000_000L) // 100ms
        assertEquals(100_000L, clock.elapsedUs)

        clock.pause()
        // Advance wall/frame time 10 seconds while paused.
        assertEquals(100_000L, clock.onFrame(11_100_000_000L))
        clock.resume()
        // First frame after resume re-anchors without jumping!
        assertEquals(100_000L, clock.onFrame(11_200_000_000L))
        assertEquals(116_000L, clock.onFrame(11_216_000_000L))
    }

    @Test
    fun ignoresBackwardOrDuplicateFramesAndCapsLargeSpikes() {
        val clock = MonotonicReplaySceneClock(initialDurationUs = 1_000_000L, maxFrameDeltaUs = 250_000L)
        clock.onFrame(5_000_000_000L)
        clock.onFrame(5_050_000_000L) // 50ms
        assertEquals(50_000L, clock.elapsedUs)

        // Duplicate and backward timestamps are ignored.
        assertEquals(50_000L, clock.onFrame(5_050_000_000L))
        assertEquals(50_000L, clock.onFrame(4_900_000_000L))

        // 2-second frame spike is capped at 250ms.
        assertEquals(300_000L, clock.onFrame(7_050_000_000L))
    }

    @Test
    fun seekAndResetClampAndReanchorCleanly() {
        val clock = MonotonicReplaySceneClock(initialDurationUs = 500_000L)
        clock.seekToUs(-100L)
        assertEquals(0L, clock.elapsedUs)
        clock.seekToUs(999_999L)
        assertEquals(500_000L, clock.elapsedUs)
        clock.seekToUs(200_000L)
        assertEquals(200_000L, clock.elapsedUs)
        assertEquals(200_000L, clock.onFrame(1_000_000_000L))
        assertEquals(216_000L, clock.onFrame(1_016_000_000L))

        clock.reset(durationUs = 300_000L, startPaused = true)
        assertEquals(0L, clock.elapsedUs)
        assertEquals(300_000L, clock.durationUs)
        assertTrue(clock.isPaused)
        assertEquals(0L, clock.onFrame(2_000_000_000L))
    }

    @Test
    fun hapticBeatsPicksStrongestAndWindowsCorrectly() {
        val beats = HapticBeats()
        beats.add(-50L, Haptic.Slam)
        beats.add(200L, Haptic.Tick)
        beats.add(200L, Haptic.Tap)
        beats.add(200L, Haptic.Tick) // weaker, must not overwrite Tap
        beats.add(500L, Haptic.Tick)
        beats.add(520L, Haptic.Slam)

        assertNull(beats.strongestBetween(-100f, 199f))
        assertEquals(Haptic.Tap, beats.strongestBetween(199f, 200f))
        assertNull(beats.strongestBetween(200f, 200f))
        assertEquals(Haptic.Slam, beats.strongestBetween(490f, 530f))
        assertNull(beats.strongestBetween(530f, 900f))
        assertEquals(ReplayHapticPriority.IMPACT, Haptic.Slam.toReplayHapticPriority())
        assertEquals(ReplayHapticPriority.TAP, Haptic.HoldPause.toReplayHapticPriority())
        assertEquals(ReplayHapticPriority.TICK, Haptic.Tick.toReplayHapticPriority())
    }

    @Test
    fun kineticCurvesAndInverseOfBehaveAccurately() {
        assertEquals(0f, window(50f, start = 100L, duration = 400L), 0.0001f)
        assertEquals(0.5f, window(300f, start = 100L, duration = 400L), 0.0001f)
        assertEquals(1f, window(600f, start = 100L, duration = 400L), 0.0001f)

        assertEquals(0f, easeOutCubic(0f), 0.0001f)
        assertEquals(1f, easeOutCubic(1f), 0.0001f)
        assertTrue(easeOutCubic(0.5f) > 0.5f)

        assertTrue(easeOutBack(0.7f) > 1f)
        assertEquals(1f, easeOutBack(1f), 0.0001f)

        for (target in listOf(0f, 0.15f, 0.5f, 0.85f, 1f)) {
            val x = inverseOf(::easeInOutCubic, target)
            assertEquals(target, easeInOutCubic(x), 0.001f)
        }
    }

    @Test
    fun holdToPauseFreezesClockAndBeatsAndResumesWithoutJump() {
        val clock = MonotonicReplaySceneClock(initialDurationUs = 2_000_000L)
        val beats = HapticBeats().apply {
            add(200L, Haptic.Tick)
            add(400L, Haptic.Slam)
        }

        // Advance to 250ms -> Tick fires.
        clock.onFrame(1_000_000_000L)
        val t1Ms = clock.onFrame(1_250_000_000L) / 1_000f
        assertEquals(250f, t1Ms, 0.01f)
        assertEquals(Haptic.Tick, beats.strongestBetween(-1f, t1Ms))

        // Hold pauses clock for 5 seconds; Slam at 400ms must not fire.
        clock.pause()
        val heldMs = clock.onFrame(6_250_000_000L) / 1_000f
        assertEquals(250f, heldMs, 0.01f)
        assertNull(beats.strongestBetween(t1Ms, heldMs))

        // Release resumes cleanly without jumping across the 5s hold.
        clock.resume()
        val anchorMs = clock.onFrame(6_300_000_000L) / 1_000f
        assertEquals(250f, anchorMs, 0.01f)
        val resumedMs = clock.onFrame(6_460_000_000L) / 1_000f
        assertEquals(410f, resumedMs, 0.01f)
        assertEquals(Haptic.Slam, beats.strongestBetween(anchorMs, resumedMs))
    }
}
