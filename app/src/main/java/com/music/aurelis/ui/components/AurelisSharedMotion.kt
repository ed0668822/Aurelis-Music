// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect

/**
 * Provides the root [SharedTransitionScope] from [MainActivity] so artwork tiles
 * and [DetailScreen] hero sleeves can glide continuously without threading scope
 * parameters through intermediate screens or changing any layout geometry.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** Provides the active [AnimatedVisibilityScope] for the current destination slot. */
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Critically damped iOS-calibrated bounds transform for shared artwork flights. */
@OptIn(ExperimentalSharedTransitionApi::class)
val SharedArtworkBoundsTransform = BoundsTransform { _, _ ->
    spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 400f,
        visibilityThreshold = Rect.VisibilityThreshold,
    )
}

/**
 * Opt-in shared artwork modifier keyed by release/album/playlist `browseId`.
 *
 * Gracefully degrades to a no-op when `key` is blank, when `LocalReducedMotion`
 * is active, or when rendered outside the root [SharedTransitionLayout].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.aurelisSharedArt(key: String?): Modifier {
    if (key.isNullOrBlank()) return this
    return composed {
        if (LocalReducedMotion.current) return@composed this
        val sharedScope = LocalSharedTransitionScope.current ?: return@composed this
        val animatedScope = LocalAnimatedVisibilityScope.current ?: return@composed this
        with(sharedScope) {
            this@composed.sharedElement(
                state = rememberSharedContentState(key = "aurelis:art:$key"),
                animatedVisibilityScope = animatedScope,
                boundsTransform = SharedArtworkBoundsTransform,
            )
        }
    }
}
