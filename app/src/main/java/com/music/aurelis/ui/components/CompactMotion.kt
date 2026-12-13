// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings

/** Smooth Apple-calibrated ease-out curve that scales cleanly from 60Hz to 144Hz+. */
val CompactMotionEasing = CubicBezierEasing(0.22f, 0.85f, 0.25f, 1f)

/** Pure, testable reduced-motion evaluation combining app preference and Android animator scale. */
fun isReducedMotionActive(
    appReduceAnimation: Boolean,
    animatorDurationScale: Float,
): Boolean = appReduceAnimation || animatorDurationScale <= 0f

/**
 * Centralized reduced-motion signal for Android UI.
 * True when either `AppSettings.reduceAnimation` is enabled OR the system
 * `Settings.Global.ANIMATOR_DURATION_SCALE` is set to `0f`.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val appReduce by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val systemScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
    return isReducedMotionActive(appReduce, systemScale)
}

/** Returns a reduced-motion-safe animation spec (`snap()` when reduced motion is enabled). */
fun <T> compactTweenOrSnap(
    durationMillis: Int,
    reducedMotion: Boolean,
): FiniteAnimationSpec<T> = if (reducedMotion) {
    snap()
} else {
    tween(durationMillis = durationMillis, easing = CompactMotionEasing)
}

/**
 * Draw-phase tactile press scale (`graphicsLayer`) so pressing cards or CTAs
 * gives immediate spring feedback without triggering relayout or Haze re-blur.
 * Falls back to `snap()` when reduced motion is active.
 */
fun Modifier.pressScale(
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = rememberReducedMotion()
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) pressedScale else 1f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.78f, stiffness = 700f)
        },
        label = "compactPressScale",
    )
    this
        .pointerInput(enabled, reducedMotion) {
            if (!enabled || reducedMotion) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    pressed = true
                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                    pressed = false
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

/**
 * Produces stable, order-independent keys for Lazy lists without relying on
 * list `$index`, allowing `Modifier.animateItem()` to animate reorders and
 * deletions smoothly. Duplicate IDs within the same list are disambiguated
 * deterministically by occurrence count.
 */
fun <T> buildStableKeyedItems(
    items: List<T>,
    prefix: String,
    idSelector: (T) -> String,
): List<Pair<String, T>> {
    val counts = HashMap<String, Int>(items.size)
    return items.map { item ->
        val rawId = idSelector(item).ifBlank { item.hashCode().toString() }
        val seen = counts.getOrDefault(rawId, 0)
        counts[rawId] = seen + 1
        val key = if (seen == 0) "$prefix:$rawId" else "$prefix:$rawId#$seen"
        key to item
    }
}

/** Row-shaped skeleton loader for Search results (replaces square card placeholders). */
@Composable
fun CompactRowSkeletonList(
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val alpha = if (reducedMotion) {
        0.65f
    } else {
        val transition = rememberInfiniteTransition(label = "compactRowSkeleton")
        val animated by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(850),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "rowSkeletonAlpha",
        )
        animated
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val titleFractions = listOf(0.66f, 0.52f, 0.72f, 0.48f, 0.60f)
        repeat(count) { idx ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(CompactSpacing.TrackArtSize)
                        .clip(CompactShapes.TrackArt)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = alpha)),
                )
                Spacer(Modifier.width(CompactSpacing.TrackTextGap))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(titleFractions[idx % titleFractions.size])
                            .height(14.dp)
                            .clip(CompactShapes.Small)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = alpha)),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.36f)
                            .height(11.dp)
                            .clip(CompactShapes.Small)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = alpha * 0.85f)),
                    )
                }
            }
        }
    }
}
