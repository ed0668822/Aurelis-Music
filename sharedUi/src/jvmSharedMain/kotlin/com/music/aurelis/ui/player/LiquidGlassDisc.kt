// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp

/**
 * How far the contact shadow of a glass disc reaches past its edge, and how far
 * it is pushed down. The disc's touch box is 44dp around a 36dp disc, so the 4dp
 * of margin is exactly what the shadow has to live in.
 */
private val DISC_SHADOW_REACH = 4.dp
private val DISC_SHADOW_DROP = 1.5.dp

/**
 * The soft contact shadow under a glass disc: a faint dark ring *outside* its
 * edge only, so it separates the disc from a bright cover without muddying the
 * glass itself (a translucent disc would otherwise show the shadow through it).
 *
 * Goes before the clip, on the disc's own bounds.
 */
internal fun Modifier.liquidGlassDiscShadow(): Modifier = drawWithCache {
    val radius = size.minDimension / 2f
    val reach = DISC_SHADOW_REACH.toPx()
    val drop = DISC_SHADOW_DROP.toPx()
    val center = size.center
    val outer = radius + reach
    val brush = Brush.radialGradient(
        0.00f to Color.Transparent,
        (radius * 0.96f) / outer to Color.Transparent,
        (radius + reach * 0.22f) / outer to Color.Black.copy(alpha = 0.20f),
        1.00f to Color.Transparent,
        center = Offset(center.x, center.y + drop),
        radius = outer,
    )
    // Everything but the disc itself.
    val disc = Path().apply { addOval(Rect(center = center, radius = radius)) }
    onDrawBehind {
        clipPath(disc, clipOp = ClipOp.Difference) {
            drawCircle(brush = brush, radius = outer, center = Offset(center.x, center.y + drop))
        }
    }
}

/**
 * The glass of a player disc (favourite, ⋯), drawn over whatever frost sits
 * under it — a live Haze blur, or nothing at all.
 *
 * One material for every state. The discs used to have two looks: a live blur,
 * and a "flat" fallback (AutoMix armed, a drawer up, reduced blur) built on a
 * colour-dodge blend that came out near-black over warm covers. This draws the
 * same Liquid Glass either way, in plain fills and strokes, so the disc can't
 * change character when the player switches blur off to save a frame:
 *
 *  - a wash of white, thin over a live blur ([frosted]) and a little thicker
 *    without one, so an unblurred disc still reads as glass and not as a hole;
 *  - a lens: clear in the middle, brightening toward the edge like thick glass;
 *  - a sheen from the top, and two specular catchlights — a bright one top-left
 *    and a soft bounce bottom-right;
 *  - a rim lit from the top-left, with a fainter hairline inside it for the
 *    glass's thickness.
 *
 * [lit] (0..1) is the disc's own state — a liked star — and warms the glass up
 * with a glow behind the glyph. [pressed] (0..1) is the finger: the whole thing
 * brightens under it. Both are read while drawing, so animating them never
 * recomposes.
 *
 * Draws behind the glyph, so it goes on a sibling laid under it.
 */
internal fun Modifier.liquidGlassDisc(
    frosted: Boolean,
    lit: () -> Float,
    pressed: () -> Float,
): Modifier = drawWithCache {
    val diameter = size.minDimension
    val radius = diameter / 2f
    val center = size.center
    val rimWidth = 1.25.dp.toPx()
    val hairWidth = 0.75.dp.toPx()

    // Angles run clockwise from 3 o'clock: 0.125 is bottom-right, 0.625 top-left.
    fun rim(scale: Float) = Brush.sweepGradient(
        0.000f to Color.White.copy(alpha = 0.22f * scale),
        0.125f to Color.White.copy(alpha = 0.46f * scale),
        0.250f to Color.White.copy(alpha = 0.16f * scale),
        0.500f to Color.White.copy(alpha = 0.34f * scale),
        0.625f to Color.White.copy(alpha = 0.88f * scale),
        0.750f to Color.White.copy(alpha = 0.58f * scale),
        0.875f to Color.White.copy(alpha = 0.22f * scale),
        1.000f to Color.White.copy(alpha = 0.22f * scale),
        center = center,
    )
    val rimBrush = rim(1f)
    val hairBrush = rim(0.32f)

    val lens = Brush.radialGradient(
        0.00f to Color.White.copy(alpha = 0.00f),
        0.60f to Color.White.copy(alpha = 0.02f),
        0.86f to Color.White.copy(alpha = 0.11f),
        1.00f to Color.White.copy(alpha = 0.22f),
        center = center,
        radius = radius,
    )
    val sheen = Brush.linearGradient(
        0.0f to Color.White.copy(alpha = 0.26f),
        0.5f to Color.White.copy(alpha = 0.04f),
        1.0f to Color.Transparent,
        start = Offset(diameter * 0.20f, 0f),
        end = Offset(diameter * 0.62f, diameter),
    )
    val catchlightCenter = Offset(diameter * 0.30f, diameter * 0.24f)
    val catchlightRadius = diameter * 0.34f
    val catchlight = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.46f),
        1f to Color.Transparent,
        center = catchlightCenter,
        radius = catchlightRadius,
    )
    val bounceCenter = Offset(diameter * 0.72f, diameter * 0.96f)
    val bounceRadius = diameter * 0.42f
    val bounce = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.20f),
        1f to Color.Transparent,
        center = bounceCenter,
        radius = bounceRadius,
    )
    val glow = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.30f),
        1f to Color.Transparent,
        center = center,
        radius = radius * 0.85f,
    )
    val baseWash = if (frosted) 0.07f else 0.20f

    val rimRadius = radius - rimWidth / 2f
    val hairRadius = radius - rimWidth - 1.4.dp.toPx()

    onDrawBehind {
        val litNow = lit().coerceIn(0f, 1f)
        val pressNow = pressed().coerceIn(0f, 1f)

        drawCircle(
            color = Color.White,
            radius = radius,
            center = center,
            alpha = (baseWash + 0.10f * litNow + 0.10f * pressNow).coerceAtMost(1f),
        )
        drawCircle(brush = lens, radius = radius, center = center)
        drawCircle(brush = sheen, radius = radius, center = center)
        if (litNow > 0f) {
            drawCircle(brush = glow, radius = radius * 0.85f, center = center, alpha = litNow)
        }
        drawCircle(brush = bounce, radius = bounceRadius, center = bounceCenter)
        drawCircle(brush = catchlight, radius = catchlightRadius, center = catchlightCenter)
        drawCircle(brush = rimBrush, radius = rimRadius, center = center, style = Stroke(width = rimWidth))
        drawCircle(brush = hairBrush, radius = hairRadius, center = center, style = Stroke(width = hairWidth))

        // A draw's alpha stops at 1, so the brightening under a finger (and the
        // liked star's) is the highlights drawn a second time, not a stronger first.
        val extra = (0.35f * pressNow + 0.20f * litNow).coerceAtMost(1f)
        if (extra > 0f) {
            drawCircle(brush = sheen, radius = radius, center = center, alpha = extra)
            drawCircle(brush = catchlight, radius = catchlightRadius, center = catchlightCenter, alpha = extra)
            drawCircle(brush = rimBrush, radius = rimRadius, center = center, alpha = extra, style = Stroke(width = rimWidth))
        }
    }
}
