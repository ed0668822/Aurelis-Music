// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveTasteModelTest {
    @Test fun coldStartAndUnknownArtistsAreNeutral() {
        assertEquals(0.0, AdaptiveTasteModel.EMPTY.boost("A", "Album"), 0.0)
        val model = AdaptiveTasteModel.fit(listOf(TasteEvidence("Unknown Artist", null, 8)))
        assertEquals(0.0, model.boost("Unknown Artist", null), 0.0)
        assertEquals(0.0, model.boost("B", null), 0.0)
    }

    @Test fun learnedArtistAndAlbumTransferToUnheardTracks() {
        val model = AdaptiveTasteModel.fit(listOf(TasteEvidence("A", "Album", 5)))
        assertTrue(model.boost(" a ", "album") > model.boost("A", "Other"))
        assertTrue(model.boost("A", "Other") > model.boost("B", "Album"))
    }

    @Test fun repeatsAndFavoritesIncreaseAffinity() {
        val once = AdaptiveTasteModel.fit(listOf(TasteEvidence("A", null, 1)))
        val often = AdaptiveTasteModel.fit(listOf(TasteEvidence("A", null, 5)))
        val liked = AdaptiveTasteModel.fit(listOf(TasteEvidence("A", null, 5, true)))
        assertTrue(often.boost("A", null) > once.boost("A", null))
        assertTrue(liked.boost("A", null) > often.boost("A", null))
    }

    @Test fun negativeEvidenceLowersAffinityWithoutPenalizingUnknownArtists() {
        val model = AdaptiveTasteModel.fit(listOf(TasteEvidence("A", null, skips = 3, disliked = true)))
        assertTrue(model.boost("A", null) < 0.0)
        assertEquals(0.0, model.boost("B", null), 0.0)
    }

    @Test fun fittingIdenticalEvidenceIsDeterministicAndBounded() {
        val evidence = List(1_100) { TasteEvidence("A", "Album", Int.MAX_VALUE, true) }
        val a = AdaptiveTasteModel.fit(evidence).boost("A", "Album")
        val b = AdaptiveTasteModel.fit(evidence).boost("A", "Album")
        assertEquals(a, b, 0.0)
        assertTrue(a in 0.0..18.0)
    }

    @Test fun equalPositiveAndNegativeEvidenceDoesNotFavorTheLastUpdate() {
        val mixed = TasteEvidence("A", null, plays = 4, disliked = true)
        assertEquals(0.0, AdaptiveTasteModel.fit(listOf(mixed)).boost("A", null), 1e-10)
    }

    @Test fun theSameRetainedRowsProduceTheSameModelInAnyOrder() {
        val rows = listOf(
            TasteEvidence("A", "First", plays = 4),
            TasteEvidence("A", "Second", disliked = true),
            TasteEvidence("A", "First", skips = 3),
        )
        val forward = AdaptiveTasteModel.fit(rows)
        val reversed = AdaptiveTasteModel.fit(rows.reversed())
        for (album in listOf(null, "First", "Second")) {
            assertEquals(forward.boost("A", album), reversed.boost("A", album), 0.0)
        }
        assertTrue(forward.boost("A", "First") > forward.boost("A", "Second"))
    }
}
