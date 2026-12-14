// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.replay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * What a card's content needs to know to animate itself.
 *
 * [showing] is true while the card is the one on screen, and every entrance in
 * this file restarts when it turns true — so a card revisited by swiping back
 * plays its entrance again, the way a story does. [motion] is false under
 * "reduce motion" and when system animations are off, and everything then
 * snaps to its final state instead of moving.
 *
 * The default is "showing, no motion", which is what a card drawn anywhere
 * other than the story (a preview, a test) gets: the finished frame.
 */
@Immutable
internal data class StoryPageState(val showing: Boolean, val motion: Boolean)

internal val LocalStoryPage = compositionLocalOf { StoryPageState(showing = true, motion = false) }

/** How faint content is before its entrance starts, so a card sliding in is never an empty one. */
private const val ENTRANCE_FLOOR = 0.3f
private const val ENTRANCE_BASE_MILLIS = 120
private const val STAGGER_MILLIS = 90

/**
 * 0 → 1 each time the card starts showing, after [delayMillis]. Read it inside
 * a draw or layer block so the animation never recomposes anything.
 */
@Composable
internal fun rememberEntrance(delayMillis: Int = 0, durationMillis: Int = 560): State<Float> {
    val page = LocalStoryPage.current
    val progress = remember { Animatable(if (page.motion) 0f else 1f) }
    LaunchedEffect(page.showing, page.motion) {
        when {
            !page.motion -> progress.snapTo(1f)
            page.showing -> {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(durationMillis, delayMillis, FastOutSlowInEasing))
            }
            else -> progress.snapTo(0f)
        }
    }
    return progress.asState()
}

/** Fades [progress] in and lifts it [rise] into place. */
internal fun Modifier.entrance(progress: State<Float>, rise: Dp = 26.dp): Modifier = graphicsLayer {
    val t = progress.value
    alpha = ENTRANCE_FLOOR + (1f - ENTRANCE_FLOOR) * t
    translationY = (1f - t) * rise.toPx()
}

/**
 * An [entrance] that starts a little after the one before it. Give each block of
 * a card the next [index] and the card builds itself top to bottom instead of
 * arriving as one slab.
 */
@Composable
internal fun Modifier.staggered(index: Int, rise: Dp = 26.dp): Modifier =
    entrance(rememberEntrance(ENTRANCE_BASE_MILLIS + index * STAGGER_MILLIS), rise)

/** A soft 0 → 1 settle with no overshoot, for things that should land gently instead of bouncing. */
@Composable
internal fun rememberPop(delayMillis: Int): State<Float> {
    val page = LocalStoryPage.current
    val progress = remember { Animatable(if (page.motion) 0f else 1f) }
    LaunchedEffect(page.showing, page.motion) {
        when {
            !page.motion -> progress.snapTo(1f)
            page.showing -> {
                progress.snapTo(0f)
                delay(delayMillis.toLong())
                progress.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
            }
            else -> progress.snapTo(0f)
        }
    }
    return progress.asState()
}

/**
 * A slow 0 ↔ 1 for a gentle float. It only runs while the card is showing and
 * motion is allowed — an idle infinite animation on every card would be the
 * kind of cost the story's other motion is careful to avoid.
 */
@Composable
internal fun rememberDrift(periodMillis: Int = 3_800): State<Float> {
    val page = LocalStoryPage.current
    if (!page.showing || !page.motion) return remember { mutableStateOf(0.5f) }
    val transition = rememberInfiniteTransition(label = "replayDrift")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMillis, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift",
    )
}

/**
 * Text that counts up to its final value when the card starts showing.
 *
 * [format] is handed how far along the count is (0 to 1) and returns the whole
 * string for that moment, which is what lets "1h 23m · 41 plays" count both
 * numbers at once, in the same format the final value uses. At 1 it must
 * return the exact final text. Digits are tabular so the line doesn't shimmer
 * as they change.
 */
