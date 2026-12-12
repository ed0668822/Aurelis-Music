// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.LibrarySort
import com.music.aurelis.download.DownloadedCollection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryDownloadsOrganizerTest {

    private fun song(
        id: String,
        title: String,
        artist: String = "Artist",
        album: String? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = "https://example.com/$id.jpg",
        albumName = album,
        localUri = "file:///downloads/$id.m4a",
    )

    @Test
    fun groupsDownloadedSongsByAlbumAndKeepsStandaloneSongs() {
        val a1 = song("v1", "Track 1", album = "Midnight Waves")
        val a2 = song("v2", "Track 2", album = "Midnight Waves")
        val b1 = song("v3", "Alpha Song", album = "Dawn Echoes")
        val single = song("v4", "Standalone Single", album = null)

        val snapshot = organizeDownloadedLibrary(
            downloadedSongs = listOf(a1, a2, b1, single),
            collections = emptyList(),
            sort = LibrarySort.TITLE_ASC,
        )

        assertEquals(listOf("Dawn Echoes", "Midnight Waves"), snapshot.albums.map { it.title })
        assertEquals(listOf("v4"), snapshot.standaloneSongs.map { it.videoId })
        assertTrue(snapshot.albums.all { it.browseId.startsWith("local:group:album:downloads:") })
    }

    @Test
    fun downloadedCollectionWinsOverTagGroupWithoutDuplicatingTracks() {
        val t1 = song("v1", "One", album = "Random Access Memories")
        val t2 = song("v2", "Two", album = "Random Access Memories")
        val collection = DownloadedCollection(
            id = "MPREb_test",
            title = "Random Access Memories",
            subtitle = "Daft Punk",
            thumbnailUrl = "https://example.com/ram.jpg",
            playlist = false,
            songs = listOf(t1, t2),
        )

        val snapshot = organizeDownloadedLibrary(
            downloadedSongs = listOf(t1, t2),
            collections = listOf(collection),
            sort = LibrarySort.DEFAULT,
        )

        assertEquals(1, snapshot.albums.size)
        assertEquals("MPREb_test", snapshot.albums.first().downloadId)
        assertTrue(snapshot.standaloneSongs.isEmpty())
    }

    @Test
    fun sortPlaylistsAppliesRequestedOrder() {
        val items = listOf(
            ShelfItem("Workout", "", null, null, "pl:1"),
            ShelfItem("Ambient", "", null, null, "pl:2"),
            ShelfItem("Roadtrip", "", null, null, "pl:3"),
        )

        assertEquals(
            listOf("Ambient", "Roadtrip", "Workout"),
            sortPlaylistsForLibrary(items, LibrarySort.TITLE_ASC).map { it.title },
        )
        assertEquals(
            listOf("Workout", "Roadtrip", "Ambient"),
            sortPlaylistsForLibrary(items, LibrarySort.TITLE_DESC).map { it.title },
        )
        assertEquals(
            listOf("Workout", "Ambient", "Roadtrip"),
            sortPlaylistsForLibrary(items, LibrarySort.DEFAULT).map { it.title },
        )
    }
}
