// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceTasteSummaryTest {
    @Test
    fun summarizesLearnedTasteWithoutInventingPreferences() {
        val rows = listOf(
            LearnedTrack(" Aurora ", "Dawn", plays = 5, rating = 1, last = 30, acoustic = AcousticSignature(bpm = 100.0)),
            LearnedTrack("aurora", "dawn", plays = 3, last = 10, acoustic = AcousticSignature(bpm = 120.0)),
            LearnedTrack("Other", "Nope", skips = 5, rating = -1, last = 20, acoustic = AcousticSignature(bpm = 200.0)),
            LearnedTrack("<unknown>", plays = 1),
        )
        val summary = IntelligenceTasteSummary.from(rows, AdaptiveTasteModel.fit(rows.map { it.evidence() }))
        assertEquals(2, summary.artists)
        assertEquals(listOf("Aurora"), summary.preferred)
        assertEquals(listOf("Other"), summary.lowerAffinity)
        assertEquals(listOf("Dawn" to "Aurora"), summary.albums)
        assertEquals(3, summary.acousticTracks)
        assertEquals(110, summary.meanBpm)
        assertEquals(30L, summary.updatedAt)
    }

    @Test
    fun clearedMemoryProducesAnEmptyProfile() {
        val summary = IntelligenceTasteSummary.from(emptyList(), AdaptiveTasteModel.EMPTY)
        assertEquals(0, summary.artists)
        assertEquals(0, summary.acousticTracks)
        assertTrue(summary.preferred.isEmpty() && summary.lowerAffinity.isEmpty() && summary.albums.isEmpty())
        assertNull(summary.meanBpm)
        assertNull(summary.updatedAt)
    }
}
