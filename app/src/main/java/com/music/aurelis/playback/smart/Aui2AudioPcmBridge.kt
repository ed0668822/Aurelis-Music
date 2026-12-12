// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.smart

import android.media.MediaDataSource
import kotlin.math.roundToInt

/**
 * Bounded mono PCM decoder + linear resampler bridging [AudioDecoder] to AUI 2.0
 * on-device specialists.
 */
internal object Aui2AudioPcmBridge {
    const val BASIC_PITCH_SAMPLE_RATE = 22_050
    const val WHISPER_SAMPLE_RATE = 16_000

    fun decodeForBasicPitch(
        @Suppress("UNUSED_PARAMETER") source: MediaDataSource,
        @Suppress("UNUSED_PARAMETER") startSeconds: Double = 15.0,
        @Suppress("UNUSED_PARAMETER") abort: () -> Boolean = { false },
    ): FloatArray = FloatArray(0)

    fun decodeForWhisper16k(
        source: MediaDataSource,
        startSeconds: Double = 0.0,
        maxSeconds: Double = 30.0,
        abort: () -> Boolean = { false },
    ): FloatArray = decodeMonoResampled(
        source = source,
        targetSampleRate = WHISPER_SAMPLE_RATE,
        startSeconds = startSeconds,
        maxSeconds = maxSeconds,
        abort = abort,
    )

    fun decodeMonoResampled(
        source: MediaDataSource,
        targetSampleRate: Int,
        startSeconds: Double = 0.0,
        maxSeconds: Double = 30.0,
        abort: () -> Boolean = { false },
    ): FloatArray {
        if (targetSampleRate <= 0 || maxSeconds <= 0.0 || abort()) return FloatArray(0)
        val safeStart = startSeconds.coerceAtLeast(0.0)
        val decoded = runCatching {
            AudioDecoder.decodeRegion(
                source = source,
                startSeconds = safeStart,
                endSeconds = safeStart + maxSeconds,
                abort = abort,
            )
        }.getOrNull() ?: return FloatArray(0)
        val pcm = decoded.first
        if (pcm.samples.isEmpty() || !pcm.sampleRate.isFinite() || pcm.sampleRate <= 0.0) {
            return FloatArray(0)
        }
        return resampleLinear(pcm.samples, pcm.sampleRate, targetSampleRate)
    }

    internal fun resampleLinear(
        samples: FloatArray,
        fromRate: Double,
        toRate: Int,
    ): FloatArray {
        if (samples.isEmpty() || !fromRate.isFinite() || fromRate <= 0.0 || toRate <= 0) {
            return FloatArray(0)
        }
        val roundedFrom = fromRate.roundToInt()
        if (roundedFrom == toRate) return samples
        val ratio = fromRate / toRate.toDouble()
        val outLen = ((samples.size.toDouble() / ratio).roundToInt()).coerceAtLeast(1)
        return FloatArray(outLen) { i ->
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, samples.lastIndex)
            val idx1 = (idx0 + 1).coerceAtMost(samples.lastIndex)
            val frac = (srcPos - idx0).toFloat().coerceIn(0f, 1f)
            val v = samples[idx0] * (1f - frac) + samples[idx1] * frac
            if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
        }
    }
}
