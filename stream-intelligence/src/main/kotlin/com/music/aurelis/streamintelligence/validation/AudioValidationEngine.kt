// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.validation

/** Evidence must come from trusted authorization, identity and playback components. */
enum class Evidence { RESPONSE, AUTHORIZATION, AUDIO_TRACK, IDENTITY, MEDIA_BYTES, CONTAINER, DECODER }
enum class ValidationState { PENDING, AUDIO_CONFIRMED, STABLE, FINISHED, FAILED, CANCELLED }
data class ValidationSnapshot(
    val state: ValidationState,
    val evidence: Set<Evidence>,
    val failure: FailureCode?,
    val stableMs: Long,
    val firstConfirmedAtMs: Long? = null,
)

/** One instance per playback attempt; never share between tracks or player generations. */
class AudioValidationEngine(
    private val stableTargetMs: Long = 10_000,
    private val maxSampleGapMs: Long = 2_000,
) {
    init { require(stableTargetMs > 0 && maxSampleGapMs > 0) }
    private val evidence = mutableSetOf<Evidence>()
    private var advancing = false
    private var confirmed = false
    private var firstConfirmedAtMs: Long? = null
    private var stableMs = 0L
    private var stable = false
    private var longestStableMs = 0L
    private var lastTime: Long? = null
    private var lastPosition: Long? = null
    private var terminal: ValidationState? = null
    private var failure: FailureCode? = null

    @Synchronized fun record(value: Evidence) {
        if (terminal == null) evidence.add(value)
    }

    @Synchronized fun audioPositionAdvancing() {
        if (terminal == null) advancing = true
    }

    /** STATE_READY alone is not evidence. Samples must be actual playing position. */
    @Synchronized fun sample(timeMs: Long, positionMs: Long, playing: Boolean) {
        if (terminal != null || timeMs < 0 || positionMs < 0) return
        val priorTime = lastTime
        val priorPosition = lastPosition
        if (!playing || !advancing || evidence.size != Evidence.entries.size) {
            resetWindow()
            return
        }
        if (priorTime != null && timeMs <= priorTime) return
        lastTime = timeMs
        lastPosition = positionMs
        if (priorTime == null || priorPosition == null) return
        val dt = timeMs - priorTime
        val dp = positionMs - priorPosition
        // Large gaps, stalls and jumps are not continuous output.
        if (dt > maxSampleGapMs || dp <= 0 || dp > dt * 4) {
            stableMs = 0
            return
        }
        if (!confirmed) firstConfirmedAtMs = timeMs
        confirmed = true
        stableMs = (stableMs + dt).coerceAtMost(stableTargetMs)
        longestStableMs = maxOf(longestStableMs, stableMs)
        if (stableMs >= stableTargetMs) stable = true
    }

    @Synchronized fun interrupted() {
        if (terminal != null) return
        advancing = false
        resetWindow()
    }

    private fun resetWindow() {
        lastTime = null
        lastPosition = null
        stableMs = 0
    }

    @Synchronized fun fail(code: FailureCode) {
        if (terminal != null) return
        failure = code
        terminal = if (code == FailureCode.E018) ValidationState.CANCELLED else ValidationState.FAILED
    }

    /** Ending before confirmation must not be reported as a success. */
    @Synchronized fun finish() {
        if (terminal != null) return
        if (confirmed) terminal = ValidationState.FINISHED else fail(FailureCode.E011)
    }

    /** A departure is censored unless the full stability window was already observed. */
    @Synchronized fun finishOnDeparture() {
        if (terminal != null) return
        if (stable) finish() else fail(FailureCode.E018)
    }

    @Synchronized fun snapshot(): ValidationSnapshot = ValidationSnapshot(
        terminal ?: when {
            stable -> ValidationState.STABLE
            confirmed -> ValidationState.AUDIO_CONFIRMED
            else -> ValidationState.PENDING
        },
        evidence.toSet(), failure, if (terminal != null) longestStableMs else stableMs, firstConfirmedAtMs,
    )
}
