// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.replay

import android.graphics.Canvas
import android.graphics.Paint

/** Red editorial look for Replay stories: one color family and kinetic shapes. */
internal object ReplayRedStyle {
    fun background(page: ReplayStoryPage): Int = when (page) {
        ReplayStoryPage.INTRO, ReplayStoryPage.SONGS -> 0xFFB80F2C.toInt()
        ReplayStoryPage.MINUTES -> 0xFF8E0722.toInt()
        ReplayStoryPage.ARTISTS, ReplayStoryPage.GENRES -> 0xFF5C0616.toInt()
        ReplayStoryPage.ALBUMS, ReplayStoryPage.DISCOVERIES -> 0xFFA30D3A.toInt()
        else -> 0xFF3B040F.toInt()
    }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringColors = intArrayOf(
        0xFFFA2D48.toInt(), 0xFFD91438.toInt(), 0xFFFF5C72.toInt(), 0xFFB80F2C.toInt(),
    )

    /** Concentric bands that burst from a corner, then keep breathing. */
    fun drawBurst(c: Canvas, timeMs: Long, cx: Float, cy: Float) {
        for (i in 0 until 7) {
            val p = ReplayMotionMath.easeOutCubic(timeMs, i * 70, 900)
            if (p <= 0.001f) continue
            val breathe = kotlin.math.sin(timeMs / 620.0 - i * 0.7).toFloat() * 7f
            ring.color = ringColors[i % ringColors.size]
            ring.alpha = 150 - i * 14
            ring.strokeWidth = 26f
            c.drawCircle(cx, cy, (60f + i * 62f) * p + breathe, ring)
        }
    }

    /** A giant word repeated in a tilted band that scrolls sideways. */
    fun drawMarquee(c: Canvas, word: String, paint: Paint, baseline: Float, timeMs: Long, direction: Int) {
        val unit = "$word  •  "
        val width = paint.measureText(unit)
        if (width <= 1f) return
        val shift = (timeMs * 0.035f) % width
        var x = if (direction > 0) shift - width * 2 else -shift - width
        val saved = c.save()
        c.rotate(-7f, 180f, baseline)
        while (x < 460f) {
            c.drawText(unit, x, baseline, paint)
            x += width
        }
        c.restoreToCount(saved)
    }

    private const val INK = 0xFFF8F7F4.toInt()

    /**
     * Wrapped-style solid color block per chapter, kept inside the Apple Music red family.
     * Every background keeps at least 4.5:1 contrast against [INK].
     */
    fun palette(page: ReplayStoryPage): ReplayAdaptivePalette {
        val bg = background(page)
        return ReplayAdaptivePalette(
            baseBgArgb = bg,
            accentArgb = 0xFFFFE3E6.toInt(),
            inkArgb = INK,
            secondaryAccentArgb = 0xFFFF5C72.toInt(),
            mutedArgb = 0xFF310009.toInt(),
            cardFillArgb = 0x29000000,
            cardBorderArgb = 0x36F8F7F4,
        )
    }

    private val sweep = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sweepColors = intArrayOf(
        0xFFFF5C72.toInt(), 0xFFFA2D48.toInt(), 0xFF95032C.toInt(), 0xFF310009.toInt(),
    )
    const val SWEEP_MS = 760L

    /** Chapter entrance: four tilted color blocks slide off the stage in a staggered cascade. */
    fun drawSweep(c: Canvas, timeMs: Long) {
        if (timeMs >= SWEEP_MS) return
        val saved = c.save()
        c.rotate(-9f, 180f, 320f)
        for (i in sweepColors.indices) {
            val p = ReplayMotionMath.easeOutCubic(timeMs, i * 70, 520)
            val top = -80f + i * 200f
            val dir = if (i % 2 == 0) 1f else -1f
            val x = dir * p * 620f
            if (p >= 0.999f) continue
            sweep.color = sweepColors[i]
            c.drawRect(-120f + x, top, 480f + x, top + 201f, sweep)
        }
        c.restoreToCount(saved)
    }
}
