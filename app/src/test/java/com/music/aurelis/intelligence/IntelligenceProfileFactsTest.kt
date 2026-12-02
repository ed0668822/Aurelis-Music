// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class IntelligenceProfileFactsTest {
    @Test fun emptyProfileHasNoStoredPayload() {
        assertEquals(0L, IntelligenceProfileFacts.storedPayloadBytes(emptyMap()))
    }

    @Test fun estimateCountsUtf8KeysAndSerializedSignals() {
        val track = LearnedTrack(artist = "Björk 🎵", plays = 42, rating = 1, acoustic = AcousticSignature(bpm = 128.0))
        val id = "local: canción/🎧"
        val expected = id.toByteArray(Charsets.UTF_8).size + Json.encodeToString(track).toByteArray(Charsets.UTF_8).size
        assertEquals(expected.toLong(), IntelligenceProfileFacts.storedPayloadBytes(mapOf(id to track)))
    }

    @Test fun trainingEvidenceUsesExplicitRatingsBeforeInferredSignals() {
        assertEquals(-1, NeuralPreferenceModel.evidenceClass(LearnedTrack("A", plays = 10, rating = -1)))
        assertEquals(1, NeuralPreferenceModel.evidenceClass(LearnedTrack("A", skips = 10, rating = 1)))
        assertEquals(0, NeuralPreferenceModel.evidenceClass(LearnedTrack("A", skips = 1)))
        assertEquals(-1, NeuralPreferenceModel.evidenceClass(LearnedTrack("A", skips = 2)))
        assertEquals(1, NeuralPreferenceModel.evidenceClass(LearnedTrack("A", plays = 1)))
    }
}
