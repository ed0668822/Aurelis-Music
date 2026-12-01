// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuralPreferenceModelTest {
    private fun profile() = listOf(
        LearnedTrack("A", "A1", rating = 1, acoustic = AcousticSignature(bpm = 120.0, dynamics = 0.2)),
        LearnedTrack("A", "A2", plays = 4, acoustic = AcousticSignature(bpm = 122.0, dynamics = 0.2)),
        LearnedTrack("B", "B1", rating = -1, acoustic = AcousticSignature(bpm = 190.0, dynamics = 0.9)),
        LearnedTrack("B", "B2", skips = 4, acoustic = AcousticSignature(bpm = 185.0, dynamics = 0.9)),
    )

    @Test fun powerArchitectureAndBoundedTraining() {
        assertEquals("78 → 128 → 64 → 32 → 16 → 8 → 1", NeuralPreferenceModel.ARCHITECTURE)
        assertEquals(21_121, NeuralPreferenceModel.PARAMETERS)
        val base = profile()
        val rows = List(140) { i -> base[i % base.size].copy(last = i.toLong(), album = "album$i") }
        val maximum = requireNotNull(NeuralPreferenceModel.fit(rows, 128))
        assertEquals(128, maximum.examples)
        assertTrue(maximum.trainingLoss.isFinite() && maximum.trainingLoss < kotlin.math.ln(2.0))
        assertTrue(maximum.boost("A", null) > maximum.boost("B", null))
    }

    @Test fun sparseOrOneSidedEvidenceUsesFallback() {
        assertNull(NeuralPreferenceModel.fit(emptyList(), 48))
        assertNull(NeuralPreferenceModel.fit(profile().take(2), 48))
        assertNull(NeuralPreferenceModel.fit(profile(), 0))
    }

    @Test fun learnsPositiveAndNegativePreferences() {
        val model = requireNotNull(NeuralPreferenceModel.fit(profile(), 48))
        assertEquals(4, model.examples)
        assertTrue(model.trainingLoss < kotlin.math.ln(2.0))
        assertTrue(model.boost("A", null) > model.boost("B", null))
        assertEquals(0.0, model.boost("unknown", null), 0.0)
    }

    @Test fun deterministicBoundedAndResettable() {
        val snapshot = IntelligenceSnapshot(profile().mapIndexed { i, row -> i.toString() to row }.toMap())
        val first = requireNotNull(snapshot.neural(48))
        val second = requireNotNull(NeuralPreferenceModel.fit(profile(), 48))
        assertEquals(first.boost("A", "A1"), second.boost("A", "A1"), 0.0)
        assertTrue(first.boost("A", "A1") in -12.0..12.0)
        assertNull(IntelligenceSnapshot().neural(48))
    }
}
