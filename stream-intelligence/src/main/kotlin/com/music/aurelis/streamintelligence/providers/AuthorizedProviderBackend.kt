// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.providers

import com.music.aurelis.streamintelligence.api.*

/**
 * Host-owned, individually attributable authorized playback boundary.
 * Implementations must not use a mixed resolver or switch routes internally.
 * No credentials, token acquisition, access restriction handling or extraction
 * implementation is supplied by ASI. A backend must be independently approved.
 */
interface AuthorizedProviderBackend {
    val providerId: String
    val version: String
    val serviceId: String
    suspend fun initialize()
    suspend fun resolve(request: AudioRequest): ProviderResult
    suspend fun health(): ProviderHealth
    suspend fun release()
}

/** Does not own the application's existing global resolver or shared client. */
abstract class AuthorizedProviderAdapter internal constructor(
    final override val id: String,
    final override val version: String,
    private val backend: AuthorizedProviderBackend?,
    private val access: AccessPolicy,
) : AudioProvider {
    final override val serviceId = "youtube"
    private var initialized = false
    private var initializationAttempted = false

    init {
        require(backend == null || (
            backend.providerId == id && backend.version == version &&
                backend.serviceId == serviceId
            )) { "Backend does not match the approved adapter identity" }
    }

    final override suspend fun initialize() {
        if (initialized || backend == null) return
        initializationAttempted = true
        backend.initialize()
        initialized = true
    }

    final override suspend fun resolve(request: AudioRequest): ProviderResult {
        if (request.serviceId != serviceId || !access.permits(request, id)) {
            return ProviderResult.Failed(FailureReason.NOT_AUTHORIZED)
        }
        if (backend == null || !initialized) {
            return ProviderResult.Unavailable(FailureReason.RESOURCE_LIMIT)
        }
        return when (val result = backend.resolve(request)) {
            is ProviderResult.Available -> {
                val candidate = result.stream
                if (candidate.serviceId != serviceId || candidate.recordingId != request.recordingId) {
                    ProviderResult.Failed(FailureReason.IDENTITY_MISMATCH)
                } else result
            }
            else -> result
        }
    }

    final override suspend fun health(): ProviderHealth =
        if (backend == null) ProviderHealth.DISABLED
        else if (!initialized) ProviderHealth.UNKNOWN
        else backend.health()

    final override suspend fun release() {
        if (!initializationAttempted) return
        try {
            backend?.release()
        } finally {
            initialized = false
            initializationAttempted = false
        }
    }
}
