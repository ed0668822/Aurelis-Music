// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import kotlin.math.hypot

/** One reusable mask per active scene. Canvas is shared by Android UI and Media3. */
internal class ReplayCurtain {
    private val path = Path()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(
        canvas: Canvas, w: Float, h: Float, kind: ReplaySceneKind, ms: Float,
        duration: Long, background: Int, accent: Int,
    ) {
        if (w <= 0f || h <= 0f) return
        val opening = ReplayTimeline.opening(kind, ms)
        val closing = if (kind == ReplaySceneKind.FINAL) 0f else
            ((ms - duration + 280f) / 280f).coerceIn(0f, 1f)
        if (opening >= 1f && closing <= 0f) return
        ink.color = background
        ink.alpha = 255
        ink.style = Paint.Style.FILL
        if (kind == ReplaySceneKind.FINAL) {
            for (band in 0..4) {
                val p = ReplayTimeline.poster(ms, band)
                val y = h * band / 5f
                if (band % 2 == 0) canvas.drawRect(w * p, y, w, y + h / 5f + 1f, ink)
                else canvas.drawRect(0f, y, w * (1f - p), y + h / 5f + 1f, ink)
            }
            return
        }
        val t = opening * (1f - closing * closing)
        when (kind) {
            ReplaySceneKind.GENRES, ReplaySceneKind.EVOLUTION, ReplaySceneKind.ACTIVITY,
            ReplaySceneKind.HOURS, ReplaySceneKind.SOURCE, ReplaySceneKind.STREAK -> {
                for (i in 0..5) {
                    val edge = w * (t * 1.25f - i * 0.05f).coerceIn(0f, 1f)
                    val y = h * i / 6f
                    canvas.drawRect(edge, y, w, y + h / 6f + 1f, ink)
                }
            }
            else -> {
                val r = hypot(w * 0.5f, h * 0.54f) * t
                path.rewind()
                path.fillType = Path.FillType.EVEN_ODD
                path.addRect(0f, 0f, w, h, Path.Direction.CW)
                path.addCircle(w * 0.5f, h * 0.46f, r, Path.Direction.CW)
                canvas.drawPath(path, ink)
                ink.style = Paint.Style.STROKE
                ink.strokeWidth = w * 0.012f
                ink.color = accent
                canvas.drawCircle(w * 0.5f, h * 0.46f, r, ink)
            }
        }
    }
}

