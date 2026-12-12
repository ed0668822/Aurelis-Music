// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.streamintelligence.api.AudioRequest
import com.music.aurelis.streamintelligence.api.AuthorizedAudioStream
import com.music.aurelis.streamintelligence.api.FailureReason
import com.music.aurelis.streamintelligence.api.ProviderResult
import com.music.aurelis.streamintelligence.orchestration.CandidateVerifier
import com.music.aurelis.streamintelligence.orchestration.OperationalState
import com.music.aurelis.streamintelligence.orchestration.ProviderHealthMemory
import com.music.aurelis.streamintelligence.orchestration.RequestBudget
import com.music.aurelis.streamintelligence.orchestration.Resolution
import com.music.aurelis.streamintelligence.providers.InnerTubeXAdapter
import com.music.aurelis.streamintelligence.providers.NewPipeAdapter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderIntelligenceManagerTest {

    @Test
    fun authorizedPolicyPermitsOnlyRealInnerTubeXAndNewPipe() {
        val req = AudioRequest(serviceId = "youtube", recordingId = "dQw4w9WgXcQ")
        assertTrue(AuthorizedMusicProviderPolicy.permits(req, InnerTubeXAdapter.ID))
        assertTrue(AuthorizedMusicProviderPolicy.permits(req, NewPipeAdapter.ID))
        assertFalse(AuthorizedMusicProviderPolicy.permits(req, "youtube-explode"))
        assertFalse(AuthorizedMusicProviderPolicy.permits(req, "kmep"))
        assertFalse(AuthorizedMusicProviderPolicy.permits(req, "unknown"))
    }

    @Test
    fun automaticFailoverFromInnerTubeX403ToNewPipeWithMockWebServerAndHealthTelemetry() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            // 1st HTTP call (InnerTubeX) -> 403 Forbidden; 2nd HTTP call (NewPipe) -> 200 OK
            server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok-stream"))

            val http = OkHttpClient()
            val healthMemory = ProviderHealthMemory()
            val recordedRoutes = mutableListOf<Pair<String, Boolean>>()

            val innerBackend = LambdaAuthorizedProviderBackend(
                providerId = InnerTubeXAdapter.ID,
                version = InnerTubeXAdapter.VERSION,
                resolver = { req ->
                    http.newCall(Request.Builder().url(server.url("/innertubex/${req.recordingId}")).build()).execute().use { resp ->
                        if (resp.code == 403) {
                            ProviderResult.Failed(FailureReason.TRANSIENT_SERVER)
                        } else {
                            ProviderResult.Available(
                                AuthorizedAudioStream(
                                    serviceId = req.serviceId,
                                    recordingId = req.recordingId,
                                    locator = server.url("/innertubex/${req.recordingId}").toString(),
                                ),
                            )
                        }
                    }
                },
            )
            val newPipeBackend = LambdaAuthorizedProviderBackend(
                providerId = NewPipeAdapter.ID,
                version = NewPipeAdapter.VERSION,
                resolver = { req ->
                    http.newCall(Request.Builder().url(server.url("/newpipe/${req.recordingId}")).build()).execute().use { resp ->
                        if (resp.isSuccessful) {
                            ProviderResult.Available(
                                AuthorizedAudioStream(
                                    serviceId = req.serviceId,
                                    recordingId = req.recordingId,
                                    locator = server.url("/newpipe/${req.recordingId}").toString(),
                                ),
                            )
                        } else {
                            ProviderResult.Failed(FailureReason.TRANSIENT_NETWORK)
                        }
                    }
                },
            )

            val manager = ProviderIntelligenceManager(
                innerTubeXBackend = innerBackend,
                newPipeBackend = newPipeBackend,
                healthMemory = healthMemory,
                recordRouteOutcome = { key, _, ok, _ -> recordedRoutes.add(key to ok) },
                scoreRoute = { key -> if (key == InnerTubeXAdapter.ID) 0.8 else 0.7 },
            )

            val outcome = manager.resolve(videoId = "abc123XYZ", qualityTier = QualityTier.HIGH)
            assertTrue(outcome.resolution is Resolution.Candidate)
            assertEquals(NewPipeAdapter.ID, outcome.selectedProviderId)
            assertTrue(outcome.failoverOccurred)
            assertEquals(OperationalState.DEGRADED, manager.healthSnapshot(InnerTubeXAdapter.ID).state)
            assertEquals(OperationalState.HEALTHY, manager.healthSnapshot(NewPipeAdapter.ID).state)
            assertTrue(recordedRoutes.contains(InnerTubeXAdapter.ID to false))
            assertTrue(recordedRoutes.contains(NewPipeAdapter.ID to true))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun concurrentRequestsForSameVideoIdAreDeduplicated() = runBlocking {
        val backendHits = AtomicInteger(0)
        val innerBackend = LambdaAuthorizedProviderBackend(
            providerId = InnerTubeXAdapter.ID,
            version = InnerTubeXAdapter.VERSION,
            resolver = { req ->
                backendHits.incrementAndGet()
                delay(120L)
                ProviderResult.Available(
                    AuthorizedAudioStream(
                        serviceId = req.serviceId,
                        recordingId = req.recordingId,
                        locator = "https://example.test/stream/${req.recordingId}",
                    ),
                )
            },
        )
        val newPipeBackend = LambdaAuthorizedProviderBackend(
            providerId = NewPipeAdapter.ID,
            version = NewPipeAdapter.VERSION,
            resolver = { ProviderResult.Failed(FailureReason.RECORDING_UNAVAILABLE) },
        )
        val manager = ProviderIntelligenceManager(
            innerTubeXBackend = innerBackend,
            newPipeBackend = newPipeBackend,
            scoreRoute = { key -> if (key == InnerTubeXAdapter.ID) 0.9 else 0.5 },
        )

        val outcomes = listOf(
            async { manager.resolve("sameVideoId99") },
            async { manager.resolve("sameVideoId99") },
            async { manager.resolve("sameVideoId99") },
        ).awaitAll()

        assertEquals(1, backendHits.get())
        assertTrue(outcomes.all { it.selectedProviderId == InnerTubeXAdapter.ID })
        assertTrue(outcomes.count { it.deduplicated } == 2)
        assertTrue(outcomes.none { it.audioConfirmed })
    }

    @Test
    fun compositeDeduplicationSeparatesQualityTierAndPreferredProviderWithoutSharedStateRace() = runBlocking {
        val observedTiers = java.util.concurrent.CopyOnWriteArrayList<String?>()
        val recordedBitrates = java.util.concurrent.CopyOnWriteArrayList<Int?>()

        val innerBackend = LambdaAuthorizedProviderBackend(
            providerId = InnerTubeXAdapter.ID,
            version = InnerTubeXAdapter.VERSION,
            resolver = { req ->
                observedTiers.add(req.qualityTier)
                delay(80L)
                ProviderResult.Available(
                    AuthorizedAudioStream(
                        serviceId = req.serviceId,
                        recordingId = req.recordingId,
                        locator = "https://example.test/innertubex/${req.recordingId}/${req.qualityTier}",
                        bitrateKbps = 128,
                    ),
                )
            },
        )
        val newPipeBackend = LambdaAuthorizedProviderBackend(
            providerId = NewPipeAdapter.ID,
            version = NewPipeAdapter.VERSION,
            resolver = { req ->
                observedTiers.add(req.qualityTier)
                delay(80L)
                ProviderResult.Available(
                    AuthorizedAudioStream(
                        serviceId = req.serviceId,
                        recordingId = req.recordingId,
                        locator = "https://example.test/newpipe/${req.recordingId}/${req.qualityTier}",
                        bitrateKbps = null,
                    ),
                )
            },
        )
        val manager = ProviderIntelligenceManager(
            innerTubeXBackend = innerBackend,
            newPipeBackend = newPipeBackend,
            recordRouteOutcome = { _, _, ok, kbps -> if (ok) recordedBitrates.add(kbps) },
            scoreRoute = { key -> if (key == InnerTubeXAdapter.ID) 0.9 else 0.5 },
        )

        val highInner = async { manager.resolve("sameVid", QualityTier.HIGH, ProviderId.INNERTUBEX) }
        val lowNewPipe = async { manager.resolve("sameVid", QualityTier.LOW, ProviderId.NEWPIPE) }
        val (r1, r2) = awaitAll(highInner, lowNewPipe)

        assertEquals(InnerTubeXAdapter.ID, r1.selectedProviderId)
        assertEquals(NewPipeAdapter.ID, r2.selectedProviderId)
        assertFalse(r1.deduplicated)
        assertFalse(r2.deduplicated)
        assertFalse(r1.audioConfirmed)
        assertFalse(r2.audioConfirmed)
        assertTrue(observedTiers.containsAll(listOf(QualityTier.HIGH.name, QualityTier.LOW.name)))
        assertTrue(recordedBitrates.contains(128))
        assertTrue(recordedBitrates.contains(null))
        assertFalse(recordedBitrates.contains(256))
    }

    @Test
    fun hedgedFailoverSuspendsBrokenInnerTubeXAfterThreeFailuresAndSkipsItOnNextTrack() = runBlocking {
        val innerHits = AtomicInteger(0)
        val newPipeHits = AtomicInteger(0)
        val nowMs = java.util.concurrent.atomic.AtomicLong(1_000L)
        val healthMemory = ProviderHealthMemory(clock = { nowMs.get() })

        val innerBackend = LambdaAuthorizedProviderBackend(
            providerId = InnerTubeXAdapter.ID,
            version = InnerTubeXAdapter.VERSION,
            resolver = { req ->
                innerHits.incrementAndGet()
                ProviderResult.Available(
                    AuthorizedAudioStream(
                        serviceId = req.serviceId,
                        recordingId = req.recordingId,
                        locator = "https://example.test/innertubex-403/${req.recordingId}",
                        bitrateKbps = 256,
                    ),
                )
            },
        )
        val newPipeBackend = LambdaAuthorizedProviderBackend(
            providerId = NewPipeAdapter.ID,
            version = NewPipeAdapter.VERSION,
            resolver = { req ->
                newPipeHits.incrementAndGet()
                ProviderResult.Available(
                    AuthorizedAudioStream(
                        serviceId = req.serviceId,
                        recordingId = req.recordingId,
                        locator = "https://example.test/newpipe-ok/${req.recordingId}",
                        bitrateKbps = 160,
                    ),
                )
            },
        )

        val manager = ProviderIntelligenceManager(
            innerTubeXBackend = innerBackend,
            newPipeBackend = newPipeBackend,
            healthMemory = healthMemory,
            budget = RequestBudget(
                maxConcurrentRequests = 4,
                maxAttempts = 2,
                attemptTimeoutMs = 2_500L,
                totalTimeoutMs = 4_500L,
                parallelProviders = true,
                qualityWindowMs = 50L,
                hedgeDelayMs = 200L,
            ),
            clockMs = { nowMs.get() },
            scoreRoute = { key -> if (key == InnerTubeXAdapter.ID) 0.9 else 0.5 },
            verifier = CandidateVerifier { _, providerId, _ ->
                if (providerId == InnerTubeXAdapter.ID) null else 0.85
            },
        )

        repeat(3) { idx ->
            val outcome = manager.resolve(videoId = "track-$idx", qualityTier = QualityTier.HIGH)
            assertEquals(NewPipeAdapter.ID, outcome.selectedProviderId)
            assertTrue(outcome.audioConfirmed)
        }
        assertEquals(3, innerHits.get())
        assertEquals(3, newPipeHits.get())
        assertEquals(OperationalState.SUSPENDED, manager.healthSnapshot(InnerTubeXAdapter.ID).state)

        // 4th track: InnerTubeX is suspended by circuit breaker, so NewPipe runs directly with 0 InnerTubeX hits.
        val fourth = manager.resolve(videoId = "track-3", qualityTier = QualityTier.HIGH)
        assertEquals(NewPipeAdapter.ID, fourth.selectedProviderId)
        assertEquals(3, innerHits.get())
        assertEquals(4, newPipeHits.get())
    }
}
