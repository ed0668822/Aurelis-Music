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
}
