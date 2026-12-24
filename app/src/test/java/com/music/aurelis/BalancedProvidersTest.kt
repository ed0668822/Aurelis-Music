// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.archive.ArchiveFileEntry
import com.music.aurelis.data.archive.InternetArchiveService
import com.music.aurelis.data.audius.AudiusService
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.opensubsonic.OpenSubsonicService
import com.music.aurelis.data.radiobrowser.RadioBrowserService
import com.music.aurelis.data.radiobrowser.RadioStation
import com.music.aurelis.data.sources.MusicSource
import com.music.aurelis.data.sources.NewPipeAudioCandidate
import com.music.aurelis.data.sources.NewPipeMediaBridge
import com.music.aurelis.data.sources.OpenSubsonicSource
import com.music.aurelis.data.sources.SourceConfig
import com.music.aurelis.data.sources.SourceHealth
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.data.sources.SourceResolver
import com.music.aurelis.data.sources.SourceStream
import com.music.aurelis.data.sources.StreamFormat
import com.music.aurelis.data.sources.StreamRequest
import com.music.aurelis.data.sources.TrackMatcher
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BalancedProvidersTest {

    @Test
    fun `fresh install enables balanced built-in providers and keeps opensubsonic addons and modules off`() {
        val sources = SourceRegistry.sourcesForInit(emptyList(), applyBalancedDefaults = true)

        assertTrue(sources.single { it.kind == SourceKind.JIOSAAVN }.enabled)
        assertTrue(sources.single { it.kind == SourceKind.AUDIUS }.enabled)
        assertTrue(sources.single { it.kind == SourceKind.SOUNDCLOUD }.enabled)
        assertTrue(sources.single { it.kind == SourceKind.BANDCAMP }.enabled)
        assertTrue(sources.single { it.kind == SourceKind.INTERNET_ARCHIVE }.enabled)
        assertTrue(sources.single { it.kind == SourceKind.RADIO_BROWSER }.enabled)
        assertTrue(sources.single { it.kind == SourceKind.YOUTUBE }.enabled)
        assertFalse(sources.single { it.kind == SourceKind.OPENSUBSONIC }.enabled)
        assertFalse(sources.single { it.kind == SourceKind.JELLYFIN }.enabled)
        assertTrue(sources.none { it.kind == SourceKind.ADDON })
        assertTrue(sources.none { it.kind == SourceKind.MODULE })
        assertTrue(sources.none { it.kind == SourceKind.CUSTOM_MODULE })
    }

    @Test
    fun `balanced defaults migration turns off pre-existing addons modules and opensubsonic once`() {
        val stored = listOf(
            SourceConfig(kind = SourceKind.ADDON, baseUrl = "https://addon.example", enabled = true),
            SourceConfig(kind = SourceKind.CUSTOM_MODULE, baseUrl = "https://mod.example/index.json", enabled = true),
            SourceConfig(kind = SourceKind.OPENSUBSONIC, baseUrl = "https://u:p@sub.example", enabled = true),
            SourceConfig(kind = SourceKind.JELLYFIN, baseUrl = "https://u:p@jf.example", enabled = true),
            SourceConfig(kind = SourceKind.JIOSAAVN, enabled = false),
            SourceConfig(kind = SourceKind.YOUTUBE, enabled = true),
        )

        val migrated = SourceRegistry.sourcesForInit(stored, applyBalancedDefaults = true)
        assertFalse(migrated.single { it.kind == SourceKind.ADDON }.enabled)
        assertFalse(migrated.single { it.kind == SourceKind.CUSTOM_MODULE }.enabled)
        assertFalse(migrated.single { it.kind == SourceKind.OPENSUBSONIC }.enabled)
        assertFalse(migrated.single { it.kind == SourceKind.JELLYFIN }.enabled)
        assertTrue(migrated.single { it.kind == SourceKind.JIOSAAVN }.enabled)
        assertTrue(migrated.single { it.kind == SourceKind.AUDIUS }.enabled)
        assertTrue(migrated.single { it.kind == SourceKind.SOUNDCLOUD }.enabled)
        assertTrue(migrated.single { it.kind == SourceKind.BANDCAMP }.enabled)

        val userReEnabled = migrated.map {
            if (it.kind == SourceKind.ADDON || it.kind == SourceKind.OPENSUBSONIC) it.copy(enabled = true) else it
        }
        val nextLaunch = SourceRegistry.sourcesForInit(userReEnabled, applyBalancedDefaults = false)
        assertTrue(nextLaunch.single { it.kind == SourceKind.ADDON }.enabled)
        assertTrue(nextLaunch.single { it.kind == SourceKind.OPENSUBSONIC }.enabled)
    }

    @Test
    fun `removing built-in opensubsonic disconnects credentials and disables it without deleting row`() {
        val previous = SourceRegistry.configs.value
        try {
            val sub = SourceConfig(kind = SourceKind.OPENSUBSONIC, baseUrl = "https://u:p@sub.example", label = "Navidrome", enabled = true)
            SourceRegistry.configs.value = listOf(sub, SourceConfig(kind = SourceKind.YOUTUBE))

            SourceRegistry.remove(sub.id)

            val updated = SourceRegistry.config(sub.id)
            assertNotNull(updated)
            assertFalse(updated!!.enabled)
            assertEquals("", updated.baseUrl)
            assertEquals("", updated.label)
        } finally {
            SourceRegistry.configs.value = previous
        }
    }

    @Test
    fun `audius search parser keeps streamable listed tracks and picks largest artwork`() {
        val body = """
            {
              "data": [
                {
                  "id": "tr-1",
                  "title": "Midnight Signal",
                  "duration": 215,
                  "is_streamable": true,
                  "is_unlisted": false,
                  "artwork": {
                    "150x150": "https://cdn.example/150.jpg",
                    "1000x1000": "https://cdn.example/1000.jpg"
                  },
                  "user": { "id": "u1", "name": "Nova", "handle": "nova" }
                },
                {
                  "id": "tr-2",
                  "title": "Hidden Track",
                  "duration": 190,
                  "is_streamable": false,
                  "is_unlisted": false,
                  "user": { "id": "u2", "name": "Ghost" }
                }
              ]
            }
        """.trimIndent()

        val parsed = AudiusService.parseSearchResponse(body)
        assertEquals(1, parsed.size)
        assertEquals("tr-1", parsed[0].id)
        assertEquals("https://cdn.example/1000.jpg", parsed[0].artwork?.bestUrl)
        assertTrue(AudiusService.streamUrl("tr-1").contains("/tracks/tr-1/stream"))
    }

    @Test
    fun `newpipe bridge rejects preview URLs and selects best stream respecting cap`() {
        val candidates = listOf(
            NewPipeAudioCandidate(
                url = "https://cf-preview-media.sndcdn.com/preview/track.mp3",
                codec = "mp3",
                kbps = 320,
                deliveryMethod = DeliveryMethod.PROGRESSIVE_HTTP,
            ),
            NewPipeAudioCandidate(
                url = "https://cf-hls-opus-media.sndcdn.com/playlist/track.m3u8",
                codec = "opus",
                kbps = 160,
                deliveryMethod = DeliveryMethod.HLS,
            ),
            NewPipeAudioCandidate(
                url = "https://cf-media.sndcdn.com/progressive/track.mp3",
                codec = "mp3",
                kbps = 128,
                deliveryMethod = DeliveryMethod.PROGRESSIVE_HTTP,
            ),
        )

        val best = NewPipeMediaBridge.selectBestAudioCandidate(candidates, StreamRequest.Best)
        assertNotNull(best)
        assertEquals("opus", best!!.codec)
        assertEquals(160, best.kbps)

        val capped = NewPipeMediaBridge.selectBestAudioCandidate(candidates, StreamRequest.Capped(128))
        assertNotNull(capped)
        assertEquals("mp3", capped!!.codec)
        assertEquals(128, capped.kbps)
    }

    @Test
    fun `internet archive selects lossless 24-bit FLAC and skips clips shorter than 30 seconds`() {
        val files = listOf(
            ArchiveFileEntry(name = "intro_preview.flac", format = "24bit Flac", length = "18.0"),
            ArchiveFileEntry(name = "01_song.mp3", format = "VBR MP3", length = "3:40", bitrate = "320"),
            ArchiveFileEntry(name = "01_song.flac", format = "24bit Flac", length = "220.4"),
        )

        val lossless = InternetArchiveService.selectBestAudioFile(files, StreamRequest.Lossless)
        assertNotNull(lossless)
        assertEquals("01_song.flac", lossless!!.fileName)
        assertEquals(true, lossless.format.isLossless)
        assertEquals(24, lossless.format.bitDepth)
        assertEquals(220, lossless.durationSec)

        val bestLossy = InternetArchiveService.selectBestAudioFile(files, StreamRequest.Best)
        assertNotNull(bestLossy)
        assertEquals("01_song.mp3", bestLossy!!.fileName)
        assertEquals(320, bestLossy.format.kbps)
    }

    @Test
    fun `radio browser ranks verified FLAC stations ahead of lossy and drops broken entries`() {
        val stations = listOf(
            RadioStation(
                uuid = "broken",
                name = "Broken FLAC",
                urlResolved = "https://radio.example/broken.flac",
                codec = "FLAC",
                bitrate = 1411,
                lastCheckOk = 0,
            ),
            RadioStation(
                uuid = "aac-320",
                name = "HiFi AAC",
                urlResolved = "https://radio.example/aac.m3u8",
                codec = "AAC+",
                bitrate = 320,
                lastCheckOk = 1,
            ),
            RadioStation(
                uuid = "flac-1",
                name = "Radio Paradise FLAC",
                urlResolved = "https://radio.example/flac",
                codec = "FLAC",
                bitrate = 0,
                lastCheckOk = 1,
            ),
        )

        val ranked = RadioBrowserService.rankStations(stations)
        assertEquals(listOf("flac-1", "aac-320"), ranked.map { it.uuid })
        assertEquals(true, ranked.first().toStreamFormat().isLossless)
    }

    @Test
    fun `radio browser shelves keep vote order and drop unplayable or artless stations`() {
        fun station(id: String, url: String = "https://radio.example/$id", icon: String = "https://radio.example/$id.png") =
            RadioStation(uuid = id, name = id, urlResolved = url, favicon = icon)

        val good = (1..6).map { station("s$it") }
        val bad = listOf(
            station("cleartext", url = "http://radio.example/live"),
            station("playlist", url = "https://radio.example/list.pls"),
            station("no-art", icon = ""),
        )

        assertEquals(good.map { it.uuid }, RadioBrowserService.curateStations(bad + good).map { it.uuid })
        assertEquals("https://radio.example/a.png", station("a", icon = "http://radio.example/a.png").artworkUrl)
    }

    @Test
    fun `opensubsonic parses credentials redacts URL and streams raw lossless over mock server`() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val baseHost = server.hostName
            val port = server.port
            val rawUrl = "http://alice:s3cr3t@$baseHost:$port"

            val endpoint = OpenSubsonicService.parseEndpoint(rawUrl)
            assertNotNull(endpoint)
            assertEquals("alice", endpoint!!.username)
            assertEquals("s3cr3t", endpoint.password)
            assertFalse(OpenSubsonicService.redactUrl(rawUrl).contains("s3cr3t"))
            assertFalse(OpenSubsonicService.redactUrl(rawUrl).contains("alice"))

            val (token, salt) = OpenSubsonicService.saltedToken("s3cr3t", "fixedsalt")
            assertEquals("fixedsalt", salt)
            assertEquals(32, token.length)

            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"subsonic-response":{"status":"ok","version":"1.16.1","type":"Navidrome"}}"""),
            )
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        """
                        {
                          "subsonic-response": {
                            "status": "ok",
                            "version": "1.16.1",
                            "searchResult3": {
                              "song": [
                                {
                                  "id": "song-99",
                                  "title": "Echoes",
                                  "artist": "Pink Floyd",
                                  "album": "Meddle",
                                  "duration": 310,
                                  "suffix": "flac",
                                  "bitDepth": 24,
                                  "samplingRate": 96000
                                }
                              ]
                            }
                          }
                        }
                        """.trimIndent(),
                    ),
            )

            val source = OpenSubsonicSource(SourceConfig(kind = SourceKind.OPENSUBSONIC, baseUrl = rawUrl, enabled = true))
            val health = source.health()
            assertTrue(health is SourceHealth.Ok)
            assertTrue((health as SourceHealth.Ok).detail.orEmpty().contains("Navidrome"))

            val results = source.search("Echoes", limit = 5)
            assertEquals(1, results.size)
            assertEquals("LOSSLESS", results[0].sourceQuality)
            assertTrue(results[0].sourceHiRes)

            val stream = source.stream("song-99", StreamRequest.Lossless)
            assertNotNull(stream)
            assertTrue(stream!!.url.contains("format=raw"))
            assertEquals(true, stream.format.isLossless)
            assertEquals(24, stream.format.bitDepth)
            assertEquals(96_000, stream.format.sampleRateHz)
            assertNull(OpenSubsonicService.parseEndpoint("https://missing-credentials.example"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `resolver skips provider delivering under 30 seconds and fails over to full-length provider`() = runBlocking {
        val fullSource = object : MusicSource {
            override val configId = "audius-src"
            override val kind = SourceKind.AUDIUS
            override val displayName = "Audius"
            override suspend fun health() = SourceHealth.Ok()
            override suspend fun search(query: String, limit: Int, waitForAll: Boolean, request: StreamRequest?) =
                listOf(Song("a1", "Starlight", "Muse", null, durationText = "4:00"))
            override suspend fun stream(trackId: String, request: StreamRequest) =
                SourceStream(
                    url = "https://api.audius.co/v1/tracks/a1/stream",
                    format = StreamFormat(codec = "mp3", kbps = 320),
                    durationSec = 240,
                )
        }

        val target = TrackMatcher.Target("Starlight", "Muse", durationSec = 240)
        val shortRowSource = object : MusicSource {
            override val configId = "short-row"
            override val kind = SourceKind.INTERNET_ARCHIVE
            override val displayName = "Short Row"
            override suspend fun health() = SourceHealth.Ok()
            override suspend fun search(query: String, limit: Int, waitForAll: Boolean, request: StreamRequest?) =
                listOf(Song("s1", "Starlight", "Muse", null, durationText = "0:25"))
            override suspend fun stream(trackId: String, request: StreamRequest) =
                SourceStream(url = "https://archive.org/download/s1/clip.flac", format = StreamFormat(codec = "flac"))
        }

        val (chosen, stream) = SourceResolver.bestAcross(
            listOf(shortRowSource, fullSource),
            target,
            StreamRequest.Lossless,
            waitForAll = true,
        )!!
        assertEquals("Audius", chosen.displayName)
        assertEquals("https://api.audius.co/v1/tracks/a1/stream", stream.url)
        assertEquals(240, stream.durationSec)

        val unlabelledPreviewSource = object : MusicSource {
            override val configId = "preview-unlabelled"
            override val kind = SourceKind.INTERNET_ARCHIVE
            override val displayName = "Unlabelled Preview"
            override suspend fun health() = SourceHealth.Ok()
            override suspend fun search(query: String, limit: Int, waitForAll: Boolean, request: StreamRequest?) =
                listOf(Song("p2", "Starlight", "Muse", null, durationText = null))
            override suspend fun stream(trackId: String, request: StreamRequest) =
                SourceStream(
                    url = "https://archive.org/download/p2/preview.flac",
                    format = StreamFormat(codec = "flac"),
                    durationSec = 25,
                )
        }
        val (chosen2, _) = SourceResolver.bestAcross(
            listOf(unlabelledPreviewSource, fullSource),
            target,
            StreamRequest.Lossless,
            waitForAll = true,
        )!!
        assertEquals("Audius", chosen2.displayName)
    }

    @Test
    fun `strings_audio_providers keys cover all 20 locale folders with complete keys`() {
        val projectRoot = File(".").canonicalFile
        val resDir = if (File(projectRoot, "app/src/main/res").exists()) {
            File(projectRoot, "app/src/main/res")
        } else {
            File(projectRoot, "src/main/res")
        }
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        fun keysIn(file: File): Set<String> {
            val doc = builder.parse(file)
            val nodes = doc.getElementsByTagName("string")
            return buildSet {
                for (i in 0 until nodes.length) {
                    val el = nodes.item(i) as Element
                    add(el.getAttribute("name"))
                }
            }
        }
        val expectedProviderKeys = setOf(
            "provider_asi_balanced_footer",
            "provider_jiosaavn_subtitle",
            "provider_audius_subtitle",
            "provider_soundcloud_subtitle",
            "provider_bandcamp_subtitle",
            "provider_archive_subtitle",
            "provider_radio_browser_subtitle",
            "provider_opensubsonic_setup",
            "provider_opensubsonic_url_description",
            "provider_jellyfin_setup",
            "provider_jellyfin_url_description",
        )
        val baseFile = File(resDir, "values/strings.xml")
        assertTrue("values/strings.xml must exist", baseFile.exists())
        val baseMissing = expectedProviderKeys - keysIn(baseFile)
        assertTrue("values/strings.xml missing audio provider keys: $baseMissing", baseMissing.isEmpty())

        val locales = listOf(
            "values-b+zh+Hant", "values-de", "values-es", "values-fr", "values-he",
            "values-hi", "values-id", "values-it", "values-ja", "values-ko",
            "values-pl", "values-pt", "values-ru", "values-th", "values-tr",
            "values-vi", "values-zh", "values-zh-rHK", "values-zh-rTW",
        )
        for (dir in locales) {
            val file = File(resDir, "$dir/strings.xml")
            assertTrue("$dir/strings.xml must exist", file.exists())
            val missing = expectedProviderKeys - keysIn(file)
            assertTrue("$dir/strings.xml missing audio provider keys: $missing", missing.isEmpty())
        }
    }
}
