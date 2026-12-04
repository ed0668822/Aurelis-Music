@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import com.music.aurelis.streamintelligence.learning.LearningFeedback
import com.music.aurelis.streamintelligence.learning.PilotSample
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.music.aurelis.streamintelligence.diagnostics.PlaybackDiagnosticEvent
import com.music.aurelis.streamintelligence.validation.AudioValidationEngine
import com.music.aurelis.streamintelligence.validation.Evidence
import com.music.aurelis.streamintelligence.validation.FailureCode
import com.music.aurelis.streamintelligence.validation.ValidationState
import com.music.aurelis.streamintelligence.providers.AllProviderCandidates

/**
 * Passive active-player bridge. All calls run on the player's application looper.
 * No attempt is bound until an authorized adapter explicitly supplies an attempt
 * and the actual Media3 period identity. No sampling or health changes when idle.
 */
internal class AsiMedia3Bridge : AnalyticsListener {
    private data class Binding(
        val mediaId: String,
        val periodId: Any,
        val sinceMs: Long,
        val validator: AudioValidationEngine,
        val pilot: PilotSample?,
        val learning: LearningFeedback.Attempt?,
        val resolutionLatencyMs: Int,
    )
    private var player: ExoPlayer? = null
    private var handler: Handler? = null
    private var binding: Binding? = null
    private var attachedAtMs = Long.MAX_VALUE
    private val terminalStates = setOf(ValidationState.FINISHED, ValidationState.FAILED, ValidationState.CANCELLED)
    private val tick = object : Runnable {
        override fun run() {
            val b = binding ?: return
            val p = player ?: return
            if (p.currentMediaItem?.mediaId != b.mediaId) {
                closeBinding { it.finishOnDeparture() }
                return
            }
            b.validator.sample(SystemClock.elapsedRealtime(), p.currentPosition, p.isPlaying)
            if (b.validator.snapshot().state in terminalStates) {
                closeBinding { }
            } else if (binding === b) handler?.postDelayed(this, 500)
        }
    }

    fun attach(value: ExoPlayer) {
        if (player === value) return
        detach()
        player = value
        handler = Handler(value.applicationLooper)
        attachedAtMs = SystemClock.elapsedRealtime()
        value.addAnalyticsListener(this)
        AsiDiagnostics.attached(true)
    }

    fun detach() {
        closeBinding { it.finishOnDeparture() }
        player?.removeAnalyticsListener(this)
        player = null
        handler = null
        attachedAtMs = Long.MAX_VALUE
        AsiDiagnostics.attached(false)
    }

    /** Future adapter must independently validate authorization, identity, bytes and container. */
    fun bind(
        mediaId: String,
        mediaPeriodId: Any,
        validator: AudioValidationEngine,
        pilot: PilotSample? = null,
        learning: LearningFeedback.Attempt? = null,
        resolutionLatencyMs: Int = 0,
    ) {
        require(resolutionLatencyMs in 0..60_000)
        check(player?.currentMediaItem?.mediaId == mediaId)
        // Do not collect observations for unapproved providers or without authorization evidence.
        require(Evidence.AUTHORIZATION in validator.snapshot().evidence)
        require(pilot == null || AllProviderCandidates.permitsPilot(pilot.providerId, pilot.providerVersion))
        closeBinding { it.finishOnDeparture() }
        binding = Binding(mediaId, mediaPeriodId, SystemClock.elapsedRealtime(), validator,
            pilot, learning, resolutionLatencyMs)
        handler?.post(tick)
    }

    /** Clear before dispatch so repeated or late callbacks cannot record an attempt twice. */
    private fun closeBinding(finalize: (AudioValidationEngine) -> Unit) {
        handler?.removeCallbacks(tick)
        val completed = binding ?: return
        binding = null
        finalize(completed.validator)
        val outcome = completed.validator.snapshot()
        if (outcome.state in terminalStates) {
            AsiPilot.finish(completed.pilot, completed.learning, outcome, completed.resolutionLatencyMs)
        }
    }

    /** Only current active-player period; ignore stale or ambiguous callbacks. */
    private fun diagnosticEvent(event: AnalyticsListener.EventTime, kind: PlaybackDiagnosticEvent) {
        if (!AsiDiagnostics.state.value.enabled || event.realtimeMs < attachedAtMs) return
        val p = player ?: return
        if (event.mediaPeriodId == null || event.mediaPeriodId != event.currentMediaPeriodId) return
        if (event.windowIndex !in 0 until event.timeline.windowCount) return
        val window = event.timeline.getWindow(event.windowIndex, androidx.media3.common.Timeline.Window())
        if (window.mediaItem.mediaId != p.currentMediaItem?.mediaId) return
        AsiDiagnostics.record(kind)
    }

    private fun matched(event: AnalyticsListener.EventTime): AudioValidationEngine? {
        val b = binding ?: return null
        if (event.realtimeMs < b.sinceMs || event.mediaPeriodId != b.periodId ||
            event.currentMediaPeriodId != b.periodId) return null
        if (event.windowIndex !in 0 until event.timeline.windowCount) return null
        val id = event.timeline.getWindow(event.windowIndex, androidx.media3.common.Timeline.Window()).mediaItem.mediaId
        if (id != b.mediaId || player?.currentMediaItem?.mediaId != b.mediaId) return null
        return b.validator
    }

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        val v = matched(eventTime) ?: return
        if (format.sampleMimeType?.startsWith("audio/") == true) {
            v.record(Evidence.AUDIO_TRACK)
            if (decoderReuseEvaluation != null &&
                decoderReuseEvaluation.result != DecoderReuseEvaluation.REUSE_RESULT_NO) {
                v.record(Evidence.DECODER)
            }
        }
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        matched(eventTime)?.record(Evidence.DECODER)
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        diagnosticEvent(eventTime, PlaybackDiagnosticEvent.AUDIO_ADVANCING)
        matched(eventTime)?.audioPositionAdvancing()
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state == Player.STATE_BUFFERING) diagnosticEvent(eventTime, PlaybackDiagnosticEvent.BUFFERING)
        val v = matched(eventTime) ?: return
        when (state) {
            Player.STATE_BUFFERING, Player.STATE_IDLE -> v.interrupted()
            Player.STATE_ENDED -> closeBinding { it.finish() }
        }
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        // Do not let seeking or a new media period count as natural audio advancement.
        val current = binding ?: return
        if (oldPosition.mediaItem?.mediaId != newPosition.mediaItem?.mediaId ||
            eventTime.currentMediaPeriodId != current.periodId) {
            closeBinding { it.finishOnDeparture() }
        } else {
            matched(eventTime)?.interrupted()
        }
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        diagnosticEvent(eventTime, PlaybackDiagnosticEvent.PLAYER_ERROR)
        // Only explicit network/decoder categories are attributed; ambiguous errors are censored.
        if (matched(eventTime) == null) return
        val code = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> FailureCode.E012
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED -> FailureCode.E010
            else -> FailureCode.E018
        }
        closeBinding { it.fail(code) }
    }
}
