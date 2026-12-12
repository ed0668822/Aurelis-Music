// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.orchestration

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import com.music.aurelis.streamintelligence.api.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface Resolution {
    /**
     * Candidate returned by a provider. Not playback success unless [verifiedPlayable] is true;
     * only phase C validation or [CandidateVerifier] may confirm playable audio.
     */
    data class Candidate(
        val providerId: String,
        val stream: AuthorizedAudioStream,
        val verifiedPlayable: Boolean = false,
    ) : Resolution
    data class Failed(val reason: FailureReason, val retryAfterMs: Long? = null) : Resolution
    data object Cancelled : Resolution
}

data class AttemptEvent(
    val providerId: String,
    val elapsedMs: Long,
    val failure: FailureReason?,
    val observedBitrateKbps: Int? = null,
    val verifiedPlayable: Boolean = false,
)

fun interface AttemptObserver {
    fun onAttempt(event: AttemptEvent)
}

/** Conventional routing only. No network implementation, ONNX, telemetry or app wiring. */
/** Can reorder only the candidates already admitted by the registry and access policy. */
fun interface ProviderPreference {
    suspend fun order(authorizedIds: List<String>): List<String>
}

/** Trusted host must validate authorization, recording identity and playable audio; score is normalized quality. */
fun interface CandidateVerifier {
    suspend fun verify(request: AudioRequest, providerId: String, stream: AuthorizedAudioStream): Double?
}

