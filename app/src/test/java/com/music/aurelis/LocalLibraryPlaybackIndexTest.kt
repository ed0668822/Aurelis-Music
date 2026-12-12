// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis

import com.music.aurelis.data.model.Song
import com.music.aurelis.ui.screens.localPlaybackIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalLibraryPlaybackIndexTest {
    private fun song(id: String, uri: String?) = Song(
        videoId = id, title = id, artist = "Artist", thumbnailUrl = null, localUri = uri,
    )

    @Test fun rankedRowResolvesToOriginalQueue() {
        val a = song("a", "content://media/1")
        val b = song("b", "content://media/2")
        assertEquals(1, localPlaybackIndex(listOf(a, b), b))
        assertEquals(0, localPlaybackIndex(listOf(a, b), a))
    }

    @Test fun differentFilesWithSameVideoIdStayDistinct() {
        val a = song("same", "content://media/1")
        val b = song("same", "content://media/2")
        assertEquals(1, localPlaybackIndex(listOf(a, b), b))
    }

    @Test fun missingAndRemoteRowsNeverSelectAnUnrelatedTrack() {
        val a = song("a", "content://media/1")
        assertEquals(-1, localPlaybackIndex(listOf(a), null))
        assertEquals(-1, localPlaybackIndex(listOf(a), song("a", null)))
        assertEquals(-1, localPlaybackIndex(listOf(a), song("a", "content://media/9")))
    }
}
