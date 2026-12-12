// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback

import com.music.aurelis.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAutoplayCandidatePoolTest {
    @Test fun rotationRemainsAvailableEvenWhenOtherSourcesAreFull() {
        val older = song("old", "Old recording")
        val result = LocalAutoplayCandidatePool.merge(
            rotating = sequenceOf(older) + generateSequence(0) { it + 1 }.map { song("rotate$it") },
            artist = generateSequence(0) { it + 1 }.map { song("artist$it") },
            recent = generateSequence(0) { it + 1 }.map { song("recent$it") },
            playlists = generateSequence(0) { it + 1 }.map { song("playlist$it") },
        )
        assertTrue(older in result)
        assertEquals(840, result.size)
        assertTrue(result.any { it.videoId == "recent0" })
    }

    @Test fun deDuplicatesAcrossWindowsAndKeepsRichPlaylistMetadata() {
        val scanner = song("shared", "Scanner title")
        val playlist = scanner.copy(videoId = "real-id", title = "Known title")
        val result = LocalAutoplayCandidatePool.merge(
            rotating = sequenceOf(scanner, song("old")),
            artist = sequenceOf(scanner),
            recent = sequenceOf(song("new")),
            playlists = sequenceOf(playlist, song("no-file").copy(localUri = null)),
        )
        assertEquals(listOf(playlist, song("old"), song("new")), result)
    }

    @Test fun paginationKeepsLastIdOnlyForFullWindowOtherwiseWraps() {
        assertEquals(9_221L, LocalAutoplayCandidatePool.nextAnchor(LocalAutoplayCandidatePool.ROTATING_LIMIT, 9_221L))
        assertNull(LocalAutoplayCandidatePool.nextAnchor(42, 9_221L))
        assertNull(LocalAutoplayCandidatePool.nextAnchor(0, null))
    }

    private fun song(id: String, title: String = id) =
        Song(videoId = id, title = title, artist = "Artist", thumbnailUrl = null, localUri = "content://local/$id")
}
