package com.music.aurelis.playback.loopmix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoopAlignmentTest {
    @Test fun acceptsAStableWindowAfterSparseReadings() {
        assertNull(LoopMixSession.stableOffset(List(6) { 0.010 }, 15))
        assertEquals(0.010, LoopMixSession.stableOffset(List(15) { 0.010 }, 15)!!, 1e-9)
    }

    @Test fun rejectsUnstableClocksEvenWhenMedianIsZero() {
        val samples = List(7) { -0.008 } + 0.0 + List(7) { 0.008 }
        assertNull(LoopMixSession.stableOffset(samples, 15))
    }

    @Test fun invalidReadingsDoNotCountTowardsMajority() {
        assertNull(LoopMixSession.stableOffset(List(7) { 0.0 } + Double.NaN, 15))
        val samples = List(4) { 0.010 } + List(4) { 0.012 } + Double.NaN
        assertEquals(0.011, LoopMixSession.stableOffset(samples, 15)!!, 1e-9)
    }

    @Test fun longLoopMixDelaysIncomingStartInsteadOfOvershootingHandover() {
        // 57.3s long loop mix entering near track start (handoverTrack = 25.0s)
        val (startAt, startTrack) = LoopMixSession.computeIncomingStart(
            elementAt = 57.3,
            handoverTrack = 25.0,
        )
        assertEquals(32.3, startAt, 1e-6)
        assertEquals(0.0, startTrack, 1e-6)
        // Expected track time reached at elementAt matches handoverTrack exactly:
        assertEquals(25.0, startTrack + (57.3 - startAt), 1e-6)
    }

    @Test fun shortLoopMixStartsAtStartupLeadWithPositiveCueOffset() {
        val (startAt, startTrack) = LoopMixSession.computeIncomingStart(
            elementAt = 18.0,
            handoverTrack = 25.0,
        )
        assertEquals(LoopMixSession.STARTUP_LEAD, startAt, 1e-6)
        assertEquals(7.5, startTrack, 1e-6)
    }
}
