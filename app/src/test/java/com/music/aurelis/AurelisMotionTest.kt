// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.ui.components.AurelisMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AurelisMotionTest {

    @Test
    fun predictiveBackOffsetX_tracksLeftAndRightEdgeCleanly() {
        val width = 1000f
        assertEquals(0f, AurelisMotion.predictiveBackOffsetX(0f, width, fromRightEdge = false), 0.001f)
        val halfLeft = AurelisMotion.predictiveBackOffsetX(0.5f, width, fromRightEdge = false)
        val halfRight = AurelisMotion.predictiveBackOffsetX(0.5f, width, fromRightEdge = true)
        assertTrue(halfLeft > 0f)
        assertEquals(-halfLeft, halfRight, 0.001f)

        val fullLeft = AurelisMotion.predictiveBackOffsetX(1.5f, width, fromRightEdge = false)
        assertEquals(
            width * AurelisMotion.PREDICTIVE_BACK_MAX_SHIFT_FRACTION,
            fullLeft,
            0.001f,
        )
    }

    @Test
    fun predictiveBackScale_clampsWithinSafeRange() {
        assertEquals(1f, AurelisMotion.predictiveBackScale(-0.2f), 0.001f)
        assertEquals(1f, AurelisMotion.predictiveBackScale(0f), 0.001f)
        assertEquals(AurelisMotion.PREDICTIVE_BACK_MIN_SCALE, AurelisMotion.predictiveBackScale(1f), 0.001f)
        assertEquals(AurelisMotion.PREDICTIVE_BACK_MIN_SCALE, AurelisMotion.predictiveBackScale(2f), 0.001f)
    }

    @Test
    fun predictiveBackCornerDp_scalesProportionallyAndClamps() {
        assertEquals(0f, AurelisMotion.predictiveBackCornerDp(0f), 0.001f)
        assertEquals(14f, AurelisMotion.predictiveBackCornerDp(0.5f), 0.001f)
        assertEquals(28f, AurelisMotion.predictiveBackCornerDp(1f), 0.001f)
        assertEquals(28f, AurelisMotion.predictiveBackCornerDp(1.4f), 0.001f)
    }
}
