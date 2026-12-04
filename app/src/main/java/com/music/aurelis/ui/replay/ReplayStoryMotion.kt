// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.replay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Each settled story gets its own entrance, including the first one and
 * cards revisited by swiping back. Keep the pager and chrome independent.
 * No bitmap allocation or offscreen rendering.
 *
 * The card as a whole eases in here; what is *inside* it builds itself in
 * stages through [LocalStoryPage], which this provides — see [staggered],
 * [CountingText] and [GrowBar]. The only infinite animations are the collage's
 * float and the equalizer, and both run only while their card is showing.
 */
@Composable
internal fun ReplayStoryMotion(
    visible: Boolean,
    modifier: Modifier = Modifier,
    motionEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(visible, motionEnabled) {
        if (!motionEnabled) {
            reveal.snapTo(1f)
        } else if (visible) {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(540, easing = FastOutSlowInEasing))
        } else {
            reveal.snapTo(0f)
        }
    }
    val page = remember(visible, motionEnabled) { StoryPageState(visible, motionEnabled) }
    Box(modifier.graphicsLayer {
        val t = if (motionEnabled) reveal.value else 1f
        alpha = 0.48f + 0.52f * t
        translationY = size.height * 0.045f * (1f - t)
        scaleX = 0.955f + 0.045f * t
        scaleY = scaleX
    }) {
        CompositionLocalProvider(LocalStoryPage provides page) { content() }
    }
}
