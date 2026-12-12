// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.smart

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicalHarmonyTest {
    @Test
    fun parsesStandardCompactUnicodeCamelotAndOpenKeyNotations() {
        val aMinor = MusicalHarmony.parse("A minor")!!
        assertEquals(aMinor, MusicalHarmony.parse("Am"))
        assertEquals(aMinor, MusicalHarmony.parse("8A"))
        assertEquals(aMinor, MusicalHarmony.parse("1m"))

        val fSharpMinor = MusicalHarmony.parse("F# minor")!!
        assertEquals(fSharpMinor, MusicalHarmony.parse("F♯ minor"))
        assertEquals(fSharpMinor, MusicalHarmony.parse("Gb minor"))
        assertEquals(fSharpMinor, MusicalHarmony.parse("11A"))

        val bFlatMajor = MusicalHarmony.parse("Bb major")!!
        assertEquals(bFlatMajor, MusicalHarmony.parse("B♭ major"))
        assertEquals(bFlatMajor, MusicalHarmony.parse("Bb"))
        assertEquals(bFlatMajor, MusicalHarmony.parse("6B"))

        assertNull(MusicalHarmony.parse(""))
        assertNull(MusicalHarmony.parse(null))
        assertNull(MusicalHarmony.parse("13A"))
        assertNull(MusicalHarmony.parse("Unknown"))
    }

    @Test
    fun ranksCircleOfFifthsAndRelativeKeysAboveSemitoneClashes() {
        val exact = MusicalHarmony.compatibilityOrNull("C major", "C major")!!
        val relative = MusicalHarmony.compatibilityOrNull("A minor", "C major")!!
        val fifth = MusicalHarmony.compatibilityOrNull("C major", "G major")!!
        val parallel = MusicalHarmony.compatibilityOrNull("C minor", "C major")!!
        val semitone = MusicalHarmony.compatibilityOrNull("C major", "C# major")!!
        val tritone = MusicalHarmony.compatibilityOrNull("C major", "F# major")!!

        assertEquals(1.0, exact, 1e-6)
        assertTrue(relative > fifth)
        assertTrue(fifth > parallel)
        assertTrue(parallel > 0.5)
        assertTrue(semitone < 0.25)
        assertTrue(tritone < 0.25)
    }
}
