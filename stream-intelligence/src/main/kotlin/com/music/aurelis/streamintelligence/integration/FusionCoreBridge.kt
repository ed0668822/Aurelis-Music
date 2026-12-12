// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.integration

/** Only transient opaque request tokens and typed status; no central session or weights. */
enum class StreamAvailability { UNKNOWN, PREPARING, VALIDATED_READY, UNAVAILABLE }
data class StreamStatus(val requestToken: Long, val availability: StreamAvailability)
enum class PlaybackStrategy { CONVENTIONAL, PREPARED_TRANSITION }

class FusionCoreBridge {
    private var activeToken: Long? = null
    private var status: StreamStatus? = null
    private var enabled = false

    @Synchronized fun configure(asiEnabled: Boolean, validatedRuntime: Boolean) {
        enabled = asiEnabled && validatedRuntime
        activeToken = null
        status = null
    }
    @Synchronized fun begin(requestToken: Long) {
        activeToken = if (enabled) requestToken else null
        status = null
    }
    @Synchronized fun publish(event: StreamStatus): Boolean {
        if (!enabled || activeToken != event.requestToken) return false
        status = event
        return true
    }
    @Synchronized fun availability(requestToken: Long): StreamAvailability =
        if (enabled && activeToken == requestToken) status?.availability ?: StreamAvailability.UNKNOWN
        else StreamAvailability.UNKNOWN
}

class AutoMixBridge(private val bridge: FusionCoreBridge) {
    /** Preserve normal playback when disabled or the next stream is unconfirmed. */
    fun strategy(requestToken: Long): PlaybackStrategy =
        if (bridge.availability(requestToken) == StreamAvailability.VALIDATED_READY)
            PlaybackStrategy.PREPARED_TRANSITION else PlaybackStrategy.CONVENTIONAL
}

class AutoPlayBridge(private val bridge: FusionCoreBridge) {
    /** Advisory only; never changes musical ordering, queue or preferences. */
    fun availability(requestToken: Long): StreamAvailability = bridge.availability(requestToken)

    fun preloadAllowed(authorized: Boolean, resourcesPermit: Boolean, enabled: Boolean): Boolean =
        enabled && authorized && resourcesPermit
}
