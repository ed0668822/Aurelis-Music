// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// One reversible clock. y leads x. A damped step reaches about 1.02 before
// settling. The short terminal blend avoids a snap at the end of the clock.
internal fun liquidAxis(progress: Float, delay: Float = 0f): Float {
    if (progress <= delay) return 0f
    if (progress >= 1f) return 1f
    val t = ((progress - delay) / (1f - delay)).toDouble()
    val tail = exp(-6.24 * t) * (cos(5.0 * t) + 1.248 * sin(5.0 * t))
    return (1.0 - tail * ((1.0 - t) * 6.0).coerceAtMost(1.0)).toFloat()
}

// The label layer stays at its measured size. Only its visible window changes.
internal class LiquidWindow(private val bounds: Rect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = minOf(with(density) { 28.dp.toPx() }, bounds.width / 2f, bounds.height / 2f)
        return Outline.Rounded(RoundRect(bounds, CornerRadius(radius)))
    }
}

internal fun Modifier.liquidEdge(shape: Shape): Modifier = this.border(
    0.75.dp,
    Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = 0.38f),
            Color.White.copy(alpha = 0.08f),
            Color.Black.copy(alpha = 0.12f),
            Color.White.copy(alpha = 0.22f),
        ),
    ),
    shape,
)

@Composable
internal fun Modifier.liquidDialog(shape: Shape): Modifier {
    val reduced by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val economy by AppSettings.glassPerformance.collectAsStateWithLifecycle()
    if (reduced || economy) return liquidEdge(shape)
    val clock = remember { Animatable(0f) }
    LaunchedEffect(clock) { clock.animateTo(1f, tween(360, easing = LinearEasing)) }
    return graphicsLayer {
        val p = clock.value
        alpha = (p * 4f).coerceIn(0f, 1f)
        scaleX = 0.91f + 0.09f * liquidAxis(p, 0.08f)
        scaleY = 0.95f + 0.05f * liquidAxis(p)
        translationY = 12.dp.toPx() * (1f - liquidAxis(p))
    }.liquidEdge(shape)
}

@Composable
internal fun Modifier.liquidPress(pressed: Boolean, reduced: Boolean): Modifier {
    val pressure by animateFloatAsState(
        targetValue = if (pressed && !reduced) 1f else 0f,
        animationSpec = when {
            reduced -> snap()
            pressed -> tween(85)
            else -> spring(dampingRatio = 0.72f, stiffness = 380f)
        },
        label = "liquidPressure",
    )
    return graphicsLayer {
        scaleX = 1f - 0.012f * pressure
        scaleY = 1f - 0.045f * pressure
    }
}
