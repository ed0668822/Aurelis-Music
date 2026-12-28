// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P3RecoveryCacheContinuityTest {

    @Test
    fun adaptiveTimeoutsMatch800_1200_2000Ms() {
        val cfg = AdaptiveTimeoutConfig()
        assertEquals(800L, cfg.deadlineFor(NetworkProfile.WIFI_UNMETERED))
        assertEquals(1_200L, cfg.deadlineFor(NetworkProfile.CELLULAR_FAST))
        assertEquals(2_000L, cfg.deadlineFor(NetworkProfile.CELLULAR_METERED_OR_SLOW))
    }

    @Test
    fun originalHealthyIsKeptAndRedundantRequestsAreCancelled() {
        val cache = SeparatedVerificationCache()
        val policy = AdaptiveRecoveryPolicy(verificationCache = cache)
        val plan = policy.plan(
            RecoveryAttemptContext(
                trackId = "yt-1",
                sourceEditionId = "ed-1",
                positionMs = 42_000L,
                network = NetworkProfile.WIFI_UNMETERED,
                originalWorking = true,
                innerTubeXFailed = false,
                newPipeSameIdAvailable = true,
                alternativeSlowOrAmbiguous = true,
                nowMs = 1_000L,
            ),
        )
        assertEquals(RecoveryOutcomeKind.KEEP_ORIGINAL, plan.kind)
        assertTrue(plan.cancelRedundantInFlight)
        assertEquals(42_000L, plan.preservePositionMs)
    }

    @Test
    fun sameIdNewPipeFallbackDoesNotDeclareServiceDown() {
        val policy = AdaptiveRecoveryPolicy(verificationCache = SeparatedVerificationCache())
        val plan = policy.plan(
            RecoveryAttemptContext(
                trackId = "yt-1",
                sourceEditionId = "ed-1",
                positionMs = 15_000L,
                network = NetworkProfile.CELLULAR_FAST,
                originalWorking = false,
                innerTubeXFailed = true,
                newPipeSameIdAvailable = true,
                nowMs = 1_000L,
            ),
        )
        assertEquals(RecoveryOutcomeKind.USE_YOUTUBE_NEWPIPE_SAME_ID, plan.kind)
        assertFalse(plan.serviceDeclaredDown)
        assertEquals(1_200L, plan.deadlineMs)
    }

    @Test
    fun crossPlatformBlockedWithoutValidatedVerifierAndAllowedOnlyInSimulatedFixture() {
        val cache = SeparatedVerificationCache()
        val now = 10_000L
        assertTrue(
            cache.putEquivalence(
                VerifiedEquivalenceEntry(
                    trackId = "yt-1",
                    providerId = "simulated-provider",
                    sourceEditionId = "ed-1",
                    candidateEditionId = "cand-ed-9",
                    verifierVersion = "p5-sim-1.0",
                    passedMetadataAndAcoustic = true,
                    passedVocalCheck = true,
                    expiresAtMs = now + VerificationTtlDays.MEDIUM_30_DAYS.millis,
                ),
            ),
        )

        val policy = AdaptiveRecoveryPolicy(verificationCache = cache)
        val withoutVerifier = policy.plan(
            RecoveryAttemptContext(
                trackId = "yt-1",
                sourceEditionId = "ed-1",
                positionMs = 55_000L,
                network = NetworkProfile.CELLULAR_METERED_OR_SLOW,
                originalWorking = false,
                innerTubeXFailed = true,
                newPipeSameIdAvailable = false,
                crossPlatformVerifierValidated = false,
                nowMs = now,
            ),
        )
        assertEquals(RecoveryOutcomeKind.NO_VERIFIED_ALTERNATIVE, withoutVerifier.kind)
        assertEquals(55_000L, withoutVerifier.preservePositionMs)
        assertEquals(2_000L, withoutVerifier.deadlineMs)
        assertFalse(withoutVerifier.allowPreload)

        val withSimulatedVerifier = policy.plan(
            RecoveryAttemptContext(
                trackId = "yt-1",
                sourceEditionId = "ed-1",
                positionMs = 55_000L,
                network = NetworkProfile.WIFI_UNMETERED,
                originalWorking = false,
                innerTubeXFailed = true,
                newPipeSameIdAvailable = false,
                crossPlatformVerifierValidated = true,
                nowMs = now,
            ),
        )
        assertEquals(RecoveryOutcomeKind.USE_VERIFIED_CROSS_PLATFORM, withSimulatedVerifier.kind)
        assertEquals("simulated-provider:cand-ed-9", withSimulatedVerifier.selectedRouteId)
    }

    @Test
    fun cacheInvalidatesLegacyMissingEvidenceExpiryEditionChangeAndManualRejection() {
        val cache = SeparatedVerificationCache()
        val now = 1_000L

        // Legacy entry without verifier version is dropped.
        assertFalse(
            cache.putEquivalence(
                VerifiedEquivalenceEntry(
                    trackId = "t1",
                    providerId = "p1",
                    sourceEditionId = "ed-a",
                    candidateEditionId = "c-a",
                    verifierVersion = null,
                    passedMetadataAndAcoustic = true,
                    passedVocalCheck = true,
                    expiresAtMs = now + VerificationTtlDays.SHORT_7_DAYS.millis,
                ),
            ),
        )

        assertTrue(
            cache.putEquivalence(
                VerifiedEquivalenceEntry(
                    trackId = "t1",
                    providerId = "p1",
                    sourceEditionId = "ed-a",
                    candidateEditionId = "c-a",
                    verifierVersion = "v1",
                    passedMetadataAndAcoustic = true,
                    passedVocalCheck = true,
                    expiresAtMs = now + VerificationTtlDays.LONG_90_DAYS.millis,
                ),
            ),
        )
        assertNotNull(cache.findValidEquivalence("t1", "ed-a", now))
        // Manual rejection blocks it.
        cache.recordManualRejection("t1", "p1")
        assertNull(cache.findValidEquivalence("t1", "ed-a", now))
        // Manual retry clears rejection AND demands fresh verification.
        cache.clearManualRejectionForManualRetry("t1", "p1")
        assertNull(cache.findValidEquivalence("t1", "ed-a", now))

        // Edition change invalidates entry.
        cache.putEquivalence(
            VerifiedEquivalenceEntry(
                trackId = "t2",
                providerId = "p2",
                sourceEditionId = "ed-1",
                candidateEditionId = "c-1",
                verifierVersion = "v1",
                passedMetadataAndAcoustic = true,
                passedVocalCheck = true,
                expiresAtMs = now + VerificationTtlDays.SHORT_7_DAYS.millis,
            ),
        )
        assertNull(cache.findValidEquivalence("t2", "ed-2", now))

        // Temporary URL expires separately.
        cache.putTemporaryUrl("t2", TemporaryUrlEntry("r-1", now + 100L))
        assertNotNull(cache.getTemporaryUrl("t2", now + 50L))
        assertNull(cache.getTemporaryUrl("t2", now + 100L))
    }

    @Test
    fun suspensionScheduleSteps5_30_120MinutesAndScopesSeparately() {
        val schedule = RouteSuspensionSchedule(repeatedFailureThreshold = 2)
        val extractorKey = ScopedRouteKey("innertubex", "youtube", NetworkProfile.WIFI_UNMETERED, "resolve")
        val otherExtractorKey = ScopedRouteKey("newpipe", "youtube", NetworkProfile.WIFI_UNMETERED, "resolve")
        val t0 = 0L

        assertNull(schedule.recordFailure(extractorKey, t0))
        val until1 = schedule.recordFailure(extractorKey, t0)
        assertEquals(5L * 60_000L, until1)
        assertFalse(schedule.canAttempt(extractorKey, t0 + 60_000L))
        assertTrue(schedule.canAttempt(otherExtractorKey, t0 + 60_000L))

        val t1 = until1!!
        schedule.recordFailure(extractorKey, t1)
        assertEquals(t1 + 30L * 60_000L, schedule.recordFailure(extractorKey, t1))

        val t2 = t1 + 30L * 60_000L
        schedule.recordFailure(extractorKey, t2)
        assertEquals(t2 + 120L * 60_000L, schedule.recordFailure(extractorKey, t2))

        schedule.recordSuccess(extractorKey)
        assertTrue(schedule.canAttempt(extractorKey, t2))
    }

    @Test
    fun continuityGuardCountsZeroDuplicateSecondsAndZeroPreloadSeconds() {
        val guard = ContinuityAndListeningGuard()
        var state = PlaybackContinuityState(
            trackId = "yt-1",
            queueGeneration = 7L,
            positionMs = 0L,
            volume = 0.8f,
            lyricsTrackId = "yt-1",
            autoMixEnabled = true,
        )
        state = guard.recordHeardSegment(state, 0L, 10_000L, isPreload = false, queueGeneration = 7L)
        // Speculative preload ignored.
        state = guard.recordHeardSegment(state, 10_000L, 20_000L, isPreload = true, queueGeneration = 7L)
        // Queue change (old generation) ignored.
        state = guard.recordHeardSegment(state, 10_000L, 30_000L, isPreload = false, queueGeneration = 6L)
        // Resume overlaps 5s..15s after mid-track fallback.
        state = guard.resumeAtEquivalentPosition(state, 10_000L)
        state = guard.recordHeardSegment(state, 5_000L, 15_000L, isPreload = false, queueGeneration = 7L)

        assertEquals(15L, state.totalCountedSeconds)
        assertEquals(0L, state.duplicateMs)
        assertEquals(0L, state.preloadAttributedMs)
        assertEquals(0.8f, state.volume)
        assertEquals("yt-1", state.lyricsTrackId)
        assertTrue(state.autoMixEnabled)
    }
}
