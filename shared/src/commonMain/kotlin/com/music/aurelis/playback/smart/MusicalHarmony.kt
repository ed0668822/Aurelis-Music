// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.smart

import kotlin.math.min

/**
 * Deterministic harmonic compatibility on the Circle of Fifths / Camelot wheel.
 *
 * Accepts ASCII analyzer literals ("C# minor", "Eb major"), compact key tags
 * ("Am", "F#m", "Bb"), Unicode accidentals ("C♯ minor", "D♭ major"), Camelot
 * codes ("8A", "8B"), and OpenKey codes ("1m", "1d").
 */
object MusicalHarmony {
    data class KeySignature(
        val tonic: Int,
        val fifths: Int,
        val minor: Boolean,
    )

    private val PITCH_BY_NAME = mapOf(
        "c" to 0,
        "b#" to 0,
        "c#" to 1,
        "db" to 1,
        "d" to 2,
        "d#" to 3,
        "eb" to 3,
        "e" to 4,
        "fb" to 4,
        "f" to 5,
        "e#" to 5,
        "f#" to 6,
        "gb" to 6,
        "g" to 7,
        "g#" to 8,
        "ab" to 8,
        "a" to 9,
        "a#" to 10,
        "bb" to 10,
        "b" to 11,
        "cb" to 11,
    )

    fun parse(raw: String?): KeySignature? {
        val cleaned = raw?.trim()
            ?.replace('♯', '#')
            ?.replace('♭', 'b')
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        if (cleaned[0].isDigit()) {
            return parseWheelCode(cleaned)
        }

        val tokens = cleaned.split(' ', '-', '_', '/').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val first = tokens[0]

        val tonic: Int
        val minor: Boolean
        if (tokens.size >= 2) {
            tonic = PITCH_BY_NAME[first] ?: return null
            minor = when (tokens[1]) {
                "m", "min", "minor", "aeolian", "dorian" -> true
                "maj", "major", "ionian" -> false
                else -> return null
            }
        } else {
            val compactMinor = when {
                first.endsWith("minor") -> first.removeSuffix("minor") to true
                first.endsWith("min") -> first.removeSuffix("min") to true
                first.endsWith("maj") -> first.removeSuffix("maj") to false
                first.endsWith("major") -> first.removeSuffix("major") to false
                first.length >= 2 && first.endsWith("m") -> first.dropLast(1) to true
                else -> first to false
            }
            tonic = PITCH_BY_NAME[compactMinor.first] ?: return null
            minor = compactMinor.second
        }

        val relativeMajor = if (minor) (tonic + 3) % 12 else tonic
        val fifths = (7 * relativeMajor) % 12
        return KeySignature(tonic = tonic, fifths = fifths, minor = minor)
    }

    private fun parseWheelCode(cleaned: String): KeySignature? {
        val suffix = cleaned.last()
        val number = cleaned.dropLast(1).toIntOrNull() ?: return null
        if (number !in 1..12) return null
        val (fifths, minor) = when (suffix) {
            // Camelot wheel: 8A = A minor (fifths=0), 8B = C major (fifths=0)
            'a' -> ((number - 8 + 12) % 12) to true
            'b' -> ((number - 8 + 12) % 12) to false
            // OpenKey wheel: 1m = A minor (fifths=0), 1d = C major (fifths=0)
            'm' -> ((number - 1) % 12) to true
            'd' -> ((number - 1) % 12) to false
            else -> return null
        }
        val relMajorTonic = (7 * fifths) % 12
        val tonic = if (minor) (relMajorTonic + 9) % 12 else relMajorTonic
        return KeySignature(tonic = tonic, fifths = fifths, minor = minor)
    }

    /**
     * Returns harmonic compatibility in [0.18, 1.0], or null when either key
     * string is absent or unparseable.
     */
    fun compatibilityOrNull(outgoingKey: String?, incomingKey: String?): Double? {
        val a = parse(outgoingKey) ?: return null
        val b = parse(incomingKey) ?: return null
        val diff = (a.fifths - b.fifths + 12) % 12
        val fifthDistance = min(diff, 12 - diff)
        return if (a.minor == b.minor) {
            when (fifthDistance) {
                0 -> 1.00
                1 -> 0.84
                2 -> 0.64
                3 -> 0.46
                4 -> 0.34
                else -> 0.18
            }
        } else {
            when {
                fifthDistance == 0 -> 0.88 // Relative major/minor (e.g. Am <-> C)
                fifthDistance == 1 -> 0.72 // Adjacent Camelot diagonal
                a.tonic == b.tonic -> 0.66 // Parallel major/minor (e.g. Cm <-> C)
                fifthDistance == 2 -> 0.48
                fifthDistance == 3 -> 0.30
                else -> 0.20
            }
        }
    }
}
