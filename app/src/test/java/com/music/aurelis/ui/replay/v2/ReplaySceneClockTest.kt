// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplaySceneClockTest {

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
}
