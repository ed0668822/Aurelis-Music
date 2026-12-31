// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.motion

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.aurelis.ui.haptics.Haptic
import java.util.TreeMap
import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** Emphasised or plain text segment inside [KineticText]. */
data class ReplayHeadlineRun(val text: String, val bold: Boolean = false)

/**
 * Elapsed time on the active story scene in milliseconds, sourced from the single
 * monotonic [ReplaySceneClock]. Reading [elapsed] exclusively inside `graphicsLayer`
 * or `drawBehind` keeps per-frame motion out of full-screen recomposition.
 */
class SlideClock(
    val elapsed: () -> Float,
    val reduceMotion: Boolean,
    val beats: HapticBeats? = null,
) {
    /** Registers [haptic] to strike at [atMs] into the active scene. */
    fun beat(atMs: Long, haptic: Haptic) {
        beats?.add(atMs, haptic)
    }
}

val LocalSlideClock = compositionLocalOf { SlideClock({ Float.MAX_VALUE }, reduceMotion = true) }

/** Maps a [Haptic] impulse onto Replay's coalescer priority levels. */
fun Haptic.toReplayHapticPriority(): ReplayHapticPriority = when (this) {
    Haptic.Slam, Haptic.ChapterDrop -> ReplayHapticPriority.IMPACT
    Haptic.Tap, Haptic.Select, Haptic.HoldPause -> ReplayHapticPriority.TAP
    else -> ReplayHapticPriority.TICK
}

/**
 * Per-scene haptic schedule populated by scene animations and sampled by the story clock.
 * When multiple beats share a timestamp or frame interval, the strongest impulse wins.
 */
class HapticBeats {
    private val at = TreeMap<Long, Haptic>()

    fun add(atMs: Long, haptic: Haptic) {
        if (atMs < 0L) return
        val had = at[atMs]
        if (had == null || weight(haptic) > weight(had)) {
            at[atMs] = haptic
        }
    }

    /** Strongest beat strictly after [afterMs] and up to/including [untilMs]. */
    fun strongestBetween(afterMs: Float, untilMs: Float): Haptic? {
        if (untilMs <= afterMs) return null
        val from = floor(afterMs).toLong() + 1L
        val to = floor(untilMs).toLong()
        if (to < from) return null
        return at.subMap(from, true, to, true).values.maxByOrNull(::weight)
    }

    private fun weight(haptic: Haptic): Int = when (haptic) {
        Haptic.Slam, Haptic.ChapterDrop -> 3
        Haptic.Tap, Haptic.Select, Haptic.HoldPause -> 2
        else -> 1
    }
}

// ── Curves (pure, JVM-testable) ──────────────────────────────────────────────

/** Normalized 0..1 progress of [t] across [start]..[start]+[duration]. */
fun window(t: Float, start: Long, duration: Long): Float =
    ((t - start) / duration.coerceAtLeast(1L)).coerceIn(0f, 1f)

fun easeOutCubic(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    val inv = 1f - c
    return 1f - inv * inv * inv
}

fun easeInOutCubic(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return if (c < 0.5f) {
        4f * c * c * c
    } else {
        val k = -2f * c + 2f
        1f - (k * k * k) / 2f
    }
}

/** Spring-like overshoot landing curve. */
fun easeOutBack(x: Float, overshoot: Float = 1.70158f): Float {
    val c = x.coerceIn(0f, 1f)
    val c3 = overshoot + 1f
    val y = c - 1f
    return 1f + c3 * y * y * y + overshoot * y * y
}

/** Binary search inverse for a rising [curve] over 0..1. */
fun inverseOf(curve: (Float) -> Float, y: Float): Float {
    val target = y.coerceIn(0f, 1f)
    var lo = 0f
    var hi = 1f
    repeat(24) {
        val mid = (lo + hi) * 0.5f
        if (curve(mid) < target) lo = mid else hi = mid
    }
    return (lo + hi) * 0.5f
}

// ── Layer Modifiers ──────────────────────────────────────────────────────────

