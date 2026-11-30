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
}
