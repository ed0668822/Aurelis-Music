// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.streamintelligence.api.AccessPolicy
import com.music.aurelis.streamintelligence.api.AudioRequest
import com.music.aurelis.streamintelligence.api.AuthorizedAudioStream
import com.music.aurelis.streamintelligence.api.FailureReason
import com.music.aurelis.streamintelligence.api.ProviderHealth
import com.music.aurelis.streamintelligence.api.ProviderResult
import com.music.aurelis.streamintelligence.orchestration.CandidateVerifier
import com.music.aurelis.streamintelligence.orchestration.HealthKey
import com.music.aurelis.streamintelligence.orchestration.HealthSnapshot
import com.music.aurelis.streamintelligence.orchestration.OperationalState
import com.music.aurelis.streamintelligence.orchestration.ProviderHealthMemory
import com.music.aurelis.streamintelligence.orchestration.ProviderPreference
import com.music.aurelis.streamintelligence.orchestration.ProviderRegistry
import com.music.aurelis.streamintelligence.orchestration.RequestBudget
import com.music.aurelis.streamintelligence.orchestration.Resolution
import com.music.aurelis.streamintelligence.orchestration.StreamOrchestrator
import com.music.aurelis.streamintelligence.providers.AuthorizedProviderBackend
import com.music.aurelis.streamintelligence.providers.InnerTubeXAdapter
import com.music.aurelis.streamintelligence.providers.NewPipeAdapter
import com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
import com.music.aurelis.streamintelligence.validation.FailureCode
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred

/**
 * Explicit authorized provider policy for Aurelis AUI 2.0.
 *
 * Replaces `AccessPolicy.DENY_ALL` ONLY for the two verified, real providers:
 * `innertubex` (0.7.0) and `newpipe` (0.26.3). Every other unapproved candidate remains denied.
 */
internal object AuthorizedMusicProviderPolicy : AccessPolicy {
    val AUTHORIZED_IDS: Set<String> = setOf(InnerTubeXAdapter.ID, NewPipeAdapter.ID)

    override fun permits(request: AudioRequest, providerId: String): Boolean =
        request.serviceId == "youtube" && providerId in AUTHORIZED_IDS
}

internal data class ProviderResolutionOutcome(
    val resolution: Resolution,
    val selectedProviderId: String?,
    val failoverOccurred: Boolean,
    val deduplicated: Boolean,
    val elapsedMs: Long,
    /** True only when phase-C/verifier checks confirmed playable audio, never from raw candidate resolution alone. */
    val audioConfirmed: Boolean = false,
)

/**
 * Phase 5: Provider Intelligence Manager.
 *
 * Wraps `InnerTubeX` and `NewPipeExtractor` behind [StreamOrchestrator], [ProviderHealthMemory],
 * [RequestBudget], and [PlaybackRouteIntelligence]:
 * - Explicit authorization policy for real `innertubex` and `newpipe` only.
 * - Smart provider ordering using aggregate health, EWMA latency, and requested quality tier.
 * - In-flight request deduplication by composite `(videoId, qualityTier, preferredProvider)` key.
 * - Automatic failover `InnerTubeX <-> NewPipe` when distinct backends are configured,
 *   reporting strictly aggregate non-PII telemetry to [ProviderHealthMemory] and [PlaybackRouteIntelligence].
 */
