// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure, deterministic motion, easing, color-blending, and odometer primitives shared by
 * [ReplayScene], live [ReplayStories] haptics, and [exportReplayVideo].
 *
 * All functions depend strictly on explicit inputs (`elapsedMs`, `progress`, etc.) with zero
 * wall-clock reads, zero unseeded randomness, and zero `android.graphics.Color` dependencies so
 * they execute identically on device and in JVM unit tests.
 */
internal object ReplayMotionMath {

    // Unified timing tokens (milliseconds)
    const val MICRO_MS: Int = 120
    const val STANDARD_MS: Int = 360
    const val EMPHASIS_MS: Int = 560
    const val STAGGER_MS: Int = 80
    const val COUNTER_MS: Int = 1_200

    // Shared counter windows used by both canvas drawing and tactile haptics
    const val MINUTES_COUNTER_DELAY_MS: Int = 120
    const val MINUTES_COUNTER_DURATION_MS: Int = 1_200
    const val GENRES_COUNTER_DELAY_MS: Int = 180
    const val GENRES_COUNTER_DURATION_MS: Int = 900
    const val DISCOVERIES_COUNTER_DELAY_MS: Int = 110
    const val DISCOVERIES_COUNTER_DURATION_MS: Int = 1_100

    // Card-dealing subtle overshoot spring (damping ≈ 0.80)
    const val CARD_SPRING_DAMPING: Float = 0.80f
    const val CARD_SPRING_FREQ: Float = 9.5f

    const val BEAT_PULSE_GAIN: Float = 0.40f

    fun clamp01(value: Float): Float = when {
        value.isNaN() || value <= 0f -> 0f
        value >= 1f -> 1f
        else -> value
    }

    fun lerp(start: Float, end: Float, fraction: Float): Float {
        val t = clamp01(fraction)
        return start + (end - start) * t
    }

    fun easeOutCubic(t: Float): Float {
        val u = clamp01(t)
        val inv = 1f - u
        return 1f - inv * inv * inv
    }

    fun easeOutCubic(elapsedMs: Long, delayMs: Int, durationMs: Int): Float {
        if (durationMs <= 0) return if (elapsedMs >= delayMs) 1f else 0f
        val raw = (elapsedMs - delayMs).toFloat() / durationMs.toFloat()
        return easeOutCubic(raw)
    }

    fun easeInOutCubic(t: Float): Float {
        val u = clamp01(t)
        return if (u < 0.5f) {
            4f * u * u * u
        } else {
            val f = -2f * u + 2f
            1f - (f * f * f) / 2f
        }
    }

    fun easeOutQuart(t: Float): Float {
        val u = clamp01(t)
        val inv = 1f - u
        return 1f - inv * inv * inv * inv
    }

    /**
     * Deterministic staggered entrance progress in `[0, 1]` for item [index].
     */
    fun staggerProgress(
        elapsedMs: Long,
        index: Int,
        baseDelayMs: Int = 0,
        stepMs: Int = STAGGER_MS,
        durationMs: Int = EMPHASIS_MS,
    ): Float = easeOutCubic(elapsedMs, baseDelayMs + index.coerceAtLeast(0) * stepMs, durationMs)

    /**
     * Analytic damped-spring step response normalized to start at `0f` (`t <= 0`) and settle
     * exactly at `1f` (`t >= 1`). When [dampingRatio] is ~0.80 (card dealing), produces a
     * restrained ~1.5–3% settle overshoot; when `>= 1f`, settles monotonically without overshoot.
     */
    fun dampedSpring(
        t: Float,
        dampingRatio: Float = CARD_SPRING_DAMPING,
        angularFreq: Float = CARD_SPRING_FREQ,
    ): Float {
        if (t.isNaN() || t <= 0f) return 0f
        if (t >= 1f) return 1f
        val zeta = dampingRatio.coerceIn(0.35f, 1.5f).toDouble()
        val omega = angularFreq.coerceAtLeast(1f).toDouble()
        val raw = springRaw(t.toDouble(), zeta, omega)
        val end = springRaw(1.0, zeta, omega)
        // Smoothly pull the tail so f(1) == 1f continuously with no end snap
        val correction = (1.0 - end) * (t.toDouble() * t.toDouble())
        return (raw + correction).toFloat()
    }

    private fun springRaw(t: Double, zeta: Double, omega: Double): Double = when {
        zeta < 1.0 -> {
            val wd = omega * kotlin.math.sqrt(1.0 - zeta * zeta)
            val decay = exp(-zeta * omega * t)
            1.0 - decay * (cos(wd * t) + (zeta * omega / wd) * sin(wd * t))
        }
        zeta == 1.0 -> {
            val decay = exp(-omega * t)
            1.0 - decay * (1.0 + omega * t)
        }
        else -> {
            val root = kotlin.math.sqrt(zeta * zeta - 1.0)
            val r1 = -omega * (zeta - root)
            val r2 = -omega * (zeta + root)
            val c1 = r2 / (r2 - r1)
            val c2 = -r1 / (r2 - r1)
            1.0 - (c1 * exp(r1 * t) + c2 * exp(r2 * t))
        }
    }

    /** Normalized ease-out counter progress shared by canvas rendering and counter haptics. */
    fun counterProgress(elapsedMs: Long, delayMs: Int, durationMs: Int): Float =
        easeOutCubic(elapsedMs, delayMs, durationMs)

