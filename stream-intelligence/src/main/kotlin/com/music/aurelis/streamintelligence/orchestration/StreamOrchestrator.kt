// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.orchestration

import com.music.aurelis.streamintelligence.api.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface Resolution {
    /** Not playback success. Only phase C validation may confirm audio. */
    data class Candidate(val providerId: String, val stream: AuthorizedAudioStream) : Resolution
    data class Failed(val reason: FailureReason, val retryAfterMs: Long? = null) : Resolution
    data object Cancelled : Resolution
}

data class AttemptEvent(val providerId: String, val elapsedMs: Long, val failure: FailureReason?)

fun interface AttemptObserver {
    fun onAttempt(event: AttemptEvent)
}

/** Conventional routing only. No network implementation, ONNX, telemetry or app wiring. */
class StreamOrchestrator(
    private val registry: ProviderRegistry,
    private val budget: RequestBudget = RequestBudget(),
    private val accessPolicy: AccessPolicy = AccessPolicy.DENY_ALL,
    private val observer: AttemptObserver = AttemptObserver {},
    private val monotonicMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val permits = Semaphore(budget.maxConcurrentRequests)

    suspend fun resolve(request: AudioRequest): Resolution =
        withTimeoutOrNull(budget.totalTimeoutMs) {
            permits.withPermit { resolveSequentially(request) }
        } ?: Resolution.Failed(FailureReason.TIMEOUT)

    private suspend fun resolveSequentially(request: AudioRequest): Resolution {
        var last = Resolution.Failed(FailureReason.NOT_AUTHORIZED)
        var attempts = 0
        for (entry in registry.eligible(request.serviceId)) {
            if (attempts >= budget.maxAttempts) break
            val allowed = try {
                accessPolicy.permits(request, entry.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!allowed) continue
            attempts++
            val started = monotonicMs()
            val result = try {
                withTimeoutOrNull(budget.attemptTimeoutMs) {
                    entry.lifecycleLock.withLock { execute(entry, request) }
                } ?: ProviderResult.Failed(FailureReason.TIMEOUT)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
            } catch (_: LinkageError) {
                ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
            }
            val checked = when (result) {
                is ProviderResult.Available -> if (
                    result.stream.recordingId == request.recordingId &&
                    result.stream.serviceId == request.serviceId
                ) result else ProviderResult.Failed(FailureReason.IDENTITY_MISMATCH)
                else -> result
            }
            val failure = when (checked) {
                is ProviderResult.Failed -> checked.reason
                is ProviderResult.Unavailable -> checked.reason
                else -> null
            }
            // Observer gets no content IDs, locator or exception details.
            try {
                observer.onAttempt(AttemptEvent(entry.id, (monotonicMs() - started).coerceAtLeast(0), failure))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Diagnostics cannot change routing decisions.
            }
            when (checked) {
                is ProviderResult.Available -> return Resolution.Candidate(entry.id, checked.stream)
                ProviderResult.Cancelled -> return Resolution.Cancelled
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

    private suspend fun execute(entry: ProviderRegistry.Entry, request: AudioRequest): ProviderResult {
        if (entry.quarantined) return ProviderResult.Failed(FailureReason.INTERNAL_ERROR)
        // Recheck permission after waiting for exclusive provider access.
        if (!accessPolicy.permits(request, entry.id)) {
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
