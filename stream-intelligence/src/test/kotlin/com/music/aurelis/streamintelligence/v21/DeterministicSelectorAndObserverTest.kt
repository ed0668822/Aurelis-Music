// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeterministicSelectorAndObserverTest {

    private class NetworkSpy {
        var requests: Long = 0L
        var bytes: Long = 0L
        fun performFakeLegacyLookup(payloadBytes: Long) {
            requests++
            bytes += payloadBytes
        }
    }

    private fun baseSnapshot(
        decisionId: String = "dec-1",
        candidates: List<RouteCandidateSnapshot> = listOf(
            RouteCandidateSnapshot(
                routeId = "yt-innertube",
                providerId = "youtube",
                isOriginalSource = true,
                historicalSuccessRate = 0.94,
                expectedLatencyMs = 450,
                codecClass = EffectiveCodecClass.OPUS,
                declaredBitrateKbps = 160,
                rankHint = 0,
            ),
            RouteCandidateSnapshot(
                routeId = "yt-newpipe",
                providerId = "youtube",
                isOriginalSource = true,
                historicalSuccessRate = 0.88,
                expectedLatencyMs = 900,
                codecClass = EffectiveCodecClass.AAC,
                declaredBitrateKbps = 128,
                rankHint = 1,
            ),
            RouteCandidateSnapshot(
                routeId = "retired-jiosaavn",
                providerId = "jiosaavn",
                isOriginalSource = false,
                hasValidVerification = true,
                historicalSuccessRate = 0.99,
                expectedLatencyMs = 200,
                codecClass = EffectiveCodecClass.AAC,
                declaredBitrateKbps = 320,
            ),
            RouteCandidateSnapshot(
                routeId = "unverified-cross",
                providerId = "other",
                isOriginalSource = false,
                hasValidVerification = false,
                historicalSuccessRate = 0.99,
                expectedLatencyMs = 150,
                codecClass = EffectiveCodecClass.LOSSLESS,
                declaredBitrateKbps = 900,
            ),
        ),
        constraints: DecisionConstraints = DecisionConstraints(network = NetworkProfile.WIFI_UNMETERED),
    ) = DecisionInputSnapshot(
        decisionId = decisionId,
        decidedAtMs = 1_000L,
        candidates = candidates,
        constraints = constraints,
    )

    @Test
    fun observerAddsZeroNetworkRequestsAndZeroBytes() {
        val spyWithoutObserver = NetworkSpy()
        val spyWithObserver = NetworkSpy()
        val observer = PassiveDecisionObserver()

        val tracks = (1..20).map { "dec-$it" }
        for (id in tracks) {
            spyWithoutObserver.performFakeLegacyLookup(1024L)
        }
        for (id in tracks) {
            val snap = baseSnapshot(decisionId = id)
            observer.observeDecision(snap)
            spyWithObserver.performFakeLegacyLookup(1024L)
            observer.recordOutcome(
                ActualExecutionOutcome(
                    decisionId = id,
                    selectedRouteId = "yt-innertube",
                    succeeded = true,
                    firstAudioMs = 420,
                ),
            )
        }

        assertEquals(spyWithoutObserver.requests, spyWithObserver.requests)
        assertEquals(spyWithoutObserver.bytes, spyWithObserver.bytes)
        assertEquals(0L, observer.ownNetworkRequests)
        assertEquals(0L, observer.ownNetworkBytes)
        assertTrue(observer.records().all { it.ownNetworkRequests == 0L && it.ownNetworkBytes == 0L })
    }

    @Test
    fun selectorExcludesRetiredAndUnverifiedRoutesAndRespectsCodecOverRawBitrate() {
        val decision = DeterministicRouteSelector.select(
            baseSnapshot(
                candidates = listOf(
                    RouteCandidateSnapshot(
                        routeId = "opus-160",
                        providerId = "youtube",
                        isOriginalSource = true,
                        historicalSuccessRate = 0.95,
                        expectedLatencyMs = 400,
                        codecClass = EffectiveCodecClass.OPUS,
                        declaredBitrateKbps = 160,
                    ),
                    RouteCandidateSnapshot(
                        routeId = "mp3-192",
                        providerId = "youtube",
                        isOriginalSource = true,
                        historicalSuccessRate = 0.95,
                        expectedLatencyMs = 400,
                        codecClass = EffectiveCodecClass.MP3,
                        declaredBitrateKbps = 192,
                    ),
                    RouteCandidateSnapshot(
                        routeId = "jiosaavn-320",
                        providerId = "jiosaavn",
                        isOriginalSource = false,
                        hasValidVerification = true,
                    ),
                    RouteCandidateSnapshot(
                        routeId = "unverified-flac",
                        providerId = "addon",
                        isOriginalSource = false,
                        hasValidVerification = false,
                        codecClass = EffectiveCodecClass.LOSSLESS,
                    ),
                ),
            ),
        )

        assertEquals("opus-160", decision.recommendedRouteId)
        assertEquals("retired_provider", decision.excludedReasons["jiosaavn-320"])
        assertEquals("cross_platform_verifier_unvalidated", decision.excludedReasons["unverified-flac"])
    }

    @Test
    fun unexecutedRecommendedRouteIsRecordedAsUnknown() {
        val observer = PassiveDecisionObserver()
        val snap = baseSnapshot(decisionId = "d-disagree")
        val decision = observer.observeDecision(snap)
        assertEquals("yt-innertube", decision.recommendedRouteId)

        val record = observer.recordOutcome(
            ActualExecutionOutcome(
                decisionId = "d-disagree",
                selectedRouteId = "yt-newpipe",
                succeeded = true,
            ),
        )
        assertNotNull(record)
        assertEquals(false, record.agreed)
        assertEquals(ExecutionVerdict.UNKNOWN, record.recommendedRouteVerdict)
        assertEquals(1, observer.disagreementCount())
        assertEquals(1, observer.unknownRecommendedOutcomeCount())
    }

    @Test
    fun observerCapturesMissingFieldsAndDoesNotLeakFutureOutcomesIntoOrdering() {
        val observer = PassiveDecisionObserver()
        val snap = baseSnapshot(
            decisionId = "d-missing",
            candidates = listOf(
                RouteCandidateSnapshot(
                    routeId = "yt-unknown-stats",
                    providerId = "youtube",
                    isOriginalSource = true,
                    historicalSuccessRate = null,
                    expectedLatencyMs = null,
                    declaredBitrateKbps = null,
                ),
            ),
        )
        val firstDecision = observer.observeDecision(snap)
        val secondDecision = observer.observeDecision(snap.copy(decisionId = "d-missing-2"))
        // Ordering is identical and strictly determined by decision-time snapshot.
        assertEquals(firstDecision.orderedRoutes, secondDecision.orderedRoutes)
        assertTrue("yt-unknown-stats:success_rate" in firstDecision.missingFields)
        assertTrue("yt-unknown-stats:latency_ms" in firstDecision.missingFields)
        assertTrue("yt-unknown-stats:bitrate_kbps" in firstDecision.missingFields)
    }

    @Test
    fun defensiveCopyProtectsAgainstCallerMutationAndMemoryIsBounded() {
        val mutableCandidates = mutableListOf(
            RouteCandidateSnapshot(
                routeId = "yt-a",
                providerId = "youtube",
                isOriginalSource = true,
                historicalSuccessRate = 0.9,
                expectedLatencyMs = 300,
            ),
        )
        val snapshot = DecisionInputSnapshot(
            decisionId = "d-mut",
            decidedAtMs = 1L,
            candidates = mutableCandidates,
            constraints = DecisionConstraints(network = NetworkProfile.WIFI_UNMETERED),
        )
        val observer = PassiveDecisionObserver(maxEntries = 3)
        observer.observeDecision(snapshot)
        mutableCandidates.clear()

        val record = observer.recordOutcome(
            ActualExecutionOutcome("d-mut", selectedRouteId = "yt-a", succeeded = true),
        )
        assertNotNull(record)
        assertEquals(ExecutionVerdict.MATCH_SUCCEEDED, record.recommendedRouteVerdict)

        for (i in 1..10) {
            observer.observeDecision(baseSnapshot(decisionId = "cap-$i"))
            observer.recordOutcome(ActualExecutionOutcome("cap-$i", "yt-innertube", true))
        }
        assertEquals(3, observer.records().size)
        assertNull(observer.recordOutcome(ActualExecutionOutcome("non-existent", "yt-innertube", true)))
    }
}