    /** Exact integer count at [elapsedMs]; guaranteed to equal [target] once finished. */
    fun counterValue(target: Long, elapsedMs: Long, delayMs: Int, durationMs: Int): Long {
        val safeTarget = target.coerceAtLeast(0L)
        if (safeTarget == 0L) return 0L
        val p = counterProgress(elapsedMs, delayMs, durationMs)
        return if (p >= 1f) safeTarget else (safeTarget * p.toDouble()).toLong()
    }

    /** Continuous breathing wave synchronized to track BPM for aura modulation. */
    fun beatPulse(
        elapsedMs: Long,
        bpm: Double,
        playing: Boolean,
        motion: Boolean,
        gain: Float = BEAT_PULSE_GAIN,
    ): Float {
        if (!playing || !motion) return 0f
        var pulseBpm = bpm.coerceIn(60.0, 200.0)
        while (pulseBpm > 110.0) pulseBpm /= 2.0
        val beatPeriodMs = 60_000.0 / pulseBpm
        val ramp = easeOutCubic(elapsedMs, 0, 900)
        return (0.5 - 0.5 * cos(2.0 * PI * elapsedMs / beatPeriodMs)).toFloat() * gain * ramp
    }

    /** Pure ARGB alpha override without calling `android.graphics.Color`. */
    fun withAlphaArgb(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    /** Pure channel-wise ARGB linear interpolation. */
    fun lerpArgb(from: Int, to: Int, fraction: Float): Int {
        val t = clamp01(fraction)
        if (t <= 0f) return from
        if (t >= 1f) return to
        val a1 = (from ushr 24) and 0xFF
        val r1 = (from ushr 16) and 0xFF
        val g1 = (from ushr 8) and 0xFF
        val b1 = from and 0xFF
        val a2 = (to ushr 24) and 0xFF
        val r2 = (to ushr 16) and 0xFF
        val g2 = (to ushr 8) and 0xFF
        val b2 = to and 0xFF
        val a = (a1 + (a2 - a1) * t).roundToInt().coerceIn(0, 255)
        val r = (r1 + (r2 - r1) * t).roundToInt().coerceIn(0, 255)
        val g = (g1 + (g2 - g1) * t).roundToInt().coerceIn(0, 255)
        val b = (b1 + (b2 - b1) * t).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** WCAG 2.1 relative luminance for an opaque ARGB color. */
    fun relativeLuminance(argb: Int): Double {
        fun linear(channel: Int): Double {
            val s = channel / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = linear((argb ushr 16) and 0xFF)
        val g = linear((argb ushr 8) and 0xFF)
        val b = linear(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG 2.1 contrast ratio between two opaque ARGB colors in `[1.0, 21.0]`. */
    fun contrastRatio(foregroundArgb: Int, backgroundArgb: Int): Double {
        val l1 = relativeLuminance(foregroundArgb)
        val l2 = relativeLuminance(backgroundArgb)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * One slot of a rolling odometer display.
     * For numeric slots, [currentDigit] rolls upward into [nextDigit] by [fraction] in `[0, 1)`.
     */
    data class OdometerSlot(
        val currentDigit: Int,
        val nextDigit: Int,
        val fraction: Float,
        val isSeparator: Boolean = false,
        val symbol: Char = '0',
    )

    /**
     * Formats [targetValue] with optional thousands grouping and computes per-digit rolling
     * wheels driven purely by [progress] in `[0, 1]`.
     *
     * At `progress == 1f`, every digit slot has `fraction == 0f` and exact target digit, so the
     * settled value is guaranteed to match `grouped(targetValue)` with zero drift or shimmer.
     */
    fun odometerSlots(
        targetValue: Long,
        progress: Float,
        groupSeparator: Char = ',',
    ): List<OdometerSlot> {
        val safeTarget = targetValue.coerceAtLeast(0L)
        val targetDigits = safeTarget.toString()
        val p = clamp01(progress)
        val totalDigits = targetDigits.length
        val continuousValue = safeTarget.toDouble() * p.toDouble()

        val result = ArrayList<OdometerSlot>(totalDigits + totalDigits / 3)
        for (index in 0 until totalDigits) {
            val remainingFromRight = totalDigits - index
            if (index > 0 && remainingFromRight % 3 == 0) {
                result += OdometerSlot(
                    currentDigit = 0,
                    nextDigit = 0,
                    fraction = 0f,
                    isSeparator = true,
                    symbol = groupSeparator,
                )
            }
            if (p >= 1f) {
                val d = targetDigits[index] - '0'
                result += OdometerSlot(currentDigit = d, nextDigit = d, fraction = 0f, symbol = targetDigits[index])
            } else {
                val placePower = 10.0.pow((remainingFromRight - 1).toDouble())
                val wheelPosition = continuousValue / placePower
                val whole = floor(wheelPosition).toLong()
                val frac = (wheelPosition - whole).toFloat().coerceIn(0f, 0.9999f)
                val curr = (whole % 10L).toInt()
                val next = (curr + 1) % 10
                result += OdometerSlot(
                    currentDigit = curr,
                    nextDigit = next,
                    fraction = frac,
                    symbol = ('0'.code + curr).toChar(),
                )
            }
        }
        return result
    }

    /** Radius of a centered circular wipe revealing the full `[width] × [height]` viewport. */
    fun wipeRadius(progress: Float, width: Float, height: Float): Float =
        hypot(width * 0.5f, height * 0.5f) * easeInOutCubic(progress)

    /** Pure ease-out-back curve (~8% overshoot) strictly clamped to `[0, 1]` input. */
    fun easeOutBack(t: Float): Float {
        val u = clamp01(t) - 1f
        val c1 = 1.5f
        val c3 = c1 + 1f
        return 1f + c3 * u * u * u + c1 * u * u
    }
}
