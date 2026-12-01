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
}
