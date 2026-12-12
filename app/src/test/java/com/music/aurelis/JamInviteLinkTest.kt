// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.listentogether.JamInvite
import com.music.aurelis.data.listentogether.JamInviteLink
import com.music.aurelis.data.listentogether.ListenTogether
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JamInviteLinkTest {

    @Test
    fun `parses and normalizes a public invite`() {
        assertEquals(
            "A1B2C3",
            JamInviteLink.parse("https://aurelis-listen-together.onrender.com/invite/a1b2c3"),
        )
    }

    @Test
    fun `accepts query parameters without making them part of the code`() {
        assertEquals(
            "ABC123",
            JamInviteLink.parse("https://aurelis-listen-together.onrender.com/invite/ABC123?from=share"),
        )
    }

    @Test
    fun `rejects other hosts schemes paths and malformed codes`() {
        assertNull(JamInviteLink.parse("http://bitchord.kushagrasingh.in/invite/ABC123"))
        assertNull(JamInviteLink.parse("https://example.com/invite/ABC123"))
        assertNull(JamInviteLink.parse("https://aurelis-listen-together.onrender.com/"))
        assertNull(JamInviteLink.parse("https://aurelis-listen-together.onrender.com/download"))
        assertNull(JamInviteLink.parse("https://aurelis-listen-together.onrender.com/invite/ABC123/"))
        assertNull(JamInviteLink.parse("https://aurelis-listen-together.onrender.com/invite/ABC123/extra"))
        assertNull(JamInviteLink.parse("https://aurelis-listen-together.onrender.com/invite/TOO-LONG"))
    }

    @Test
    fun `builds the canonical share URL`() {
        assertEquals(
            "https://aurelis-listen-together.onrender.com/invite/ABC123",
            JamInviteLink.url("abc123"),
        )
    }

    @Test
    fun `invites cannot change the party server`() {
        assertNull(JamInviteLink.parse("https://bitchord.kushagrasingh.in/invite/ABC123"))
        assertNull(JamInviteLink.parse("${JamInviteLink.ORIGIN}/invite/ABC123?server=https://example.org"))
        assertNull(JamInviteLink.parse("${JamInviteLink.ORIGIN}/invite/ABC123?%73erver"))
        assertNull(JamInviteLink.parse("aurelis://party/ABC123?server=https://example.org"))
        assertNull(JamInviteLink.parse("${JamInviteLink.ORIGIN}:8080/invite/ABC123"))
    }

    @Test
    fun `parses the app link from the browser invite page`() {
        assertEquals("ABC123", JamInviteLink.parse("aurelis://party/abc123"))
        assertNull(JamInviteLink.parse("aurelis://party/ABC/123"))
        assertNull(JamInviteLink.parse("aurelis://other/ABC123"))
    }

    @Test
    fun `switch party result sealed hierarchy holds expected properties`() {
        val success: com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult =
            com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult.Success("ABC123")
        val recovered: com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult =
            com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult.TargetFailedRecovered("OLD123", "Party full")
        val noParty: com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult =
            com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult.TargetFailedNoParty("Connection refused")

        assertEquals("ABC123", (success as com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult.Success).partyCode)
        assertEquals("OLD123", (recovered as com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult.TargetFailedRecovered).partyCode)
        assertEquals("Party full", recovered.targetError)
        assertEquals("Connection refused", (noParty as com.music.aurelis.data.listentogether.ListenTogether.SwitchPartyResult.TargetFailedNoParty).targetError)
    }

    @Test
    fun `sharing and transport route each room to its owning provider`() {
        assertEquals(JamInvite.ORIGIN, ListenTogether.defaultServer)
        val cloudflareCode = "0AB3KD"
        val renderCode = "AB72KD"
        assertEquals(ListenTogether.defaultServer + "/invite/" + cloudflareCode, JamInviteLink.url(cloudflareCode))
        assertEquals(JamInvite.BACKUP_ORIGIN + "/invite/" + renderCode, JamInviteLink.url(renderCode))
        for (code in listOf(cloudflareCode, renderCode)) {
            val url = JamInviteLink.url(code)
            assertEquals(JamInvite.originFor(code) + "/invite/" + code, url)
            assertEquals(code, JamInviteLink.parse(url))
        }
    }
}
