// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.data.sources.TrackVerifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackVerifierTest {

    private val target = TrackMatcher.Target("Hermoso Cariño", "Vicente Fernández", 180)

    private fun row(artist: String, album: String? = null, title: String = "Hermoso Cariño") =
        Song(videoId = "x", title = title, artist = artist, albumName = album, thumbnailUrl = "", durationText = "3:00")

    @Test
    fun `same title and runtime by another artist is refused`() {
        assertFalse(TrackVerifier.accepts(target, row("Otro Cantante")))
        assertTrue(TrackVerifier.accepts(target, row("Vicente Fernández")))
    }

    @Test
    fun `karaoke and instrumental releases are refused even with a plain title`() {
        assertFalse(TrackVerifier.accepts(target, row("Vicente Fernández", "Karaoke Rancheras")))
        assertFalse(TrackVerifier.accepts(target, row("Vicente Fernández", "Éxitos sin voz")))
    }

    @Test
    fun `an instrumental that was asked for is accepted`() {
        val wanted = target.copy(title = "Hermoso Cariño (Instrumental)")
        assertTrue(TrackVerifier.accepts(wanted, row("Vicente Fernández", title = "Hermoso Cariño (Instrumental)")))
    }
}
