// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.equalizer

import com.music.aurelis.playback.audio.AudioBlock
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Double-precision DSP engine adapted from Mornye's `ParametricEqualizerDsp`.
 *
 * Runs cleanly on Aurelis's Float32 [AudioBlock] pipeline (and PCM16 fallback) with:
 * - Zero-touch passthrough when disabled and settled (preserves bit-exactness).
 * - Smooth 5 ms linear ramp on biquad coefficients, input gain, and stereo balance
 *   (no clicks or pops during slider drags, preset switches, or device changes).
 * - Cascaded RBJ Audio EQ Cookbook biquads (Direct Form II Transposed) in 64-bit
 *   floating point for both graphic (5/10/15/31 bands) and parametric (up to 20 filters).
 * - Stereo balance trim.
 * - Optional stereo-linked feed-forward dynamics compressor (threshold, ratio, attack, release).
 * - Optional Mornye −0.5 dBFS (`0.9440609`) stereo-linked peak limiter (instant attack, 60 ms release).
 *
 * Threading: [configureSettings] is called from the UI/service thread to publish an immutable
 * [Plan] via `@Volatile`. All DSP state arrays are owned exclusively by the audio thread with
 * zero steady-state allocations.
 */
class MornyeEqualizerDsp {

    private class Plan(
        val enabled: Boolean,
        val inputGainLinear: Double,
        val balance: Double,
        val filters: List<MornyeEqualizerFilter>,
        val peaksOnly: Boolean,
        val limiter: Boolean,
        val compressor: Boolean,
        val thresholdDb: Double,
        val ratio: Double,
        val attackMs: Double,
        val releaseMs: Double,
    ) {
        companion object {
            val OFF = Plan(
                enabled = false,
                inputGainLinear = 1.0,
                balance = 0.0,
                filters = emptyList(),
                peaksOnly = false,
                limiter = false,
                compressor = false,
                thresholdDb = -18.0,
                ratio = 3.0,
                attackMs = 10.0,
                releaseMs = 150.0,
            )
        }
    }

    @Volatile
    private var publishedPlan: Plan = Plan.OFF

    private var builtPlan: Plan? = null
    private var sampleRate = 0.0
    private var channelCount = 0

    // Audio-thread-owned biquad cascade state (Double precision).
    private var sectionCount = 0
    private var coefficients = DoubleArray(0)
    private var targets = DoubleArray(0)
    private var state = DoubleArray(0)

    private var ramp = 0
    private var gain = 1.0
    private var targetGain = 1.0
    private var balance = 0.0
    private var targetBalance = 0.0

    // Dynamics state (audio-thread-owned).
    private var peakGain = 1.0
    private var peakReleaseCoeff = 0.0
    private var compEnvDb = -96.0
    private var compAttackCoeff = 0.0
    private var compReleaseCoeff = 0.0
    private var frameScratch = DoubleArray(0)

    val isEnabled: Boolean
        get() = publishedPlan.enabled

    val hasInternalLimiter: Boolean
        get() = publishedPlan.enabled && publishedPlan.limiter

    /**
     * True when the most recent processed block was modified by the equalizer.
     */
    var isShaping: Boolean = false
        private set

    fun configureSettings(settings: MornyeEqualizerSettings) {
        if (!settings.enabled) {
            publishedPlan = Plan.OFF
            return
        }
        val filters = settings.resolvedFilters()
        val inputGainDb = settings.inputGain
        val bal = settings.balance.coerceIn(-1.0, 1.0)
        val flatCurve = filters.isEmpty() &&
            abs(inputGainDb) < 0.01 &&
            abs(bal) < 0.0005 &&
            !settings.compressor

        if (flatCurve) {
            publishedPlan = if (settings.limiter) {
                Plan(
                    enabled = true,
                    inputGainLinear = 1.0,
                    balance = 0.0,
                    filters = emptyList(),
                    peaksOnly = true,
                    limiter = true,
                    compressor = false,
                    thresholdDb = settings.threshold,
                    ratio = settings.ratio,
                    attackMs = settings.attack,
                    releaseMs = settings.release,
                )
            } else {
                // Enabled, completely flat, limiter off -> neutral passthrough.
                Plan(
                    enabled = true,
                    inputGainLinear = 1.0,
                    balance = 0.0,
                    filters = emptyList(),
                    peaksOnly = false,
                    limiter = false,
                    compressor = false,
                    thresholdDb = settings.threshold,
                    ratio = settings.ratio,
                    attackMs = settings.attack,
                    releaseMs = settings.release,
                )
            }
            return
        }

        publishedPlan = Plan(
            enabled = true,
            inputGainLinear = 10.0.pow(inputGainDb / 20.0),
            balance = bal,
            filters = filters,
            peaksOnly = false,
            limiter = settings.limiter,
            compressor = settings.compressor,
            thresholdDb = settings.threshold.coerceIn(-60.0, 0.0),
            ratio = settings.ratio.coerceIn(1.0, 20.0),
            attackMs = settings.attack.coerceIn(1.0, 100.0),
            releaseMs = settings.release.coerceIn(20.0, 1000.0),
        )
    }

