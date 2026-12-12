// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.AnalysisStore
import com.music.aurelis.playback.smart.TrackAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AcousticEmbeddingCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun savesEmbeddingsAcrossRestartsBeforeTheTrackHasAnAutoMixAnalysis() {
        val root = folder.newFolder()
        val key = "recording/version"
        val vector = List(256) { if (it == 0) 1f else 0f }
        val analysis = TrackAnalysis(duration = 120.0, approvedRankingVector = vector)
        AnalysisStore { root }.save(key, analysis)
        val reopened = checkNotNull(AnalysisStore { root }.load(key))
        assertEquals(vector, reopened.approvedRankingVector)
        assertEquals(120.0, reopened.duration, 0.0)
        assertFalse(reopened.isUsable)
        assertNull(AnalysisStore { root }.load("recording/another-version"))
    }

    @Test
    fun skipsMalformedEmbeddingsWithoutInvalidatingTheLastVerifiedFile() {
        val root = folder.newFolder()
        val store = AnalysisStore { root }
        val key = "recording"
        val vector = List(256) { if (it == 0) 1f else 0f }
        store.save(key, TrackAnalysis(duration = 120.0, approvedRankingVector = vector))
        store.save(key, TrackAnalysis(duration = 120.0, approvedRankingVector = List(256) { Float.NaN }))
        assertEquals(vector, AnalysisStore { root }.load(key)?.approvedRankingVector)
    }

    @Test
    fun persistsSemanticTagsAndWindowVersionWhileDefaultingLegacyEntriesToVersionTwo() {
        val root = folder.newFolder()
        val store = AnalysisStore { root }
        val vector = List(256) { if (it == 3) 1f else 0f }

        store.save("legacy", TrackAnalysis(duration = 180.0, approvedRankingVector = vector))
        val legacy = checkNotNull(store.load("legacy"))
        assertEquals(2, legacy.approvedWindowVersion)
        assertEquals(emptyList<Int>(), legacy.approvedTopTags)

        store.save(
            "upgraded",
            TrackAnalysis(
                duration = 210.0,
                approvedRankingVector = vector,
                approvedTopTags = listOf(12, 47, 12, 999),
                approvedTagLabels = listOf("Electronic", "Synthpop", "Electronic", " "),
                approvedWindowVersion = 3,
            ),
        )
        val upgraded = checkNotNull(store.load("upgraded"))
        assertEquals(3, upgraded.approvedWindowVersion)
        assertEquals(listOf(12, 47), upgraded.approvedTopTags)
        assertEquals(listOf("Electronic", "Synthpop"), upgraded.approvedTagLabels)
    }

    @Test
    fun selectsProportionalOrEnergyGuidedWindowsWithoutBreakingShortTracks() {
        assertEquals(
            listOf(0.0, 15.0),
            com.music.aurelis.intelligence.model.ApprovedAcousticModel.selectWindowStarts(35.0),
        )
        val proportional = com.music.aurelis.intelligence.model.ApprovedAcousticModel.selectWindowStarts(200.0)
        assertEquals(2, proportional.size)
        assertEquals(45.0, proportional[0], 1e-6)
        assertEquals(111.0, proportional[1], 1e-6)

        val curve = (0..40).map { idx ->
            val time = idx * 5.0
            val energy = when (time) {
                in 55.0..66.0 -> 0.92
                in 125.0..136.0 -> 0.88
                else -> 0.15
            }
            com.music.aurelis.playback.smart.EnergySample(time = time, energy = energy)
        }
        val energetic = com.music.aurelis.intelligence.model.ApprovedAcousticModel.selectWindowStarts(200.0, curve)
        assertEquals(listOf(55.0, 125.0), energetic)
    }

    @Test
    fun extractsConfidentTopTagsOrderedByLogitConfidence() {
        val logits = FloatArray(98) { -3.0f }
        logits[7] = 1.4f
        logits[42] = 2.6f
        logits[81] = 0.25f
        logits[15] = 0.10f // sigmoid(0.10) = 0.525 < 0.55 threshold
        val tags = com.music.aurelis.intelligence.model.ApprovedAcousticModel.extractTopTags(logits)
        assertEquals(listOf(42, 7, 81), tags)
    }
}
