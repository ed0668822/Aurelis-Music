// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.data.model.Song

internal data class LocalHomeTrackShelves(
    val recent: List<Song> = emptyList(),
    val favorites: List<Song> = emptyList(),
    val preview: List<Song> = emptyList(),
)

private const val SHELF_LIMIT = 12

/** Work from materialized device rows, never resolve remote favorites. */
internal fun selectLocalHomeTracks(songs: List<Song>, likedUris: Set<String>): LocalHomeTrackShelves {
    val available = songs.filter { !it.localUri.isNullOrBlank() }
    val recent = available.asSequence().filter { (it.localDateAddedSeconds ?: 0L) > 0L }
        .sortedByDescending { it.localDateAddedSeconds ?: 0L }
        .distinctBy(Song::videoId).take(SHELF_LIMIT).toList()
    val favorites = available.asSequence().filter { it.localUri in likedUris }
        .distinctBy(Song::videoId).take(SHELF_LIMIT).toList()
    val preview = if (recent.isEmpty()) {
        available.asSequence().distinctBy(Song::videoId).take(SHELF_LIMIT).toList()
    } else emptyList()
    return LocalHomeTrackShelves(recent, favorites, preview)
}
