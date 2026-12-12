// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

import kotlin.test.*

class ProviderReleaseGateTest {
    private val pass = ReleaseCheck.entries.associateWith { EvidenceVerdict.PASS }

    @Test fun allEightAreCataloguedWithoutActivation() {
        assertEquals(8, AllProviderCandidates.candidates.size)
        assertEquals(8, AllProviderCandidates.candidates.map { it.id }.distinct().size)
        assertTrue(AllProviderCandidates.approvedIds.isEmpty())
        assertTrue(AllProviderCandidates.candidates.all { it.status == CandidateStatus.NOT_APPROVED })
    }

    @Test fun missingEvidenceIsNotApproval() {
        val review = CandidateReview("kmep", "fixture", emptyMap())
        val result = ProviderReleaseGate.assess(review, 1000)
        assertEquals(CandidateStatus.NOT_APPROVED, result.status)
        assertEquals(ReleaseCheck.entries.toSet(), result.outstanding)
    }

    @Test fun failsWhenAuthorizationDenied() {
        val review = CandidateReview("youtube-explode", "fixture",
            pass + (ReleaseCheck.AUTHORIZED_PLAYBACK to EvidenceVerdict.FAIL), 1, 2, "fixture")
        assertEquals(CandidateStatus.REJECTED, ProviderReleaseGate.assess(review, 1000).status)
    }

    @Test fun missingSizeOrEvidenceReferenceCannotPass() {
        val review = CandidateReview("newpipe", "fixture", pass)
        val result = ProviderReleaseGate.assess(review, 1000)
        assertEquals(CandidateStatus.NOT_APPROVED, result.status)
        assertTrue(ReleaseCheck.MEASURED_APK_SIZE in result.outstanding)
        assertTrue(ReleaseCheck.MEASURED_INSTALLED_SIZE in result.outstanding)
        assertTrue(ReleaseCheck.PINNED_SOURCE_AND_HASH in result.outstanding)
    }

    @Test fun enforcesMeasuredApkBudget() {
        val review = CandidateReview("innertubex", "fixture", pass, 1001, 2000, "fixture")
        assertEquals(CandidateStatus.REJECTED, ProviderReleaseGate.assess(review, 1000).status)
    }

    @Test fun pilotReviewIsSeparateFromProductionAndVersionAuthorization() {
        val incomplete = CandidateReview("newpipe", "fixture", pass - ReleaseCheck.CONFIRMED_AUDIO, evidenceReference = "fixture")
        assertEquals(CandidateStatus.APPROVED, ProviderReleaseGate.assessPilot(incomplete).status)
        assertEquals(CandidateStatus.NOT_APPROVED, ProviderReleaseGate.assess(incomplete, 1000).status)
        assertFalse(AllProviderCandidates.permitsPilot("newpipe", "fixture"))
        assertFalse(AllProviderCandidates.permitsPilot("newpipe", "other"))
        assertTrue(AllProviderCandidates.approvedIds.isEmpty())
        val denied = incomplete.copy(checks = incomplete.checks + (ReleaseCheck.AUTHORIZED_PLAYBACK to EvidenceVerdict.FAIL))
        assertEquals(CandidateStatus.REJECTED, ProviderReleaseGate.assessPilot(denied).status)
    }

    @Test fun syntheticPassingReviewDoesNotActivateProvider() {
        val review = CandidateReview("newpipe", "fixture", pass, 100, 200, "fixture")
        assertEquals(CandidateStatus.APPROVED, ProviderReleaseGate.assess(review, 1000).status)
        assertTrue(AllProviderCandidates.approvedIds.isEmpty())
    }
}