/** Arrives at [start] with soft overshoot, or immediately when reduced motion is enabled. */
fun Modifier.enter(
    clock: SlideClock,
    start: Long,
    duration: Long = 520L,
    fromY: Dp = 32.dp,
    fromX: Dp = 0.dp,
    fromScale: Float = 1f,
    fromRotation: Float = 0f,
    haptic: Haptic? = Haptic.Tick,
): Modifier {
    if (clock.reduceMotion) return this
    if (haptic != null) clock.beat(start + duration * 45L / 100L, haptic)
    return graphicsLayer {
        val p = window(clock.elapsed(), start, duration)
        alpha = easeOutCubic((p * 1.6f).coerceAtMost(1f))
        val e = easeOutBack(p)
        translationY = fromY.toPx() * (1f - e)
        translationX = fromX.toPx() * (1f - e)
        val s = fromScale + (1f - fromScale) * e
        scaleX = s
        scaleY = s
        rotationZ = fromRotation * (1f - e)
    }
}

/** High-impact reveal dropping down from [from] scale with brief damped shake on landing. */
fun Modifier.slam(
    clock: SlideClock,
    start: Long,
    duration: Long = 460L,
    from: Float = 2.4f,
): Modifier {
    if (clock.reduceMotion) return this
    clock.beat(start + duration * 6L / 10L, Haptic.Slam)
    return graphicsLayer {
        val t = clock.elapsed()
        val p = window(t, start, duration)
        alpha = easeOutCubic((p * 2.2f).coerceAtMost(1f))
        val s = from + (1f - from) * easeOutBack(p, overshoot = 1.2f)
        scaleX = s
        scaleY = s
        val after = t - start - duration
        if (after in 0f..SHAKE_MS) {
            val decay = exp(-after / 90f)
            translationX = sin(after / 14f) * 12.dp.toPx() * decay
            rotationZ = sin(after / 19f) * 2.0f * decay
        }
    }
}

/** Jolts a container briefly when a [slam] lands at [at]. */
fun Modifier.shake(clock: SlideClock, at: Long): Modifier = graphicsLayer {
    if (clock.reduceMotion) return@graphicsLayer
    val after = clock.elapsed() - at
    if (after in 0f..SHAKE_MS) {
        val decay = exp(-after / 110f)
        translationX = sin(after / 11f) * 6.dp.toPx() * decay
        translationY = cos(after / 13f) * 4.dp.toPx() * decay
    }
}

/** Gentle breathing pulse after [start]. */
fun Modifier.breathe(
    clock: SlideClock,
    start: Long,
    amount: Float = 0.025f,
    periodMs: Float = 2_600f,
): Modifier = graphicsLayer {
    if (clock.reduceMotion) return@graphicsLayer
    val after = clock.elapsed() - start
    if (after <= 0f) return@graphicsLayer
    val ramp = (after / 600f).coerceAtMost(1f)
    val s = 1f + amount * ramp * sin(2f * PI.toFloat() * after / periodMs)
    scaleX = s
    scaleY = s
}

// ── Composables ──────────────────────────────────────────────────────────────

/** Word-by-word kinetic text entrance driven by [LocalSlideClock]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KineticText(
    runs: List<ReplayHeadlineRun>,
    start: Long,
    style: TextStyle,
    modifier: Modifier = Modifier,
    stagger: Long = 50L,
    color: Color = Color.White,
    center: Boolean = true,
) {
    val clock = LocalSlideClock.current
    val words = remember(runs) {
        runs.flatMap { run ->
            run.text.split(' ').filter { it.isNotEmpty() }.map { it to run.bold }
        }
    }
    val gap = (style.fontSize.value * 0.22f).coerceAtLeast(3f).dp
    FlowRow(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = runs.joinToString(" ") { it.text }
        },
        horizontalArrangement = if (center) {
            Arrangement.spacedBy(gap, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(gap)
        },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        words.forEachIndexed { index, (word, bold) ->
            Text(
                text = word,
                style = style,
                fontWeight = if (bold) FontWeight.W800 else FontWeight.W500,
                color = if (bold) color else color.copy(alpha = 0.84f),
                modifier = Modifier.enter(
                    clock = clock,
                    start = start + index * stagger,
                    fromY = 26.dp,
                    fromRotation = if (index % 2 == 0) 6f else -4f,
                ),
            )
        }
    }
}

/**
 * Counts up to [target] between [start] and [start]+[duration].
 * Only this text recomposes when the displayed integer changes.
 */