class StreamOrchestrator(
    private val registry: ProviderRegistry,
    private val budget: RequestBudget = RequestBudget(),
    private val accessPolicy: AccessPolicy = AccessPolicy.DENY_ALL,
    private val observer: AttemptObserver = AttemptObserver {},
    private val monotonicMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val preference: ProviderPreference? = null,
    private val verifier: CandidateVerifier? = null,
    private val healthMemory: ProviderHealthMemory? = null,
    private val networkProfile: () -> String = { "default" },
) {
    private val permits = Semaphore(budget.maxConcurrentRequests)

    private val inFlight = mutableMapOf<AudioRequest, CompletableDeferred<Resolution>>()

    suspend fun resolve(
        request: AudioRequest,
        preferredProviderId: String? = request.preferredProviderId,
    ): Resolution =
        withTimeoutOrNull(budget.totalTimeoutMs) {
            val effectiveRequest = if (preferredProviderId != null && request.preferredProviderId == null) {
                request.copy(preferredProviderId = preferredProviderId)
            } else {
                request
            }
            val owned = CompletableDeferred<Resolution>()
            val flight = synchronized(inFlight) { inFlight.getOrPut(effectiveRequest) { owned } }
            if (flight !== owned) {
                val result = flight.await()
                return@withTimeoutOrNull if (result is Resolution.Candidate && !permitted(effectiveRequest, result.providerId))
                    Resolution.Failed(FailureReason.NOT_AUTHORIZED) else result
            }
            try {
                val result = if (budget.parallelProviders) {
                    if (verifier == null) Resolution.Failed(FailureReason.NOT_AUTHORIZED)
                    else resolveConcurrent(effectiveRequest, verifier, preferredProviderId)
                } else permits.withPermit { resolveSequentially(effectiveRequest, preferredProviderId) }
                result.also { owned.complete(it) }
            } finally {
                owned.complete(Resolution.Cancelled)
                synchronized(inFlight) { inFlight.remove(effectiveRequest) }
            }
        } ?: Resolution.Failed(FailureReason.TIMEOUT)

    private fun permitted(request: AudioRequest, id: String): Boolean =
        try {
            accessPolicy.permits(request, id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }

    private fun healthKey(entry: ProviderRegistry.Entry): HealthKey =
        HealthKey(
            serviceId = entry.serviceId,
            providerId = entry.id,
            version = entry.version,
            networkProfile = networkProfile(),
        )

    private suspend fun orderedEligible(
        request: AudioRequest,
        preferredProviderId: String?,
    ): List<ProviderRegistry.Entry> {
        val conventional = registry.eligible(request.serviceId).filter { permitted(request, it.id) }
        val requestedOrder = try {
            // A slow or failed model must leave time for conventional resolution.
            if (preference == null || conventional.size < 2) null else
                withTimeoutOrNull(minOf(100L, budget.totalTimeoutMs / 4).coerceAtLeast(1L)) {
                    preference.order(conventional.map { it.id })
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
        val byId = conventional.associateBy { it.id }
        val ordered = if (requestedOrder != null && requestedOrder.size == byId.size &&
            requestedOrder.toSet() == byId.keys
        ) requestedOrder.map(byId::getValue) else conventional
        val requestedPref = preferredProviderId?.takeIf { it in byId }
        return if (requestedPref != null) {
            listOf(byId.getValue(requestedPref)) + ordered.filterNot { it.id == requestedPref }
        } else {
            ordered
        }
    }

    private suspend fun resolveSequentially(
        request: AudioRequest,
        preferredProviderId: String? = request.preferredProviderId,
    ): Resolution {
        var last = Resolution.Failed(FailureReason.NOT_AUTHORIZED)
        var attempts = 0
        val eligible = orderedEligible(request, preferredProviderId)
        for (entry in eligible) {
            if (attempts >= budget.maxAttempts) break
            if (!permitted(request, entry.id)) continue
            val key = healthKey(entry)
            if (healthMemory != null && !healthMemory.tryAcquire(key)) {
                if (attempts == 0) last = Resolution.Failed(FailureReason.RESOURCE_LIMIT)
                continue
            }
            attempts++
            val started = monotonicMs()
            var attributable = false
            val result = try {
                withTimeoutOrNull(budget.attemptTimeoutMs) {
                    entry.lifecycleLock.withLock { execute(entry, request) }
                } ?: ProviderResult.Failed(FailureReason.TIMEOUT)
            } catch (e: CancellationException) {
                if (!attributable) healthMemory?.abandon(key)
                throw e
            } catch (_: Exception) {
                ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
            } catch (_: LinkageError) {
                ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
            }
            attributable = true
            val checked = when (result) {
                is ProviderResult.Available -> when {
                    !permitted(request, entry.id) -> ProviderResult.Failed(FailureReason.NOT_AUTHORIZED)
                    result.stream.recordingId != request.recordingId ||
                        result.stream.serviceId != request.serviceId -> ProviderResult.Failed(FailureReason.IDENTITY_MISMATCH)
                    else -> result
                }
                else -> result
            }
            val failure = when (checked) {
                is ProviderResult.Failed -> checked.reason
                is ProviderResult.Unavailable -> checked.reason
                else -> null
            }
            val observedBitrateKbps = (checked as? ProviderResult.Available)?.stream?.bitrateKbps
            // Observer gets no content IDs, locator or exception details.
            try {
                observer.onAttempt(
                    AttemptEvent(
                        providerId = entry.id,
                        elapsedMs = (monotonicMs() - started).coerceAtLeast(0),
                        failure = failure,
                        observedBitrateKbps = observedBitrateKbps,
                        verifiedPlayable = false,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Diagnostics cannot change routing decisions.
            } catch (_: LinkageError) {
                // Optional diagnostics may fail to load; keep the conventional decision.
            }
            when (checked) {
                is ProviderResult.Available -> return if (permitted(request, entry.id))
                    Resolution.Candidate(entry.id, checked.stream, verifiedPlayable = false)
                else Resolution.Failed(FailureReason.NOT_AUTHORIZED)
                ProviderResult.Cancelled -> {
                    healthMemory?.abandon(key)
                    return Resolution.Cancelled
                }
                is ProviderResult.Failed -> {
                    last = Resolution.Failed(checked.reason, checked.retryAfterMs)
                    if (!checked.reason.permitsFallback || checked.retryAfterMs != null) return last
                }
                is ProviderResult.Unavailable -> {
                    last = Resolution.Failed(checked.reason)
                    if (!checked.reason.permitsFallback) return last
                }
            }
        }
        return last
    }

    private data class RaceResult(val resolution: Resolution, val quality: Double = 0.0)

    /** Race only independently admitted providers. The host verifier is mandatory.
     * Supports immediate parallel racing (`hedgeDelayMs == 0`) and hedged racing
     * (`hedgeDelayMs > 0`), where backup providers start only if the primary fails
     * or does not respond within [RequestBudget.hedgeDelayMs].
     * A bounded quality window avoids waiting for slow candidates. No denied access
     * or rate-limit outcome triggers additional attempts.
     */
    private suspend fun resolveConcurrent(
        request: AudioRequest,
        verify: CandidateVerifier,
        preferredProviderId: String? = request.preferredProviderId,
    ): Resolution = coroutineScope {
        val eligible = orderedEligible(request, preferredProviderId).take(budget.maxAttempts)
        if (eligible.isEmpty()) return@coroutineScope Resolution.Failed(FailureReason.NOT_AUTHORIZED)
        val results = Channel<RaceResult>(eligible.size)
        val jobs = mutableListOf<Job>()
        var nextIndex = 0
        var activeCount = 0
        var skippedByHealth = false

        fun launchEntry(entry: ProviderRegistry.Entry): Boolean {
            val key = healthKey(entry)
            if (healthMemory != null && !healthMemory.tryAcquire(key)) {
                skippedByHealth = true
                return false
            }
            activeCount++
            jobs += launch {
                val start = monotonicMs()
                var attributable = false
                val result = try {
                    withTimeoutOrNull(budget.attemptTimeoutMs) {
                        permits.withPermit {
                            val raw = entry.lifecycleLock.withLock { execute(entry, request) }
                            when (raw) {
                                is ProviderResult.Available -> {
                                    val stream = raw.stream
                                    when {
                                        !permitted(request, entry.id) -> RaceResult(Resolution.Failed(FailureReason.NOT_AUTHORIZED))
                                        stream.serviceId != request.serviceId || stream.recordingId != request.recordingId ->
                                            RaceResult(Resolution.Failed(FailureReason.IDENTITY_MISMATCH))
                                        else -> {
                                            val quality = verify.verify(request, entry.id, stream)
                                            if (quality == null || !quality.isFinite() || quality !in 0.0..1.0)
                                                RaceResult(Resolution.Failed(FailureReason.INCOMPATIBLE_FORMAT))
                                            else RaceResult(
                                                Resolution.Candidate(entry.id, stream, verifiedPlayable = true),
                                                quality,
                                            )
                                        }
                                    }
                                }
                                is ProviderResult.Failed -> RaceResult(Resolution.Failed(raw.reason, raw.retryAfterMs))
                                is ProviderResult.Unavailable -> RaceResult(Resolution.Failed(raw.reason))
                                ProviderResult.Cancelled -> RaceResult(Resolution.Cancelled)
                            }
                        }
                    } ?: RaceResult(Resolution.Failed(FailureReason.TIMEOUT))
                } catch (e: CancellationException) {
                    if (!attributable) healthMemory?.abandon(key)
                    throw e
                } catch (_: Exception) {
                    RaceResult(Resolution.Failed(FailureReason.INTERNAL_ERROR))
                } catch (_: LinkageError) {
                    RaceResult(Resolution.Failed(FailureReason.INTERNAL_ERROR))
                }
                attributable = true
                if (result.resolution === Resolution.Cancelled) {
                    healthMemory?.abandon(key)
                }
                try {
                    val candidate = result.resolution as? Resolution.Candidate
                    observer.onAttempt(
                        AttemptEvent(
                            providerId = entry.id,
                            elapsedMs = (monotonicMs() - start).coerceAtLeast(0),
                            failure = (result.resolution as? Resolution.Failed)?.reason,
                            observedBitrateKbps = candidate?.stream?.bitrateKbps,
                            verifiedPlayable = candidate?.verifiedPlayable == true,
                        ),
                    )
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { } catch (_: LinkageError) { }
                results.send(result)
            }
            return true
        }

        fun launchNextAvailable(): Boolean {
            while (nextIndex < eligible.size) {
                if (launchEntry(eligible[nextIndex++])) return true
            }
            return false
        }

        if (budget.hedgeDelayMs == 0L) {
            while (nextIndex < eligible.size) {
                launchEntry(eligible[nextIndex++])
            }
        } else {
            launchNextAvailable()
        }

        if (activeCount == 0) {
            return@coroutineScope Resolution.Failed(
                if (skippedByHealth) FailureReason.RESOURCE_LIMIT else FailureReason.NOT_AUTHORIZED,
            )
        }

        var best: RaceResult? = null
        var last: Resolution = Resolution.Failed(FailureReason.EMPTY_RESPONSE)
        var qualityDeadline = 0L
        try {
            while (activeCount > 0) {
                val next: RaceResult? = when {
                    best != null -> {
                        val left = qualityDeadline - monotonicMs()
                        if (left <= 0) break
                        withTimeoutOrNull(left) { results.receive() } ?: break
                    }
                    budget.hedgeDelayMs > 0L && nextIndex < eligible.size -> {
                        val received = withTimeoutOrNull(budget.hedgeDelayMs) { results.receive() }
                        if (received == null) {
                            launchNextAvailable()
                            continue
                        }
                        received
                    }
                    else -> results.receive()
                }
                if (next == null) break
                activeCount--
                when (val outcome = next.resolution) {
                    is Resolution.Failed -> {
                        last = outcome
                        if (!outcome.reason.permitsFallback || outcome.retryAfterMs != null)
                            return@coroutineScope outcome
                        if (best == null && budget.hedgeDelayMs > 0L && nextIndex < eligible.size) {
                            launchNextAvailable()
                        }
                    }
                    is Resolution.Candidate -> {
                        if (best == null) qualityDeadline = monotonicMs() + budget.qualityWindowMs
                        if (next.quality > (best?.quality ?: -1.0)) best = next
                        if (next.quality == 1.0 || budget.qualityWindowMs == 0L) break
                    }
                    Resolution.Cancelled -> Unit
                }
            }
            val winner = best?.resolution as? Resolution.Candidate
            if (winner == null) last
            else if (permitted(request, winner.providerId)) winner
            else Resolution.Failed(FailureReason.NOT_AUTHORIZED)
        } finally {
            jobs.forEach { it.cancel() }
            results.cancel()
        }
    }

    private suspend fun execute(entry: ProviderRegistry.Entry, request: AudioRequest): ProviderResult {
        if (entry.quarantined) return ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
        // Recheck permission after waiting for exclusive provider access.
        if (!permitted(request, entry.id)) {
            return ProviderResult.Failed(FailureReason.NOT_AUTHORIZED)
        }
        // Phase B deliberately initializes per attempt; later adapters may reuse
        // a managed runtime behind their lifecycle methods.
        var clean = false
        val result = try {
            entry.provider.initialize()
            when (entry.provider.health()) {
                ProviderHealth.DISABLED, ProviderHealth.SUSPENDED ->
                    ProviderResult.Failed(FailureReason.RESOURCE_LIMIT)
                else -> entry.provider.resolve(request)
            }
        } finally {
            clean = withContext(NonCancellable) {
                try {
                    withTimeoutOrNull(budget.cleanupTimeoutMs) {
                        entry.provider.release()
                        true
                    } ?: false
                } catch (_: Exception) {
                    false
                } catch (_: LinkageError) {
                    false
                }
            }
            // Quarantine a provider that cannot establish a clean lifecycle.
            if (!clean) entry.quarantined = true
        }
        return if (clean) result else ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
    }
}
