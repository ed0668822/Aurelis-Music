// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.data.spotify.SpotifyEntityType
import com.music.aurelis.data.spotify.SpotifyImportTrack
import com.music.aurelis.data.spotify.SpotifyImporter
import com.music.aurelis.data.spotify.SpotifyLink
import com.music.aurelis.data.spotify.SpotifyTrack
import com.music.aurelis.data.spotify.SpotifyWebClient
import com.music.aurelis.data.spotify.SpotifyWebException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpotifyMetadataTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var previousResolver: SpotifyImporter.ProviderTrackResolver? = null

    @Before
    fun setUp() {
        previousResolver = SpotifyImporter.providerResolver
        SpotifyWebClient.clearAnonymousToken()
    }

    @After
    fun tearDown() {
        SpotifyImporter.providerResolver = previousResolver
        SpotifyWebClient.clearAnonymousToken()
    }

    @Test
    fun `extractLink parses track, album, and playlist URLs and URIs cleanly`() {
        val trackId = "4cOdK2wGLETKBW3PvgPWqT"
        val albumId = "4LH4d3cOWNNsVw41Gqt2kv"
        val playlistId = "37i9dQZF1DXcBWIGoYBM5M"

        assertEquals(
            SpotifyLink(SpotifyEntityType.TRACK, trackId),
            SpotifyImporter.extractLink("https://open.spotify.com/track/$trackId?si=xyz"),
        )
        assertEquals(
            SpotifyLink(SpotifyEntityType.TRACK, trackId),
            SpotifyImporter.extractLink("spotify:track:$trackId"),
        )
        assertEquals(
            SpotifyLink(SpotifyEntityType.ALBUM, albumId),
            SpotifyImporter.extractLink("https://open.spotify.com/intl-es/album/$albumId"),
        )
        assertEquals(
            SpotifyLink(SpotifyEntityType.ALBUM, albumId),
            SpotifyImporter.extractLink("spotify:album:$albumId"),
        )
        assertEquals(
            SpotifyLink(SpotifyEntityType.PLAYLIST, playlistId),
            SpotifyImporter.extractLink("https://open.spotify.com/playlist/$playlistId"),
        )
        assertEquals(playlistId, SpotifyImporter.extractPlaylistId("https://open.spotify.com/playlist/$playlistId"))
        assertNull(SpotifyImporter.extractLink("https://evil-spotify.com/track/$trackId"))
        assertNull(SpotifyImporter.extractLink("https://open.spotify.com/track/short"))
    }

    @Test
    fun `maps full track metadata including ISRC, disc and track numbers, credits, relatedTracks, and max-res artwork`() {
        val nextData = json.parseToJsonElement(
            """
            {
              "props": {
                "pageProps": {
                  "state": {
                    "settings": {
                      "session": {
                        "accessToken": "anon_tok_123",
                        "accessTokenExpirationTimestampMs": 9999999999999
                      }
                    },
                    "data": {
                      "entity": {
                        "type": "track",
                        "id": "4cOdK2wGLETKBW3PvgPWqT",
                        "name": "Time",
                        "artists": [
                          { "name": "Pink Floyd" },
                          { "name": "Clare Torry" }
                        ],
                        "albumOfTrack": {
                          "name": "The Dark Side of the Moon",
                          "artists": [{ "name": "Pink Floyd" }],
                          "totalTracks": 10,
                          "releaseDate": { "isoString": "1973-03-01T00:00:00Z" },
                          "coverArt": {
                            "sources": [
                              { "url": "https://i.scdn.co/image/640", "width": 640, "height": 640 },
                              { "url": "https://i.scdn.co/image/64", "width": 64, "height": 64 }
                            ]
                          }
                        },
                        "duration": 413000,
                        "trackNumber": 4,
                        "discNumber": 1,
                        "isExplicit": false,
                        "externalIds": { "isrc": "GBAYE0601498" },
                        "credits": ["Roger Waters", "David Gilmour"],
                        "relatedTracks": [
                          {
                            "id": "rel-1",
                            "title": "Breathe",
                            "subtitle": "Pink Floyd",
                            "duration": 163000
                          }
                        ]
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val entity = SpotifyImporter.parseEmbedEntity(
            SpotifyLink(SpotifyEntityType.TRACK, "4cOdK2wGLETKBW3PvgPWqT"),
            nextData,
        )
        assertEquals(SpotifyEntityType.TRACK, entity.type)
        assertEquals("Time", entity.title)
        assertEquals("https://i.scdn.co/image/640", entity.imageUrl)
        assertEquals(1, entity.tracks.size)

        val track = entity.tracks.single()
        assertEquals("Time", track.title)
        assertEquals("Pink Floyd, Clare Torry", track.artist)
        assertEquals(listOf("Pink Floyd", "Clare Torry"), track.artists)
        assertEquals("The Dark Side of the Moon", track.albumName)
        assertEquals("Pink Floyd", track.albumArtist)
        assertEquals(4, track.trackNumber)
        assertEquals(1, track.discNumber)
        assertEquals(10, track.totalTracks)
        assertEquals("1973-03-01", track.releaseDate)
        assertEquals("GBAYE0601498", track.isrc)
        assertEquals(false, track.explicit)
        assertEquals(listOf("Roger Waters", "David Gilmour"), track.credits)
        assertEquals(1, track.relatedTracks.size)
        assertEquals("Breathe", track.relatedTracks.single().title)
        assertEquals("https://i.scdn.co/image/640", track.imageUrl)
    }

    @Test
    fun `handles incomplete payloads and HTTP 429 rate limits gracefully`() {
        val minimalAlbum = json.parseToJsonElement(
            """
            {
              "props": {
                "pageProps": {
                  "state": {
                    "data": {
                      "entity": {
                        "name": "Partial Album",
                        "trackList": [
                          { "title": "Opening Track", "subtitle": "Solo Artist" },
                          { "title": "", "subtitle": "Ignored" }
                        ]
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val parsed = SpotifyImporter.parseEmbedEntity(
            SpotifyLink(SpotifyEntityType.ALBUM, "4LH4d3cOWNNsVw41Gqt2kv"),
            minimalAlbum,
        )
        assertEquals("Partial Album", parsed.title)
        assertEquals(1, parsed.tracks.size)
        assertEquals("Opening Track", parsed.tracks.single().title)
        assertEquals("Solo Artist", parsed.tracks.single().artist)
        assertNull(parsed.tracks.single().isrc)

        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "12"))
            var caught: SpotifyWebException.RateLimited? = null
            try {
                SpotifyWebClient.fetchEmbedNextData(
                    entitySegment = "track",
                    id = "4cOdK2wGLETKBW3PvgPWqT",
                    baseUrl = server.url("/embed").toString(),
                )
            } catch (e: SpotifyWebException.RateLimited) {
                caught = e
            }
            assertNotNull(caught)
            assertEquals(12, caught!!.retryAfterSec)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `bridges resolved Spotify tracks with clean metadata and ISRC to SourceResolver`() = runBlocking {
        var capturedTarget: TrackMatcher.Target? = null
        SpotifyImporter.providerResolver = SpotifyImporter.ProviderTrackResolver { target, _ ->
            capturedTarget = target
            Song(
                videoId = "src:jellyfin-1::item-42",
                title = target.title,
                artist = target.artist,
                thumbnailUrl = null,
                durationText = "6:53",
                albumName = target.album,
            )
        }

        val input = SpotifyImportTrack(
            id = "4cOdK2wGLETKBW3PvgPWqT",
            title = "Time",
            artist = "Pink Floyd",
            albumName = "The Dark Side of the Moon",
            durationMs = 413_000,
            isrc = "GBAYE0601498",
            explicit = false,
            imageUrl = "https://i.scdn.co/image/640",
        )

        val (songs, unmatched) = SpotifyImporter.resolveToSongs(listOf(input)) { _, _ -> }
        assertTrue(unmatched.isEmpty())
        assertEquals(1, songs.size)
        assertEquals("src:jellyfin-1::item-42", songs.single().videoId)
        assertEquals("https://i.scdn.co/image/640", songs.single().thumbnailUrl)

        assertNotNull(capturedTarget)
        assertEquals("Time", capturedTarget!!.title)
        assertEquals("Pink Floyd", capturedTarget!!.artist)
        assertEquals(413, capturedTarget!!.durationSec)
        assertEquals("The Dark Side of the Moon", capturedTarget!!.album)
        assertEquals("GBAYE0601498", capturedTarget!!.isrc)

        val matched = SpotifyImporter.matchTrack(
            SpotifyTrack(
                id = "t1",
                title = "Time",
                artist = "Pink Floyd",
                album = "The Dark Side of the Moon",
                durationMs = 413_000,
                imageUrl = "https://i.scdn.co/image/640",
                isrc = "GBAYE0601498",
            ),
        )
        assertNotNull(matched)
        assertEquals("src:jellyfin-1::item-42", matched!!.videoId)
    }
}
