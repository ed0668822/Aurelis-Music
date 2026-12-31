// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.equalizer

import com.music.aurelis.playback.AudioRouting
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Filter types supported by the Mornye parametric equalizer engine.
 * Matches Mornye's `EqualizerFilterType` (`peak`, `lowshelf`, `highshelf`).
 */
enum class MornyeFilterType(val nativeName: String) {
    PEAK("peak"),
    LOW_SHELF("lowshelf"),
    HIGH_SHELF("highshelf"),
    ;

    companion object {
        fun fromNativeName(name: String?): MornyeFilterType =
            entries.firstOrNull { it.nativeName.equals(name, ignoreCase = true) } ?: PEAK
    }
}

/**
 * One second-order biquad filter section from the Audio EQ Cookbook
 * (https://www.w3.org/TR/audio-eq-cookbook/), matching Mornye's
 * `EqualizerFilter` and `ParametricFilter`.
 */
data class MornyeEqualizerFilter(
    val type: MornyeFilterType = MornyeFilterType.PEAK,
    val frequency: Double = 1000.0,
    val gain: Double = 0.0,
    val q: Double = 1.0,
    val enabled: Boolean = true,
) {
    fun clamped(): MornyeEqualizerFilter = copy(
        frequency = frequency.coerceIn(MIN_FREQUENCY, MAX_FREQUENCY),
        gain = gain.coerceIn(-MAX_GAIN, MAX_GAIN),
        q = q.coerceIn(MIN_Q, MAX_Q),
    )

    /**
     * Analog prototype magnitude response in dB at [hz].
     * Matches Mornye `EqualizerFilter.responseAt`.
     */
    fun responseAt(hz: Double): Double {
        if (!enabled || gain == 0.0 || hz <= 0.0) return 0.0
        val a = 10.0.pow(gain / 40.0)
        return responseAtPrepared(hz, a, a * a, 1.0 / (q * q), 1.0 / frequency)
    }

    internal fun responseAtPrepared(
        hz: Double,
        a: Double,
        a2: Double,
        invQ2: Double,
        invFrequency: Double,
    ): Double {
        val w = hz * invFrequency
        val w2 = w * w
        return when (type) {
            MornyeFilterType.PEAK -> {
                val diff = 1.0 - w2
                val pass = diff * diff
                val w2InvQ2 = w2 * invQ2
                TEN_OVER_LN10 * ln((pass + a2 * w2InvQ2) / (pass + w2InvQ2 / a2))
            }
            MornyeFilterType.LOW_SHELF, MornyeFilterType.HIGH_SHELF -> {
                val damping = a * w2 * invQ2
                val dLow = a - w2
                val dHigh = 1.0 - a * w2
                val low = dLow * dLow + damping
                val high = dHigh * dHigh + damping
                val ratio = if (type == MornyeFilterType.LOW_SHELF) low / high else high / low
                TEN_OVER_LN10 * ln(a2 * ratio)
            }
        }
    }

    /**
     * Writes normalized RBJ Audio EQ Cookbook coefficients `b0, b1, b2, a1, a2`
     * into [out] starting at [offset] with zero heap allocations.
     */
    fun writeCoefficients(rate: Double, out: DoubleArray, offset: Int) {
        if (rate <= 0.0 || abs(gain) < 1e-6) {
            out[offset] = 1.0
            out[offset + 1] = 0.0
            out[offset + 2] = 0.0
            out[offset + 3] = 0.0
            out[offset + 4] = 0.0
            return
        }
        val w = 2.0 * PI * min(frequency.coerceAtLeast(10.0), rate * 0.45) / rate
        val a = 10.0.pow(gain / 40.0)
        val cosine = cos(w)
        val alpha = sin(w) / (2.0 * q.coerceIn(0.05, 40.0))
        val slope = 2.0 * sqrt(a) * alpha
        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double
        when (type) {
            MornyeFilterType.LOW_SHELF -> {
                b0 = a * ((a + 1.0) - (a - 1.0) * cosine + slope)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosine)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosine - slope)
                a0 = (a + 1.0) + (a - 1.0) * cosine + slope
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosine)
                a2 = (a + 1.0) + (a - 1.0) * cosine - slope
            }
            MornyeFilterType.HIGH_SHELF -> {
                b0 = a * ((a + 1.0) + (a - 1.0) * cosine + slope)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosine)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosine - slope)
                a0 = (a + 1.0) - (a - 1.0) * cosine + slope
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosine)
                a2 = (a + 1.0) - (a - 1.0) * cosine - slope
            }
            MornyeFilterType.PEAK -> {
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosine
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosine
                a2 = 1.0 - alpha / a
            }
        }
        val invA0 = 1.0 / a0
        out[offset] = b0 * invA0
        out[offset + 1] = b1 * invA0
        out[offset + 2] = b2 * invA0
        out[offset + 3] = a1 * invA0
        out[offset + 4] = a2 * invA0
    }

    companion object {
        const val MIN_FREQUENCY = 20.0
        const val MAX_FREQUENCY = 20000.0
        const val MAX_GAIN = 24.0
        const val MIN_Q = 0.1
        const val MAX_Q = 20.0
        const val SHELF_Q = 0.707
        private val TEN_OVER_LN10 = 10.0 / ln(10.0)
    }
}

