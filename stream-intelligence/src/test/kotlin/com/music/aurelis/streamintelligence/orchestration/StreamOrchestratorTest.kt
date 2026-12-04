// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.orchestration

import com.music.aurelis.streamintelligence.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class StreamOrchestratorTest {
    private val request = AudioRequest("test-service", "recording")
    private val allow = AccessPolicy { _, _ -> true }
    private fun candidate() = ProviderResult.Available(
        AuthorizedAudioStream(request.serviceId, request.recordingId, "fixture:audio")
    )

    private class Fake(
        override val id: String,
        override val serviceId: String = "test-service",
        val action: suspend () -> ProviderResult,
    ) : AudioProvider {
        override val version = "test"
        var starts = 0
        var releases = 0
        override suspend fun initialize() { starts++ }
        override suspend fun resolve(request: AudioRequest) = action()
        override suspend fun health() = ProviderHealth.HEALTHY
        override suspend fun release() { releases++ }
    }

    private fun registry(vararg providers: Fake) = ProviderRegistry(
        providers.mapIndexed { i, p -> ProviderRegistry.Registration(p, i, true) }
    )

    @Test fun authorizedOrderAndDuplicateRequestShareOneAttempt() = runTest {
        val p = Fake("first") { candidate() }
        val q = Fake("preferred") { delay(50); candidate() }
        val denied = Fake("denied") { candidate() }
        val orchestrator = StreamOrchestrator(
            registry(p, q, denied),
            accessPolicy = AccessPolicy { _, id -> id != "denied" },
            preference = ProviderPreference { ids ->
                assertEquals(listOf("first", "preferred"), ids)
                ids.reversed()
            },
        )
        val one = async { orchestrator.resolve(request) }
        val two = async { orchestrator.resolve(request) }
        assertEquals("preferred", assertIs<Resolution.Candidate>(one.await()).providerId)
        assertEquals("preferred", assertIs<Resolution.Candidate>(two.await()).providerId)
        assertEquals(1, q.starts)
        assertEquals(0, p.starts)
        assertEquals(0, denied.starts)
    }

    @Test fun defaultDeniesAndDisabledProvidersNeverStart() = runTest {
        val p = Fake("one") { candidate() }
        assertEquals(Resolution.Failed(FailureReason.NOT_AUTHORIZED), StreamOrchestrator(registry(p)).resolve(request))
        val disabled = ProviderRegistry(listOf(ProviderRegistry.Registration(p, 0)))
        assertEquals(Resolution.Failed(FailureReason.NOT_AUTHORIZED), StreamOrchestrator(disabled, accessPolicy = allow).resolve(request))
        assertEquals(0, p.starts)
    }

    @Test fun transientFallbackReturnsOnlyCandidate() = runTest {
        val p = Fake("one") { ProviderResult.Failed(FailureReason.TRANSIENT_SERVER) }
        val q = Fake("two") { candidate() }
        val events = mutableListOf<AttemptEvent>()
        val o = StreamOrchestrator(registry(p, q), accessPolicy = allow, observer = AttemptObserver { events.add(it) })
        val result = assertIs<Resolution.Candidate>(o.resolve(request))
        assertEquals("two", result.providerId)
        assertEquals(listOf("one", "two"), events.map { it.providerId })
        assertEquals(1, p.releases)
        assertEquals(1, q.releases)
    }

    @Test fun accessDenialAndRateLimitStopAllFallback() = runTest {
        for (reason in listOf(FailureReason.ACCESS_DENIED, FailureReason.AUTHENTICATION_REQUIRED,
            FailureReason.RESTRICTED_CONTENT, FailureReason.RATE_LIMITED)) {
            val p = Fake("one") { ProviderResult.Failed(reason, 2_000) }
            val q = Fake("two") { candidate() }
            assertEquals(Resolution.Failed(reason, 2_000),
                StreamOrchestrator(registry(p, q), accessPolicy = allow).resolve(request))
            assertEquals(0, q.starts)
        }
    }

    @Test fun retryAfterStopsEvenTransientFallback() = runTest {
        val p = Fake("one") { ProviderResult.Failed(FailureReason.TRANSIENT_SERVER, 5_000) }
        val q = Fake("two") { candidate() }
        assertEquals(Resolution.Failed(FailureReason.TRANSIENT_SERVER, 5_000),
            StreamOrchestrator(registry(p, q), accessPolicy = allow).resolve(request))
        assertEquals(0, q.starts)
    }

    @Test fun timeoutCleansAndFallsBackWithinBudget() = runTest {
        val p = Fake("one") { delay(2_000); candidate() }
        val q = Fake("two") { candidate() }
        val o = StreamOrchestrator(registry(p, q), RequestBudget(attemptTimeoutMs = 100), allow)
        assertEquals("two", assertIs<Resolution.Candidate>(o.resolve(request)).providerId)
        assertEquals(1, p.releases)
    }

    @Test fun callerCancellationCleansWithoutFallback() = runTest {
        val entered = CompletableDeferred<Unit>()
        val p = Fake("one") { entered.complete(Unit); awaitCancellation() }
        val q = Fake("two") { candidate() }
        val o = StreamOrchestrator(registry(p, q), accessPolicy = allow)
        val job = launch { o.resolve(request) }
        entered.await()
        job.cancelAndJoin()
        assertEquals(1, p.releases)
        assertEquals(0, q.starts)
    }

    @Test fun rejectsWrongRecordingAndForeignService() = runTest {
        val wrong = Fake("one") { ProviderResult.Available(AuthorizedAudioStream(request.serviceId, "other", "fixture:audio")) }
        val foreign = Fake("foreign", "other-service") { candidate() }
        val q = Fake("two") { candidate() }
        assertEquals(Resolution.Failed(FailureReason.IDENTITY_MISMATCH),
            StreamOrchestrator(registry(foreign, wrong, q), accessPolicy = allow).resolve(request))
        assertEquals(0, foreign.starts)
        assertEquals(0, q.starts)
    }

    @Test fun serializesLifecycleAndBoundsAttempts() = runTest {
        var active = 0
        var peak = 0
        val p = Fake("one") {
            active++
            peak = maxOf(peak, active)
            try { delay(50); ProviderResult.Failed(FailureReason.EMPTY_RESPONSE) }
            finally { active-- }
        }
        val q = Fake("two") { candidate() }
        val o = StreamOrchestrator(registry(p, q), RequestBudget(maxAttempts = 1), allow)
        val results = List(3) { index ->
            async { o.resolve(request.copy(recordingId = "recording-$index")) }
        }.awaitAll()
        assertEquals(1, peak)
        assertEquals(0, q.starts)
        assertTrue(results.all { it == Resolution.Failed(FailureReason.EMPTY_RESPONSE) })
        assertEquals(3, p.releases)
    }

    @Test fun slowNeuralPreferenceFallsBackToConventionalOrder() = runTest {
        val first = Fake("first") { candidate() }
        val second = Fake("second") { candidate() }
        val o = StreamOrchestrator(registry(first, second), accessPolicy = allow,
            preference = ProviderPreference { ids -> delay(1_000); ids.reversed() })
        assertEquals("first", assertIs<Resolution.Candidate>(o.resolve(request)).providerId)
        assertEquals(1, first.starts)
        assertEquals(0, second.starts)
    }

    @Test fun revokedAuthorizationRejectsCandidateWithoutFallback() = runTest {
        var authorized = true
        val first = Fake("first") { authorized = false; candidate() }
        val second = Fake("second") { candidate() }
        val o = StreamOrchestrator(registry(first, second),
            accessPolicy = AccessPolicy { _, id -> id != "first" || authorized })
        assertEquals(Resolution.Failed(FailureReason.NOT_AUTHORIZED), o.resolve(request))
        assertEquals(1, first.releases)
        assertEquals(0, second.starts)
    }

    @Test fun brokenOptionalObserverDoesNotInvalidateAuthorizedCandidate() = runTest {
        val first = Fake("first") { candidate() }
        val o = StreamOrchestrator(registry(first), accessPolicy = allow,
            observer = AttemptObserver { throw UnsatisfiedLinkError("fixture") })
        assertEquals("first", assertIs<Resolution.Candidate>(o.resolve(request)).providerId)
        assertEquals(1, first.releases)
    }

    @Test fun authorizedParallelRaceStartsAllAndChoosesFastVerifiedQuality() = runTest {
        val providers = List(8) { i -> Fake("p$i") { delay(if (i == 4) 40L else 200L); candidate() } }
        val o = StreamOrchestrator(registry(*providers.toTypedArray()),
            RequestBudget(maxConcurrentRequests = 8, maxAttempts = 8, parallelProviders = true),
            allow, monotonicMs = { testScheduler.currentTime },
            verifier = CandidateVerifier { _, id, _ -> if (id == "p4") 1.0 else 0.5 })
        assertEquals("p4", assertIs<Resolution.Candidate>(o.resolve(request)).providerId)
        assertTrue(providers.all { it.starts == 1 && it.releases == 1 })
    }

    @Test fun concurrentRaceRequiresVerifierAndRejectsUnvalidatedAudio() = runTest {
        val p = Fake("invalid") { candidate() }
        val q = Fake("valid") { delay(30); candidate() }
        val budget = RequestBudget(parallelProviders = true)
        assertEquals(Resolution.Failed(FailureReason.NOT_AUTHORIZED),
            StreamOrchestrator(registry(p,q), budget, allow).resolve(request))
        assertEquals(0, p.starts)
        val o = StreamOrchestrator(registry(p,q), budget, allow,
            verifier = CandidateVerifier { _, id, _ -> if (id == "valid") 1.0 else null })
        assertEquals("valid", assertIs<Resolution.Candidate>(o.resolve(request)).providerId)
    }

    @Test fun concurrentRaceCancelsOnAccessDenial() = runTest {
        val p = Fake("denial") { delay(10); ProviderResult.Failed(FailureReason.ACCESS_DENIED) }
        val q = Fake("slow") { delay(200); candidate() }
        val o = StreamOrchestrator(registry(p,q), RequestBudget(parallelProviders = true), allow,
            verifier = CandidateVerifier { _, _, _ -> 1.0 })
        assertEquals(Resolution.Failed(FailureReason.ACCESS_DENIED), o.resolve(request))
        assertEquals(1,q.releases)
    }

    @Test fun rejectsDuplicateIdsAndInvalidBudgets() {
        val p = Fake("one") { candidate() }
        assertFailsWith<IllegalArgumentException> { registry(p, p) }
        assertFailsWith<IllegalArgumentException> { RequestBudget(maxConcurrentRequests = 4) }
    }
}
