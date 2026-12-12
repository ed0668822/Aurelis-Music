// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.TrackAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcousticTasteProfileTest {
    @Test fun missingAnalysisIsNeutral() {
        assertNull(AcousticSignature.from(TrackAnalysis()))
        assertEquals(0.0, AcousticTasteProfile.fit(emptyList()).boost(AcousticSignature(bpm = 120.0)), 0.0)
    }

    @Test fun learnedTempoPromotesSimilarUnheardMusic() {
        val profile = AcousticTasteProfile.fit(listOf(LearnedTrack("A", plays = 3, acoustic = AcousticSignature(bpm = 120.0))))
        assertTrue(profile.boost(AcousticSignature(bpm = 123.0)) > profile.boost(AcousticSignature(bpm = 175.0)))
        assertEquals(0.0, profile.boost(AcousticSignature(vocalActivity = 0.5)), 0.0)
    }

    @Test fun negativeEvidencePenalizesSimilarMusic() {
        val profile = AcousticTasteProfile.fit(listOf(LearnedTrack("A", rating = -1, acoustic = AcousticSignature(bpm = 100.0))))
        assertTrue(profile.boost(AcousticSignature(bpm = 102.0)) < 0.0)
    }

    @Test fun featureExtractionRejectsUntrustedTempo() {
        assertNull(AcousticSignature.from(TrackAnalysis(status = TrackAnalysis.STATUS_READY, bpm = 120.0)))
        assertEquals(120.0, AcousticSignature.from(TrackAnalysis(status = TrackAnalysis.STATUS_READY,
            bpm = 120.0, beatConfidence = 0.9))!!.bpm!!, 0.0)
    }

    @Test fun halfTimeCanHelpCatalogDiscoveryWithoutTreatingItAsTheSameTempo() {
        val profile = AcousticTasteProfile.fit(listOf(LearnedTrack("A", rating = 1,
            acoustic = AcousticSignature(bpm = 70.0))))
        fun boost(bpm: Double) = profile.boost(AcousticSignature(bpm = bpm))
        assertTrue(boost(70.0) > boost(140.0))
        assertTrue(boost(140.0) > boost(105.0))
    }

    @Test fun repeatedPlaysCannotCancelAnExplicitAcousticDislike() {
        val audio = AcousticSignature(bpm = 100.0)
        val profile = AcousticTasteProfile.fit(listOf(LearnedTrack("A", plays = 20, rating = -1, acoustic = audio)))
        assertTrue(profile.boost(audio) < 0.0)
    }

    @Test
    fun approvedAcousticVectorsAreBoundedAndFallBackWhenInvalid() {
        val vector = List(256) { if (it == 0) 1f else 0f }
        val opposite = vector.map { -it }
        org.junit.Assert.assertEquals(1.0, AcousticTasteProfile.approvedSimilarity(vector, vector)!!, 0.0)
        org.junit.Assert.assertEquals(0.0, AcousticTasteProfile.approvedSimilarity(vector, opposite)!!, 0.0)
        org.junit.Assert.assertNull(AcousticTasteProfile.approvedSimilarity(vector, listOf(1f)))
        org.junit.Assert.assertNull(AcousticTasteProfile.approvedSimilarity(vector, List(256) { Float.NaN }))
    }

    @Test
    fun recentPositiveCentroidWinsAndNegativeEvidenceRemainsSeparate() {
        val now = 90L * 86_400_000
        val first = AcousticSignature(approvedVector = List(256) { if (it == 0) 1f else 0f })
        val second = AcousticSignature(approvedVector = List(256) { if (it == 1) 1f else 0f })
        val profile = AcousticTasteProfile.fit(listOf(
            LearnedTrack("A", rating = 1, last = now, acoustic = first, lastPlayPeriod = 1),
            LearnedTrack("B", rating = 1, last = 1, acoustic = second),
            LearnedTrack("C", rating = -1, last = now, acoustic = second),
        ), nowMs = now, hour = 6)
        assertTrue(profile.boost(first) > 0.0)
        assertTrue(profile.boost(second) < 0.0)
    }

    @Test
    fun multiPrototypeProfilePreservesOppositePositiveStylesWithoutCancellation() {
        val now = 10L * 86_400_000
        val ambient = AcousticSignature(approvedVector = List(256) { if (it == 0) 1f else 0f })
        val techno = AcousticSignature(approvedVector = List(256) { if (it == 0) -1f else 0f })
        val unrelated = AcousticSignature(approvedVector = List(256) { if (it == 1) 1f else 0f })
        val profile = AcousticTasteProfile.fit(
            listOf(
                LearnedTrack("AmbientArtist", rating = 1, last = now, acoustic = ambient),
                LearnedTrack("TechnoArtist", rating = 1, last = now - 1_000, acoustic = techno),
            ),
            nowMs = now,
        )
        assertEquals(2, profile.prototypeCount)
        assertTrue(profile.boost(ambient) > 2.0)
        assertTrue(profile.boost(techno) > 2.0)
        assertEquals(0.0, profile.boost(unrelated), 1e-6)
    }

    @Test
    fun semanticTopTagsReinforcePreferredGenresAndPenalizeDislikedTags() {
        val now = 10L * 86_400_000
        val profile = AcousticTasteProfile.fit(
            listOf(
                LearnedTrack("LikedArtist", rating = 1, last = now, acoustic = AcousticSignature(topTags = listOf(14, 28))),
                LearnedTrack("DislikedArtist", rating = -1, last = now, acoustic = AcousticSignature(topTags = listOf(63))),
            ),
            nowMs = now,
        )
        assertTrue(profile.boost(AcousticSignature(topTags = listOf(14))) > 0.5)
        assertTrue(profile.boost(AcousticSignature(topTags = listOf(63))) < -0.5)
        assertEquals(0.0, profile.boost(AcousticSignature(topTags = listOf(90))), 1e-6)
    }
}
