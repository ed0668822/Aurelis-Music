// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.motion

import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.Haptics
import kotlin.math.PI
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Pure deterministic frame evaluation values read inside `graphicsLayer` / `drawBehind` / Canvas.
 * Never emitted via Compose `StateFlow`, guaranteeing zero recompositions per animation frame.
 */
data class SceneMotionValues(
    val artworkScale: Float,
    val artworkAlpha: Float,
    val figureProgress: Float,
    val secondaryAlpha: Float,
    val secondaryTranslateDp: Float,
    val transitionAlpha: Float,
    val parallaxDp: Float,
    val parallaxRotationDeg: Float,
    val orbitPhase: Float,
) {
    /** Exact integer counter value clamped with no overshoot; immediate final in reduced motion. */
    fun interpolatedCount(target: Long): Long {
        if (target <= 0L) return 0L
        return (target.toDouble() * figureProgress.toDouble()).roundToLong().coerceIn(0L, target)
    }

    /** Bar/chart entry progress with 60ms stagger up to 5 bars (800ms per bar). */
    fun barProgress(
        index: Int,
        elapsedMs: Float,
        reducedMotion: Boolean,
    ): Float {
        if (reducedMotion) return 1f
        val clampedIdx = index.coerceIn(0, 4)
        val startMs = clampedIdx * BAR_STAGGER_MS
        val raw = ((elapsedMs - startMs) / BAR_ENTER_MS).coerceIn(0f, 1f)
        return cubicBezierY(raw, 0.22f, 1.0f, 0.36f, 1.0f)
    }

    companion object {
        const val ARTWORK_ENTER_MS = 700f
        const val FIGURE_DELAY_MS = 180f
        const val FIGURE_ENTER_MS = 900f
        const val SECONDARY_ENTER_MS = 380f
        const val EXIT_TRANSITION_MS = 420f
        const val REDUCED_FADE_MS = 150f
        const val BAR_ENTER_MS = 800f
        const val BAR_STAGGER_MS = 60f
        const val ORBIT_CYCLE_MS = 8_000f
    }
}

/** Pure motion evaluator implementing Section 7 curves of the Replay Master Plan. */
object ReplayAnimationEngine {

    fun evaluateSceneMotion(
        elapsedUs: Long,
        durationUs: Long,
        profile: ReplayMotionProfile,
        reducedMotion: Boolean,
    ): SceneMotionValues {
        val elapsedMs = (elapsedUs.coerceAtLeast(0L) / 1_000f)
        val durationMs = (durationUs.coerceAtLeast(0L) / 1_000f)

        if (reducedMotion) {
            val fadeIn = (elapsedMs / SceneMotionValues.REDUCED_FADE_MS).coerceIn(0f, 1f)
            val fadeOut = if (durationMs > SceneMotionValues.REDUCED_FADE_MS) {
                ((durationMs - elapsedMs) / SceneMotionValues.REDUCED_FADE_MS).coerceIn(0f, 1f)
            } else {
                1f
            }
            return SceneMotionValues(
                artworkScale = 1f,
                artworkAlpha = fadeIn,
                figureProgress = 1f,
                secondaryAlpha = fadeIn,
                secondaryTranslateDp = 0f,
                transitionAlpha = minOf(fadeIn, fadeOut),
                parallaxDp = 0f,
                parallaxRotationDeg = 0f,
                orbitPhase = 0f,
            )
        }

        val artT = (elapsedMs / SceneMotionValues.ARTWORK_ENTER_MS).coerceIn(0f, 1f)
        val artEase = cubicBezierY(artT, 0.22f, 1.0f, 0.36f, 1.0f)

        val figT = ((elapsedMs - SceneMotionValues.FIGURE_DELAY_MS) / SceneMotionValues.FIGURE_ENTER_MS)
            .coerceIn(0f, 1f)
        val figEase = 1f - (1f - figT) * (1f - figT) * (1f - figT)

        val secT = ((elapsedMs - 120f) / SceneMotionValues.SECONDARY_ENTER_MS).coerceIn(0f, 1f)
        val secEase = cubicBezierY(secT, 0.22f, 1.0f, 0.36f, 1.0f)

        val enterAlpha = artEase
        val exitAlpha = if (durationMs > SceneMotionValues.EXIT_TRANSITION_MS &&
            elapsedMs > durationMs - SceneMotionValues.EXIT_TRANSITION_MS
        ) {
            val exitT = ((durationMs - elapsedMs) / SceneMotionValues.EXIT_TRANSITION_MS).coerceIn(0f, 1f)
            cubicBezierY(exitT, 0.4f, 0.0f, 0.2f, 1.0f)
        } else {
            1f
        }

        val driftEnabled = profile.allowsBackgroundDrift
        val orbitCycle = if (driftEnabled) {
            ((elapsedMs % SceneMotionValues.ORBIT_CYCLE_MS) / SceneMotionValues.ORBIT_CYCLE_MS)
        } else {
            0f
        }
        val wave = if (driftEnabled) sin(orbitCycle * 2f * PI.toFloat()) else 0f
        val maxParallax = when (profile) {
            ReplayMotionProfile.ULTRA -> 12f
            ReplayMotionProfile.BALANCED -> 7f
            ReplayMotionProfile.LITE -> 0f
        }
        val maxRotation = when (profile) {
            ReplayMotionProfile.ULTRA -> 2f
            ReplayMotionProfile.BALANCED -> 1f
            ReplayMotionProfile.LITE -> 0f
        }

        return SceneMotionValues(
            artworkScale = 1.08f - 0.08f * artEase,
            artworkAlpha = artEase,
            figureProgress = figEase,
            secondaryAlpha = secEase,
            secondaryTranslateDp = 12f * (1f - secEase),
            transitionAlpha = minOf(enterAlpha, exitAlpha),
            parallaxDp = wave * maxParallax,
            parallaxRotationDeg = wave * maxRotation,
            orbitPhase = orbitCycle,
        )
    }
}