@Composable
internal fun CountingText(
    format: (Float) -> String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    delayMillis: Int = 0,
    durationMillis: Int = 1_500,
) {
    val progress = rememberCount(delayMillis, durationMillis)
    val tabular = style.copy(fontFeatureSettings = "tnum")
    // The final text is laid out invisibly to reserve its exact size, and the
    // counting text is drawn over it, so neighbours and alignment never jump
    // while the digits change.
    Box(modifier) {
        Text(
            text = format(1f),
            modifier = Modifier.graphicsLayer { alpha = 0f },
            style = tabular,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
        )
        Text(
            text = format(progress.value),
            modifier = Modifier.matchParentSize(),
            style = tabular,
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}

/** The progress of a count: ease-out, so the last digits settle instead of racing. */
@Composable
internal fun rememberCount(delayMillis: Int = 0, durationMillis: Int = 1_500): State<Float> =
    rememberEntrance(delayMillis, durationMillis)

/**
 * A bar that fills from the left to [fraction] of the width it is given, behind
 * whatever is drawn over it. Give it `Modifier.matchParentSize()` inside a Box.
 */
@Composable
internal fun GrowBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Color.White.copy(alpha = 0.14f),
    delayMillis: Int = 200,
) {
    val progress = rememberEntrance(delayMillis, durationMillis = 900)
    Canvas(modifier) {
        val width = size.width * fraction.coerceIn(0.04f, 1f) * progress.value
        drawRoundRect(
            color = color,
            size = Size(width, size.height),
            cornerRadius = CornerRadius(12.dp.toPx()),
        )
    }
}

/**
 * Bouncing level bars, for "this is playing". Compose it only while something
 * is audible: it runs an infinite animation for as long as it is in the tree.
 */
@Composable
internal fun Equalizer(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    bars: Int = 4,
    bpm: Double = 118.0,
    audioPositionMs: Long = -1L,
) {
    val page = LocalStoryPage.current
    if (!page.showing || !page.motion) {
        val restingLevels = listOf(0.42f, 0.82f, 0.62f, 0.36f)
        Canvas(modifier) {
            val barWidth = size.width / (bars * 2f - 1f)
            for (index in 0 until bars) {
                val level = restingLevels[index % restingLevels.size]
                val height = size.height * level
                drawRoundRect(
                    color = color,
                    topLeft = Offset(index * 2f * barWidth, size.height - height),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(barWidth / 2f),
                )
            }
        }
        return
    }
    val beatPeriodMs = 60_000.0 / bpm.coerceIn(60.0, 200.0)
    if (audioPositionMs >= 0L) {
        val phase = (audioPositionMs.toDouble() / beatPeriodMs) * kotlin.math.PI
        val beatPulse = kotlin.math.sin(phase).toFloat().let { it * it }
        Canvas(modifier) {
            val barWidth = size.width / (bars * 2f - 1f)
            for (index in 0 until bars) {
                val harmonic = kotlin.math.sin(phase * (1.0 + index * 0.22) + index * 0.75).toFloat().let { it * it }
                val level = (0.22f + 0.78f * (0.45f * beatPulse + 0.55f * harmonic)).coerceIn(0.20f, 1f)
                val height = size.height * level
                drawRoundRect(
                    color = color,
                    topLeft = Offset(index * 2f * barWidth, size.height - height),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(barWidth / 2f),
                )
            }
        }
        return
    }
    val baseDuration = beatPeriodMs.toInt().coerceIn(280, 760)
    val transition = rememberInfiniteTransition(label = "replayEqualizer")
    val levels = List(bars) { index ->
        transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = baseDuration + index * 85, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
                initialStartOffset = StartOffset(index * (baseDuration / 4)),
            ),
            label = "bar$index",
        )
    }
    Canvas(modifier) {
        val barWidth = size.width / (bars * 2f - 1f)
        levels.forEachIndexed { index, level ->
            val height = size.height * level.value
            drawRoundRect(
                color = color,
                topLeft = Offset(index * 2f * barWidth, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/** Scales [progress] up from [from] while fading in, for a cover that lands rather than appears. */
internal fun Modifier.popIn(progress: State<Float>, from: Float = 0.9f): Modifier = graphicsLayer {
    val t = progress.value
    val scale = from + (1f - from) * t
    scaleX = scale
    scaleY = scale
    alpha = ENTRANCE_FLOOR + (1f - ENTRANCE_FLOOR) * (t * 1.8f).coerceIn(0f, 1f)
}

/** Moves up and down by up to [amplitude] with [drift]; odd [phase]s move the other way. */
internal fun Modifier.floating(drift: State<Float>, amplitude: Dp, phase: Int): Modifier = graphicsLayer {
    val sign = if (phase % 2 == 0) 1f else -1f
    translationY = (drift.value * 2f - 1f) * amplitude.toPx() * sign
}

/** [total] scaled by how far a count has got. Exactly [total] at 1, with no float rounding on the way there. */
internal fun scaled(total: Long, fraction: Float): Long =
    if (fraction >= 1f) total else (total * fraction.toDouble()).toLong()

internal fun scaled(total: Int, fraction: Float): Int =
    if (fraction >= 1f) total else (total * fraction.toDouble()).toInt()
