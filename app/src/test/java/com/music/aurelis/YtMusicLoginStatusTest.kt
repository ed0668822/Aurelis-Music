// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.auth.YtMusicLoginStatus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtMusicLoginStatusTest {
    @Test
    fun acceptsExplicitAffirmativeStatusWithLegacyEncoding() {
        for (value in listOf(JsonPrimitive(true), JsonPrimitive("true"), JsonPrimitive(1), JsonPrimitive("1"))) {
            assertTrue(value.toString(), YtMusicLoginStatus.isSignedIn(value))
        }
    }

    @Test
    fun rejectsMissingNegativeAndUnrecognizedStatus() {
        for (value in listOf(
            null, JsonNull, JsonPrimitive(false), JsonPrimitive("false"), JsonPrimitive(0),
            JsonPrimitive("0"), JsonPrimitive(""), JsonPrimitive("unknown"),
            JsonPrimitive(2), JsonArray(emptyList()), JsonObject(emptyMap()),
        )) {
            assertFalse(value.toString(), YtMusicLoginStatus.isSignedIn(value))
        }
    }
}
