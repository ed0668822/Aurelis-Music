// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.data.LocalGroup
import com.music.aurelis.data.LocalGroups
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.LibrarySort
import com.music.aurelis.download.DownloadedCollection
import java.util.Locale

internal data class DownloadedLibrarySnapshot(
    val albums: List<LocalGroup>,
    val standaloneSongs: List<Song>,
)

internal fun organizeDownloadedLibrary(
    downloadedSongs: List<Song>,
    collections: List<DownloadedCollection>,
    sort: LibrarySort,
): DownloadedLibrarySnapshot {
    if (downloadedSongs.isEmpty()) {
        return DownloadedLibrarySnapshot(emptyList(), emptyList())
    }
    val rawAlbums = LocalGroups.albumsOf("local:downloads", downloadedSongs, collections)
    val sortedAlbums = when (sort) {
        LibrarySort.TITLE_ASC -> rawAlbums.sortedBy { it.title.lowercase(Locale.ROOT) }
        LibrarySort.TITLE_DESC -> rawAlbums.sortedByDescending { it.title.lowercase(Locale.ROOT) }
        LibrarySort.DEFAULT -> rawAlbums
    }
    val groupedVideoIds = sortedAlbums.flatMapTo(HashSet()) { group ->
        group.songs.map { it.videoId }
    }
    val rawStandalone = downloadedSongs.filter { it.videoId !in groupedVideoIds }
    val sortedStandalone = when (sort) {
        LibrarySort.TITLE_ASC -> rawStandalone.sortedBy { it.title.lowercase(Locale.ROOT) }
        LibrarySort.TITLE_DESC -> rawStandalone.sortedByDescending { it.title.lowercase(Locale.ROOT) }
        LibrarySort.DEFAULT -> rawStandalone
    }
    return DownloadedLibrarySnapshot(
        albums = sortedAlbums,
        standaloneSongs = sortedStandalone,
    )
}

internal fun sortPlaylistsForLibrary(
    playlists: List<ShelfItem>,
    sort: LibrarySort,
): List<ShelfItem> = when (sort) {
    LibrarySort.TITLE_ASC -> playlists.sortedBy { it.title.lowercase(Locale.ROOT) }
    LibrarySort.TITLE_DESC -> playlists.sortedByDescending { it.title.lowercase(Locale.ROOT) }
    LibrarySort.DEFAULT -> playlists
}
