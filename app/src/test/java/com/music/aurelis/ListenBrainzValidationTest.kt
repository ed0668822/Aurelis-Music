package com.music.aurelis

import com.music.aurelis.data.scrobbling.ListenBrainzManager
import com.music.aurelis.data.scrobbling.ListenBrainzManager.TokenStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ListenBrainzValidationTest {
    @Test
    fun explicitServerResultDeterminesTokenValidity() {
        assertEquals(TokenStatus.VALID, ListenBrainzManager.parseValidation("""{"valid":true}"""))
        assertEquals(TokenStatus.INVALID, ListenBrainzManager.parseValidation("""{"valid":false}"""))
    }

    @Test
    fun invalidServiceResponsesAreNotMisidentifiedAsBadCredentials() {
        for (body in listOf("", "{}", """{"valid":"true"}""", """{"valid":{}}""", """{"status":"unavailable"}""")) {
            assertEquals(TokenStatus.UNAVAILABLE, ListenBrainzManager.parseValidation(body))
        }
    }
}
