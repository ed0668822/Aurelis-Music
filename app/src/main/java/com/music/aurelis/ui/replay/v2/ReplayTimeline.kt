// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2

import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind

/** Scene-local milliseconds, independent of encoder FPS and device refresh rate. */
internal object ReplayTimeline {
    const val COUNT_MS = 1_500L
    const val LIST_MS = 3_500L
    const val STEP_MS = 1_200L
    const val FIRST_MS = LIST_MS + 100L
    fun cue(index: Int) = FIRST_MS + index * STEP_MS
    fun duration(rows: Int) = cue(rows.coerceIn(1, 5) - 1) + 1_700L

    fun ease(ms: Float, start: Long, span: Long): Float {
        val rest = 1f - ((ms - start) / span.coerceAtLeast(1L)).coerceIn(0f, 1f)
        return 1f - rest * rest * rest
    }

    fun count(target: Long, ms: Float, start: Long, span: Long): Long =
        (target * ease(ms, start, span).toDouble()).toLong().coerceIn(0L, target)

    fun opening(kind: ReplaySceneKind, ms: Float) = ease(ms, 0L, when (kind) {
        ReplaySceneKind.ARTIST, ReplaySceneKind.TRACK -> 820L
        ReplaySceneKind.FINAL -> 960L
        else -> 620L
    })

    fun handoff(ms: Float) = ease(ms, LIST_MS, 620L)
    fun poster(ms: Float, band: Int) = ease(ms, band * 108L, 520L)
}

