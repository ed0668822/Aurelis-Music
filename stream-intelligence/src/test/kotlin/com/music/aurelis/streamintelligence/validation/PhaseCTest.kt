// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.validation

import com.music.aurelis.streamintelligence.orchestration.*
import kotlin.test.*

class PhaseCTest {
    private fun ready() = AudioValidationEngine().apply { Evidence.entries.forEach { record(it) } }

    @Test fun readyOrDecoderAloneNeverConfirms() {
        val v = AudioValidationEngine()
        v.record(Evidence.DECODER)
        v.audioPositionAdvancing()
        v.sample(0, 0, true)
        v.sample(1000, 1000, true)
        assertEquals(ValidationState.PENDING, v.snapshot().state)
        v.finish()
        assertEquals(FailureCode.E011, v.snapshot().failure)
    }

    @Test fun realProgressAndTenSeconds() {
        val v = ready()
        v.audioPositionAdvancing()
        for (i in 0L..10L) v.sample(i * 1000, i * 1000, true)
        assertEquals(ValidationState.STABLE, v.snapshot().state)
        v.finish()
        assertEquals(ValidationState.FINISHED, v.snapshot().state)
    }

    @Test fun stallsAndDiscontinuitiesDoNotCount() {
        val v = ready()
        v.audioPositionAdvancing()
        v.sample(0, 0, true)
        v.sample(1000, 1000, true)
        v.sample(2000, 1000, true)
        assertEquals(0L, v.snapshot().stableMs)
        v.interrupted()
        v.sample(3000, 3000, true)
        assertEquals(0L, v.snapshot().stableMs)
    }

    @Test fun departureOnlyCreditsFullyObservedStableAudio() {
        val short = ready()
        short.audioPositionAdvancing()
        short.sample(0, 0, true)
        short.sample(1000, 1000, true)
        short.finishOnDeparture()
        assertEquals(ValidationState.CANCELLED, short.snapshot().state)

        val stable = ready()
        stable.audioPositionAdvancing()
        for (i in 0L..10L) stable.sample(i * 1000, i * 1000, true)
        stable.interrupted()
        stable.finishOnDeparture()
        assertEquals(ValidationState.FINISHED, stable.snapshot().state)
        assertEquals(10_000L, stable.snapshot().stableMs)
        stable.fail(FailureCode.E007)
        assertEquals(ValidationState.FINISHED, stable.snapshot().state)
    }

    @Test fun wrongIdentityAndCancellationAreTerminal() {
        val v = ready()
        v.fail(FailureCode.E013)
        v.audioPositionAdvancing()
        v.sample(1000, 1000, true)
        v.finish()
        assertEquals(ValidationState.FAILED, v.snapshot().state)
        val c = ready()
        c.fail(FailureCode.E018)
        assertEquals(ValidationState.CANCELLED, c.snapshot().state)
    }

    @Test fun classifierHas22CodesAndDoesNotGuess() {
        assertEquals(22, FailureCode.entries.size)
        assertEquals(FailureCode.E003, ProviderFailureClassifier.http(403))
        assertEquals(FailureCode.E005, ProviderFailureClassifier.http(429))
        assertNull(ProviderFailureClassifier.http(418))
    }

    @Test fun breakerRecoveryAndExponentialBackoff() {
        var now = 0L
        val m = ProviderHealthMemory(clock = { now })
        val k = HealthKey("service", "provider", "v1", "wifi")
        repeat(3) { assertTrue(m.tryAcquire(k)); m.recordFailure(k, FailureCode.E007) }
        assertFalse(m.tryAcquire(k))
        now = 60_000
        assertTrue(m.tryAcquire(k))
        assertFalse(m.tryAcquire(k))
        m.recordFailure(k, FailureCode.E007)
        assertEquals(180_000L, m.snapshot(k).untilMs)
        now = 180_000
        assertTrue(m.tryAcquire(k))
        m.recordSuccess(k)
        assertEquals(OperationalState.HEALTHY, m.snapshot(k).state)
    }

    @Test fun rateLimitAppliesAcrossProvidersAndNetworkProfiles() {
        var now = 0L
        val m = ProviderHealthMemory(clock = { now })
        val k = HealthKey("service", "one", "v1", "wifi")
        val other = k.copy(providerId = "two", networkProfile = "mobile")
        m.recordFailure(k, FailureCode.E005, 1_000_000)
        assertFalse(m.tryAcquire(other))
        now = 999_999
        assertFalse(m.tryAcquire(other))
        now++
        assertTrue(m.tryAcquire(other))
        assertEquals(0, m.snapshot(k).consecutiveFailures)
    }

    @Test fun offlineAndCancellationDoNotPenalize() {
        val m = ProviderHealthMemory()
        val k = HealthKey("service", "one", "v1", "wifi")
        repeat(5) { m.recordFailure(k, FailureCode.E017); m.recordFailure(k, FailureCode.E018) }
        assertEquals(0, m.snapshot(k).consecutiveFailures)
        assertTrue(m.tryAcquire(k))
    }

    @Test fun feedbackDoesNotCountDuplicateFailure() {
        val m = ProviderHealthMemory()
        val k = HealthKey("service", "one", "v1", "wifi")
        val f = PlaybackFeedbackEngine(m)
        val a = f.begin(k)
        a.validator.fail(FailureCode.E007)
        f.complete(a)
        f.complete(a)
        assertEquals(1, m.snapshot(k).consecutiveFailures)
    }
}