/** Priority order: higher number wins when coalescing impulses within a single frame. */
enum class ReplayHapticPriority(val level: Int) {
    TICK(1),
    TAP(2),
    IMPACT(3),
}

/**
 * Coalesces at most one haptic impulse per frame (highest priority wins), enforces >= 80ms
 * cooldown, suppresses ticks under reduced motion, and stays silent during export/seek/restore.
 */
class ReplayHapticsCoalescer(
    private val minIntervalMs: Long = MIN_INTERVAL_MS,
) {
    private var pendingPriority: ReplayHapticPriority? = null
    private var pendingHaptic: Haptic? = null
    private var lastFiredMs: Long = -minIntervalMs

    fun enqueue(
        priority: ReplayHapticPriority,
        haptic: Haptic,
        reducedMotion: Boolean = false,
        exporting: Boolean = false,
        seekingOrRestoring: Boolean = false,
    ) {
        if (exporting || seekingOrRestoring) return
        if (reducedMotion && priority == ReplayHapticPriority.TICK) return
        val current = pendingPriority
        if (current == null || priority.level > current.level) {
            pendingPriority = priority
            pendingHaptic = haptic
        }
    }

    /** Returns the winning haptic if emitted, or null if coalesced/throttled/suppressed. */
    fun flushFrame(nowMs: Long, sink: (Haptic) -> Unit = {}): Haptic? {
        val chosen = pendingHaptic ?: return null
        pendingPriority = null
        pendingHaptic = null
        if (nowMs - lastFiredMs < minIntervalMs) return null
        lastFiredMs = nowMs
        sink(chosen)
        return chosen
    }

    fun flushFrame(nowMs: Long, haptics: Haptics): Haptic? =
        flushFrame(nowMs) { haptics.play(it) }

    fun reset() {
        pendingPriority = null
        pendingHaptic = null
    }

    companion object {
        const val MIN_INTERVAL_MS: Long = 80L
    }
}

/** Evaluates monotonic cubic Bezier Y for normalized progress [t] in 0..1. */
internal fun cubicBezierY(
    t: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
): Float {
    val x = t.coerceIn(0f, 1f)
    if (x == 0f || x == 1f) return x
    // Binary search parameter u such that bezier(u, x1, x2) == x.
    var low = 0f
    var high = 1f
    var u = x
    repeat(12) {
        u = (low + high) * 0.5f
        val bx = bezierCoord(u, x1, x2)
        if (bx < x) low = u else high = u
    }
    return bezierCoord(u, y1, y2).coerceIn(0f, 1f)
}

private fun bezierCoord(u: Float, p1: Float, p2: Float): Float {
    val inv = 1f - u
    return 3f * inv * inv * u * p1 + 3f * inv * u * u * p2 + u * u * u
}
