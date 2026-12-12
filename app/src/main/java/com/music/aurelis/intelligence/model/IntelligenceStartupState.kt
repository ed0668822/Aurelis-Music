// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Observable, generation-fenced lifecycle for the automatic intelligence startup path. */
internal class IntelligenceStartupState {
    enum class Stage {
        NOT_INSTALLED, VERIFYING, INITIALIZING, WARMING_UP, READY, DEGRADED, FAILED,
        DEFERRED, RETRYING, DISABLED,
    }

    data class Snapshot(
        val generation: Long = 0,
        val stage: Stage = Stage.NOT_INSTALLED,
        val attempt: Int = 0,
        val sessionCreated: Boolean = false,
        val inferenceReady: Boolean = false,
        val failureType: String? = null,
    )

    private val mutable = MutableStateFlow(Snapshot())
    val state = mutable.asStateFlow()

    @Synchronized
    fun begin(enabled: Boolean): Long {
        val generation = mutable.value.generation + 1
        mutable.value = Snapshot(
            generation = generation,
            stage = if (enabled) Stage.VERIFYING else Stage.DISABLED,
        )
        return generation
    }

    @Synchronized
    fun transition(generation: Long, stage: Stage, attempt: Int = mutable.value.attempt) {
        val current = mutable.value
        if (current.generation != generation || current.stage == Stage.DISABLED && stage != Stage.DISABLED) return
        // A session is only evidence that graph creation succeeded. READY is fenced
        // by inferenceReady and can never be reached by a session-created event alone.
        if (stage == Stage.READY && !current.inferenceReady) return
        mutable.value = current.copy(stage = stage, attempt = attempt)
    }

    @Synchronized
    fun sessionCreated(generation: Long) {
        val current = mutable.value
        if (current.generation != generation || current.stage == Stage.DISABLED) return
        mutable.value = current.copy(sessionCreated = true, stage = Stage.WARMING_UP)
    }

    @Synchronized
    fun inferenceSucceeded(generation: Long) {
        val current = mutable.value
        if (current.generation != generation || current.stage == Stage.DISABLED || !current.sessionCreated) return
        mutable.value = current.copy(inferenceReady = true, stage = Stage.READY, failureType = null)
    }

    @Synchronized
    fun failed(generation: Long, error: Throwable) {
        val current = mutable.value
        if (current.generation != generation || current.stage == Stage.DISABLED) return
        mutable.value = current.copy(stage = Stage.FAILED, failureType = error.javaClass.name)
    }

    @Synchronized
    fun cancel(generation: Long) {
        val current = mutable.value
        if (current.generation != generation) return
        // Invalidate callbacks from the cancelled attempt and preserve no stale READY.
        mutable.value = Snapshot(generation = current.generation + 1, stage = Stage.DEFERRED)
    }
}
