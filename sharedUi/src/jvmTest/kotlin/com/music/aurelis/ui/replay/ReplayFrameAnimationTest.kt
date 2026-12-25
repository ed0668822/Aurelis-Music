// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ReplayFrameAnimationTest {

    private val checkpoints = longArrayOf(0L, 250L, 1_000L, 3_000L)

    @Test
    fun `all 10 chapters show measurable motion across 0, 250, 1000, and 3000 ms`() {
        for (chapter in ReplayChapterId.entries) {
            val frames = checkpoints.map { t ->
                ReplaySpringMath.sampleReplayFrameMotion(
                    chapter = chapter,
                    elapsedMs = t,
                    reducedMotion = false,
                    audioRms = if (t == 0L) 0f else 0.45f,
                )
            }

            // Entrance progresses from 0 ms -> 250 ms -> 1000 ms
            assertEquals("Hero should start at 0 at 0ms for $chapter", 0f, frames[0].heroProgress, 1e-4f)
            assertTrue(
                "Hero should be mid-flight at 250ms for $chapter (got ${frames[1].heroProgress})",
                frames[1].heroProgress in 0.10f..0.96f,
            )
            assertTrue(
                "Hero should settle near 1.0 by 1000ms for $chapter (got ${frames[2].heroProgress})",
                frames[2].heroProgress > 0.96f,
            )

            // Every adjacent pair of checkpoints (0->250, 250->1000, 1000->3000) must differ visibly
            for (i in 0 until frames.lastIndex) {
                val a = frames[i]
                val b = frames[i + 1]
                assertNotEquals("Frames at ${a.elapsedMs}ms and ${b.elapsedMs}ms must differ for $chapter", a, b)
                val delta = abs(b.heroOffsetY - a.heroOffsetY) +
                    abs(b.heroScale - a.heroScale) * 100f +
                    abs(b.ambientFloatY - a.ambientFloatY) +
                    abs(b.accentPhaseDeg - a.accentPhaseDeg) +
                    abs(b.staggerProgress - a.staggerProgress) * 20f
                assertTrue(
                    "Expected visible motion delta between ${a.elapsedMs}ms and ${b.elapsedMs}ms for $chapter (got $delta)",
                    delta > 1.0f,
                )
            }
        }
    }

    @Test
    fun `reducedMotion keeps all 10 chapters settled and still across 0, 250, 1000, and 3000 ms`() {
        for (chapter in ReplayChapterId.entries) {
            val frames = checkpoints.map { t ->
                ReplaySpringMath.sampleReplayFrameMotion(
                    chapter = chapter,
                    elapsedMs = t,
                    reducedMotion = true,
                    audioRms = 0.6f,
                )
            }
            val first = frames.first()
            assertEquals(1f, first.heroProgress, 0f)
            assertEquals(0f, first.heroOffsetY, 0f)
            assertEquals(1f, first.heroScale, 0f)
            assertEquals(0f, first.ambientFloatY, 0f)
            assertEquals(0f, first.accentPhaseDeg, 0f)
            assertEquals(1f, first.counterProgress, 0f)
            for (frame in frames) {
                assertEquals("Reduced motion must stay identical at every timestamp for $chapter", first, frame)
            }
        }
    }
}
