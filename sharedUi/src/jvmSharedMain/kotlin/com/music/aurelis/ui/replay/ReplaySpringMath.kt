// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spring stiffness and damping-ratio pair for deterministic Replay choreography.
 */
@Immutable
data class SpringPreset(
    val stiffness: Float,
    val dampingRatio: Float,
)

/**
 * Deterministic motion snapshot for a Replay chapter at a specific timestamp.
 * Shared by canvas rendering and JVM frame-progression tests.
 */
@Immutable
data class ReplayFrameMotionSample(
    val chapter: ReplayChapterId,
    val elapsedMs: Long,
    val heroProgress: Float,
    val heroOffsetY: Float,
    val heroScale: Float,
    val staggerProgress: Float,
    val ambientFloatY: Float,
    val accentPhaseDeg: Float,
    val counterProgress: Float,
)

/**
 * Pure, deterministic spring and cubic-Bezier math shared by live Replay chapters,
 * static poster renders, and frame-by-frame video export.
 *
 * Zero `android.*` or wall-clock dependencies: identical inputs always produce identical floats.
 */
object ReplaySpringMath {

    val ChapterHero: SpringPreset = SpringPreset(stiffness = 85f, dampingRatio = 0.78f)
    val RankStagger: SpringPreset = SpringPreset(stiffness = 120f, dampingRatio = 0.76f)
    val VinylReveal: SpringPreset = SpringPreset(stiffness = 68f, dampingRatio = 0.74f)
    val GlassPill: SpringPreset = SpringPreset(stiffness = 140f, dampingRatio = 0.80f)
    val BeatPulse: SpringPreset = SpringPreset(stiffness = 220f, dampingRatio = 0.72f)
    val Effects: SpringPreset = SpringPreset(stiffness = 1_600f, dampingRatio = 1.0f)
    val ReducedMotion: SpringPreset = SpringPreset(stiffness = 1_200f, dampingRatio = 1.0f)

    private const val SETTLE_EPSILON = 1e-4
    private const val MAX_EVAL_SECONDS = 10.0

    /**
     * Evaluates a unit-step damped harmonic oscillator at [tSec] seconds (`0 -> 1`).
     * Supports underdamped (`dampingRatio < 1`), critically damped (`dampingRatio == 1`),
     * and overdamped (`dampingRatio > 1`) regimes analytically with zero integration drift.
     */
    fun evalSpring(tSec: Float, stiffness: Float, dampingRatio: Float): Float {
        if (tSec.isNaN() || tSec <= 0f) return 0f
        val t = tSec.toDouble()
        if (t >= MAX_EVAL_SECONDS) return 1f

        val k = stiffness.coerceAtLeast(1f).toDouble()
        val zeta = dampingRatio.coerceIn(0.05f, 4.0f).toDouble()
        val omega0 = sqrt(k)

        val value: Double
        val envelope: Double
        when {
            abs(zeta - 1.0) < 1e-5 -> {
                val decay = exp(-omega0 * t)
                value = 1.0 - decay * (1.0 + omega0 * t)
                envelope = decay * (1.0 + omega0 * t)
            }
            zeta < 1.0 -> {
                val omegaD = omega0 * sqrt(1.0 - zeta * zeta)
                val decay = exp(-zeta * omega0 * t)
                val trig = cos(omegaD * t) + (zeta * omega0 / omegaD) * sin(omegaD * t)
                value = 1.0 - decay * trig
                envelope = decay * (1.0 + zeta * omega0 / omegaD)
            }
            else -> {
                val root = sqrt(zeta * zeta - 1.0)
                val r1 = -omega0 * (zeta - root)
                val r2 = -omega0 * (zeta + root)
                val c1 = r2 / (r2 - r1)
                val c2 = -r1 / (r2 - r1)
                val tail = c1 * exp(r1 * t) + c2 * exp(r2 * t)
                value = 1.0 - tail
                envelope = abs(tail)
            }
        }

        return if (envelope < SETTLE_EPSILON && abs(1.0 - value) < SETTLE_EPSILON) {
            1f
        } else {
            value.toFloat()
        }
    }

    /** Convenience overload evaluating a [SpringPreset] at [tSec] seconds. */
    fun evalSpring(tSec: Float, preset: SpringPreset): Float =
        evalSpring(tSec, preset.stiffness, preset.dampingRatio)

    /**
     * Evaluates a [SpringPreset] from [elapsedMs] after [delayMs], switching to [ReducedMotion]
     * when [reducedMotion] is enabled so transitions settle smoothly without overshoot.
     */
    fun evalSpring(
        elapsedMs: Long,
        delayMs: Int,
        preset: SpringPreset,
        reducedMotion: Boolean = false,
    ): Float {
        val dtMs = elapsedMs - delayMs.toLong()
        if (dtMs <= 0L) return 0f
        val active = if (reducedMotion) ReducedMotion else preset
        return evalSpring(dtMs / 1_000f, active.stiffness, active.dampingRatio)
    }

    /**
     * Smooth sinusoidal ambient wave in `[-1, 1]` used to keep settled Replay chapters
     * visibly alive between entrance completion and chapter end. Returns `0f` under
     * [reducedMotion].
     */
    fun ambientWave(
        elapsedMs: Long,
        periodMs: Double,
        phaseRad: Double = 0.0,
        reducedMotion: Boolean = false,
    ): Float {
        if (reducedMotion || periodMs <= 0.0) return 0f
        val safeMs = elapsedMs.coerceAtLeast(0L).toDouble()
        return sin((safeMs / periodMs) * (2.0 * PI) + phaseRad).toFloat()
    }

