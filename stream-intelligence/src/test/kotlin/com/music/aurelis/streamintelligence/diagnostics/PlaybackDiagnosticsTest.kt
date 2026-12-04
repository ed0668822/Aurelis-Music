// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.diagnostics

import kotlin.test.*

class PlaybackDiagnosticsTest {
    @Test fun onlyRecordsWhenEnabledAndAttached() {
        val monitor = PlaybackDiagnostics()
        monitor.record(PlaybackDiagnosticEvent.AUDIO_ADVANCING)
        monitor.attach(true)
        monitor.record(PlaybackDiagnosticEvent.AUDIO_ADVANCING)
        assertEquals(0L, monitor.snapshot().audioAdvances)
        monitor.enable(true)
        monitor.record(PlaybackDiagnosticEvent.AUDIO_ADVANCING)
        monitor.record(PlaybackDiagnosticEvent.BUFFERING)
        monitor.record(PlaybackDiagnosticEvent.PLAYER_ERROR)
        assertEquals(PlaybackDiagnosticsSnapshot(true, true, 1, 1, 1), monitor.snapshot())
        monitor.attach(false)
        monitor.record(PlaybackDiagnosticEvent.PLAYER_ERROR)
        assertEquals(1L, monitor.snapshot().playbackErrors)
    }
    @Test fun resetAndDisableClearCountersWithoutChangingAttachment() {
        val monitor = PlaybackDiagnostics()
        monitor.attach(true)
        monitor.enable(true)
        monitor.record(PlaybackDiagnosticEvent.BUFFERING)
        assertEquals(PlaybackDiagnosticsSnapshot(true, true), monitor.reset())
        monitor.record(PlaybackDiagnosticEvent.PLAYER_ERROR)
        assertEquals(PlaybackDiagnosticsSnapshot(false, true), monitor.enable(false))
        assertEquals(PlaybackDiagnosticsSnapshot(true, true), monitor.enable(true))
    }
}
