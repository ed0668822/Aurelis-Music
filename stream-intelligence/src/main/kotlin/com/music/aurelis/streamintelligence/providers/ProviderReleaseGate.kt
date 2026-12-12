// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

/** Static review only. No provider is activated or installed by this catalog. */
object AllProviderCandidates {
    val candidates: List<CandidateEvaluation> = listOf(
        CandidateEvaluation("innertubex", CandidateRuntime.KOTLIN_QUICKJS,
            "https://github.com/MetrolistGroup/innertubex", "Existing dependency; independent authorized backend and measurements pending"),
        CandidateEvaluation("newpipe", CandidateRuntime.JVM,
            "https://github.com/TeamNewPipe/NewPipeExtractor", "Existing dependency; independent authorized backend and measurements pending"),
    ) + PhaseECandidates.candidates + listOf(
        CandidateEvaluation("youtube-explode", CandidateRuntime.DOTNET,
            "https://github.com/Tyrrrz/YoutubeExplode", "MIT upstream; no validated .NET Android runtime integration or footprint"),
        CandidateEvaluation("kmep", CandidateRuntime.DART,
            "https://github.com/dipodev20/kmep", "GPL-3.0; Dart/JS host integration, licensing and runtime footprint unverified"),
    )
    val approvedIds: Set<String> = emptySet()
    // Explicit version-pinned trial permissions, independent of production approval.
    private val pilotVersions: Map<String, String> = emptyMap()
    fun permitsPilot(id: String, version: String): Boolean = pilotVersions[id] == version
}

enum class ReleaseCheck {
    AUTHORIZED_PLAYBACK, REDISTRIBUTION_REVIEW, PINNED_SOURCE_AND_HASH,
    INDEPENDENT_ADAPTER, ARM64_ANDROID, NATIVE_ALIGNMENT_IF_APPLICABLE,
    CANCELLATION_AND_CLEANUP, RESTRICTIONS_AND_RATE_LIMITS,
    CONFIRMED_AUDIO, MEASURED_APK_SIZE, MEASURED_INSTALLED_SIZE,
    MEASURED_CPU_RAM, COMPARATIVE_BENEFIT, REGRESSION_TESTS,
}

enum class EvidenceVerdict { PASS, FAIL, UNKNOWN }

data class CandidateReview(
    val candidateId: String,
    val version: String,
    val checks: Map<ReleaseCheck, EvidenceVerdict>,
    val apkDeltaBytes: Long? = null,
    val installedDeltaBytes: Long? = null,
    val evidenceReference: String? = null,
)

data class ReleaseAssessment(val status: CandidateStatus, val outstanding: Set<ReleaseCheck>)

/**
 * Evaluates recorded review inputs only, not the underlying evidence itself.
 * A passing assessment does not authorize runtime loading or alter the catalog.
 */
object ProviderReleaseGate {
    /** Preconditions for controlled collection, not proof of production fitness. */
    private val pilotChecks = setOf(
        ReleaseCheck.AUTHORIZED_PLAYBACK, ReleaseCheck.REDISTRIBUTION_REVIEW,
        ReleaseCheck.PINNED_SOURCE_AND_HASH, ReleaseCheck.INDEPENDENT_ADAPTER,
        ReleaseCheck.ARM64_ANDROID, ReleaseCheck.NATIVE_ALIGNMENT_IF_APPLICABLE,
        ReleaseCheck.CANCELLATION_AND_CLEANUP, ReleaseCheck.RESTRICTIONS_AND_RATE_LIMITS,
    )

    fun assessPilot(review: CandidateReview): ReleaseAssessment {
        require(AllProviderCandidates.candidates.any { it.id == review.candidateId })
        require(review.version.isNotBlank())
        val outstanding = pilotChecks.filterTo(linkedSetOf()) { review.checks[it] != EvidenceVerdict.PASS }
        if (review.evidenceReference.isNullOrBlank()) outstanding.add(ReleaseCheck.PINNED_SOURCE_AND_HASH)
        return ReleaseAssessment(
            when {
                review.checks.values.any { it == EvidenceVerdict.FAIL } -> CandidateStatus.REJECTED
                outstanding.isNotEmpty() -> CandidateStatus.NOT_APPROVED
                else -> CandidateStatus.APPROVED
            }, outstanding.toSet(),
        )
    }

    fun assess(review: CandidateReview, maximumApkDeltaBytes: Long): ReleaseAssessment {
        require(maximumApkDeltaBytes >= 0)
        require(AllProviderCandidates.candidates.any { it.id == review.candidateId })
        require(review.version.isNotBlank())
        require(review.apkDeltaBytes == null || review.apkDeltaBytes >= 0)
        require(review.installedDeltaBytes == null || review.installedDeltaBytes >= 0)
        val outstanding = ReleaseCheck.entries.filterTo(linkedSetOf()) {
            review.checks[it] != EvidenceVerdict.PASS
        }
        if (review.apkDeltaBytes == null || review.apkDeltaBytes > maximumApkDeltaBytes) {
            outstanding.add(ReleaseCheck.MEASURED_APK_SIZE)
        }
        if (review.installedDeltaBytes == null) outstanding.add(ReleaseCheck.MEASURED_INSTALLED_SIZE)
        if (review.evidenceReference.isNullOrBlank()) outstanding.add(ReleaseCheck.PINNED_SOURCE_AND_HASH)
        val rejected = review.checks.values.any { it == EvidenceVerdict.FAIL } ||
            (review.apkDeltaBytes?.let { it > maximumApkDeltaBytes } == true)
        return ReleaseAssessment(
            when {
                rejected -> CandidateStatus.REJECTED
                outstanding.isNotEmpty() -> CandidateStatus.NOT_APPROVED
                else -> CandidateStatus.APPROVED
            }, outstanding.toSet()
        )
    }
}
