// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.diagnostics

/** Process-local event counts; not provider performance or training observations. */
data class PlaybackDiagnosticsSnapshot(
    val enabled: Boolean = false,
    val attached: Boolean = false,
    val audioAdvances: Long = 0,
    val bufferingEntries: Long = 0,
    val playbackErrors: Long = 0,
)
enum class PlaybackDiagnosticEvent { AUDIO_ADVANCING, BUFFERING, PLAYER_ERROR }

class PlaybackDiagnostics {
    private var state = PlaybackDiagnosticsSnapshot()
    @Synchronized fun snapshot() = state
    @Synchronized fun enable(value: Boolean): PlaybackDiagnosticsSnapshot {
        if (value != state.enabled) state = PlaybackDiagnosticsSnapshot(value, state.attached)
        return state
    }
    @Synchronized fun attach(value: Boolean): PlaybackDiagnosticsSnapshot {
        state = state.copy(attached = value)
        return state
    }
    @Synchronized fun record(event: PlaybackDiagnosticEvent): PlaybackDiagnosticsSnapshot {
        if (!state.enabled || !state.attached) return state
        fun inc(n: Long) = if (n == Long.MAX_VALUE) n else n + 1
        state = when (event) {
            PlaybackDiagnosticEvent.AUDIO_ADVANCING -> state.copy(audioAdvances = inc(state.audioAdvances))
            PlaybackDiagnosticEvent.BUFFERING -> state.copy(bufferingEntries = inc(state.bufferingEntries))
            PlaybackDiagnosticEvent.PLAYER_ERROR -> state.copy(playbackErrors = inc(state.playbackErrors))
        }
        return state
    }
    @Synchronized fun reset(): PlaybackDiagnosticsSnapshot {
        state = PlaybackDiagnosticsSnapshot(state.enabled, state.attached)
        return state
    }
}
