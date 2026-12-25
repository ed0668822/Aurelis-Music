// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayVideoAnimationContractTest {

    @Test
    fun syntheticExportAudioFramePulsesAcross0_250_1000_3000MsWhenPlaying() {
        val timestamps = longArrayOf(0L, 250L, 1_000L, 3_000L)
        val frames = timestamps.map { t -> syntheticExportAudioFrame(elapsedMs = t, bpm = 122.0, playing = true) }

        assertTrue(frames.all { it.playing })
        assertTrue("Expected non-zero rmsEnv during export playback", frames.all { it.rmsEnv > 0.2f })
        val distinctRms = frames.map { (it.rmsEnv * 1000f).toInt() }.distinct()
        assertTrue("Expected dynamic rmsEnv values across checkpoints, got $distinctRms", distinctRms.size >= 3)

        val silent = syntheticExportAudioFrame(elapsedMs = 1_000L, bpm = 122.0, playing = false)
        assertFalse(silent.playing)
        assertEquals(0f, silent.rmsEnv, 0f)
        assertEquals(0f, silent.bassHit, 0f)
    }

    @Test
    fun minutesAndDiscoveriesCountersAdvanceAcross0_250_1000_3000Ms() {
        val m0 = ReplayMotionMath.counterValue(4_200L, elapsedMs = 0L, delayMs = ReplayMotionMath.MINUTES_COUNTER_DELAY_MS, durationMs = ReplayMotionMath.MINUTES_COUNTER_DURATION_MS)
        val m250 = ReplayMotionMath.counterValue(4_200L, elapsedMs = 250L, delayMs = ReplayMotionMath.MINUTES_COUNTER_DELAY_MS, durationMs = ReplayMotionMath.MINUTES_COUNTER_DURATION_MS)
        val m1000 = ReplayMotionMath.counterValue(4_200L, elapsedMs = 1_000L, delayMs = ReplayMotionMath.MINUTES_COUNTER_DELAY_MS, durationMs = ReplayMotionMath.MINUTES_COUNTER_DURATION_MS)
        val m3000 = ReplayMotionMath.counterValue(4_200L, elapsedMs = 3_000L, delayMs = ReplayMotionMath.MINUTES_COUNTER_DELAY_MS, durationMs = ReplayMotionMath.MINUTES_COUNTER_DURATION_MS)

        assertEquals(0L, m0)
        assertTrue("Expected counter > 0 at 250ms, got $m250", m250 > 0L)
        assertTrue("Expected counter to advance from 250ms ($m250) to 1000ms ($m1000)", m1000 > m250)
        assertEquals(4_200L, m3000)
    }
}
