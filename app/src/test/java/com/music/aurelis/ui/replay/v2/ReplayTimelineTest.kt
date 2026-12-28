// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2

import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayTimelineTest {
    @Test fun allOpeningsAreMonotonicAndBounded() {
        ReplaySceneKind.values().forEach { kind ->
            val steps = (0..1200 step 20).map { ReplayTimeline.opening(kind, it.toFloat()) }
            assertEquals(0f, steps.first(), 0f)
            assertEquals(1f, steps.last(), 0f)
            assertTrue(steps.zipWithNext().all { (a, b) -> b >= a && b <= 1f })
        }
    }

    @Test fun rowsLandBeforeSceneEndAndPosterSettles() {
        for (n in 2..5) {
            assertEquals(1700L, ReplayTimeline.duration(n) - ReplayTimeline.cue(n - 1))
        }
        assertEquals(0f, ReplayTimeline.handoff(3400f), 0f)
        assertEquals(1f, ReplayTimeline.handoff(4120f), 0f)
        assertEquals(1f, ReplayTimeline.poster(960f, 4), 0f)
    }
}

