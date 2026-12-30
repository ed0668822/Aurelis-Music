// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.equalizer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.playback.equalizer.MornyeEqualizerSettings
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

private const val CURVE_RANGE_DB = 18.0
private const val CURVE_MIN_HZ = 20.0
private const val CURVE_MAX_HZ = 20000.0
private const val PARAMETRIC_STEPS = 120
private val LOG_SPAN = ln(CURVE_MAX_HZ / CURVE_MIN_HZ)
private val PARAMETRIC_GRID_HZ = DoubleArray(PARAMETRIC_STEPS + 1) { i ->
    CURVE_MIN_HZ * (CURVE_MAX_HZ / CURVE_MIN_HZ).pow(i.toDouble() / PARAMETRIC_STEPS)
}

/**
 * Signed gain with a true minus sign (`+3.5`, `0.0`, `−2.0`), matching Mornye.
 */
internal fun formatSignedDb(value: Double): String {
    val text = String.format(Locale.US, "%.1f", kotlin.math.abs(value))
    if (text == "0.0") return text
    return if (value > 0.0) "+$text" else "\u2212$text"
}

/**
 * Compact hardware frequency label (`63`, `500`, `1k`, `2.5k`, `16k`).
 */
internal fun formatFrequencyShort(hz: Double): String {
    if (hz < 1000.0) {
        return if (hz % 1.0 == 0.0) hz.toInt().toString() else String.format(Locale.US, "%.1f", hz)
    }
    val k = hz / 1000.0
    val formatted = String.format(Locale.US, if (hz >= 10000.0) "%.0f" else "%.1f", k)
    return "${formatted.removeSuffix(".0")}k"
}

/**
 * Frequency response curve chart faithful to Mornye's `_EqualizerGridPainter`
 * and `_EqualizerCurve` (`equalizer_curve.dart`).
 */
