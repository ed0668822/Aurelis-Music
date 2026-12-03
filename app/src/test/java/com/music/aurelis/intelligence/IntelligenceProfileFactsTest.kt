// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntelligenceProfileFactsTest {
    @Test fun emptyProfileHasNoCoverageOrTimestamp() {
        val counts = IntelligenceProfileFacts.counts(emptyMap())
        assertEquals(0L, counts.remembered)
        assertEquals(0L, counts.acoustic)
        assertNull(counts.acousticCoverage)
        assertNull(counts.lastUpdated)
    }

    @Test fun coverageCountsRememberedTracksAndNormalizesArtists() {
        val counts = IntelligenceProfileFacts.counts(mapOf(
            "a" to LearnedTrack(" Artist ", plays = 3, rating = 1, last = 100, acoustic = AcousticSignature(bpm = 120.0)),
            "b" to LearnedTrack("artist", skips = 2, rating = -1, last = 200),
            "c" to LearnedTrack("<unknown>", plays = Int.MAX_VALUE),
        ))
        assertEquals(3L, counts.remembered)
        assertEquals(1L, counts.acoustic)
        assertEquals(1L, counts.artists)
        assertEquals(1L, counts.likes)
        assertEquals(1L, counts.dislikes)
        assertEquals(Int.MAX_VALUE.toLong() + 3L, counts.plays)
        assertEquals(2L, counts.skips)
        assertEquals(200L, counts.lastUpdated)
        assertEquals(1f / 3f, requireNotNull(counts.acousticCoverage), 0.00001f)
    }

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
