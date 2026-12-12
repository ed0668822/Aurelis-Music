// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.jellyfin.JellyfinService
import com.music.aurelis.data.sources.JellyfinSource
import com.music.aurelis.data.sources.SourceConfig
import com.music.aurelis.data.sources.SourceHealth
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.StreamRequest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JellyfinSourceTest {

    @Before
    fun setUp() {
        JellyfinService.clearSessionCache()
    }

    @Test
    fun `parseEndpoint supports user-pass, api key userinfo, and query api_key while redacting secrets`() {
        val userPass = JellyfinService.parseEndpoint("https://alice:s3cr3t@jellyfin.example.com:8096/media")
        assertNotNull(userPass)
        assertEquals("https://jellyfin.example.com:8096/media", userPass!!.baseUrl)
        assertEquals("alice", userPass.username)
        assertEquals("s3cr3t", userPass.password)
        assertFalse(userPass.usesApiKey)

        val keyUserInfo = JellyfinService.parseEndpoint("https://jf_token_123@jellyfin.example.com")
        assertNotNull(keyUserInfo)
        assertTrue(keyUserInfo!!.usesApiKey)
        assertEquals("jf_token_123", keyUserInfo.apiKey)

        val keyQuery = JellyfinService.parseEndpoint("https://jellyfin.example.com/music?api_key=abc987")
        assertNotNull(keyQuery)
        assertTrue(keyQuery!!.usesApiKey)
        assertEquals("abc987", keyQuery.apiKey)
        assertEquals("https://jellyfin.example.com/music", keyQuery.baseUrl)

        assertNull(JellyfinService.parseEndpoint("https://missing-credentials.example.com"))

        val redacted1 = JellyfinService.redactUrl("https://alice:s3cr3t@jellyfin.example.com:8096/media")
        assertEquals("https://jellyfin.example.com:8096", redacted1)
        assertFalse(redacted1.contains("alice"))
        assertFalse(redacted1.contains("s3cr3t"))

        val redacted2 = JellyfinService.redactUrl("https://jellyfin.example.com/music?api_key=abc987")
        assertEquals("https://jellyfin.example.com", redacted2)
        assertFalse(redacted2.contains("abc987"))
    }

    @Test
    fun `parses Jellyfin audio items, detects Lossless and Hi-Res, and builds static vs universal stream URLs`() {
        val body = """
            {
              "Items": [
                {
                  "Id": "item-hires",
                  "Name": "Time",
                  "Artists": ["Pink Floyd"],
                  "Album": "The Dark Side of the Moon",
                  "RunTimeTicks": 4130000000,
                  "ImageTags": { "Primary": "tag-1" },
                  "MediaSources": [
                    {
                      "Id": "ms-1",
                      "Container": "flac",
                      "Bitrate": 3200000,
                      "MediaStreams": [
                        {
                          "Type": "Audio",
                          "Codec": "flac",
                          "BitDepth": 24,
                          "SampleRate": 96000,
                          "BitRate": 3200000
                        }
                      ]
                    }
                  ]
                },
                {
                  "Id": "item-lossy",
                  "Name": "Money",
                  "AlbumArtist": "Pink Floyd",
                  "RunTimeTicks": 3820000000,
                  "MediaSources": [
                    {
                      "Container": "mp3",
                      "Bitrate": 320000,
                      "MediaStreams": [
                        {
                          "Type": "Audio",
                          "Codec": "mp3",
                          "SampleRate": 44100,
                          "BitRate": 320000
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val items = JellyfinService.parseSearchItems(body)
        assertEquals(2, items.size)

        val hiRes = items[0]
        assertEquals("item-hires", hiRes.id)
        assertEquals(413, hiRes.durationSec)
        assertTrue(hiRes.isLossless)
        assertTrue(hiRes.isHiRes)
        assertEquals(24, hiRes.bitDepth)
        assertEquals(96_000, hiRes.sampleRateHz)

        val lossy = items[1]
        assertFalse(lossy.isLossless)
        assertFalse(lossy.isHiRes)
        assertEquals(320, lossy.bitrateKbps)

        val endpoint = JellyfinService.parseEndpoint("https://my_api_key@jellyfin.example.com")!!

        val losslessSpec = JellyfinService.buildStreamSpec(endpoint, "my_api_key", hiRes.id, StreamRequest.Lossless, hiRes)
        assertNotNull(losslessSpec)
        assertTrue(losslessSpec!!.url.contains("/Audio/item-hires/stream"))
        assertTrue(losslessSpec.url.contains("static=true"))
        assertEquals("my_api_key", losslessSpec.headers["X-Emby-Token"])
        assertEquals(true, losslessSpec.format.isLossless)
        assertEquals(24, losslessSpec.format.bitDepth)
        assertEquals(96_000, losslessSpec.format.sampleRateHz)

        val cappedSpec = JellyfinService.buildStreamSpec(endpoint, "my_api_key", hiRes.id, StreamRequest.Capped(192), hiRes)
        assertNotNull(cappedSpec)
        assertTrue(cappedSpec!!.url.contains("/Audio/item-hires/universal"))
        assertTrue(cappedSpec.url.contains("MaxStreamingBitrate=192000"))
        assertEquals("my_api_key", cappedSpec.headers["X-Emby-Token"])
        assertEquals(192, cappedSpec.format.kbps)

        val bestSpec = JellyfinService.buildStreamSpec(endpoint, "my_api_key", lossy.id, StreamRequest.Best, lossy)
        assertNotNull(bestSpec)
        assertTrue(bestSpec!!.url.contains("/Audio/item-lossy/universal"))
        assertTrue(bestSpec.url.contains("MaxStreamingBitrate=320000"))
    }

    @Test
    fun `health, search filtering, streaming, and lyrics work end-to-end against mock Jellyfin server`() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val rawUrl = "http://alice:pass123@${server.hostName}:${server.port}"

            // 1. /System/Info/Public
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"ServerName":"Home Hi-Fi","Version":"10.10.3"}"""),
            )
            // 2. /Users/AuthenticateByName
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"AccessToken":"tok_live_999","User":{"Id":"usr_42"}}"""),
            )
            // 3. /Users/usr_42/Items search (includes a 15s clip that must be filtered out)
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "Items": [
                            {
                              "Id": "short-clip",
                              "Name": "Intro",
                              "Artists": ["Band"],
                              "RunTimeTicks": 150000000
                            },
                            {
                              "Id": "full-track",
                              "Name": "Breathe",
                              "Artists": ["Pink Floyd"],
                              "Album": "DSOTM",
                              "RunTimeTicks": 1630000000,
                              "MediaSources": [
                                {
                                  "Container": "flac",
                                  "MediaStreams": [
                                    { "Type": "Audio", "Codec": "flac", "BitDepth": 16, "SampleRate": 44100 }
                                  ]
                                }
                              ]
                            }
                          ]
                        }
                        """.trimIndent(),
                    ),
            )
            // 4. /Audio/full-track/Lyrics
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "Lyrics": [
                            { "Text": "Breathe, breathe in the air", "Start": 125000000 },
                            { "Text": "Don't be afraid to care", "Start": 170000000 }
                          ]
                        }
                        """.trimIndent(),
                    ),
            )

            val source = JellyfinSource(SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = rawUrl, enabled = true))
            val health = source.health()
            assertTrue(health is SourceHealth.Ok)
            assertTrue((health as SourceHealth.Ok).detail.orEmpty().contains("Home Hi-Fi"))

            val songs = source.search("Breathe", limit = 10)
            assertEquals(1, songs.size)
            assertEquals("Breathe", songs[0].title)
            assertEquals("LOSSLESS", songs[0].sourceQuality)
            assertFalse(songs[0].sourceHiRes)

            val stream = source.stream("full-track", StreamRequest.Lossless)
            assertNotNull(stream)
            assertTrue(stream!!.url.contains("/Audio/full-track/stream?static=true"))
            assertEquals("tok_live_999", stream.headers["X-Emby-Token"])

            val lyrics = JellyfinService.fetchLyrics(rawUrl, "full-track")
            assertNotNull(lyrics)
            assertEquals(2, lyrics!!.size)
            assertEquals(12_500L, lyrics[0].timeMs)
            assertEquals("Breathe, breathe in the air", lyrics[0].text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `health distinguishes Rejected on 401 from Unreachable on 500`() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val rawUrl = "http://bad_key@${server.hostName}:${server.port}"
            server.enqueue(MockResponse().setBody("""{"ServerName":"JF","Version":"10.10.0"}"""))
            server.enqueue(MockResponse().setResponseCode(401))

            val source = JellyfinSource(SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = rawUrl, enabled = true))
            assertTrue(source.health() is SourceHealth.Rejected)

            server.enqueue(MockResponse().setResponseCode(500))
            assertTrue(source.health() is SourceHealth.Unreachable)
        } finally {
            server.shutdown()
        }
    }
}
