@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.music.aurelis.streamintelligence.validation.AudioValidationEngine
import com.music.aurelis.streamintelligence.validation.Evidence
import com.music.aurelis.streamintelligence.validation.FailureCode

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
    )
    private var player: ExoPlayer? = null
    private var handler: Handler? = null
    private var binding: Binding? = null
    private val tick = object : Runnable {
        override fun run() {
            val b = binding ?: return
            val p = player ?: return
            if (p.currentMediaItem?.mediaId != b.mediaId) {
                clearBinding()
                return
            }
            b.validator.sample(SystemClock.elapsedRealtime(), p.currentPosition, p.isPlaying)
            if (binding === b) handler?.postDelayed(this, 500)
        }
    }

    fun attach(value: ExoPlayer) {
        if (player === value) return
        detach()
        player = value
        handler = Handler(value.applicationLooper)
        value.addAnalyticsListener(this)
    }

    fun detach() {
        clearBinding()
        player?.removeAnalyticsListener(this)
        player = null
        handler = null
    }

    /** Future adapter must independently validate authorization, identity, bytes and container. */
    fun bind(mediaId: String, mediaPeriodId: Any, validator: AudioValidationEngine) {
        check(player?.currentMediaItem?.mediaId == mediaId)
        clearBinding()
        binding = Binding(mediaId, mediaPeriodId, SystemClock.elapsedRealtime(), validator)
        handler?.post(tick)
    }

    private fun clearBinding() {
        handler?.removeCallbacks(tick)
        binding?.validator?.fail(FailureCode.E018)
        binding = null
    }

    private fun matched(event: AnalyticsListener.EventTime): AudioValidationEngine? {
        val b = binding ?: return null
        if (event.realtimeMs < b.sinceMs || event.mediaPeriodId != b.periodId) return null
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
        matched(eventTime)?.audioPositionAdvancing()
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        val v = matched(eventTime) ?: return
        when (state) {
            Player.STATE_BUFFERING, Player.STATE_IDLE -> v.interrupted()
            Player.STATE_ENDED -> {
                v.finish()
                handler?.removeCallbacks(tick)
            }
        }
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime,
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        // Do not let seeking or a new media period count as natural audio advancement.
        matched(eventTime)?.interrupted()
        if (oldPosition.mediaItem?.mediaId != newPosition.mediaItem?.mediaId) clearBinding()
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        // Do not assign a provider fault from an ambiguous renderer/network error.
        matched(eventTime)?.interrupted()
    }
}