@Composable
fun MornyeEqualizerCurve(
    settings: MornyeEqualizerSettings,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMornyeEqPalette.current
    val textMeasurer = rememberTextMeasurer()
    val description = stringResource(R.string.mornye_eq_curve_description)
    val curveColor by animateColorAsState(
        targetValue = if (active) palette.primaryBlue else palette.onSurfaceVariant.copy(alpha = 0.55f),
        animationSpec = tween(durationMillis = 220),
        label = "mornyeCurveColor",
    )
    val labelStyle = remember(palette.onSurfaceVariant) {
        TextStyle(
            color = palette.onSurfaceVariant,
            fontSize = 11.sp,
            lineHeight = 13.sp,
        )
    }
    val gridColor = palette.divider
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(152.dp)
            .semantics { contentDescription = description },
    ) {
        val gainLabels = listOf(12.0 to "+12", 0.0 to "0", -12.0 to "\u221212")
        val freqLabels = listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")

        val measuredGains = gainLabels.map { (g, t) -> g to textMeasurer.measure(t, labelStyle) }
        val measuredFreqs = freqLabels.map { (f, t) -> f to textMeasurer.measure(t, labelStyle) }

        val gutter = (measuredGains.maxOf { it.second.size.width } + 8.dp.toPx())
        val bottomInset = (measuredFreqs.maxOf { it.second.size.height } + 6.dp.toPx())
        val topInset = 4.dp.toPx()
        val plot = Rect(
            left = gutter,
            top = topInset,
            right = size.width,
            bottom = (size.height - bottomInset).coerceAtLeast(topInset + 20f),
        )

        fun xFor(hz: Double): Float =
            plot.left + (ln(hz.coerceIn(CURVE_MIN_HZ, CURVE_MAX_HZ) / CURVE_MIN_HZ) / LOG_SPAN * plot.width).toFloat()

        fun yFor(gainDb: Double): Float =
            plot.center.y - (gainDb.coerceIn(-CURVE_RANGE_DB, CURVE_RANGE_DB) / CURVE_RANGE_DB * (plot.height / 2f)).toFloat()

        val guideColor = gridColor.copy(alpha = 0.5f)
        val guideStroke = 1.dp.toPx()

        // Horizontal +12 / -12 dB lines
        for (g in doubleArrayOf(12.0, -12.0)) {
            val y = yFor(g)
            drawLine(guideColor, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = guideStroke)
        }
        // Vertical 100 / 1k / 10k Hz lines
        for ((hz, _) in measuredFreqs) {
            val x = xFor(hz)
            drawLine(guideColor, Offset(x, plot.top), Offset(x, plot.bottom), strokeWidth = guideStroke)
        }
        // Dashed 0 dB center baseline
        drawLine(
            color = gridColor,
            start = Offset(plot.left, plot.center.y),
            end = Offset(plot.right, plot.center.y),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = dashEffect,
        )

        // Gain labels
        for ((g, layout) in measuredGains) {
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    x = (gutter - 8.dp.toPx() - layout.size.width).coerceAtLeast(0f),
                    y = (yFor(g) - layout.size.height / 2f).coerceIn(0f, size.height - layout.size.height),
                ),
            )
        }
        // Frequency labels
        for ((hz, layout) in measuredFreqs) {
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    x = (xFor(hz) - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width),
                    y = (plot.bottom + 4.dp.toPx()).coerceAtMost(size.height - layout.size.height),
                ),
            )
        }

        // Build curve points and control dots
        val points = ArrayList<Offset>()
        val dots = ArrayList<Offset>()
        val dotRadiusPx: Float

        if (settings.parametric) {
            val activeFilters = settings.filters.filter { it.enabled }
            val sampleHz = DoubleArray(PARAMETRIC_STEPS + 1 + activeFilters.size) { i ->
                if (i <= PARAMETRIC_STEPS) PARAMETRIC_GRID_HZ[i] else activeFilters[i - PARAMETRIC_STEPS - 1].frequency
            }
            val responses = settings.sampleParametricResponse(sampleHz)
            for (i in 0..PARAMETRIC_STEPS) {
                points.add(Offset(plot.left + plot.width * i / PARAMETRIC_STEPS, yFor(responses[i])))
            }
            for (i in activeFilters.indices) {
                dots.add(Offset(xFor(activeFilters[i].frequency), yFor(responses[PARAMETRIC_STEPS + 1 + i])))
            }
            dotRadiusPx = 4.dp.toPx()
        } else {
            val effective = settings.effectiveGains
            val freqs = settings.frequencies
            points.add(Offset(plot.left, yFor(effective.first())))
            for (i in effective.indices) {
                val pt = Offset(xFor(freqs[i]), yFor(effective[i]))
                if (pt.x > points.last().x + 0.5f && pt.x < plot.right - 0.5f) {
                    points.add(pt)
                }
            }
            points.add(Offset(plot.right, yFor(effective.last())))
            dotRadiusPx = (if (effective.size > 15) 2.5.dp else 4.dp).toPx()
            for (i in effective.indices) {
                val hz = freqs[i]
                if (hz in CURVE_MIN_HZ..CURVE_MAX_HZ) {
                    dots.add(Offset(xFor(hz), yFor(effective[i])))
                }
            }
        }

        val linePath = buildMonotoneSpline(points)
        val areaPath = Path().apply {
            addPath(linePath)
            lineTo(plot.right, plot.center.y)
            lineTo(plot.left, plot.center.y)
            close()
        }

        clipRect(plot.left, plot.top, plot.right, plot.bottom) {
            drawPath(
                path = areaPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        curveColor.copy(alpha = 0.42f),
                        curveColor.copy(alpha = 0.12f),
                        curveColor.copy(alpha = 0.42f),
                    ),
                    startY = plot.top,
                    endY = plot.bottom,
                ),
            )
            drawPath(
                path = linePath,
                color = curveColor,
                style = Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
        for (center in dots) {
            drawCircle(color = curveColor, radius = dotRadiusPx, center = center)
        }
    }
}

/**
 * Fritsch–Carlson monotone cubic spline interpolation matching Mornye's `_monotoneSpline`.
 * Never overshoots between adjacent bands.
 */
private fun buildMonotoneSpline(points: List<Offset>): Path {
    val n = points.size
    val path = Path()
    if (n == 0) return path
    path.moveTo(points.first().x, points.first().y)
    if (n < 3) {
        for (i in 1 until n) path.lineTo(points[i].x, points[i].y)
        return path
    }
    val slopes = FloatArray(n - 1) { i ->
        val dx = (points[i + 1].x - points[i].x).coerceAtLeast(1e-4f)
        (points[i + 1].y - points[i].y) / dx
    }
    val tangents = FloatArray(n) { i ->
        when {
            i == 0 -> slopes[0]
            i == n - 1 -> slopes[n - 2]
            slopes[i - 1] * slopes[i] <= 0f -> 0f
            else -> (slopes[i - 1] + slopes[i]) * 0.5f
        }
    }
    for (i in 0 until n - 1) {
        val m = slopes[i]
        if (m == 0f) {
            tangents[i] = 0f
            tangents[i + 1] = 0f
            continue
        }
        val a = tangents[i] / m
        val b = tangents[i + 1] / m
        val s = a * a + b * b
        if (s > 9f) {
            val t = 3f / sqrt(s)
            tangents[i] = t * a * m
            tangents[i + 1] = t * b * m
        }
    }
    for (i in 0 until n - 1) {
        val p0 = points[i]
        val p1 = points[i + 1]
        val h = (p1.x - p0.x) / 3f
        path.cubicTo(
            p0.x + h,
            p0.y + tangents[i] * h,
            p1.x - h,
            p1.y - tangents[i + 1] * h,
            p1.x,
            p1.y,
        )
    }
    return path
}
