// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** UTF-8 payload, not XML overhead, application RAM, or downloaded model weights. */
internal object IntelligenceProfileFacts {
    fun storedPayloadBytes(tracks: Map<String, LearnedTrack>): Long =
        tracks.entries.sumOf { (key, track) ->
            key.encodeToByteArray().size.toLong() + Json.encodeToString(track).encodeToByteArray().size
        }
}