@Composable
fun CountUp(
    target: Long,
    start: Long,
    duration: Long,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    format: (Long) -> String,
) {
    val clock = LocalSlideClock.current
    val safeTarget = target.coerceAtLeast(0L)
    if (!clock.reduceMotion && safeTarget > 0L) {
        for (k in 1 until COUNT_TICKS) {
            val p = 1.0 - cbrt(1.0 - k.toDouble() / COUNT_TICKS)
            clock.beat(start + (duration * p).toLong(), Haptic.Tick)
        }
    }
    clock.beat(start + duration, Haptic.Tap)
    val shown by remember(safeTarget, start, duration, clock) {
        derivedStateOf {
            if (clock.reduceMotion) safeTarget
            else ReplayTimeline.count(safeTarget, clock.elapsed(), start, duration)
        }
    }
    Text(text = format(shown), style = style, color = color, modifier = modifier)
}

/** Pre-allocated confetti burst drawn in `drawBehind` with zero per-frame allocations. */
@Composable
fun Burst(
    at: Long,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    count: Int = 52,
    seed: Int = 7,
) {
    val clock = LocalSlideClock.current
    if (clock.reduceMotion || colors.isEmpty()) return
    val parts = remember(count, seed) {
        val random = Random(seed)
        FloatArray(count * 5) { i ->
            when (i % 5) {
                0 -> random.nextFloat() * 2f * PI.toFloat()
                1 -> 0.45f + random.nextFloat() * 0.75f
                2 -> random.nextFloat() * 360f
                3 -> 4f + random.nextFloat() * 6.5f
                else -> random.nextFloat()
            }
        }
    }
    Spacer(
        modifier.drawBehind {
            val t = (clock.elapsed() - at) / 1_000f
            if (t < 0f || t > BURST_SECONDS) return@drawBehind
            val ratio = t / BURST_SECONDS
            val fade = 1f - ratio * ratio
            val reach = size.minDimension * 0.5f
            val gravity = reach * 0.9f
            for (i in 0 until count) {
                val b = i * 5
                val angle = parts[b]
                val speed = parts[b + 1] * reach * 1.7f
                val drag = 1f - exp(-t * 3.2f)
                val x = center.x + cos(angle) * speed * drag / 3.2f
                val y = center.y + sin(angle) * speed * drag / 3.2f + gravity * t * t * 0.5f
                val side = parts[b + 3].dp.toPx()
                val color = colors[(parts[b + 4] * colors.size).toInt().coerceIn(0, colors.lastIndex)]
                    .copy(alpha = fade)
                if (parts[b + 4] > 0.5f) {
                    rotate(parts[b + 2] + t * 540f, Offset(x, y)) {
                        drawRect(
                            color = color,
                            topLeft = Offset(x - side * 0.5f, y - side * 0.25f),
                            size = Size(side, side * 0.5f),
                        )
                    }
                } else {
                    drawCircle(color = color, radius = side / 2.6f, center = Offset(x, y))
                }
            }
        },
    )
}

/** Slowly rotating concentric arc rings behind hero subjects. */
@Composable
fun OrbitRings(
    start: Long,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val clock = LocalSlideClock.current
    Spacer(
        modifier.drawBehind {
            val t = clock.elapsed()
            val grow = if (clock.reduceMotion) 1f else easeOutCubic(window(t, start, 900L))
            if (grow <= 0f) return@drawBehind
            val turn = if (clock.reduceMotion) 0f else t / 40f
            val base = size.minDimension * 0.5f
            for (i in 0 until 3) {
                val radius = base * (0.62f + i * 0.17f) * grow
                rotate(turn * (if (i % 2 == 0) 1f else -0.7f) + i * 40f) {
                    drawArc(
                        color = color.copy(alpha = 0.52f - i * 0.13f),
                        startAngle = 0f,
                        sweepAngle = 250f - i * 50f,
                        useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = (2.5f - i * 0.5f).dp.toPx()),
                    )
                }
            }
        },
    )
}

private const val SHAKE_MS = 420f
private const val BURST_SECONDS = 1.6f
private const val COUNT_TICKS = 14
