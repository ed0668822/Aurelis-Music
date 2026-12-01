// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.screens

import com.music.aurelis.data.model.ShelfItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DailyPicksAffinityTest {
    private fun item(title: String, subtitle: String = "") =
        ShelfItem(title, subtitle, null, null, "VLtest")

    @Test
    fun ranksGenresArtistsAndAlbumsAboveUnrelatedMusic() {
        val taste = DailyPicksTaste(artists = listOf("Queen"), albums = listOf("A Night at the Opera"), genres = listOf("rock", "techno"))
        assertTrue(dailyPickAffinity(item("Classic Rock"), "", taste) > dailyPickAffinity(item("Pop Hits"), "", taste))
        assertTrue(dailyPickAffinity(item("Greatest Hits", "Queen"), "", taste) > 0)
        assertTrue(dailyPickAffinity(item("A Night at the Opera"), "", taste) > 0)
        assertTrue(dailyPickAffinity(item("Underground Mix"), "Techno essentials", taste) > 0)
        assertEquals(0, dailyPickAffinity(item("Rocket Man"), "", taste))
    }

    @Test
    fun preferencesChangeRankingBetweenListeners() {
        val rock = item("Classic Rock")
        val techno = item("Techno Essentials")
        val rockTaste = DailyPicksTaste(genres = listOf("rock"))
        val technoTaste = DailyPicksTaste(genres = listOf("techno"))
        assertTrue(dailyPickAffinity(rock, "", rockTaste) > dailyPickAffinity(techno, "", rockTaste))
        assertTrue(dailyPickAffinity(techno, "", technoTaste) > dailyPickAffinity(rock, "", technoTaste))
    }
}
