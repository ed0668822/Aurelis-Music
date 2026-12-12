// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.webdav.update
import com.music.aurelis.data.webdav.WebDavAuth
import com.music.aurelis.data.webdav.WebDavClient
import com.music.aurelis.data.webdav.WebDavConfig
import com.music.aurelis.data.webdav.WebDavRepository
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavTest {

    @Test
    fun normalizesUrl() {
        assertEquals("", WebDavConfig.normalizeUrl("  "))
        assertEquals(
            "https://cloud.example.com/remote.php/dav/files/user/Music",
            WebDavConfig.normalizeUrl("cloud.example.com/remote.php/dav/files/user/Music/"),
        )
        assertEquals(
            "http://192.168.1.10:8080/music",
            WebDavConfig.normalizeUrl("http://192.168.1.10:8080/music"),
        )
    }

    @Test
    fun detectsConfiguration() {
        assertFalse(WebDavConfig.isConfigured(""))
        assertFalse(WebDavConfig.isConfigured("not a url"))
        assertTrue(WebDavConfig.isConfigured("https://cloud.example.com/music"))
    }

    @Test
    fun buildsBasicAuthHeader() {
        assertNull(WebDavConfig.basicAuthHeader("", ""))
        assertEquals("Basic dXNlcjpwYXNz", WebDavConfig.basicAuthHeader("user", "pass"))
    }

    @Test
    fun detectsAudioFiles() {
        assertTrue(WebDavConfig.isAudioFile("song.mp3"))
        assertTrue(WebDavConfig.isAudioFile("Song.FLAC"))
        assertTrue(WebDavConfig.isAudioFile("take.opus"))
        assertFalse(WebDavConfig.isAudioFile("cover.jpg"))
        assertFalse(WebDavConfig.isAudioFile("notes.txt"))
    }

    @Test
    fun mapsFilenameToSong() {
        val song = WebDavConfig.songFor("https://cloud.example.com/Music/Artist%20-%20Title.mp3", "Album")
        assertTrue(song.videoId.startsWith("webdav:"))
        assertEquals("https://cloud.example.com/Music/Artist%20-%20Title.mp3", song.localUri)
        assertEquals(WebDavConfig.BROWSE_ID, song.playbackSourceId)
    }

    @Test
    fun parsesMultistatus() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
  <d:response>
    <d:href>/remote.php/dav/files/user/Music/</d:href>
    <d:propstat><d:prop>
      <d:displayname>Music</d:displayname>
      <d:resourcetype><d:collection/></d:resourcetype>
    </d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/remote.php/dav/files/user/Music/Artist%20-%20Title.mp3</d:href>
    <d:propstat><d:prop>
      <d:displayname>Artist - Title.mp3</d:displayname>
      <d:resourcetype/>
      <d:getcontenttype>audio/mpeg</d:getcontenttype>
    </d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/remote.php/dav/files/user/Music/cover.jpg</d:href>
    <d:propstat><d:prop>
      <d:displayname>cover.jpg</d:displayname>
      <d:resourcetype/>
      <d:getcontenttype>image/jpeg</d:getcontenttype>
    </d:prop></d:propstat>
  </d:response>
  <d:response>
    <d:href>/remote.php/dav/files/user/Music/Live/</d:href>
    <d:propstat><d:prop>
      <d:displayname>Live</d:displayname>
      <d:resourcetype><d:collection/></d:resourcetype>
    </d:prop></d:propstat>
  </d:response>
</d:multistatus>
""".trimIndent()
        val entries = WebDavClient.parseMultistatus(xml, "https://cloud.example.com/remote.php/dav/files/user/Music")
        // The directory itself is dropped.
        assertEquals(3, entries.size)
        val audio = entries.first { it.displayName == "Artist - Title.mp3" }
        assertFalse(audio.isCollection)
        assertEquals("audio/mpeg", audio.contentType)
        assertTrue(audio.url.endsWith("Artist%20-%20Title.mp3"))
        val folder = entries.first { it.displayName == "Live" }
        assertTrue(folder.isCollection)
    }

    @Test
    fun listingStaysWithinItsDirectory() {
        val rows = WebDavClient.parseMultistatus(
            multistatus(
                file("track%201.mp3", "audio/mpeg").replace("<d:href>/", "<d:href>"),
                file("music/Album/a.flac", "audio/flac"),
                file("music/../outside.mp3", "audio/mpeg"),
                file("musicbox/outside.mp3", "audio/mpeg"),
                file("https://other.example.com/music/outside.mp3", "audio/mpeg"),
                file("https://cloud.example.com:8443/music/outside.mp3", "audio/mpeg"),
                file("http://cloud.example.com/music/outside.mp3", "audio/mpeg"),
                file("music/part%2Fout.mp3", "audio/mpeg"),
            ),
            "https://cloud.example.com/music",
        )
        assertEquals(listOf("https://cloud.example.com/music/track%201.mp3", "https://cloud.example.com/music/Album/a.flac"), rows.map { it.url })
    }

    @Test
    fun rejectsXmlDtd() {
        val xml = multistatus(file("track.mp3", "audio/mpeg")).replace(
            "<d:multistatus",
            "<!DOCTYPE x [<!ENTITY external SYSTEM \"file:///tmp/not-read\">]><d:multistatus",
        )
        assertTrue(WebDavClient.parseMultistatus(xml, "https://cloud.example.com/music").isEmpty())
    }

    @Test
    fun basicAuthIsScopedToOriginAndFolder() {
        WebDavAuth.update("https://cloud.example.com/music", "user", "pass")
        try {
            assertEquals("Basic dXNlcjpwYXNz", WebDavAuth.headerFor("https://cloud.example.com/music/Album/cover.jpg".toHttpUrl()))
            assertNull(WebDavAuth.headerFor("http://cloud.example.com/music/a".toHttpUrl()))
            assertNull(WebDavAuth.headerFor("https://cloud.example.com:444/music/a".toHttpUrl()))
            assertNull(WebDavAuth.headerFor("https://cloud.example.com/musicbox/a".toHttpUrl()))
            assertNull(WebDavAuth.headerFor("https://other.example.com/music/a".toHttpUrl()))
        } finally {
            WebDavAuth.update("", "", "")
        }
    }

    @Test
    fun playbackCredentialsDoNotFollowSameOriginRedirectToAnotherFolder() {
        MockWebServer().use { server ->
            server.start()
            WebDavAuth.update(server.url("/music").toString(), "user", "pass")
            try {
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/other"))
                server.enqueue(MockResponse().setResponseCode(200))
                val client = OkHttpClient.Builder().addNetworkInterceptor(WebDavAuth.networkInterceptor).build()
                client.newCall(Request.Builder().url(server.url("/music/auth")).build()).execute().close()
                assertNotNull(server.takeRequest().getHeader("Authorization"))
                assertNull(server.takeRequest().getHeader("Authorization"))
            } finally {
                WebDavAuth.update("", "", "")
            }
        }
    }

    @Test
    fun connectionTestDoesNotReuseSavedBasicAuthWithEmptyCredentials() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val url = server.url("/music").toString()
            WebDavAuth.update(url, "saved-user", "saved-password")
            try {
                server.enqueue(MockResponse().setResponseCode(401))
                assertTrue(WebDavClient.testConnection(url, "", "").isFailure)
                assertNull(server.takeRequest().getHeader("Authorization"))
                server.enqueue(MockResponse().setResponseCode(200).setBody("<html>Login</html>"))
                assertTrue(WebDavClient.testConnection(url, "", "").isFailure)
                server.enqueue(MockResponse().setResponseCode(207).setBody(multistatus(collection("music"))))
                assertTrue(WebDavClient.testConnection(url, "", "").isSuccess)
            } finally {
                WebDavAuth.update("", "", "")
            }
        }
    }

    @Test
    fun insecureTransportIsOnlyForLocalEndpoints() {
        assertTrue(WebDavConfig.isConfigured("http://192.168.1.10:8080/music"))
        assertTrue(WebDavConfig.isConfigured("http://nas.local/music"))
        assertFalse(WebDavConfig.isConfigured("http://cloud.example.com/music"))
        assertFalse(WebDavConfig.isConfigured("ftp://cloud.example.com/music"))
        assertTrue(WebDavConfig.isConfigured("https://cloud.example.com/100%25%20Music"))
        assertFalse(WebDavConfig.isConfigured("https://user:password@cloud.example.com/music"))
        assertFalse(WebDavConfig.isConfigured("https://cloud.example.com/music?access_token=secret"))
    }

    @Test
    fun derivesParentFolder() {
        assertEquals(
            "Album",
            WebDavRepository.parentFolderName("https://cloud.example.com/Music/Artist/Album/song.mp3"),
        )
    }

    @Test
    fun uploadFileName_prefersArtistTitle() {
        assertEquals(
            "Artist - Title.mp3",
            WebDavClient.uploadFileName("Title", "Artist", "mp3"),
        )
    }

    @Test
    fun uploadFileName_dropsUnknownArtistAndSanitizes() {
        assertEquals(
            "Title _ Live.flac",
            WebDavClient.uploadFileName("Title / Live", "Unknown Artist", "FLAC"),
        )
    }

    @Test
    fun uploadFileName_blankFallsBack() {
        assertEquals("track.mp3", WebDavClient.uploadFileName("  ", "", ""))
    }

    @Test
    fun resolveNumberedName_incrementsCaseInsensitively() {
        assertEquals(
            "Title.mp3",
            WebDavClient.resolveNumberedName("Title", "mp3", emptySet()),
        )
        assertEquals(
            "Title (2).mp3",
            WebDavClient.resolveNumberedName(
                "Title", "mp3", setOf("title.MP3", "Title (1).mp3"),
            ),
        )
    }

    @Test
    fun joinUrl_encodesSegments() {
        assertEquals(
            "https://cloud.example.com/Music/Artist%20-%20Title.mp3",
            WebDavClient.joinUrl("https://cloud.example.com/Music/", "Artist - Title.mp3"),
        )
    }

    @Test
    fun `exists maps 200 and 404, put honors If-None-Match`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val base = server.url("/Music").toString().trimEnd('/')
            val target = "$base/Artist%20-%20Title.mp3"

            server.enqueue(MockResponse().setResponseCode(404))
            assertEquals(false, WebDavClient.exists(target, "", "").getOrThrow())

            server.enqueue(MockResponse().setResponseCode(201))
            var progress = -1L
            assertEquals(
                WebDavClient.PutResult.Uploaded,
                WebDavClient.putFile(
                    fileUrl = target,
                    stream = "hello".byteInputStream(),
                    contentLength = 5,
                    mimeType = "audio/mpeg",
                    username = "", password = "",
                    overwrite = false,
                    onProgress = { progress = it },
                ).getOrThrow(),
            )
            assertEquals(5L, progress)
            server.takeRequest() // HEAD from exists() above
            val put = server.takeRequest() // the PUT itself
            assertEquals("PUT", put.method)
            assertEquals("*", put.getHeader("If-None-Match"))

            server.enqueue(MockResponse().setResponseCode(412))
            assertEquals(
                WebDavClient.PutResult.AlreadyExists,
                WebDavClient.putFile(
                    fileUrl = target,
                    stream = "hello".byteInputStream(),
                    contentLength = 5,
                    mimeType = "audio/mpeg",
                    username = "", password = "",
                    overwrite = false,
                ).getOrThrow(),
            )
            server.takeRequest() // the refused PUT

            server.enqueue(MockResponse().setResponseCode(204))
            assertEquals(
                WebDavClient.PutResult.Uploaded,
                WebDavClient.putFile(
                    fileUrl = target,
                    stream = "hello".byteInputStream(),
                    contentLength = 5,
                    mimeType = "audio/mpeg",
                    username = "", password = "",
                    overwrite = true,
                ).getOrThrow(),
            )
            assertNull(server.takeRequest().getHeader("If-None-Match"))
        }
    }

    @Test
    fun detectsImageFiles() {
        assertTrue(WebDavClient.isImageFile("cover.jpg"))
        assertTrue(WebDavClient.isImageFile("Folder.PNG"))
        assertTrue(WebDavClient.isImageFile("art.webp"))
        assertFalse(WebDavClient.isImageFile("song.mp3"))
        assertFalse(WebDavClient.isImageFile("notes.txt"))
    }

    @Test
    fun artworkFor_prefersConventionalCovers() {
        fun img(name: String) = WebDavClient.Entry(
            url = "https://cloud.example.com/Music/Album/$name",
            displayName = name,
            isCollection = false,
            contentType = "image/jpeg",
        )
        val siblings = listOf(img("IMG_1234.jpg"), img("cover.jpg"), img("back.jpg"))
        assertEquals(
            "https://cloud.example.com/Music/Album/cover.jpg",
            WebDavRepository.artworkFor("https://cloud.example.com/Music/Album/song.mp3", siblings),
        )
    }

    @Test
    fun artworkFor_fallsBackToFirstAlphabetical() {
        fun img(name: String) = WebDavClient.Entry(
            url = "https://cloud.example.com/Music/Album/$name",
            displayName = name,
            isCollection = false,
            contentType = "image/jpeg",
        )
        assertEquals(
            "https://cloud.example.com/Music/Album/a.jpg",
            WebDavRepository.artworkFor(
                "https://cloud.example.com/Music/Album/song.mp3",
                listOf(img("z.jpg"), img("a.jpg")),
            ),
        )
        assertNull(
            WebDavRepository.artworkFor("https://cloud.example.com/Music/Album/song.mp3", emptyList()),
        )
    }

    @Test
    fun `listLibrary collects audio and sibling images`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val rootXml = multistatus(
                collection("Music"),
                file("Music/song.mp3", "audio/mpeg"),
                file("Music/cover.jpg", "image/jpeg"),
                collection("Music/Live"),
            )
            val liveXml = multistatus(file("Music/Live/take.flac", "audio/flac"))
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) =
                    MockResponse().setResponseCode(207).setBody(
                        if (request.path?.contains("Live") == true) liveXml else rootXml,
                    )
            }
            val listing = WebDavClient.listLibrary(server.url("/Music").toString(), "", "").getOrThrow()
            assertEquals(2, listing.audio.size)
            assertEquals(1, listing.images.size)
            assertEquals("cover.jpg", listing.images.single().displayName)
        }
    }

    private fun multistatus(vararg rows: String): String = """<?xml version="1.0" encoding="utf-8"?>
<d:multistatus xmlns:d="DAV:">
${rows.joinToString("\n")}
</d:multistatus>
""".trimIndent()

    private fun collection(href: String): String = """
  <d:response>
    <d:href>/$href/</d:href>
    <d:propstat><d:prop>
      <d:displayname>${href.substringAfterLast('/')}</d:displayname>
      <d:resourcetype><d:collection/></d:resourcetype>
    </d:prop></d:propstat>
  </d:response>""".trimIndent()

    private fun file(href: String, mime: String): String = """
  <d:response>
    <d:href>${if (href.startsWith("http")) href else "/$href"}</d:href>
    <d:propstat><d:prop>
      <d:displayname>${href.substringAfterLast('/')}</d:displayname>
      <d:resourcetype/>
      <d:getcontenttype>$mime</d:getcontenttype>
    </d:prop></d:propstat>
  </d:response>""".trimIndent()

    @Test
    fun `ensureCollection tolerates an existing folder`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val dir = server.url("/Music").toString()
            server.enqueue(MockResponse().setResponseCode(405))
            WebDavClient.ensureCollection(dir, "", "").getOrThrow()
            assertEquals("MKCOL", server.takeRequest().method)
        }
    }
}
