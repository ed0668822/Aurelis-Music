// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickArtistsTest {
    @Test fun availableArtistsAreStableAndNotLabelledFrequent() {
        val names = listOf("Zeta", " Ada ", "ada", "", "Zeta")
        assertEquals(QuickArtists(listOf("Ada", "Zeta"), false), selectQuickArtists(names, emptyList(), true))
        assertEquals(selectQuickArtists(names, emptyList(), false), selectQuickArtists(names.reversed(), emptyList(), false))
    }

    @Test fun localHistoryIsRestrictedToAvailableArtists() {
        val plays = listOf("Ada" to 1, "ada" to 1, "B" to 1, "C" to 7)
        assertEquals(QuickArtists(listOf("Ada"), true), selectQuickArtists(listOf("Ada", "B"), plays, true))
        assertEquals(QuickArtists(listOf("C", "Ada"), true), selectQuickArtists(emptyList(), plays, false))
        assertEquals(QuickArtists(emptyList(), false), selectQuickArtists(emptyList(), plays, true))
    }
}
