// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.data.LocalGroup
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.LocalMusicSort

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

/**
 * Sort the entries in a Local Music category, not their contents. In
 * particular, album track order and the pinned local playlists stay intact.
 * A category's date is the latest qualifying file it contains.
 */
internal fun orderLocalHomeGroups(groups: List<LocalGroup>, order: LocalMusicSort): List<LocalGroup> {
    val title = compareBy<LocalGroup, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
    return when (order) {
        LocalMusicSort.TITLE_ASC -> groups.sortedWith(title.thenBy { it.browseId })
        LocalMusicSort.TITLE_DESC -> groups.sortedWith(title.reversed().thenBy { it.browseId })
        LocalMusicSort.DATE_ADDED, LocalMusicSort.DATE_MODIFIED -> {
            // Compute once per group, not on every comparison. Undated groups
            // go last, and ties fall back to title rather than input order.
            groups.map { group ->
                group to (group.songs.maxOfOrNull { song ->
                    when (order) {
                        LocalMusicSort.DATE_ADDED -> song.localDateAddedSeconds
                        else -> song.localDateModifiedSeconds
                    }?.takeIf { it > 0L } ?: Long.MIN_VALUE
                } ?: Long.MIN_VALUE)
            }.sortedWith(
                compareByDescending<Pair<LocalGroup, Long>> { it.second }
                    .thenComparator { a, b -> title.compare(a.first, b.first) }
                    .thenBy { it.first.browseId },
            ).map { it.first }
        }
    }
}
