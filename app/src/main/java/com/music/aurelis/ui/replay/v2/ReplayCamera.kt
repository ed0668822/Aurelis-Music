// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay.v2

import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import kotlin.math.PI
import kotlin.math.sin

/** Uniform camera scale shared by Compose, the export preview and Media3.
 * Scale never drops below one, so a full-bleed video never exposes its edges.
 */
internal fun replayZoom(kind: ReplaySceneKind, elapsedMs: Float, durationMs: Long): Float {
    val t = (elapsedMs / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val phase = t * PI.toFloat()
    val breath = sin(phase)
    val impact = (1f - kotlin.math.abs(elapsedMs - kind.revealAtMs) / 380f).coerceIn(0f, 1f)
    val lift = impact * impact * (3f - 2f * impact)
    val amount = when (kind) {
        ReplaySceneKind.INTRO -> 0.048f * (1f - t) * (1f - t)
        ReplaySceneKind.TIME -> 0.024f * breath + 0.012f * lift
        ReplaySceneKind.ACTIVITY -> 0.016f * t
        ReplaySceneKind.ARTIST -> 0.033f * t + 0.021f * lift
        ReplaySceneKind.TRACK -> 0.018f * breath + 0.031f * lift
        ReplaySceneKind.ALBUM -> 0.027f * (1f - t) + 0.016f * lift
        ReplaySceneKind.GENRES -> 0.019f * sin(phase * 2f) * sin(phase * 2f)
        ReplaySceneKind.HOURS -> 0.022f * breath * breath
        ReplaySceneKind.EVOLUTION -> 0.018f * t * t
        ReplaySceneKind.DISCOVERY -> 0.038f * (1f - t) + 0.01f * lift
        ReplaySceneKind.COMEBACK -> 0.03f * breath + 0.018f * lift
        ReplaySceneKind.STREAK -> 0.015f * lift + 0.012f * t
        ReplaySceneKind.SOURCE -> 0.015f * breath
        ReplaySceneKind.PERSONALITY -> 0.029f * breath * breath + 0.01f * lift
        ReplaySceneKind.FINAL -> 0.025f * (1f - t) * (1f - t)
    }
    return 1f + amount.coerceAtLeast(0f)
}
