// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.BeatSide
import com.music.aurelis.playback.smart.CurveWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuralMusicEmbeddingTest {
    @Test fun dspOnlyIsNotNeuralEvidence() {
        assertNull(NeuralMusicEmbedding.from(TrackAnalysis(status = TrackAnalysis.STATUS_READY, bpm = 120.0)))
    }

    @Test fun similarModelOutputsRankHigher() {
        fun track(bpm: Double, voice: Float) = TrackAnalysis(
            status = TrackAnalysis.STATUS_READY, bpm = bpm,
            headBeats = BeatSide(List(16) { it * 60.0 / bpm }, listOf(0.0, 2.0), bpm, 0.9),
            vocalWindows = listOf(CurveWindow(0.0, 10.0, FloatArray(16) { voice })),
        )
        val original = NeuralMusicEmbedding.from(track(120.0, 0.2f))!!
        val similar = NeuralMusicEmbedding.from(track(121.0, 0.2f))!!
        val far = NeuralMusicEmbedding.from(track(190.0, 0.9f))!!
        assertEquals(12, original.values.size)
        assertEquals(1.0, original.similarity(original)!!, 0.0)
        assertTrue(original.similarity(similar)!! > original.similarity(far)!!)
    }

    @Test fun missingOrInvalidDimensionsAreNeutral() {
        assertNull(NeuralMusicEmbedding(List(12) { null }).similarity(NeuralMusicEmbedding(List(12) { 0.0 })))
        assertNull(NeuralMusicEmbedding(listOf(0.0)).similarity(NeuralMusicEmbedding(List(12) { 0.0 })))
    }

    @Test fun confidenceIsNotAMusicalMatchAndSparseOverlapCannotScoreOne() {
        fun descriptor(vararg slots: Pair<Int, Double>) =
            NeuralMusicEmbedding(MutableList<Double?>(12) { null }.apply {
                slots.forEach { (index, value) -> this[index] = value }
            })
        val confidenceOnly = descriptor(3 to 0.9, 7 to 0.9)
        assertNull(confidenceOnly.similarity(confidenceOnly))
        val sparse = descriptor(8 to 0.2, 9 to 0.1)
        assertEquals(0.5, sparse.similarity(sparse)!!, 0.0)
    }

    @Test fun halfTimeHelpsButExactTempoStillWins() {
        assertTrue(musicalTempoSimilarity(70.0, 140.0) > musicalTempoSimilarity(70.0, 105.0))
        assertTrue(musicalTempoSimilarity(70.0, 140.0) < musicalTempoSimilarity(70.0, 70.0))
        assertEquals(musicalTempoSimilarity(70.0, 140.0), musicalTempoSimilarity(140.0, 70.0), 1e-10)
    }
}
