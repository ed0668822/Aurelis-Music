// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback

import com.music.aurelis.data.model.Song

/** The slices total 840 candidates, leaving room below the existing 850-track ranking cap. */
internal object LocalAutoplayCandidatePool {
    const val ROTATING_LIMIT = 256
    const val ARTIST_LIMIT = 96
    const val RECENT_LIMIT = 160
    const val PLAYLIST_LIMIT = 328

    fun nextAnchor(count: Int, lastId: Long?): Long? = lastId.takeIf { count >= ROTATING_LIMIT }

    fun merge(
        rotating: Sequence<Song>,
        artist: Sequence<Song>,
        recent: Sequence<Song>,
        playlists: Sequence<Song>,
    ): List<Song> {
        val byUri = linkedMapOf<String, Song>()
        fun collect(songs: Sequence<Song>, limit: Int) {
            songs.take(limit).forEach { song ->
                song.localUri?.takeIf(String::isNotBlank)?.let { byUri.putIfAbsent(it, song) }
            }
        }
        // Metadata from saved playlist items is richer than a MediaStore row,
        // but a big playlist can no longer crowd out the rotating window.
        collect(playlists, PLAYLIST_LIMIT)
        collect(artist, ARTIST_LIMIT)
        collect(rotating, ROTATING_LIMIT)
        collect(recent, RECENT_LIMIT)
        return byUri.values.toList()
    }
}
