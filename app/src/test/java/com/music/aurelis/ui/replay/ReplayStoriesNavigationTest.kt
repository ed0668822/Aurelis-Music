// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayStoriesNavigationTest {

    @Test
    fun brandPaletteTokensMatchSpecHexValues() {
        assertEquals(0xFFFA243C.toInt(), ReplayBrandPalette.CRIMSON_ARGB)
        assertEquals(0xFFFF5E7A.toInt(), ReplayBrandPalette.ROSE_GLOW_ARGB)
        assertEquals(0xFF3D0410.toInt(), ReplayBrandPalette.DEEP_BURGUNDY_ARGB)
        assertEquals(0xFFF5F5F7.toInt(), ReplayBrandPalette.OFF_WHITE_ARGB)
        assertEquals(0xFF000000.toInt(), ReplayBrandPalette.PURE_BLACK_ARGB)
        assertEquals(0xFF1C1C1E.toInt(), ReplayBrandPalette.ELEVATED_DARK_ARGB)
    }

    @Test
    fun forwardRewindAndRestartActionsStayPredictableWithoutJumps() {
        // Right tap always advances
        assertEquals(ReplayStoryTapAction.NEXT, resolveStoryTapAction(fractionX = 0.60f, elapsedMs = 0L))
        assertEquals(ReplayStoryTapAction.NEXT, resolveStoryTapAction(fractionX = 0.90f, elapsedMs = 4_000L))

        // Left tap early in chapter goes back; later in chapter restarts cleanly from 0
        assertEquals(ReplayStoryTapAction.PREVIOUS, resolveStoryTapAction(fractionX = 0.15f, elapsedMs = 250L))
        assertEquals(ReplayStoryTapAction.PREVIOUS, resolveStoryTapAction(fractionX = 0.25f, elapsedMs = 1_200L))
        assertEquals(ReplayStoryTapAction.RESTART_CHAPTER, resolveStoryTapAction(fractionX = 0.25f, elapsedMs = 1_500L))
    }

    @Test
    fun allTenChaptersCompleteChoreographyWithinBothAppAndVideoTimelines() {
        val pages = ReplayStoryPage.ordered
        assertEquals(10, pages.size)

        // All Phase 3 entrances (including 5->1 artist countdown and song #1 protagonist expansion)
        // finish by <= 2,200 ms so both live stories and exported MP4 display identical settled scenes.
        val choreographyFinishMs = 2_200L
        for (page in pages) {
            val videoMs = page.durationMillis()
            val appMs = page.storyDurationMillis()
            assertTrue(
                "Video duration for $page ($videoMs ms) must comfortably exceed $choreographyFinishMs ms",
                videoMs >= choreographyFinishMs + 1_500L,
            )
            assertTrue(
                "App duration for $page ($appMs ms) must be >= video duration ($videoMs ms)",
                appMs >= videoMs,
            )
        }
    }
}
