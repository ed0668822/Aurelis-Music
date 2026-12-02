// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale

internal fun intelligenceKey(value: String?): String? =
    value?.trim()?.lowercase(Locale.ROOT)?.takeUnless {
        it.isBlank() || it == "<unknown>" || it == "unknown artist" || it == "unknown album"
    }

/** Monotonic play/skip signals kept exclusively in memory, never restored from Replay. */
internal data class IntelligenceSession(
    private val events: List<Event> = emptyList(),
) {
    internal data class Event(val trackId: String, val artistKey: String?, val played: Boolean, val atMs: Long)

    fun record(trackId: String, artist: String, played: Boolean, nowMs: Long): IntelligenceSession =
        IntelligenceSession(
            (recent(nowMs).filterNot { it.trackId == trackId } +
                Event(trackId, intelligenceKey(artist), played, nowMs)).takeLast(MAX_EVENTS),
        )

    fun recent(nowMs: Long): List<Event> {
        val last = events.lastOrNull()?.atMs ?: return emptyList()
        if (nowMs < last || nowMs - last > IDLE_TIMEOUT_MS) return emptyList()
        return events.filter { nowMs - it.atMs in 0..WINDOW_MS }
    }

    companion object {
        internal const val MAX_EVENTS = 24
        private const val IDLE_TIMEOUT_MS = 25 * 60_000L
        private const val WINDOW_MS = 60 * 60_000L
    }
}
