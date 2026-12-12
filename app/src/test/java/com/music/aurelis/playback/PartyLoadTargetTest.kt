// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback

import com.music.aurelis.data.listentogether.ListenTogether
import com.music.aurelis.data.listentogether.PartyMember
import com.music.aurelis.data.listentogether.PartyPlayback
import com.music.aurelis.data.listentogether.PartyQueue
import com.music.aurelis.data.listentogether.PartyTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartyLoadTargetTest {
    private val room = ListenTogether.State(
        code = "ABCDEF",
        you = PartyMember(memberId = "member1"),
        playback = PartyPlayback(seq = 2L, track = PartyTrack("testVideo01"), queueSeq = 5L, queueIndex = 0),
        queue = PartyQueue(seq = 5L),
    )

    @Test
    fun oldAsyncLoadIsStaleAfterRoomMembershipOrSongChanges() {
        val pending = room.loadTarget()
        assertNotEquals(pending, room.copy(code = "QWERTY").loadTarget())
        assertNotEquals(pending, room.copy(you = PartyMember(memberId = "member2")).loadTarget())
        assertNotEquals(pending, room.copy(playback = room.playback.copy(track = PartyTrack("testVideo02"))).loadTarget())
        assertNull(room.copy(code = null).loadTarget())
    }

    @Test
    fun newQueueRevisionOrOccurrenceInvalidatesThePreparedSelection() {
        val pending = room.loadTarget()
        assertNotEquals(pending, room.copy(queue = PartyQueue(seq = 6L)).loadTarget())
        assertNotEquals(pending, room.copy(playback = room.playback.copy(queueSeq = 6L)).loadTarget())
        assertNotEquals(pending, room.copy(playback = room.playback.copy(queueIndex = 2)).loadTarget())
    }

    @Test
    fun playPauseAndSeekKeepTheSelectionButMustReadTheLatestTransport() {
        assertEquals(
            room.loadTarget(),
            room.copy(playback = room.playback.copy(seq = 3L, isPlaying = true, positionMs = 5_000L)).loadTarget(),
        )
    }

    @Test
    fun remoteDeviceFilesAreNeverLoadTargetsButCatalogueIdsAreUnaffected() {
        for (id in listOf("content://media/external/audio/media/1", "file:///storage/music/song.mp3", "FILE://private")) {
            assertNull(room.copy(playback = room.playback.copy(track = PartyTrack(id))).loadTarget())
        }
        assertEquals("testVideo01", room.loadTarget()?.videoId)
    }
}
