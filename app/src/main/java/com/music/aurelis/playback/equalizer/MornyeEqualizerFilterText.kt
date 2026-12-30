// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.equalizer

import java.util.Locale

/**
 * Plain-text parametric filter list parser & formatter (Equalizer APO / AutoEq format):
 *
 * ```
 * Preamp: -6.2 dB
 * Filter 1: ON PK Fc 105 Hz Gain -2.1 dB Q 0.70
 * Filter 2: ON LSC Fc 80 Hz Gain 4 dB Q 0.71
 * ```
 *
 * Exact Kotlin port of Mornye's `EqualizerFilterText`.
 */
data class MornyeEqualizerFilterText(
    val filters: List<MornyeEqualizerFilter>,
    val preamp: Double? = null,
    val skipped: Int = 0,
) {
    companion object {
        const val MAX_SOURCE_LENGTH = 65536

        private val PREAMP_REGEX = Regex(
            "^\\s*Preamp\\s*:\\s*([-+]?[0-9.,]+)\\s*dB",
            RegexOption.IGNORE_CASE,
        )
        private val FILTER_REGEX = Regex(
            "^\\s*Filter\\s*\\d*\\s*:\\s*(ON|OFF)\\s+([A-Za-z]+)\\b(.*)$",
            RegexOption.IGNORE_CASE,
        )
        private val FREQUENCY_REGEX = Regex(
            "\\bFc\\s+([0-9.,]+)\\s*Hz",
            RegexOption.IGNORE_CASE,
        )
        private val GAIN_REGEX = Regex(
            "\\bGain\\s+([-+]?[0-9.,]+)\\s*dB",
            RegexOption.IGNORE_CASE,
        )
        private val Q_REGEX = Regex(
            "\\bQ\\s+([0-9.,]+)",
            RegexOption.IGNORE_CASE,
        )

        private fun number(match: MatchResult?): Double? =
            match?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()

        /**
         * Parses an Equalizer APO / AutoEq plain-text filter list.
         * Throws [IllegalArgumentException] when input is oversized or has no usable filters.
         */
        fun parse(source: String): MornyeEqualizerFilterText {
            require(source.length <= MAX_SOURCE_LENGTH) { "Preset file is too large." }
            var preamp: Double? = null
            var skipped = 0
            val filters = mutableListOf<MornyeEqualizerFilter>()
            for (line in source.lineSequence()) {
                if (preamp == null) {
                    preamp = number(PREAMP_REGEX.find(line))
                }
                val match = FILTER_REGEX.find(line) ?: continue
                val rawType = match.groupValues[2].uppercase(Locale.ROOT)
                val type = when (rawType) {
                    "PK", "PEQ", "MODAL" -> MornyeFilterType.PEAK
                    "LS", "LSC", "LSQ" -> MornyeFilterType.LOW_SHELF
                    "HS", "HSC", "HSQ" -> MornyeFilterType.HIGH_SHELF
                    else -> null
                }
                val rest = match.groupValues[3]
                val frequency = number(FREQUENCY_REGEX.find(rest))
                val gain = number(GAIN_REGEX.find(rest))
                if (type == null || frequency == null || gain == null) {
                    if (rawType != "NONE") skipped++
                    continue
                }
                if (!frequency.isFinite() || !gain.isFinite()) continue
                val q = number(Q_REGEX.find(rest))
                if (filters.size >= MornyeEqualizerSettings.MAX_FILTERS) {
                    skipped++
                    continue
                }
                filters.add(
                    MornyeEqualizerFilter(
                        type = type,
                        frequency = frequency.coerceIn(
                            MornyeEqualizerFilter.MIN_FREQUENCY,
                            MornyeEqualizerFilter.MAX_FREQUENCY,
                        ),
                        gain = gain.coerceIn(
                            -MornyeEqualizerFilter.MAX_GAIN,
                            MornyeEqualizerFilter.MAX_GAIN,
                        ),
                        q = (if (q != null && q.isFinite() && q > 0.0) q else MornyeEqualizerFilter.SHELF_Q)
                            .coerceIn(MornyeEqualizerFilter.MIN_Q, MornyeEqualizerFilter.MAX_Q),
                        enabled = match.groupValues[1].uppercase(Locale.ROOT) == "ON",
                    ),
                )
            }
            require(filters.isNotEmpty()) { "No usable filters found." }
            return MornyeEqualizerFilterText(
                filters = filters.toList(),
                preamp = preamp?.takeIf { it.isFinite() },
                skipped = skipped,
            )
        }

        /**
         * Formats [settings] as an Equalizer APO plain-text filter list carrying
         * effective [MornyeEqualizerSettings.inputGain] so external tools reproduce
         * the exact loudness without automatic headroom.
         */
        fun format(settings: MornyeEqualizerSettings): String {
            fun num(value: Double, digits: Int): String {
                val formatted = String.format(Locale.US, "%.${digits}f", value)
                return if (formatted.toDoubleOrNull() == 0.0) {
                    String.format(Locale.US, "%.${digits}f", 0.0)
                } else {
                    formatted
                }
            }

            val lines = mutableListOf("Preamp: ${num(settings.inputGain, 1)} dB")
            settings.filters.forEachIndexed { index, filter ->
                val typeCode = when (filter.type) {
                    MornyeFilterType.PEAK -> "PK"
                    MornyeFilterType.LOW_SHELF -> "LSC"
                    MornyeFilterType.HIGH_SHELF -> "HSC"
                }
                val freqDigits = if (filter.frequency % 1.0 == 0.0) 0 else 1
                lines.add(
                    "Filter ${index + 1}: ${if (filter.enabled) "ON" else "OFF"} $typeCode " +
                        "Fc ${num(filter.frequency, freqDigits)} Hz " +
                        "Gain ${num(filter.gain, 1)} dB Q ${num(filter.q, 2)}",
                )
            }
            return lines.joinToString("\n") + "\n"
        }
    }
}
