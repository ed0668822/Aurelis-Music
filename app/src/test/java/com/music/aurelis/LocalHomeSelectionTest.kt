// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.model.Song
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
}
