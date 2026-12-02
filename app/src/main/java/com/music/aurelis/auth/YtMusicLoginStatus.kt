// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.auth

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Accept legacy affirmative representations, but never arbitrary truthy strings. */
internal object YtMusicLoginStatus {
    fun isSignedIn(value: JsonElement?): Boolean {
        val signal = value as? JsonPrimitive ?: return false
        return signal.content == "true" || signal.content == "1"
    }
}