    fun prepare(sampleRateHz: Int, channels: Int) {
        sampleRate = sampleRateHz.toDouble()
        channelCount = channels
        peakReleaseCoeff = if (sampleRate > 0.0) 1.0 - exp(-1.0 / (sampleRate * PEAK_RELEASE_SEC)) else 0.0
        if (frameScratch.size != channels && channels > 0) {
            frameScratch = DoubleArray(channels)
        }
        builtPlan = null
        peakGain = 1.0
        compEnvDb = -96.0
        isShaping = false
    }

    fun flush() {
        state.fill(0.0)
        builtPlan = null
        ramp = 0
        peakGain = 1.0
        compEnvDb = -96.0
        isShaping = false
    }

    fun reset() {
        coefficients = DoubleArray(0)
        targets = DoubleArray(0)
        state = DoubleArray(0)
        frameScratch = DoubleArray(0)
        sectionCount = 0
        builtPlan = null
        ramp = 0
        gain = 1.0
        targetGain = 1.0
        balance = 0.0
        targetBalance = 0.0
        peakGain = 1.0
        compEnvDb = -96.0
        sampleRate = 0.0
        channelCount = 0
        isShaping = false
    }

    /**
     * Processes interleaved Float32 samples in [block] in-place.
     */
    fun process(block: AudioBlock) {
        val frames = block.frameCount
        if (frames <= 0 || channelCount <= 0 || sampleRate <= 0.0) return

        val current = publishedPlan
        if (isNeutralPass(current) && ramp == 0 && builtPlan === current) {
            isShaping = false
            return
        }
        if (current !== builtPlan) {
            buildPlan(current)
            if (isNeutralPass(current) && ramp == 0) {
                isShaping = false
                return
            }
        }

        if (current.peaksOnly) {
            isShaping = true
            processPeaksOnly(block.samples, frames)
            return
        }

        isShaping = true
        val samples = block.samples
        val chCount = channelCount
        val scratch = frameScratch
        val runComp = current.compressor
        val runLimiter = current.limiter
        val ceiling = PEAK_CEILING

        for (frame in 0 until frames) {
            if (ramp > 0) advanceRamp()

            val leftMul: Double
            val rightMul: Double
            if (chCount == 2) {
                leftMul = min(1.0, 1.0 - balance)
                rightMul = min(1.0, 1.0 + balance)
            } else {
                leftMul = 1.0
                rightMul = 1.0
            }

            val baseIdx = frame * chCount
            var framePeak = 0.0
            for (ch in 0 until chCount) {
                var s = filterSample(samples[baseIdx + ch].toDouble(), ch)
                if (chCount == 2) {
                    s *= if (ch == 0) leftMul else rightMul
                }
                scratch[ch] = s
                val a = abs(s)
                if (a > framePeak) framePeak = a
            }

            var dynGain = 1.0
            if (runComp) {
                dynGain *= computeCompressorGain(framePeak, current.thresholdDb, current.ratio)
            }
            if (runLimiter) {
                val postCompPeak = framePeak * dynGain
                dynGain *= computeLimiterGain(postCompPeak, ceiling)
            }

            for (ch in 0 until chCount) {
                samples[baseIdx + ch] = (scratch[ch] * dynGain).toFloat()
            }
        }

        flushDenormals()

        // If we just finished ramping down to OFF, clear state so the next block is pure bypass.
        if (isNeutralPass(current) && ramp == 0) {
            state.fill(0.0)
            sectionCount = 0
            peakGain = 1.0
            compEnvDb = -96.0
        }
    }

    private fun isNeutralPass(plan: Plan): Boolean =
        !plan.enabled || (!plan.peaksOnly && plan.filters.isEmpty() &&
            abs(plan.inputGainLinear - 1.0) < 1e-5 &&
            abs(plan.balance) < 0.0005 &&
            !plan.compressor &&
            !plan.limiter)

