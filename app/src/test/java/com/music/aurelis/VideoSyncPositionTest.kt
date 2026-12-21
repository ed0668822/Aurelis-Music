// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import androidx.media3.common.C
import com.music.aurelis.playback.clampVersionSwapPositionMs
import com.music.aurelis.playback.resolveVideoSyncPositionMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoSyncPositionTest {

    @Test
    fun `resolveVideoSyncPositionMs preserves non-negative position when duration is unknown`() {
        assertEquals(42_000L, resolveVideoSyncPositionMs(42_000L, C.TIME_UNSET))
        assertEquals(0L, resolveVideoSyncPositionMs(-5_000L, C.TIME_UNSET))
        assertEquals(15_000L, resolveVideoSyncPositionMs(15_000L, 0L))
        assertEquals(0L, resolveVideoSyncPositionMs(-100L, 0L))
    }

    @Test
    fun `resolveVideoSyncPositionMs handles negative, in-range, equal, and past-end positions`() {
        assertEquals(0L, resolveVideoSyncPositionMs(-1L, 120_000L))
        assertEquals(60_000L, resolveVideoSyncPositionMs(60_000L, 120_000L))
        assertNull(resolveVideoSyncPositionMs(120_000L, 120_000L))
        assertNull(resolveVideoSyncPositionMs(135_000L, 120_000L))
    }

    @Test
    fun `clampVersionSwapPositionMs preserves non-negative position when target duration is unknown`() {
        assertEquals(50_000L, clampVersionSwapPositionMs(50_000L, C.TIME_UNSET))
        assertEquals(50_000L, clampVersionSwapPositionMs(50_000L, 0L))
        assertEquals(0L, clampVersionSwapPositionMs(-200L, C.TIME_UNSET))
    }

    @Test
    fun `clampVersionSwapPositionMs clamps against tail margin when target duration is known`() {
        assertEquals(0L, clampVersionSwapPositionMs(-10L, 120_000L))
        assertEquals(100_000L, clampVersionSwapPositionMs(100_000L, 120_000L))
        assertEquals(119_750L, clampVersionSwapPositionMs(120_000L, 120_000L))
        assertEquals(119_750L, clampVersionSwapPositionMs(150_000L, 120_000L))
        assertEquals(0L, clampVersionSwapPositionMs(1_000L, 200L))
    }
}
