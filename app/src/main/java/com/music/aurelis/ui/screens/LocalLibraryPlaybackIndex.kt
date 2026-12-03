// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.screens

import com.music.aurelis.data.model.Song

/** Resolve a visible local row against the conventional playback order by file identity. */
internal fun localPlaybackIndex(conventional: List<Song>, selected: Song?): Int {
    val uri = selected?.localUri?.takeIf { it.isNotBlank() } ?: return -1
    return conventional.indexOfFirst { it.localUri == uri }
}
