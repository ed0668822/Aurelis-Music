// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

import com.music.aurelis.streamintelligence.api.*
import com.music.aurelis.streamintelligence.orchestration.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ExistingProviderAdaptersTest {
    private val request = AudioRequest("youtube", "fixture")
    private val allow = AccessPolicy { _, _ -> true }
    private class Fixture(
        override val providerId: String,
        override val version: String,
        val action: suspend () -> ProviderResult,
    ) : AuthorizedProviderBackend {
        override val serviceId = "youtube"
        var calls = 0
        var released = 0
        override suspend fun initialize() = Unit
        override suspend fun health() = ProviderHealth.HEALTHY
        override suspend fun resolve(request: AudioRequest): ProviderResult { calls++; return action() }
        override suspend fun release() { released++ }
    }
    private fun candidate() = ProviderResult.Available(AuthorizedAudioStream("youtube", "fixture", "fixture:audio"))
    private fun registry(vararg adapters: AudioProvider) = ProviderRegistry(
        adapters.mapIndexed { i, a -> ProviderRegistry.Registration(a, i, true) }
    )

    @Test fun catalogIsDisabledAndVersionsMatch() = runTest {
        val r = ExistingProviderCatalog.disabledRegistry()
        assertEquals(listOf("innertubex", "newpipe"), r.registeredIds())
        assertEquals("0.7.0", InnerTubeXAdapter().version)
        assertEquals("0.26.3", NewPipeAdapter().version)
        assertEquals(ProviderHealth.DISABLED, NewPipeAdapter().health())
        assertEquals(Resolution.Failed(FailureReason.NOT_AUTHORIZED),
            StreamOrchestrator(r, accessPolicy = allow).resolve(request))
    }

    @Test fun adapterDeniesWithoutExplicitPermission() = runTest {
        val b = Fixture("innertubex", "0.7.0") { candidate() }
        val adapter = InnerTubeXAdapter(b)
        adapter.initialize()
        assertEquals(ProviderResult.Failed(FailureReason.NOT_AUTHORIZED), adapter.resolve(request))
        assertEquals(0, b.calls)
        adapter.release()
    }

    @Test fun wrongBackendCannotBeRegistered() {
        val b = Fixture("newpipe", "0.26.3") { candidate() }
        assertFailsWith<IllegalArgumentException> { InnerTubeXAdapter(b, allow) }
        assertFailsWith<IllegalArgumentException> { NewPipeAdapter(Fixture("newpipe", "0.0") { candidate() }, allow) }
    }

    @Test fun bothAdaptersPreserveCandidateAndLifecycle() = runTest {
        val a = Fixture("innertubex", "0.7.0") { candidate() }
        val b = Fixture("newpipe", "0.26.3") { candidate() }
        for ((adapter, backend) in listOf(InnerTubeXAdapter(a, allow) to a, NewPipeAdapter(b, allow) to b)) {
            val result = assertIs<Resolution.Candidate>(StreamOrchestrator(registry(adapter), accessPolicy = allow).resolve(request))
            assertEquals(adapter.id, result.providerId)
            assertEquals(1, backend.calls)
            assertEquals(1, backend.released)
        }
    }

    @Test fun restrictionAndRateLimitAreNeverRerouted() = runTest {
        for (reason in listOf(FailureReason.RESTRICTED_CONTENT, FailureReason.ACCESS_DENIED,
            FailureReason.AUTHENTICATION_REQUIRED, FailureReason.RATE_LIMITED)) {
            val a = Fixture("innertubex", "0.7.0") { ProviderResult.Failed(reason, 60_000) }
            val b = Fixture("newpipe", "0.26.3") { candidate() }
            val result = StreamOrchestrator(registry(InnerTubeXAdapter(a, allow), NewPipeAdapter(b, allow)),
                accessPolicy = allow).resolve(request)
            assertEquals(Resolution.Failed(reason, 60_000), result)
            assertEquals(0, b.calls)
        }
    }

    @Test fun mismatchedRecordingIsRejected() = runTest {
        val b = Fixture("newpipe", "0.26.3") {
            ProviderResult.Available(AuthorizedAudioStream("youtube", "different", "fixture:audio"))
        }
        assertEquals(Resolution.Failed(FailureReason.IDENTITY_MISMATCH),
            StreamOrchestrator(registry(NewPipeAdapter(b, allow)), accessPolicy = allow).resolve(request))
    }

    @Test fun cancellationReleasesBackend() = runTest {
        val entered = CompletableDeferred<Unit>()
        val b = Fixture("newpipe", "0.26.3") { entered.complete(Unit); awaitCancellation() }
        val job = launch { StreamOrchestrator(registry(NewPipeAdapter(b, allow)), accessPolicy = allow).resolve(request) }
        entered.await()
        job.cancelAndJoin()
        assertEquals(1, b.released)
    }

    @Test fun benchmarkUsesOnlyConfirmedAudioForFirstAudioPercentiles() {
        val summary = ProviderReferenceBenchmark.summarize(listOf(
            ProviderReferenceBenchmark.Observation("newpipe", 100, false),
            ProviderReferenceBenchmark.Observation("newpipe", 200, true, 500),
            ProviderReferenceBenchmark.Observation("innertubex", 300, false),
        ))
        val a = summary.first { it.providerId == "newpipe" }
        assertEquals(2, a.attempts)
        assertEquals(1, a.audioConfirmed)
        assertEquals(100L, a.resolveP50Ms)
        assertEquals(200L, a.resolveP95Ms)
        assertEquals(500L, a.firstAudioP95Ms)
        assertNull(summary.first { it.providerId == "innertubex" }.firstAudioP50Ms)
    }
}
