// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import kotlinx.coroutines.flow.collectLatest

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
    LocalCatalogReducedMotion.current?.let { return it }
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

internal val LocalCatalogReducedMotion = compositionLocalOf<Boolean?> { null }

/** Read the live window scale once per catalog surface, including changes while it is open. */
@Composable
internal fun rememberCatalogReducedMotion(): Boolean {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale] ?: return rememberReducedMotion()
    val appReduce by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    return isReducedMotionActive(appReduce, scale.scaleFactor)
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

val LocalShimmerProgress = compositionLocalOf<State<Float>?> { null }

private val shimmerSweep = infiniteRepeatable<Float>(
    animation = tween(durationMillis = 1250, easing = LinearEasing),
    repeatMode = RepeatMode.Restart,
)

private class SharedShimmerClock : State<Float> {
    override var value by mutableFloatStateOf(-0.35f)
    var visibleTiles by mutableIntStateOf(0)
        private set

    // Compose pairs entry with exit, including unplacement, reuse and detach.
    val onVisibility: (Boolean) -> Unit = { visible ->
        visibleTiles += if (visible) 1 else -1
    }
}

/** One draw-phase clock for all visible loading art and skeletons. */
@Composable
fun ProvideSharedShimmerClock(
    active: Boolean = true,
    content: @Composable () -> Unit,
) {
    val clock = LocalShimmerProgress.current ?: rememberShimmerClock(active, rememberCatalogReducedMotion())
    CompositionLocalProvider(LocalShimmerProgress provides clock, content = content)
}

@Composable
internal fun rememberShimmerClock(active: Boolean, reducedMotion: Boolean): State<Float> {
    val clock = remember { SharedShimmerClock() }
    val onScreen by rememberUpdatedState(active)
    LaunchedEffect(clock, reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]
        val sweep = TargetBasedAnimation(shimmerSweep, Float.VectorConverter, -0.35f, 1.35f)
        var start = System.nanoTime()
        var durationScale = scale?.scaleFactor ?: 1f
        snapshotFlow {
            if (onScreen && clock.visibleTiles > 0) scale?.scaleFactor ?: 1f else 0f
        }.collectLatest { speed ->
            if (speed <= 0f) return@collectLatest
            if (speed != durationScale) {
                start = System.nanoTime()
                durationScale = speed
            }
            // Keep the time origin while hidden, without asking for frames.
            while (true) {
                withInfiniteAnimationFrameNanos { now ->
                    val elapsed = (now - start).coerceAtLeast(0L)
                    clock.value = sweep.getValueFromNanos((elapsed / speed).toLong())
                }
            }
        }
    }
    // Keep providing the clock while covered so tiles never start local ones.
    return clock
}

/**
 * Draw-phase diagonal Liquid Glass light-wave shimmer.
 * Uses [LocalShimmerProgress] when available (0 recompositions per frame) and
 * falls back cleanly to a calm static glass surface when reduced motion is on.
 */
fun Modifier.liquidGlassShimmer(
    baseColor: Color,
    highlightColor: Color,
    enabled: Boolean = true,
): Modifier = composed {
    if (!enabled) return@composed this
    val reducedMotion = rememberReducedMotion()
    val sharedState = LocalShimmerProgress.current
    val progressState: State<Float>? = when {
        reducedMotion -> null
        sharedState != null -> sharedState
        else -> {
            val transition = rememberInfiniteTransition(label = "localLiquidGlassShimmer")
            transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.35f,
                animationSpec = shimmerSweep,
                label = "localShimmerSweep",
            )
        }
    }
    val tile = if (progressState is SharedShimmerClock) {
        onVisibilityChanged(minFractionVisible = 0f, callback = progressState.onVisibility)
    } else this
    tile.drawBehind {
        drawRect(color = baseColor)
        val progress = progressState?.value ?: return@drawBehind
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@drawBehind
        val bandWidth = (width * 0.65f).coerceAtLeast(48f)
        val startX = (width + bandWidth * 2f) * progress - bandWidth
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, highlightColor, Color.Transparent),
                start = Offset(startX - bandWidth * 0.5f, 0f),
                end = Offset(startX + bandWidth * 0.5f, height * 0.65f),
            ),
        )
    }
}

/** Announce the loading group once, without exposing individual placeholder shapes. */
@Composable
internal fun Modifier.catalogLoading(): Modifier {
    val label = stringResource(R.string.compact_music_loading)
    return clearAndSetSemantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    }
}

/** Row-shaped skeleton loader for Search results and radio. */
@Composable
fun CompactRowSkeletonList(
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val baseColor = CompactCatalog.placeholder
    val highlightColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)
    ProvideSharedShimmerClock {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .catalogLoading()
                .padding(horizontal = CompactSpacing.PageMargin),
            verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterLg),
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
                            .liquidGlassShimmer(baseColor = baseColor, highlightColor = highlightColor),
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
                                .liquidGlassShimmer(baseColor = baseColor, highlightColor = highlightColor),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.36f)
                                .height(11.dp)
                                .clip(CompactShapes.Small)
                                .liquidGlassShimmer(
                                    baseColor = baseColor.copy(alpha = 0.08f),
                                    highlightColor = highlightColor,
                                ),
                        )
                    }
                }
            }
        }
    }
}
