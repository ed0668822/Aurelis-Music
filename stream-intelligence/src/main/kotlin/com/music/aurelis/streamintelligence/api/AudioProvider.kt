// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.api

/** No credentials, core-model objects, or writable model paths cross this boundary. */
data class AudioRequest(
    val serviceId: String,
    val recordingId: String,
    val qualityTier: String? = null,
    val preferredProviderId: String? = null,
) {
    init {
        require(serviceId.isNotBlank())
        require(recordingId.isNotBlank())
        require(qualityTier == null || qualityTier.isNotBlank())
        require(preferredProviderId == null || preferredProviderId.isNotBlank())
    }
    // Avoid exposing content identifiers in diagnostic output.
    override fun toString() = "AudioRequest(redacted)"
}

/** Candidate only; a provider cannot certify authorization, identity or actual playback. */
class AuthorizedAudioStream(
    val serviceId: String,
    val recordingId: String,
    val locator: String,
    val bitrateKbps: Int? = null,
) {
    init {
        require(serviceId.isNotBlank() && recordingId.isNotBlank() && locator.isNotBlank())
        require(bitrateKbps == null || bitrateKbps > 0)
    }
    override fun toString() = "AuthorizedAudioStream(unvalidated, redacted)"
}

/** Coarse phase-B categories; phase C will classify detailed playback errors. */
enum class FailureReason(val permitsFallback: Boolean) {
    TRANSIENT_NETWORK(true),
    TRANSIENT_SERVER(true),
    TIMEOUT(true),
    EMPTY_RESPONSE(true),
    INCOMPATIBLE_FORMAT(true),
    ACCESS_DENIED(false),
    AUTHENTICATION_REQUIRED(false),
    RESTRICTED_CONTENT(false),
    RATE_LIMITED(false),
    NO_CONNECTION(false),
    RECORDING_UNAVAILABLE(false),
    IDENTITY_MISMATCH(false),
    RESOURCE_LIMIT(false),
    INTERNAL_ERROR(false),
    NOT_AUTHORIZED(false),
}

sealed interface ProviderResult {
    data class Available(val stream: AuthorizedAudioStream) : ProviderResult
    data class Failed(val reason: FailureReason, val retryAfterMs: Long? = null) : ProviderResult {
        init { require(retryAfterMs == null || retryAfterMs >= 0) }
    }
    data class Unavailable(val reason: FailureReason) : ProviderResult
    data object Cancelled : ProviderResult
}

enum class ProviderHealth { UNKNOWN, HEALTHY, DEGRADED, SUSPENDED, DISABLED }

interface AudioProvider {
    val id: String
    val version: String
    val serviceId: String

    /** Lifecycle methods and resolve must be cooperative, cancellable and safe to serialize. */
    suspend fun initialize()
    suspend fun resolve(request: AudioRequest): ProviderResult
    suspend fun health(): ProviderHealth
    /** Idempotent, also after partial initialization. Candidate must remain independently usable. */
    suspend fun release()
}

/** Implementations must establish permission outside ASI; default is deny. */
fun interface AccessPolicy {
    fun permits(request: AudioRequest, providerId: String): Boolean

    companion object {
        val DENY_ALL = AccessPolicy { _, _ -> false }
    }
}
