// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.LocalGroup
import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.LocalMusicSort
import com.music.aurelis.ui.screens.orderLocalHomeGroups
import com.music.aurelis.ui.screens.selectLocalHomeTracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHomeSelectionTest {
    private fun song(id: String, added: Long?, local: Boolean = true) = Song(
        videoId = id, title = id, artist = "Artist", thumbnailUrl = null,
        localUri = if (local) "content://media/$id" else null, localDateAddedSeconds = added,
    )

    @Test fun onlyDeviceSongsAreShownAndNewerFilesComeFirst() {
        val songs = listOf(song("old", 10), song("untagged", null), song("remote", 99, false), song("new", 20))
        val shelves = selectLocalHomeTracks(songs, setOf("content://media/old", "content://media/missing"))
        assertEquals(listOf("new", "old"), shelves.recent.map { it.videoId })
        assertEquals(listOf("old"), shelves.favorites.map { it.videoId })
        assertTrue(shelves.preview.isEmpty())
    }

    @Test fun undatedLibrariesGetABoundedPreview() {
        val songs = (1..16).map { song("track-$it", null) }
        val shelves = selectLocalHomeTracks(songs, emptySet())
        assertTrue(shelves.recent.isEmpty())
        assertEquals(songs.take(12), shelves.preview)
    }

    @Test fun groupSortUsesTheSelectedOrderWithoutReorderingAlbumTracks() {
        val alpha = group("alpha", song("fresh", 30).copy(localDateModifiedSeconds = 12), song("old", 1))
        val beta = group("Beta", song("edited", 10).copy(localDateModifiedSeconds = 50))
        val zeta = group("Zeta", song("no date", null))
        val groups = listOf(zeta, beta, alpha)
        assertEquals(listOf(alpha, beta, zeta), orderLocalHomeGroups(groups, LocalMusicSort.TITLE_ASC))
        assertEquals(listOf(zeta, beta, alpha), orderLocalHomeGroups(groups, LocalMusicSort.TITLE_DESC))
        assertEquals(listOf(alpha, beta, zeta), orderLocalHomeGroups(groups, LocalMusicSort.DATE_ADDED))
        assertEquals(listOf(beta, alpha, zeta), orderLocalHomeGroups(groups, LocalMusicSort.DATE_MODIFIED))
        assertEquals(listOf("fresh", "old"), orderLocalHomeGroups(groups, LocalMusicSort.DATE_ADDED).first().songs.map { it.videoId })
    }

    private fun group(title: String, vararg tracks: Song) =
        LocalGroup("local:test:$title", title, "", null, BrowseType.ALBUM, tracks.toList())
}
