// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Runs after the new viewport has been measured; never keeps an old full
 * player, decoder or artwork graph composed while rotating.
 */
@Composable
internal fun rememberPlayerViewportMotion(landscape: Boolean, reduced: Boolean): Modifier {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val last = remember { booleanArrayOf(landscape) }
    val reveal = remember { Animatable(1f) }
    val distance = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(landscape, reduced) {
        val travel = playerViewportTravelDp(last[0], landscape, reduced)
        last[0] = landscape
        if (travel == 0f) {
            reveal.snapTo(1f)
        } else {
            distance.floatValue = travel
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(300, easing = CubicBezierEasing(0.22f, 0.85f, 0.25f, 1f)))
        }
    }
    if (reduced) return Modifier
    return Modifier.graphicsLayer {
        val remaining = 1f - reveal.value
        translationX = distance.floatValue.dp.toPx() * direction * remaining
        alpha = 1f - 0.17f * remaining
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}
