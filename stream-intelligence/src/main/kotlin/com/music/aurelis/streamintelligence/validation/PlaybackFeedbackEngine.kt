// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.validation

import com.music.aurelis.streamintelligence.orchestration.HealthKey
import com.music.aurelis.streamintelligence.orchestration.ProviderHealthMemory

/** Explicit one-attempt finalization, so duplicate callbacks cannot train twice. */
class PlaybackFeedbackEngine(private val health: ProviderHealthMemory) {
    class Attempt internal constructor(
        internal val key: HealthKey,
        val validator: AudioValidationEngine,
    ) {
        internal var closed = false
    }

    fun begin(key: HealthKey): Attempt = Attempt(key, AudioValidationEngine())

    fun complete(attempt: Attempt, retryAfterMs: Long? = null): ValidationSnapshot = synchronized(attempt) {
        val snapshot = attempt.validator.snapshot()
        if (!attempt.closed) {
            when (snapshot.state) {
                ValidationState.FINISHED -> health.recordSuccess(attempt.key)
                ValidationState.FAILED -> snapshot.failure?.let { health.recordFailure(attempt.key, it, retryAfterMs) }
                ValidationState.CANCELLED -> health.abandon(attempt.key)
                else -> return@synchronized snapshot
            }
            attempt.closed = true
        }
        snapshot
    }
}