/**
 * Complete Mornye equalizer settings: graphic (5/10/15/31 bands) or parametric
 * (up to 20 filters), preamp, automatic headroom, bass/treble tone, stereo balance,
 * peak limiter (-0.5 dBFS), and feed-forward compressor.
 */
data class MornyeEqualizerSettings(
    val enabled: Boolean = false,
    val parametric: Boolean = false,
    val filters: List<MornyeEqualizerFilter> = emptyList(),
    val gains: List<Double> = DEFAULT_GAINS_10,
    val preamp: Double = 0.0,
    val bass: Double = 0.0,
    val treble: Double = 0.0,
    val balance: Double = 0.0,
    val autoHeadroom: Boolean = true,
    val limiter: Boolean = true,
    val compressor: Boolean = false,
    val threshold: Double = -18.0,
    val ratio: Double = 3.0,
    val attack: Double = 10.0,
    val release: Double = 150.0,
) {
    val frequencies: List<Double>
        get() = frequenciesOf(gains.size)

    /**
     * Tone controls merge smoothly into the graphic bands, identically to Mornye.
     */
    val effectiveGains: List<Double>
        get() {
            val freqs = frequencies
            return List(gains.size) { i ->
                val f = freqs[i]
                val bassContribution = bass / (1.0 + (f / 180.0).pow(2.0))
                val trebleContribution = treble / (1.0 + (5000.0 / f).pow(2.0))
                (gains[i] + bassContribution + trebleContribution).coerceIn(-24.0, 24.0)
            }
        }

    /**
     * Gain in dB at [hz] of the listener's own curve.
     */
    fun responseAt(hz: Double): Double =
        if (parametric) {
            var sum = 0.0
            for (filter in filters) sum += filter.responseAt(hz)
            sum
        } else {
            gainAt(hz, includeTone = true)
        }

    fun gainAt(hz: Double, includeTone: Boolean = false): Double =
        interpolateBetween(if (includeTone) effectiveGains else gains, hz)

    private fun interpolateBetween(values: List<Double>, hz: Double): Double {
        val centers = frequencies
        if (values.isEmpty() || centers.isEmpty()) return 0.0
        if (hz <= centers.first()) return values.first()
        for (index in 1 until centers.size) {
            if (hz <= centers[index]) {
                val fraction = ln(hz / centers[index - 1]) / ln(centers[index] / centers[index - 1])
                return values[index - 1] + (values[index] - values[index - 1]) * fraction
            }
        }
        return values.last()
    }

    /**
     * Automatic headroom attenuation (0..24 dB) to prevent positive EQ boosts
     * from clipping, matching Mornye's 241-point 24-pts/octave peak grid.
     */
    val headroom: Double
        get() {
            if (!autoHeadroom) return 0.0
            val peak = if (parametric) {
                computeParametricPeak()
            } else {
                var maxGain = 0.0
                for (g in effectiveGains) {
                    if (g > maxGain) maxGain = g
                }
                // Also inspect cascaded graphic biquad sum on peak grid so
                // overlapping adjacent positive bands don't clip.
                val graphicFilters = resolvedFilters()
                if (graphicFilters.size > 1) {
                    val cascadedPeak = sampleFiltersPeak(graphicFilters)
                    maxGain = max(maxGain, cascadedPeak)
                }
                maxGain
            }
            return peak.coerceIn(0.0, 24.0)
        }

    /**
     * Effective input gain in dB applied ahead of the filters.
     */
    val inputGain: Double
        get() = (preamp - headroom).coerceIn(-48.0, 12.0)

    /**
     * True when no EQ curve, preamp, tone, balance, or compressor is active.
     */
    val isFlatCurve: Boolean
        get() {
            if (abs(inputGain) >= 0.01 || abs(balance) >= 0.0005 || compressor) return false
            return if (parametric) {
                filters.none { it.enabled && abs(it.gain) >= 0.01 }
            } else {
                effectiveGains.none { abs(it) >= 0.01 }
            }
        }

    /**
     * Loudness-matched A/B bypass matching Mornye's `EqualizerSettings.bypassed`.
     * Matches average response across 160 Hz – 6.4 kHz (grid indices 72..199).
     */
    val bypassed: MornyeEqualizerSettings
        get() {
            var level = 0.0
            val from = 72
            val to = 200
            val curve = if (parametric) {
                sampleFilters(filters, PEAK_GRID_HZ)
            } else {
                val vals = effectiveGains
                DoubleArray(PEAK_GRID_HZ.size) { i -> interpolateBetween(vals, PEAK_GRID_HZ[i]) }
            }
            for (i in from until to) {
                level += curve[i]
            }
            val matchedPreamp = (inputGain + level / (to - from)).coerceIn(-24.0, 0.0)
            return MornyeEqualizerSettings(
                enabled = enabled,
                parametric = parametric,
                filters = filters.map { it.copy(gain = 0.0) },
                gains = List(gains.size) { 0.0 },
                preamp = matchedPreamp,
                bass = 0.0,
                treble = 0.0,
                balance = 0.0,
                autoHeadroom = false,
                limiter = limiter,
                compressor = false,
            )
        }

    /**
     * Converts graphic band count among 5, 10, 15, and 31 by log-frequency interpolation.
     */
    fun withBandCount(count: Int): MornyeEqualizerSettings {
        require(count in BAND_COUNTS) { "Unsupported band count: $count" }
        if (gains.size == count) return this
        val targetFreqs = frequenciesOf(count)
        return copy(gains = targetFreqs.map { hz -> gainAt(hz, includeTone = false).coerceIn(-15.0, 15.0) })
    }

    /**
     * Applies a preset's tone/curve while preserving listener headroom, limiter,
     * compressor, balance, and enabled state (exact Mornye `withToneOf` contract).
     */
    fun withToneOf(preset: MornyeEqualizerSettings): MornyeEqualizerSettings {
        val adaptedGains = if (!preset.parametric && !parametric && preset.gains.size != gains.size) {
            preset.withBandCount(gains.size).gains
        } else {
            preset.gains
        }
        return copy(
            parametric = preset.parametric,
            filters = if (preset.parametric) preset.filters else filters,
            gains = adaptedGains,
            preamp = preset.preamp,
            bass = preset.bass,
            treble = preset.treble,
        )
    }

    /**
     * Resolves the exact list of biquad filters to run in DSP for either
     * parametric mode or 5/10/15/31-band graphic mode.
     */
    fun resolvedFilters(): List<MornyeEqualizerFilter> {
        if (parametric) {
            return filters.filter { it.enabled && abs(it.gain) >= 0.01 }
        }
        val eff = effectiveGains
        val freqs = frequencies
        val q = graphicQForBandCount(eff.size)
        val result = ArrayList<MornyeEqualizerFilter>(eff.size)
        for (i in eff.indices) {
            val g = eff[i]
            if (abs(g) >= 0.01) {
                result.add(
                    MornyeEqualizerFilter(
                        type = MornyeFilterType.PEAK,
                        frequency = freqs[i],
                        gain = g,
                        q = q,
                        enabled = true,
                    ),
                )
            }
        }
        return result
    }

    fun sampleParametricResponse(frequenciesHz: DoubleArray): DoubleArray =
        sampleFilters(filters, frequenciesHz)

    private fun computeParametricPeak(): Double {
        if (filters.none { it.enabled && it.gain != 0.0 }) return 0.0
        val sampleHz = DoubleArray(PEAK_GRID_HZ.size + filters.size) { i ->
            if (i < PEAK_GRID_HZ.size) PEAK_GRID_HZ[i] else filters[i - PEAK_GRID_HZ.size].frequency
        }
        val totals = sampleFilters(filters, sampleHz)
        var peak = 0.0
        for (v in totals) {
            if (v > peak) peak = v
        }
        return peak
    }

    private fun sampleFiltersPeak(activeFilters: List<MornyeEqualizerFilter>): Double {
        val totals = sampleFilters(activeFilters, PEAK_GRID_HZ)
        var peak = 0.0
        for (v in totals) {
            if (v > peak) peak = v
        }
        return peak
    }

    companion object {
        val BAND_COUNTS = listOf(5, 10, 15, 31)
        const val MAX_FILTERS = 20
        const val MAX_GRAPHIC_GAIN = 15.0
        const val MIN_PREAMP = -24.0
        const val MAX_PREAMP = 12.0
        const val MAX_TONE = 12.0

        /** −0.5 dBFS peak limiter ceiling (10^(-0.5 / 20)), matching Mornye. */
        const val PEAK_CEILING = 0.9440609

        val DEFAULT_GAINS_10: List<Double> = List(10) { 0.0 }

        private val CENTERS: Map<Int, List<Double>> = mapOf(
            5 to listOf(63.0, 250.0, 1000.0, 4000.0, 16000.0),
            10 to listOf(31.25, 62.5, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0),
            15 to listOf(
                25.0, 40.0, 63.0, 100.0, 160.0, 250.0, 400.0, 630.0,
                1000.0, 1600.0, 2500.0, 4000.0, 6300.0, 10000.0, 16000.0,
            ),
            31 to listOf(
                20.0, 25.0, 31.5, 40.0, 50.0, 63.0, 80.0, 100.0,
                125.0, 160.0, 200.0, 250.0, 315.0, 400.0, 500.0, 630.0,
                800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0,
                5000.0, 6300.0, 8000.0, 10000.0, 12500.0, 16000.0, 20000.0,
            ),
        )

        /** 241-point 24 points/octave log grid from 20 Hz to 20.48 kHz. */
        internal val PEAK_GRID_HZ: DoubleArray = DoubleArray(241) { step ->
            20.0 * 2.0.pow(step / 24.0)
        }

        fun frequenciesOf(bandCount: Int): List<Double> =
            CENTERS[bandCount] ?: CENTERS.getValue(10)

        /**
         * Constant-Q matched to band octave spacing:
         * `Q = sqrt(2^bw) / (2^bw - 1)`.
         */
        fun graphicQForBandCount(bandCount: Int): Double {
            val bwOctaves = when (bandCount) {
                5 -> 2.0
                10 -> 1.0
                15 -> 2.0 / 3.0
                31 -> 1.0 / 3.0
                else -> 1.0
            }
            val factor = 2.0.pow(bwOctaves)
            return sqrt(factor) / (factor - 1.0)
        }

        fun sampleFilters(
            filters: List<MornyeEqualizerFilter>,
            frequenciesHz: DoubleArray,
        ): DoubleArray {
            val total = DoubleArray(frequenciesHz.size)
            for (filter in filters) {
                if (!filter.enabled || filter.gain == 0.0) continue
                val a = 10.0.pow(filter.gain / 40.0)
                val a2 = a * a
                val invQ2 = 1.0 / (filter.q * filter.q)
                val invFreq = 1.0 / filter.frequency
                for (i in frequenciesHz.indices) {
                    total[i] += filter.responseAtPrepared(frequenciesHz[i], a, a2, invQ2, invFreq)
                }
            }
            return total
        }
    }
}