    private fun buildPlan(next: Plan) {
        if (frameScratch.size != channelCount && channelCount > 0) {
            frameScratch = DoubleArray(channelCount)
        }
        if (next.compressor && sampleRate > 0.0) {
            compAttackCoeff = 1.0 - exp(-1.0 / (sampleRate * (next.attackMs / 1000.0)))
            compReleaseCoeff = 1.0 - exp(-1.0 / (sampleRate * (next.releaseMs / 1000.0)))
        }
        if (next.peaksOnly) {
            sectionCount = 0
            gain = 1.0
            targetGain = 1.0
            balance = 0.0
            targetBalance = 0.0
            ramp = 0
            peakGain = 1.0
            builtPlan = next
            return
        }

        val prev = builtPlan
        val wasRunning = prev != null && !isNeutralPass(prev) && !prev.peaksOnly

        // Turning off mid-stream: smoothly ramp existing filters & gain down to unity over 5 ms.
        if (isNeutralPass(next)) {
            if (wasRunning && sectionCount > 0) {
                for (i in 0 until sectionCount) {
                    val o = i * 5
                    targets[o] = 1.0
                    targets[o + 1] = 0.0
                    targets[o + 2] = 0.0
                    targets[o + 3] = 0.0
                    targets[o + 4] = 0.0
                }
                targetGain = 1.0
                targetBalance = 0.0
                ramp = max(1, (sampleRate * RAMP_SEC).toInt())
            } else {
                sectionCount = 0
                gain = 1.0
                targetGain = 1.0
                balance = 0.0
                targetBalance = 0.0
                ramp = 0
                peakGain = 1.0
            }
            builtPlan = next
            return
        }

        val smooth = wasRunning && next.filters.size == sectionCount
        if (!smooth) {
            sectionCount = next.filters.size
            val coeffLen = sectionCount * 5
            if (coefficients.size != coeffLen) {
                coefficients = DoubleArray(coeffLen)
                targets = DoubleArray(coeffLen)
            }
            val stateLen = sectionCount * channelCount * 2
            if (state.size == stateLen) state.fill(0.0) else state = DoubleArray(stateLen)
        }

        for (i in next.filters.indices) {
            next.filters[i].writeCoefficients(sampleRate, targets, i * 5)
        }
        targetGain = next.inputGainLinear
        targetBalance = next.balance

        if (smooth) {
            ramp = max(1, (sampleRate * RAMP_SEC).toInt())
        } else {
            targets.copyInto(coefficients)
            gain = targetGain
            balance = targetBalance
            ramp = 0
        }
        builtPlan = next
    }

    private fun advanceRamp() {
        val step = 1.0 / ramp
        val coeffs = coefficients
        val dest = targets
        for (i in coeffs.indices) {
            coeffs[i] += (dest[i] - coeffs[i]) * step
        }
        gain += (targetGain - gain) * step
        balance += (targetBalance - balance) * step
        ramp--
    }

    private fun filterSample(raw: Double, channel: Int): Double {
        var value = if (raw.isFinite()) raw * gain else 0.0
        val coeffs = coefficients
        val zState = state
        val chCount = channelCount
        val sections = sectionCount
        for (section in 0 until sections) {
            val c = section * 5
            val z = (section * chCount + channel) * 2
            val out = coeffs[c] * value + zState[z]
            zState[z] = coeffs[c + 1] * value - coeffs[c + 3] * out + zState[z + 1]
            zState[z + 1] = coeffs[c + 2] * value - coeffs[c + 4] * out
            value = out
        }
        if (!value.isFinite()) {
            zState.fill(0.0)
            return 0.0
        }
        return value
    }

    private fun processPeaksOnly(samples: FloatArray, frames: Int) {
        val chCount = channelCount
        val ceiling = PEAK_CEILING
        val release = peakReleaseCoeff
        var level = peakGain
        for (frame in 0 until frames) {
            val baseIdx = frame * chCount
            var peak = 0.0
            for (ch in 0 until chCount) {
                val raw = samples[baseIdx + ch].toDouble()
                val v = if (raw.isFinite()) raw else 0.0
                val a = abs(v)
                if (a > peak) peak = a
            }
            val wanted = if (peak > ceiling) ceiling / peak else 1.0
            if (wanted < level) {
                level = wanted
            } else if (level < 1.0) {
                level += (wanted - level) * release
                if (wanted == 1.0 && level > 0.9999999) level = 1.0
            }
            if (level < 1.0) {
                val gainF = level.toFloat()
                for (ch in 0 until chCount) {
                    samples[baseIdx + ch] *= gainF
                }
            }
        }
        peakGain = level
    }

    private fun computeCompressorGain(peak: Double, thresholdDb: Double, ratio: Double): Double {
        val peakDb = if (peak > 1e-6) TWENTY_OVER_LN10 * ln(peak) else -120.0
        val coeff = if (peakDb > compEnvDb) compAttackCoeff else compReleaseCoeff
        compEnvDb += (peakDb - compEnvDb) * coeff
        val overDb = compEnvDb - thresholdDb
        if (overDb <= 0.0 || ratio <= 1.0) return 1.0
        val reductionDb = overDb * (1.0 - 1.0 / ratio)
        return 10.0.pow(-reductionDb / 20.0)
    }

    private fun computeLimiterGain(peak: Double, ceiling: Double): Double {
        val wanted = if (peak > ceiling) ceiling / peak else 1.0
        if (wanted < peakGain) {
            peakGain = wanted
        } else if (peakGain < 1.0) {
            peakGain += (wanted - peakGain) * peakReleaseCoeff
            if (wanted == 1.0 && peakGain > 0.9999999) peakGain = 1.0
        }
        return peakGain
    }

    private fun flushDenormals() {
        val zState = state
        for (i in zState.indices) {
            if (abs(zState[i]) < DENORMAL_FLOOR) zState[i] = 0.0
        }
    }

    companion object {
        private const val PEAK_CEILING = MornyeEqualizerSettings.PEAK_CEILING
        private const val PEAK_RELEASE_SEC = 0.060
        private const val RAMP_SEC = 0.005
        private const val DENORMAL_FLOOR = 1e-20
        private val TWENTY_OVER_LN10 = 20.0 / ln(10.0)
    }
}