    /**
     * Evaluates the primary deterministic motion channels of [chapter] at [elapsedMs].
     * Under [reducedMotion], returns the settled hero state at [ReplayChapterId.heroHoldMillis]
     * with zero ambient float or rotation drift.
     */
    fun sampleReplayFrameMotion(
        chapter: ReplayChapterId,
        elapsedMs: Long,
        reducedMotion: Boolean = false,
        audioRms: Float = 0f,
    ): ReplayFrameMotionSample {
        val safeTime = if (reducedMotion) chapter.heroHoldMillis() else elapsedMs.coerceAtLeast(0L)
        val rms = if (reducedMotion) 0f else audioRms.coerceIn(0f, 1f)

        val heroDelay = when (chapter) {
            ReplayChapterId.INTRO -> 70
            ReplayChapterId.MINUTES -> 110
            ReplayChapterId.ARTISTS -> 90
            ReplayChapterId.SONGS -> 80
            ReplayChapterId.ALBUMS -> 150
            ReplayChapterId.GENRES -> 120
            ReplayChapterId.MOMENTS -> 120
            ReplayChapterId.PERSONALITY -> 40
            ReplayChapterId.DISCOVERIES -> 110
            ReplayChapterId.SUMMARY -> 40
        }
        val heroPreset = if (chapter == ReplayChapterId.ALBUMS) VinylReveal else ChapterHero
        val heroP = if (reducedMotion) 1f else evalSpring(safeTime, heroDelay, heroPreset, reducedMotion = false)

        val staggerDelay = when (chapter) {
            ReplayChapterId.SONGS -> 1_680
            ReplayChapterId.ARTISTS -> 920
            ReplayChapterId.MINUTES -> 760
            ReplayChapterId.PERSONALITY -> 560
            else -> 260
        }
        val staggerP = if (reducedMotion) 1f else evalSpring(safeTime, staggerDelay, RankStagger, reducedMotion = false)

        val ambientFloatY = ambientWave(safeTime, 3_400.0, phaseRad = chapter.ordinal * 0.65, reducedMotion = reducedMotion) * 3.5f
        val heroOffsetY = if (reducedMotion) 0f else (1f - heroP) * 20f + ambientFloatY
        val heroScale = if (reducedMotion) {
            1f
        } else {
            (0.90f + 0.10f * heroP) + ambientWave(safeTime, 2_800.0, phaseRad = 0.8, reducedMotion = false) * 0.015f + rms * 0.03f
        }
        val accentPhaseDeg = when {
            reducedMotion -> 0f
            chapter == ReplayChapterId.ALBUMS -> ((safeTime / 1_000f) * 18f) % 360f
            chapter == ReplayChapterId.PERSONALITY -> sin(safeTime / 2_800.0).toFloat() * 34f
            else -> ((safeTime % 6_400L).toFloat() / 6_400f) * 360f
        }
        val counterProgress = if (reducedMotion) {
            1f
        } else {
            val raw = ((safeTime - 120L).toFloat() / 1_200f).coerceIn(0f, 1f)
            easeOutExpoCubic(raw)
        }

        return ReplayFrameMotionSample(
            chapter = chapter,
            elapsedMs = safeTime,
            heroProgress = heroP,
            heroOffsetY = heroOffsetY,
            heroScale = heroScale,
            staggerProgress = staggerP,
            ambientFloatY = ambientFloatY,
            accentPhaseDeg = accentPhaseDeg,
            counterProgress = counterProgress,
        )
    }

    /**
     * Evaluates a CSS/Compose cubic-Bezier easing curve `P0(0,0), P1(x1,y1), P2(x2,y2), P3(1,1)`
     * for normalized progress [t] in `[0, 1]`.
     */
    fun cubicBezier(t: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        if (t.isNaN() || t <= 0f) return 0f
        if (t >= 1f) return 1f

        val targetX = t.toDouble()
        val cx1 = x1.coerceIn(0f, 1f).toDouble()
        val cx2 = x2.coerceIn(0f, 1f).toDouble()
        val cy1 = y1.toDouble()
        val cy2 = y2.toDouble()

        fun sampleCurve(u: Double, p1: Double, p2: Double): Double {
            val inv = 1.0 - u
            return 3.0 * inv * inv * u * p1 + 3.0 * inv * u * u * p2 + u * u * u
        }

        fun sampleDerivative(u: Double, p1: Double, p2: Double): Double {
            val inv = 1.0 - u
            return 3.0 * inv * inv * p1 + 6.0 * inv * u * (p2 - p1) + 3.0 * u * u * (1.0 - p2)
        }

        // Fast Newton-Raphson search for u such that sampleCurve(u, cx1, cx2) == targetX
        var u = targetX
        var converged = false
        for (i in 0 until 8) {
            val err = sampleCurve(u, cx1, cx2) - targetX
            if (abs(err) < 1e-6) {
                converged = true
                break
            }
            val deriv = sampleDerivative(u, cx1, cx2)
            if (abs(deriv) < 1e-6) break
            u = (u - err / deriv).coerceIn(0.0, 1.0)
        }

        // Guaranteed monotonic bisection fallback
        if (!converged) {
            var lo = 0.0
            var hi = 1.0
            u = targetX
            for (i in 0 until 20) {
                val x = sampleCurve(u, cx1, cx2)
                if (abs(x - targetX) < 1e-6) break
                if (x < targetX) lo = u else hi = u
                u = (lo + hi) * 0.5
            }
        }

        return sampleCurve(u, cy1, cy2).toFloat()
    }

    /** Editorial deceleration curve `CubicBezier(0.16, 1, 0.3, 1)` used by the Minutes counter. */
    fun easeOutExpoCubic(t: Float): Float = cubicBezier(t, 0.16f, 1f, 0.3f, 1f)
}