/**
 * Named equalizer preset (built-in or user-saved).
 */
data class MornyeEqualizerPreset(
    val name: String,
    val settings: MornyeEqualizerSettings,
    val isBuiltIn: Boolean = false,
) {
    companion object {
        val builtIn: List<MornyeEqualizerPreset> = listOf(
            MornyeEqualizerPreset("Flat", MornyeEqualizerSettings(), isBuiltIn = true),
            MornyeEqualizerPreset(
                "Bass boost",
                MornyeEqualizerSettings(gains = listOf(6.0, 5.0, 3.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Treble boost",
                MornyeEqualizerSettings(gains = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 2.0, 3.0, 4.0, 5.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Vocal",
                MornyeEqualizerSettings(gains = listOf(-2.0, -2.0, -1.0, 0.0, 2.0, 3.0, 3.0, 2.0, 0.0, -1.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Rock",
                MornyeEqualizerSettings(gains = listOf(4.0, 3.0, 1.0, -1.0, -2.0, 0.0, 2.0, 3.0, 4.0, 4.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Pop",
                MornyeEqualizerSettings(gains = listOf(-1.0, 1.0, 3.0, 4.0, 3.0, 1.0, -1.0, -1.0, 1.0, 2.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Jazz",
                MornyeEqualizerSettings(gains = listOf(3.0, 2.0, 1.0, 1.0, -1.0, -1.0, 0.0, 1.0, 2.0, 3.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Classical",
                MornyeEqualizerSettings(gains = listOf(3.0, 2.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0, 2.0, 3.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Electronic",
                MornyeEqualizerSettings(gains = listOf(5.0, 4.0, 1.0, -1.0, -2.0, 0.0, 1.0, 3.0, 4.0, 4.0)),
                isBuiltIn = true,
            ),
            MornyeEqualizerPreset(
                "Acoustic",
                MornyeEqualizerSettings(gains = listOf(3.0, 2.0, 1.0, 2.0, 2.0, 2.0, 3.0, 2.0, 1.0, 2.0)),
                isBuiltIn = true,
            ),
        )

        fun matching(
            current: MornyeEqualizerSettings,
            saved: List<MornyeEqualizerPreset>,
        ): MornyeEqualizerPreset? {
            fun same(a: Double, b: Double): Boolean = abs(a - b) < 0.01
            val all = builtIn + saved
            for ((index, preset) in all.withIndex()) {
                var tone = preset.settings
                if (index < builtIn.size && !current.parametric && !tone.parametric) {
                    tone = tone.withBandCount(current.gains.size)
                }
                if (current.parametric != tone.parametric) continue
                if (current.parametric) {
                    if (same(current.preamp, tone.preamp) && current.filters == tone.filters) {
                        return preset
                    }
                    continue
                }
                if (same(current.preamp, tone.preamp) &&
                    same(current.bass, tone.bass) &&
                    same(current.treble, tone.treble) &&
                    current.gains.size == tone.gains.size &&
                    current.gains.indices.all { i -> same(current.gains[i], tone.gains[i]) }
                ) {
                    return preset
                }
            }
            return null
        }
    }
}

/**
 * Privacy-safe audio output identifier used to bind per-device equalizer profiles.
 * Never stores hardware MAC addresses or serial numbers.
 */
data class MornyeAudioOutputKey(
    val type: String,
    val name: String,
) {
    val isBuiltIn: Boolean
        get() = type == TYPE_SPEAKER

    val key: String
        get() = if (isBuiltIn) {
            TYPE_SPEAKER
        } else {
            val normalizedName = sanitizeDeviceName(name).lowercase(Locale.ROOT)
            if (normalizedName.isEmpty()) type else "$type:$normalizedName"
        }

    companion object {
        const val TYPE_SPEAKER = "speaker"
        const val TYPE_WIRED = "wired"
        const val TYPE_USB = "usb"
        const val TYPE_BLUETOOTH = "bluetooth"
        const val TYPE_HDMI = "hdmi"
        const val TYPE_OTHER = "other"

        private val MAC_REGEX = Regex("\\b([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\\b")

        fun sanitizeDeviceName(raw: String): String {
            val stripped = MAC_REGEX.replace(raw, "").replace(Regex("\\s+"), " ").trim()
            return if (stripped.length > 80) stripped.substring(0, 80).trim() else stripped
        }

        fun fromRoute(routeKind: AudioRouting.Kind, deviceName: String?): MornyeAudioOutputKey {
            val type = when (routeKind) {
                AudioRouting.Kind.PHONE -> TYPE_SPEAKER
                AudioRouting.Kind.WIRED -> TYPE_WIRED
                AudioRouting.Kind.USB -> TYPE_USB
                AudioRouting.Kind.BLUETOOTH -> TYPE_BLUETOOTH
                AudioRouting.Kind.HDMI -> TYPE_HDMI
                AudioRouting.Kind.OTHER -> TYPE_OTHER
            }
            val cleanName = if (type == TYPE_SPEAKER) {
                ""
            } else {
                sanitizeDeviceName(deviceName.orEmpty()).takeUnless {
                    it.equals("System default", ignoreCase = true)
                }.orEmpty()
            }
            return MornyeAudioOutputKey(type = type, name = cleanName)
        }
    }
}

/**
 * Bound equalizer profile for a specific output device.
 */
data class MornyeEqualizerOutputProfile(
    val output: MornyeAudioOutputKey,
    val settings: MornyeEqualizerSettings,
) {
    companion object {
        const val MAX_OUTPUTS = 50
    }
}

/**
 * Reactive equalizer state combining the general profile, custom presets,
 * per-device output profiles, active route, and A/B compare state.
 */
data class MornyeEqualizerState(
    val general: MornyeEqualizerSettings = MornyeEqualizerSettings(),
    val presets: List<MornyeEqualizerPreset> = emptyList(),
    val outputs: Map<String, MornyeEqualizerOutputProfile> = emptyMap(),
    val activeOutput: MornyeAudioOutputKey? = null,
    val comparing: Boolean = false,
) {
    val own: MornyeEqualizerOutputProfile?
        get() = activeOutput?.let { outputs[it.key] }

    val settings: MornyeEqualizerSettings
        get() = own?.settings ?: general

    val playing: MornyeEqualizerSettings
        get() = if (comparing && settings.enabled) settings.bypassed else settings

    val matchedPreset: MornyeEqualizerPreset?
        get() = MornyeEqualizerPreset.matching(settings, presets)
}
