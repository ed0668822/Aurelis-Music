// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.sources.IdentityRejectionCode
import com.music.aurelis.data.sources.IdentityVerdict
import com.music.aurelis.data.sources.MusicSource
import com.music.aurelis.data.sources.SourceHealth
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceResolver
import com.music.aurelis.data.sources.SourceStream
import com.music.aurelis.data.sources.StreamFormat
import com.music.aurelis.data.sources.StreamRequest
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.streamintelligence.android.V21FeatureFlagSnapshot
import com.music.aurelis.streamintelligence.android.V21FeatureFlags
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class P1MetadataIdentityIntegrationTest {

    @After
    fun tearDown() {
        V21FeatureFlags.disableAll()
    }

    private class ScriptedSource(
        override val configId: String,
        override val kind: SourceKind = SourceKind.AUDIUS,
        override val displayName: String = configId,
        private val searchCandidates: List<Song> = emptyList(),
        private val streamFactory: (String) -> SourceStream? = { id ->
            SourceStream(
                url = "https://example.invalid/$id",
                format = StreamFormat(codec = "flac"),
                returnedCatalogId = id,
            )
        },
        private val searchDelayMs: Long = 0L,
        private val searchError: Throwable? = null,
    ) : MusicSource {
        val streamCalls = AtomicInteger(0)
        val cancelled = AtomicBoolean(false)

        override suspend fun health(): SourceHealth = SourceHealth.Ok()

        override suspend fun search(
            query: String,
            limit: Int,
            waitForAll: Boolean,
            request: StreamRequest?,
        ): List<Song> {
            searchError?.let { throw it }
            if (searchDelayMs > 0L) {
                try {
                    delay(searchDelayMs)
                } catch (e: CancellationException) {
                    cancelled.set(true)
                    throw e
                }
            }
            return searchCandidates
        }

        override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
            streamCalls.incrementAndGet()
            return streamFactory(trackId)
        }
    }

    private val vocalTarget = TrackMatcher.Target(
        title = "Noche Serena",
        artist = "Artista Uno",
        durationSec = 200,
        album = "Alba",
        isExplicit = true,
        isrc = "USABC2400001",
    )

    private fun song(
        id: String = "cand-1",
        title: String = "Noche Serena",
        artist: String = "Artista Uno",
        album: String? = "Alba",
        durationText: String? = "3:20",
        isExplicit: Boolean? = true,
        isrc: String? = "USABC2400001",
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        durationText = durationText,
        albumName = album,
        isExplicit = isExplicit,
        isrc = isrc,
    )

    @Test
    fun `P1 flag defaults to false leaving auditStrictCandidate inactive`() {
        V21FeatureFlags.disableAll()
        assertFalse(V21FeatureFlags.isP1StrictMetadataIdentityEnabled())
        val wrong = song(id = "wrong-id", title = "Noche Serena (Clean)", isExplicit = false)
        assertNull(
            SourceResolver.auditStrictCandidate(
                target = vocalTarget,
                candidate = wrong,
                requestedCatalogId = "req-1",
                returnedCatalogId = "req-2",
            ),
        )
    }

    @Test
    fun `SourceResolver auditStrictCandidate vetoes mismatch when P1 flag is enabled`() {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p1StrictMetadataIdentity = true))
        val verdict = SourceResolver.auditStrictCandidate(
            target = vocalTarget,
            candidate = song(isExplicit = false),
            requestedCatalogId = "req-1",
            returnedCatalogId = "req-1",
        )
        assertTrue(verdict is IdentityVerdict.Rejected)
        assertEquals(IdentityRejectionCode.EXPLICIT_MISMATCH, (verdict as IdentityVerdict.Rejected).code)
    }

    @Test
    fun `bestAcross vetoes insufficient metadata contradictory artist edition ISRC and ambiguous ties`() = runBlocking {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p1StrictMetadataIdentity = true))

        val vetoCases = listOf(
            "missing artist" to listOf(song(artist = "")),
            "missing duration" to listOf(song(durationText = null)),
            "different artist same duration" to listOf(song(artist = "Otro Cantante")),
            "live edition mismatch" to listOf(song(title = "Noche Serena (Live)")),
            "remaster mismatch" to listOf(song(title = "Noche Serena (2024 Remaster)")),
            "clean vs explicit mismatch" to listOf(song(title = "Noche Serena (Clean)", isExplicit = false)),
            "mislabelled karaoke in album" to listOf(song(album = "Karaoke Hits")),
            "isrc mismatch" to listOf(song(isrc = "GBZZZ9999999")),
            "ambiguous tie" to listOf(song(id = "tie-a"), song(id = "tie-b")),
        )

        for ((label, rows) in vetoCases) {
            val source = ScriptedSource(configId = "src-$label", searchCandidates = rows)
            val resolved = SourceResolver.bestAcross(
                sources = listOf(source),
                target = vocalTarget,
                request = StreamRequest.Lossless,
            )
            assertNull("Expected P1 veto to preserve original for case: $label", resolved)
            assertEquals("stream() must not be opened when P1 vetoes: $label", 0, source.streamCalls.get())
        }
    }

    @Test
    fun `bestAcross enforces vocal vs instrumental bidirectionally and accepts exact match`() = runBlocking {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p1StrictMetadataIdentity = true))

        val instrumentalTarget = vocalTarget.copy(title = "Noche Serena (Instrumental)")
        val vocalSource = ScriptedSource(configId = "vocal-only", searchCandidates = listOf(song()))
        assertNull(
            SourceResolver.bestAcross(listOf(vocalSource), instrumentalTarget, StreamRequest.Lossless),
        )
        assertEquals(0, vocalSource.streamCalls.get())

        val instSource = ScriptedSource(
            configId = "inst-ok",
            searchCandidates = listOf(song(id = "inst-1", title = "Noche Serena (Instrumental)")),
        )
        val ok = SourceResolver.bestAcross(listOf(instSource), instrumentalTarget, StreamRequest.Lossless)
        assertNotNull(ok)
        assertEquals("inst-ok", ok!!.first.configId)
        assertEquals(1, instSource.streamCalls.get())
    }

    @Test
    fun `bestAcross vetoes mismatched returnedCatalogId and opened duration drift`() = runBlocking {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p1StrictMetadataIdentity = true))

        val badCatalogId = ScriptedSource(
            configId = "bad-id",
            searchCandidates = listOf(song(id = "expected-42")),
            streamFactory = {
                SourceStream(
                    url = "https://example.invalid/wrong",
                    format = StreamFormat(codec = "flac"),
                    returnedCatalogId = "different-99",
                )
            },
        )
        assertNull(SourceResolver.bestAcross(listOf(badCatalogId), vocalTarget, StreamRequest.Lossless))
        assertEquals(1, badCatalogId.streamCalls.get())

        val badOpenedDuration = ScriptedSource(
            configId = "bad-dur",
            searchCandidates = listOf(song(id = "expected-dur")),
            streamFactory = { id ->
                SourceStream(
                    url = "https://example.invalid/dur",
                    format = StreamFormat(codec = "flac"),
                    durationSec = 260,
                    returnedCatalogId = id,
                )
            },
        )
        assertNull(
            SourceResolver.bestAcross(
                sources = listOf(badOpenedDuration),
                target = vocalTarget,
                request = StreamRequest.Lossless,
            ),
        )
    }

    @Test
    fun `bestAcross respects default-off flag leaving legacy behavior untouched`() = runBlocking {
        V21FeatureFlags.disableAll()
        val legacySource = ScriptedSource(
            configId = "legacy-src",
            searchCandidates = listOf(song(id = "legacy-1", isrc = "GBZZZ9999999")),
            streamFactory = {
                SourceStream(
                    url = "https://example.invalid/legacy",
                    format = StreamFormat(codec = "flac"),
                    returnedCatalogId = "mismatch-ignored-when-off",
                )
            },
        )
        val result = SourceResolver.bestAcross(listOf(legacySource), vocalTarget, StreamRequest.Lossless)
        assertNotNull("Legacy path must stay untouched while P1 flag is false", result)
    }

    @Test
    fun `bestAcross propagates cancellation isolates errors and stays deterministic under concurrency`() = runBlocking {
        V21FeatureFlags.update(V21FeatureFlagSnapshot(p1StrictMetadataIdentity = true))

        // 1. Cancellation propagation.
        val slow = ScriptedSource(
            configId = "slow-cancel",
            searchCandidates = listOf(song(id = "slow-1")),
            searchDelayMs = 5_000L,
        )
        val job = launch(Dispatchers.Default) {
            SourceResolver.bestAcross(listOf(slow), vocalTarget, StreamRequest.Lossless)
        }
        delay(80L)
        job.cancelAndJoin()
        assertTrue("Slow source coroutine must observe cancellation", slow.cancelled.get())

        // 2. Error isolation (failing source does not block valid source).
        val broken = ScriptedSource(configId = "broken", searchError = IOException("network reset"))
        val valid = ScriptedSource(configId = "valid", searchCandidates = listOf(song(id = "good-1")))
        val recovered = SourceResolver.bestAcross(listOf(broken, valid), vocalTarget, StreamRequest.Lossless)
        assertNotNull(recovered)
        assertEquals("valid", recovered!!.first.configId)

        // 3. Concurrency determinism across 16 parallel calls mixing valid and vetoed targets.
        val results = coroutineScope {
            (0 until 16).map { idx ->
                async(Dispatchers.Default) {
                    val bad = idx % 2 == 1
                    val src = ScriptedSource(
                        configId = "conc-$idx",
                        searchCandidates = listOf(
                            if (bad) song(id = "b-$idx", isrc = "XXBAD0000001") else song(id = "g-$idx"),
                        ),
                    )
                    bad to (SourceResolver.bestAcross(listOf(src), vocalTarget, StreamRequest.Lossless) != null)
                }
            }.awaitAll()
        }
        for ((isBad, accepted) in results) {
            assertEquals(!isBad, accepted)
        }
    }
}
