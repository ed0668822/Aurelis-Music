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

/** Album/file timestamps are in seconds. Local playlist stores encode creation time in their IDs. */
internal fun recentLibraryItems(
    device: List<Song>,
    playlists: List<ShelfItem>,
    downloaded: List<DownloadedCollection>,
    filePlaylists: List<ShelfItem>,
    m3u: List<com.music.aurelis.data.LocalMediaRepository.LocalM3uPlaylist>,
): List<ShelfItem> {
    fun List<Song>.added() = maxOfOrNull { it.localDateAddedSeconds ?: 0L } ?: 0L
    val albums = LocalGroups.albumsOf("local:all", device, emptyList()) +
        LocalGroups.albumsOf("local:downloads", emptyList(), downloaded)
    val dated = albums.map { group ->
        group.songs.added() to ShelfItem(group.title, group.subtitle, group.thumbnailUrl, null, group.browseId)
    }
    val lists = playlists.mapNotNull { item ->
        val id = item.browseId ?: return@mapNotNull null
        val created = when {
            id.startsWith("local:offline:p") -> id.removePrefix("local:offline:p").toLongOrNull(36)
            id.startsWith("local:playlist:sp_local_") -> id.removePrefix("local:playlist:sp_local_").toLongOrNull()
            else -> null
        } ?: return@mapNotNull null
        (created / 1000L) to item
    }
    val dates = m3u.associate { it.browseId to it.songs.added() }
    val files = filePlaylists.map { (dates[it.browseId] ?: 0L) to it }
    return (dated + lists + files).filter { it.first > 0L }.sortedByDescending { it.first }
        .map { it.second }.distinctBy { it.browseId }
}
