// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerViewportMotionTest {
    @Test
    fun rotationSlidesInOppositeDirections() {
        assertEquals(24f, playerViewportTravelDp(false, true, false))
        assertEquals(-24f, playerViewportTravelDp(true, false, false))
    }

    @Test
    fun stableLayoutOrReducedMotionHasNoSlide() {
        assertEquals(0f, playerViewportTravelDp(false, false, false))
        assertEquals(0f, playerViewportTravelDp(true, true, false))
        assertEquals(0f, playerViewportTravelDp(false, true, true))
    }
}
