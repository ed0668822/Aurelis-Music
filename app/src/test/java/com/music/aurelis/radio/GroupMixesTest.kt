// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.radio

import com.music.aurelis.data.model.KeyedMix
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.radio.RadioGenre
import com.music.aurelis.data.radio.groupMixes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupMixesTest {

    private fun mix(
        title: String,
        englishTitle: String = title,
        browseId: String = "VL_$englishTitle",
    ): KeyedMix = KeyedMix(
        item = ShelfItem(
            title = title,
            subtitle = "",
            thumbnailUrl = null,
            videoId = null,
            browseId = browseId,
        ),
        englishTitle = englishTitle,
    )

    @Test
    fun `empty input yields empty sections`() {
        val result = groupMixes(emptyList())
        assertTrue(result.isEmpty)
        assertTrue(result.stations.isEmpty())
        assertTrue(result.yours.isEmpty())
        assertTrue(result.moods.isEmpty())
    }

    @Test
    fun `my supermix and signature mixes become ordered stations`() {
        val result = groupMixes(
            listOf(
                mix("Liked Music", browseId = "LM"),
                mix("Replay Mix", browseId = "R1"),
                mix("My Supermix", browseId = "SM"),
                mix("Discover Mix", browseId = "DM"),
            ),
        )
        assertEquals(
            listOf("My Supermix", "Discover Mix", "Replay Mix", "Liked Music"),
            result.stations.map { it.title },
        )
        assertTrue(result.yours.isEmpty())
        assertTrue(result.moods.isEmpty())
    }

    @Test
    fun `feel good supermix and numbered mixes group under feel good in numeric order`() {
        val result = groupMixes(
            listOf(
                mix("Feel Good Mix 10", browseId = "FG10"),
                mix("Feel Good Mix 2", browseId = "FG2"),
                mix("Feel Good Supermix", browseId = "FGS"),
                mix("Feel Good Mix 1", browseId = "FG1"),
            ),
        )
        assertEquals(1, result.moods.size)
        val group = result.moods.single()
        assertEquals("feel good", group.key)
        assertEquals("Feel Good", group.name)
        assertEquals(
            listOf("Feel Good Supermix", "Feel Good Mix 1", "Feel Good Mix 2", "Feel Good Mix 10"),
            group.items.map { it.title },
        )
    }

    @Test
    fun `my mix numbered entries stay in yours not moods`() {
        val result = groupMixes(
            listOf(
                mix("My Mix 1", browseId = "MM1"),
                mix("My Mix 2", browseId = "MM2"),
                mix("Modern Latin Beats", browseId = "MLB"),
            ),
        )
        assertTrue(result.stations.isEmpty())
        assertTrue(result.moods.isEmpty())
        assertEquals(
            listOf("My Mix 1", "My Mix 2", "Modern Latin Beats"),
            result.yours.map { it.title },
        )
    }

    @Test
    fun `mood order is stable across first appearance`() {
        val result = groupMixes(
            listOf(
                mix("Focus Mix 1", browseId = "F1"),
                mix("Workout Mix 2", browseId = "W2"),
                mix("Focus Mix 2", browseId = "F2"),
                mix("Chill Supermix", browseId = "CS"),
                mix("Workout Supermix", browseId = "WS"),
            ),
        )
        assertEquals(listOf("focus", "workout", "chill"), result.moods.map { it.key })
        assertEquals(listOf("Focus Mix 1", "Focus Mix 2"), result.moods[0].items.map { it.title })
        assertEquals(listOf("Workout Supermix", "Workout Mix 2"), result.moods[1].items.map { it.title })
        assertEquals(listOf("Chill Supermix"), result.moods[2].items.map { it.title })
    }

    @Test
    fun `localized non english mood mixes derive localized heading`() {
        val result = groupMixes(
            listOf(
                mix(title = "Mix Energía 1", englishTitle = "Energy Mix 1", browseId = "E1"),
                mix(title = "Mix Energía 2", englishTitle = "Energy Mix 2", browseId = "E2"),
            ),
        )
        assertEquals(1, result.moods.size)
        assertEquals("energy", result.moods.single().key)
        assertEquals("Mix Energía", result.moods.single().name)
    }

    @Test
    fun `duplicate browse ids are deduplicated`() {
        val result = groupMixes(
            listOf(
                mix("My Supermix", browseId = "SAME_ID"),
                mix("My Supermix Duplicate", englishTitle = "Discover Mix", browseId = "SAME_ID"),
                mix("Feel Good Mix 1", browseId = "DUP_MOOD"),
                mix("Feel Good Mix 2", browseId = "DUP_MOOD"),
            ),
        )
        assertEquals(listOf("My Supermix"), result.stations.map { it.title })
        assertEquals(listOf("Feel Good Mix 1"), result.moods.single().items.map { it.title })
    }

    @Test
    fun `normalized radio genres cover fixed catalogue with unique lowercase tags`() {
        val expectedLabels = listOf(
            "Pop",
            "Rock",
            "Electronic",
            "Jazz",
            "Hip-Hop",
            "Lo-Fi",
            "Classical",
            "Chill",
            "Latin",
        )
        assertEquals(expectedLabels, RadioGenre.entries.map { it.label })
        val tags = RadioGenre.entries.map { it.tag }
        assertEquals(tags.size, tags.distinct().size)
        assertTrue(tags.all { it.isNotBlank() && it == it.lowercase() && " " !in it })
    }
}
