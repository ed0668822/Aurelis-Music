// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceHealthReportTest {
    private val now = 1_000_000L

    @Test fun emptyInputsGiveEmptyReport() {
        val report = IntelligenceHealth.build(HealthInputs(), now)
        assertEquals(0, report.events.size)
        assertEquals(0, report.successes + report.reviews + report.failures)
    }

    @Test fun recommendationsAndMixesAreSuccesses() {
        val report = IntelligenceHealth.build(
            HealthInputs(
                activity = listOf(IntelligenceActivity(10, true, 24), IntelligenceActivity(20, false, 5)),
                mixTimestamps = listOf(30),
            ),
            now,
        )
        assertEquals(3, report.successes)
        assertEquals(HealthKind.MIX, report.events.first().kind)
    }

    @Test fun slowProviderNeedsReview() {
        val report = IntelligenceHealth.build(
            HealthInputs(providers = listOf(HealthProviderStat("NewPipe", 10, 10, IntelligenceHealth.SLOW_LATENCY_MS + 400.0))), now,
        )
        assertEquals(1, report.reviews)
        assertEquals(HealthKind.PROVIDER_SLOW, report.events.single().kind)
    }

    @Test fun unreliableProviderIsReviewThenFailure() {
        val review = IntelligenceHealth.build(
            HealthInputs(providers = listOf(HealthProviderStat("A", 10, 7, 100.0))), now,
        )
        val failure = IntelligenceHealth.build(
            HealthInputs(providers = listOf(HealthProviderStat("A", 10, 4, 100.0))), now,
        )
        assertEquals(1, review.reviews)
        assertEquals(1, failure.failures)
    }

    @Test fun optionalNicheCatalogMissesDoNotTriggerFalseProviderFailures() {
        val report = IntelligenceHealth.build(
            HealthInputs(
                providers = listOf(
                    HealthProviderStat("Jiosaavn", 4, 0, 250.0),
                    HealthProviderStat("Bandcamp", 4, 0, 310.0),
                    HealthProviderStat("Internet archive", 4, 0, 420.0),
                    HealthProviderStat("Audius", 4, 0, 290.0),
                ),
            ),
            now,
        )
        assertEquals(0, report.failures)
        assertEquals(0, report.events.size)
    }

    @Test fun providersWithFewAttemptsAreIgnored() {
        val report = IntelligenceHealth.build(
            HealthInputs(providers = listOf(HealthProviderStat("A", 2, 0, 9_000.0))), now,
        )
        assertEquals(0, report.events.size)
    }

    @Test fun modelFailureWinsOverUnverified() {
        val report = IntelligenceHealth.build(HealthInputs(modelFailed = true, modelUnverified = true), now)
        assertEquals(1, report.failures)
        assertEquals(0, report.reviews)
    }

    @Test fun unverifiedModelAndStorageErrorAreClassified() {
        val report = IntelligenceHealth.build(HealthInputs(modelUnverified = true, storageError = true), now)
        assertEquals(1, report.reviews)
        assertEquals(1, report.failures)
    }

    @Test fun bufferingAndPlaybackErrorsUseThresholds() {
        assertEquals(0, IntelligenceHealth.build(HealthInputs(bufferingEntries = 5), now).events.size)
        assertEquals(1, IntelligenceHealth.build(HealthInputs(bufferingEntries = 6), now).reviews)
        assertEquals(1, IntelligenceHealth.build(HealthInputs(playbackErrors = 2), now).reviews)
        assertEquals(1, IntelligenceHealth.build(HealthInputs(playbackErrors = 3), now).failures)
    }

    @Test fun filterKeepsOnlyRequestedLevel() {
        val report = IntelligenceHealth.build(
            HealthInputs(activity = listOf(IntelligenceActivity(1, true, 3)), storageError = true), now,
        )
        assertTrue(report.only(HealthLevel.FAILURE).all { it.level == HealthLevel.FAILURE })
        assertEquals(2, report.only(null).size)
    }
}
