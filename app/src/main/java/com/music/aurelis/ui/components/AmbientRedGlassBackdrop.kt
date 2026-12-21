// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight ambient crimson Liquid Glass backdrop reacting to list scroll in the draw/layer phase.
 * Uses layered radial/linear gradients on a [Canvas] with zero full-screen blur passes.
 */
@Composable
fun AmbientRedGlassBackdrop(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isAmoled = LocalAmoledTheme.current
    val reducedMotion = rememberReducedMotion()
    val clampedIntensity = intensity.coerceIn(0f, 1f)

    val backdropHeight = when {
        !isDark -> 360.dp
        isAmoled -> 350.dp
        else -> 390.dp
    }
    val fadeDistancePx = with(LocalDensity.current) { 280.dp.toPx() }

    val breath = if (!reducedMotion) {
        val transition = rememberInfiniteTransition(label = "ambientRedGlass")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 16_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ambientBreath",
        )
        animated
    } else {
        0.5f
    }

    val maxAlpha = when {
        !isDark -> 0.10f * clampedIntensity
        isAmoled -> 0.34f * clampedIntensity
        else -> 0.40f * clampedIntensity
    }
    val sheenAlpha = (if (isDark) 0.06f else 0.32f) * clampedIntensity
    val rimAlpha = (if (isDark) 0.035f else 0.16f) * clampedIntensity

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(backdropHeight)
            .graphicsLayer {
                if (listState.firstVisibleItemIndex > 0) {
                    alpha = 0f
                    translationY = -fadeDistancePx * 0.35f
                } else {
                    val scrollPx = listState.firstVisibleItemScrollOffset.toFloat()
                    val progress = (scrollPx / fadeDistancePx).coerceIn(0f, 1f)
                    translationY = -scrollPx.coerceAtMost(fadeDistancePx) * 0.35f
                    alpha = (1f - progress) * (1f - progress * 0.35f)
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val phase = breath * 2.0 * PI
        val driftX = (sin(phase).toFloat()) * 0.055f
        val driftY = (cos(phase).toFloat()) * 0.04f

        if (isDark) {
            val carmine = Color(0xFF8C1026)
            val ruby = Color(0xFF5E0B1A)
            val wine = Color(0xFF3B0718)

            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        carmine.copy(alpha = maxAlpha),
                        carmine.copy(alpha = maxAlpha * 0.42f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.18f + driftX), h * (0.04f + driftY)),
                    radius = w * 0.92f,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ruby.copy(alpha = maxAlpha * 0.78f),
                        ruby.copy(alpha = maxAlpha * 0.28f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.86f - driftX * 0.8f), h * (0.14f - driftY * 0.6f)),
                    radius = w * 0.78f,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        wine.copy(alpha = maxAlpha * 0.48f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.50f + driftX * 0.5f), h * (0.42f + driftY * 0.5f)),
                    radius = w * 0.68f,
                ),
            )
        } else {
            val rosePrimary = Color(0xFFFA2D48)
            val roseSoft = Color(0xFFFF6B7F)

            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        rosePrimary.copy(alpha = maxAlpha),
                        rosePrimary.copy(alpha = maxAlpha * 0.36f),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.20f + driftX), h * (0.05f + driftY)),
                    radius = w * 0.90f,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        roseSoft.copy(alpha = 0.08f * clampedIntensity),
                        Color.Transparent,
                    ),
                    center = Offset(w * (0.82f - driftX * 0.7f), h * (0.18f - driftY * 0.5f)),
                    radius = w * 0.76f,
                ),
            )
        }

        // Subtle diagonal Liquid Glass sheen.
        drawRect(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.26f to Color.White.copy(alpha = sheenAlpha),
                    0.56f to Color.White.copy(alpha = sheenAlpha * 0.25f),
                    1.0f to Color.Transparent,
                ),
                start = Offset(0f, 0f),
                end = Offset(w * 0.95f, h * 0.72f),
            ),
        )

        // Very soft diffused luminous rim near the lower fade edge.
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.62f to Color.Transparent,
                    0.78f to Color.White.copy(alpha = rimAlpha),
                    0.96f to Color.Transparent,
                    1.0f to Color.Transparent,
                ),
            ),
        )
    }
}