internal class ProviderIntelligenceManager(
    innerTubeXBackend: AuthorizedProviderBackend,
    newPipeBackend: AuthorizedProviderBackend? = null,
    private val healthMemory: ProviderHealthMemory = ProviderHealthMemory(),
    private val budget: RequestBudget = RequestBudget(
        maxConcurrentRequests = 3,
        maxAttempts = if (newPipeBackend != null) 2 else 1,
        attemptTimeoutMs = 4_500L,
        totalTimeoutMs = 9_500L,
    ),
    private val networkProfileProvider: () -> String = { "default" },
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val recordRouteOutcome: (String, Long, Boolean, Int?) -> Unit = { key, ms, ok, kbps ->
        PlaybackRouteIntelligence.record(key, ms, ok, kbps ?: 0)
    },
    private val scoreRoute: (String) -> Double = { key -> PlaybackRouteIntelligence.score(key) },
    private val verifier: CandidateVerifier? = null,
) {
    private data class DeduplicationKey(
        val videoId: String,
        val qualityTier: QualityTier,
        val preferredProvider: ProviderId?,
    )

    private val innerTubeXAdapter = InnerTubeXAdapter(
        backend = innerTubeXBackend,
        access = AuthorizedMusicProviderPolicy,
    )
    private val newPipeAdapter = newPipeBackend?.let { backend ->
        NewPipeAdapter(
            backend = backend,
            access = AuthorizedMusicProviderPolicy,
        )
    }

    private val registeredProviderIds: List<String> = buildList {
        add(InnerTubeXAdapter.ID)
        if (newPipeAdapter != null) add(NewPipeAdapter.ID)
    }

    private val registry = ProviderRegistry(
        buildList {
            add(
                ProviderRegistry.Registration(
                    provider = innerTubeXAdapter,
                    priority = 0,
                    enabled = true,
                ),
            )
            newPipeAdapter?.let { adapter ->
                add(
                    ProviderRegistry.Registration(
                        provider = adapter,
                        priority = 1,
                        enabled = true,
                    ),
                )
            }
        },
    )

    private val inFlightRequests = ConcurrentHashMap<DeduplicationKey, CompletableDeferred<ProviderResolutionOutcome>>()

    private val orchestrator = StreamOrchestrator(
        registry = registry,
        budget = budget,
        accessPolicy = AuthorizedMusicProviderPolicy,
        observer = { event ->
            val key = healthKeyFor(event.providerId)
            val failure = event.failure
            if (failure == null) {
                healthMemory.recordSuccess(key)
                // Only record real observed bitrate (null -> 0 so EWMA is not polluted with a synthetic value).
                recordRouteOutcome(
                    event.providerId,
                    event.elapsedMs.coerceAtLeast(1L),
                    true,
                    event.observedBitrateKbps,
                )
            } else {
                healthMemory.recordFailure(key, mapFailureToCode(failure))
                recordRouteOutcome(event.providerId, event.elapsedMs.coerceAtLeast(1L), false, null)
            }
        },
        monotonicMs = clockMs,
        preference = ProviderPreference { authorizedIds -> orderProvidersByHealth(authorizedIds) },
        verifier = verifier,
        healthMemory = healthMemory,
        networkProfile = networkProfileProvider,
    )

    fun orderProvidersByHealth(authorizedIds: List<String>): List<String> {
        val allowed = authorizedIds.filter { it in AuthorizedMusicProviderPolicy.AUTHORIZED_IDS }
        if (allowed.size < 2) return allowed
        return allowed.sortedByDescending { id ->
            val health = healthMemory.snapshot(healthKeyFor(id))
            val healthPenalty = when (health.state) {
                OperationalState.HEALTHY, OperationalState.INITIALIZING -> 0.0
                OperationalState.DEGRADED -> -0.25
                OperationalState.RECOVERING -> -0.40
                OperationalState.SUSPENDED, OperationalState.DISABLED -> -0.90
            }
            val baseScore = scoreRoute(id)
            val primaryTieBreak = if (id == InnerTubeXAdapter.ID) 0.01 else 0.0
            baseScore + healthPenalty + primaryTieBreak
        }
    }

    /**
     * Resolves a track's audio stream candidate with in-flight deduplication by
     * `(videoId, qualityTier, preferredProvider)` and automatic failover between
     * registered providers. Returning [Resolution.Candidate] does not itself confirm
     * playback; call [reportPlaybackConfirmed] or [reportExternalFailure] once phase-C
     * playback validation completes.
     */
    suspend fun resolve(
        videoId: String,
        qualityTier: QualityTier = QualityTier.HIGH,
        preferredProvider: ProviderId? = null,
    ): ProviderResolutionOutcome {
        require(videoId.isNotBlank()) { "videoId must not be blank" }
        val started = clockMs()
        val dedupKey = DeduplicationKey(
            videoId = videoId,
            qualityTier = qualityTier,
            preferredProvider = preferredProvider,
        )
        val ownDeferred = CompletableDeferred<ProviderResolutionOutcome>()
        val existing = inFlightRequests.putIfAbsent(dedupKey, ownDeferred)
        if (existing != null) {
            val shared = existing.await()
            return shared.copy(deduplicated = true)
        }

        val requestedPref = preferredProvider?.wire?.takeIf { it in registeredProviderIds }
        val baseOrder = orderProvidersByHealth(registeredProviderIds)
        val initialOrder = if (requestedPref != null && requestedPref in baseOrder) {
            listOf(requestedPref) + baseOrder.filterNot { it == requestedPref }
        } else {
            baseOrder
        }
        val firstChoice = initialOrder.firstOrNull()

        return try {
            val request = AudioRequest(
                serviceId = "youtube",
                recordingId = videoId,
                qualityTier = qualityTier.name,
                preferredProviderId = requestedPref,
            )
            val resolution = orchestrator.resolve(request, preferredProviderId = requestedPref)
            val elapsed = (clockMs() - started).coerceAtLeast(1L)
            val candidate = resolution as? Resolution.Candidate
            val selectedId = candidate?.providerId
            val outcome = ProviderResolutionOutcome(
                resolution = resolution,
                selectedProviderId = selectedId,
                failoverOccurred = selectedId != null && firstChoice != null && selectedId != firstChoice,
                deduplicated = false,
                elapsedMs = elapsed,
                audioConfirmed = candidate?.verifiedPlayable == true,
            )
            ownDeferred.complete(outcome)
            outcome
        } catch (error: Throwable) {
            val elapsed = (clockMs() - started).coerceAtLeast(1L)
            val failed = ProviderResolutionOutcome(
                resolution = Resolution.Failed(FailureReason.INTERNAL_ERROR),
                selectedProviderId = null,
                failoverOccurred = false,
                deduplicated = false,
                elapsedMs = elapsed,
                audioConfirmed = false,
            )
            ownDeferred.complete(failed)
            throw error
        } finally {
            inFlightRequests.remove(dedupKey, ownDeferred)
        }
    }

    /**
     * Phase-C confirmation hook: records that a previously resolved candidate actually
     * produced playable audio, along with its real observed bitrate when known.
     */
    fun reportPlaybackConfirmed(
        providerId: String,
        elapsedMs: Long,
        observedBitrateKbps: Int? = null,
    ) {
        if (providerId !in AuthorizedMusicProviderPolicy.AUTHORIZED_IDS) return
        healthMemory.recordSuccess(healthKeyFor(providerId))
        recordRouteOutcome(
            providerId,
            elapsedMs.coerceAtLeast(1L),
            true,
            observedBitrateKbps?.takeIf { it > 0 },
        )
    }

    /** Records an external HTTP/playback failure (e.g. HTTP 403 or dead stream) without PII. */
    fun reportExternalFailure(providerId: String, httpOrFailureCode: Int, elapsedMs: Long = 100L) {
        if (providerId !in AuthorizedMusicProviderPolicy.AUTHORIZED_IDS) return
        val failureCode = when (httpOrFailureCode) {
            403 -> FailureCode.E008
            429 -> FailureCode.E005
            408, 504 -> FailureCode.E002
            else -> FailureCode.E001
        }
        healthMemory.recordFailure(healthKeyFor(providerId), failureCode)
        recordRouteOutcome(providerId, elapsedMs.coerceAtLeast(1L), false, null)
    }

    fun healthSnapshot(providerId: String): HealthSnapshot =
        healthMemory.snapshot(healthKeyFor(providerId))

    fun authorizedProviderIds(): Set<String> = AuthorizedMusicProviderPolicy.AUTHORIZED_IDS

    private fun healthKeyFor(providerId: String): HealthKey {
        val version = if (providerId == InnerTubeXAdapter.ID) InnerTubeXAdapter.VERSION else NewPipeAdapter.VERSION
        return HealthKey(
            serviceId = "youtube",
            providerId = providerId,
            version = version,
            networkProfile = networkProfileProvider(),
        )
    }

    private fun mapFailureToCode(reason: FailureReason): FailureCode = when (reason) {
        FailureReason.TIMEOUT -> FailureCode.E007
        FailureReason.TRANSIENT_NETWORK,
        FailureReason.TRANSIENT_SERVER,
        FailureReason.EMPTY_RESPONSE,
        FailureReason.RESOURCE_LIMIT,
        FailureReason.INTERNAL_ERROR -> FailureCode.E002
        FailureReason.NO_CONNECTION -> FailureCode.E006
        FailureReason.RATE_LIMITED -> FailureCode.E005
        FailureReason.ACCESS_DENIED,
        FailureReason.AUTHENTICATION_REQUIRED,
        FailureReason.RESTRICTED_CONTENT,
        FailureReason.NOT_AUTHORIZED -> FailureCode.E003
        FailureReason.RECORDING_UNAVAILABLE -> FailureCode.E001
        FailureReason.INCOMPATIBLE_FORMAT,
        FailureReason.IDENTITY_MISMATCH -> FailureCode.E008
    }
}

/**
 * Simple adapter helper for wiring a host-owned resolver lambda (such as [StreamResolver])
 * into [ProviderIntelligenceManager] without leaking credentials or track PII.
 */
internal class LambdaAuthorizedProviderBackend(
    override val providerId: String,
    override val version: String,
    private val resolver: suspend (AudioRequest) -> ProviderResult,
    private val healthCheck: suspend () -> ProviderHealth = { ProviderHealth.HEALTHY },
) : AuthorizedProviderBackend {
    override val serviceId: String = "youtube"
    override suspend fun initialize() = Unit
    override suspend fun resolve(request: AudioRequest): ProviderResult = resolver(request)
    override suspend fun health(): ProviderHealth = healthCheck()
    override suspend fun release() = Unit
}
