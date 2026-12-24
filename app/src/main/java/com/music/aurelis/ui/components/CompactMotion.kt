// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    var systemScale by remember(context) {
        mutableStateOf(
            runCatching {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                )
            }.getOrDefault(1f),
        )
    }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                systemScale = runCatching {
                    Settings.Global.getFloat(
                        resolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f,
                    )
                }.getOrDefault(1f)
            }
        }
        runCatching { resolver.registerContentObserver(uri, false, observer) }
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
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
): Modifier = if (!enabled) {
    this
} else {
    this.then(PressScaleElement(pressedScale = pressedScale))
}

private data class PressScaleElement(
    val pressedScale: Float,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create(): PressScaleNode = PressScaleNode(pressedScale)

    override fun update(node: PressScaleNode) {
        node.pressedScale = pressedScale
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["pressedScale"] = pressedScale
    }
}

/**
 * Zero-composition [Modifier.Node] implementation of tactile press feedback.
 *
 * Reads [LocalReducedMotion] without allocating a per-card composition scope or
 * registering duplicate `ContentObserver`s, and applies scale purely inside
 * `placeWithLayer` (GPU draw phase) for locked 120Hz scrolling.
 */
private class PressScaleNode(
    var pressedScale: Float,
) : Modifier.Node(),
    PointerInputModifierNode,
    LayoutModifierNode,
    CompositionLocalConsumerModifierNode {

    private val scaleAnim = Animatable(1f)
    private var animJob: Job? = null

    private fun animateTo(target: Float) {
        val reducedMotion = currentValueOf(LocalReducedMotion)
        animJob?.cancel()
        animJob = coroutineScope.launch {
            if (reducedMotion) {
                scaleAnim.snapTo(1f)
            } else {
                scaleAnim.animateTo(target, AurelisMotion.MicroSpring)
            }
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        val changes = pointerEvent.changes
        if (changes.any { it.changedToDownIgnoreConsumed() }) {
            if (!currentValueOf(LocalReducedMotion)) {
                animateTo(pressedScale)
            }
        } else if (changes.all { !it.pressed } || changes.any { it.changedToUpIgnoreConsumed() }) {
            if (scaleAnim.targetValue != 1f || scaleAnim.value != 1f) {
                animateTo(1f)
            }
        }
    }

    override fun onCancelPointerInput() {
        if (scaleAnim.targetValue != 1f || scaleAnim.value != 1f) {
            animateTo(1f)
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
            }
        }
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

/**
 * Shared progress provider (`0f..1f`) for draw-phase Liquid Glass shimmers.
 * Reading the [State] inside `Modifier.drawBehind` avoids recomposing cards or
 * skeleton rows on every animation frame while keeping every tile synchronized.
 */
val LocalShimmerProgress = compositionLocalOf<State<Float>?> { null }

/**
 * Provides a single shared infinite shimmer clock to all descendants so Home
 * skeletons and loading artwork tiles animate in unison with zero per-card
 * `rememberInfiniteTransition` overhead.
 */
@Composable
fun ProvideSharedShimmerClock(
    active: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val progressState: State<Float>? = if (active && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "sharedLiquidGlassShimmer")
        transition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sharedShimmerSweep",
        )
    } else {
        null
    }
    CompositionLocalProvider(LocalShimmerProgress provides progressState) {
        content()
    }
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
    val reducedMotion = LocalReducedMotion.current
    val sharedState = LocalShimmerProgress.current
    val progressState: State<Float>? = when {
        reducedMotion -> null
        sharedState != null -> sharedState
        else -> {
            val transition = rememberInfiniteTransition(label = "localLiquidGlassShimmer")
            transition.animateFloat(
                initialValue = -0.35f,
                targetValue = 1.35f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1250, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "localShimmerSweep",
            )
        }
    }
    drawBehind {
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

/** Row-shaped skeleton loader for Search results (replaces square card placeholders). */
@Composable
fun CompactRowSkeletonList(
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val baseColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
    val highlightColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)
    ProvideSharedShimmerClock {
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
                                    baseColor = baseColor.copy(alpha = 0.48f),
                                    highlightColor = highlightColor,
                                ),
                        )
                    }
                }
            }
        }
    }
}
