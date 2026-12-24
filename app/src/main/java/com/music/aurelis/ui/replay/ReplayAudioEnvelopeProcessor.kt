// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure audio gain and envelope helpers shared by ReplayDecks and unit tests.
 */
internal object ReplayAudioEnvelopeMath {
    const val CROSSFADE_DURATION_MS: Float = 450f
    const val PAUSE_DUCK_DURATION_MS: Float = 180f

    /** -6 dB linear amplitude ratio (10^(-6/20)). */
    const val PAUSE_DUCK_LINEAR_GAIN: Float = 0.5011872f

    const val ATTACK_MS: Double = 25.0
    const val RELEASE_MS: Double = 180.0
    const val BASS_CUTOFF_HZ: Double = 150.0
    const val BASS_AVG_TAU_MS: Double = 420.0
    const val PCM_STALE_TIMEOUT_NANOS: Long = 450_000_000L

    /** Equal-power fade-in gain: sin(t * pi / 2). */
    fun equalPowerIn(progress: Float): Float =
        sin(progress.coerceIn(0f, 1f).toDouble() * (PI / 2.0)).toFloat()

    /** Equal-power fade-out gain: cos(t * pi / 2). */
    fun equalPowerOut(progress: Float): Float =
        cos(progress.coerceIn(0f, 1f).toDouble() * (PI / 2.0)).toFloat()

    /**
     * Computes pause attenuation multiplier from 1.0 down to -6 dB over [PAUSE_DUCK_DURATION_MS].
     */
    fun pauseDuckMultiplier(duckFraction: Float): Float {
        val f = duckFraction.coerceIn(0f, 1f)
        return 1f + (PAUSE_DUCK_LINEAR_GAIN - 1f) * f
    }

    /**
     * Deterministic BPM fallback frame when PCM is unavailable, stale, or unsupported.
     */
    fun bpmFallbackFrame(
        playing: Boolean,
        audioPositionMs: Long,
        bpm: Double,
    ): ReplayAudioFrame {
        if (!playing) return ReplayAudioFrame.NEUTRAL
        val clampedBpm = bpm.coerceIn(60.0, 200.0)
        val beatPeriodMs = 60_000.0 / clampedBpm
        val safePos = audioPositionMs.coerceAtLeast(0L).toDouble()
        val phase = ((safePos % beatPeriodMs) / beatPeriodMs).toFloat().coerceIn(0f, 1f)
        // Sharp attack on the beat followed by smooth exponential decay
        val pulse = exp(-phase.toDouble() * 4.2).toFloat().coerceIn(0f, 1f)
        val rms = (0.18f + 0.52f * pulse).coerceIn(0f, 1f)
        val bass = if (phase < 0.22f) (1f - phase / 0.22f).coerceIn(0f, 1f) * 0.72f else 0f
        return ReplayAudioFrame(
            rmsEnv = rms,
            bassHit = bass,
            beatPhase = phase,
            playing = true,
        )
    }
}

/**
 * Zero-allocation-per-buffer [BaseAudioProcessor] attached exclusively to the two private
 * ExoPlayer instances inside ReplayDecks. Measures a calibrated RMS envelope (25 ms attack,
 * 180 ms release) and a sub-150 Hz bass transient detector over a moving average, falling back
 * deterministically to a BPM pulse whenever PCM is absent or in an unsupported format.
 */
internal class ReplayAudioEnvelopeProcessor(
    private val nanoTimeProvider: () -> Long = System::nanoTime,
) : BaseAudioProcessor() {

    private var sampleRateHz: Int = 0
    private var channelCount: Int = 0
    private var pcmEncoding: Int = C.ENCODING_INVALID
    private var lowPassAlpha: Double = 0.0

    // Audio-thread filter state (primitives only, zero heap allocations in queueInput)
    private var lpState: Double = 0.0
    private var envState: Double = 0.0
    private var bassAvgState: Double = 0.0
    private var bassHitState: Double = 0.0

    @Volatile
    var rmsEnv: Float = 0f
        private set

    @Volatile
    var bassHit: Float = 0f
        private set

    @Volatile
    private var lastPcmNanoTime: Long = 0L

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        val sr = inputAudioFormat.sampleRate
        val ch = inputAudioFormat.channelCount
        val supported = (encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT) &&
            sr > 0 && ch > 0
        if (!supported) {
            sampleRateHz = 0
            channelCount = 0
            pcmEncoding = C.ENCODING_INVALID
            lowPassAlpha = 0.0
            resetFilterState()
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRateHz = sr
        channelCount = ch
        pcmEncoding = encoding
        lowPassAlpha = 1.0 - exp(-2.0 * PI * ReplayAudioEnvelopeMath.BASS_CUTOFF_HZ / sr.toDouble())
        resetFilterState()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val sr = sampleRateHz
        val ch = channelCount
        val enc = pcmEncoding
        if (sr > 0 && ch > 0 && (enc == C.ENCODING_PCM_16BIT || enc == C.ENCODING_PCM_FLOAT)) {
            val bytesPerSample = if (enc == C.ENCODING_PCM_FLOAT) 4 else 2
            val frameBytes = bytesPerSample * ch
            val frameCount = remaining / frameBytes
            if (frameCount > 0) {
                val startPos = inputBuffer.position()
                var sumSq = 0.0
                var bassSumSq = 0.0
                var lp = lpState
                val lpA = lowPassAlpha
                val invCh = 1.0 / ch.toDouble()

                var frame = 0
                var offset = startPos
                if (enc == C.ENCODING_PCM_16BIT) {
                    while (frame < frameCount) {
                        var mono = 0.0
                        var c = 0
                        while (c < ch) {
                            mono += inputBuffer.getShort(offset).toDouble() * (1.0 / 32768.0)
                            offset += 2
                            c++
                        }
                        mono *= invCh
                        sumSq += mono * mono
                        lp += lpA * (mono - lp)
                        bassSumSq += lp * lp
                        frame++
                    }
                } else {
                    while (frame < frameCount) {
                        var mono = 0.0
                        var c = 0
                        while (c < ch) {
                            val s = inputBuffer.getFloat(offset).toDouble()
                            mono += if (s > 1.0) 1.0 else if (s < -1.0) -1.0 else s
                            offset += 4
                            c++
                        }
                        mono *= invCh
                        sumSq += mono * mono
                        lp += lpA * (mono - lp)
                        bassSumSq += lp * lp
                        frame++
                    }
                }

                lpState = lp
                val invFrames = 1.0 / frameCount.toDouble()
                val blockRms = sqrt(sumSq * invFrames)
                val blockBassRms = sqrt(bassSumSq * invFrames)
                val dtMs = (frameCount.toDouble() * 1000.0) / sr.toDouble()

                val tau = if (blockRms > envState) {
                    ReplayAudioEnvelopeMath.ATTACK_MS
                } else {
                    ReplayAudioEnvelopeMath.RELEASE_MS
                }
                val envAlpha = 1.0 - exp(-dtMs / tau)
                envState += envAlpha * (blockRms - envState)

                val avgAlpha = 1.0 - exp(-dtMs / ReplayAudioEnvelopeMath.BASS_AVG_TAU_MS)
                val prevAvg = bassAvgState
                bassAvgState += avgAlpha * (blockBassRms - bassAvgState)

                val threshold = if (prevAvg > 0.008) prevAvg * 1.18 else 0.04
                val hitCandidate = if (blockBassRms > threshold) {
                    ((blockBassRms - threshold) / (threshold + 0.08)).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }
                val hitDecay = 1.0 - exp(-dtMs / ReplayAudioEnvelopeMath.RELEASE_MS)
                bassHitState = if (hitCandidate > bassHitState) {
                    hitCandidate
                } else {
                    (bassHitState - bassHitState * hitDecay).coerceAtLeast(0.0)
                }

                // Calibrated visual output in [0, 1]
                val calibratedRms = (envState * 2.1).coerceIn(0.0, 1.0).toFloat()
                val calibratedBass = (bassHitState * 1.35).coerceIn(0.0, 1.0).toFloat()
                rmsEnv = if (calibratedRms < 0.0005f) 0f else calibratedRms
                bassHit = if (calibratedBass < 0.0005f) 0f else calibratedBass
                lastPcmNanoTime = nanoTimeProvider()
            }
        }

        // Passthrough using BaseAudioProcessor's reusable output buffer (zero steady-state allocs)
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        resetFilterState()
    }

    override fun onReset() {
        sampleRateHz = 0
        channelCount = 0
        pcmEncoding = C.ENCODING_INVALID
        lowPassAlpha = 0.0
        resetFilterState()
    }

    private fun resetFilterState() {
        lpState = 0.0
        envState = 0.0
        bassAvgState = 0.0
        bassHitState = 0.0
        rmsEnv = 0f
        bassHit = 0f
        lastPcmNanoTime = 0L
    }

    fun hasFreshPcm(nowNanos: Long = nanoTimeProvider()): Boolean {
        val last = lastPcmNanoTime
        if (last <= 0L || !isActive()) return false
        val age = nowNanos - last
        return age in 0L..ReplayAudioEnvelopeMath.PCM_STALE_TIMEOUT_NANOS
    }

    /**
     * Returns a live [ReplayAudioFrame] backed by real PCM analysis when active and fresh,
     * or a deterministic BPM pulse fallback when PCM is unavailable or stale.
     */
    fun snapshotFrame(
        playing: Boolean,
        audioPositionMs: Long,
        bpm: Double,
        nowNanos: Long = nanoTimeProvider(),
    ): ReplayAudioFrame {
        if (!playing) return ReplayAudioFrame.NEUTRAL
        if (!hasFreshPcm(nowNanos)) {
            return ReplayAudioEnvelopeMath.bpmFallbackFrame(
                playing = true,
                audioPositionMs = audioPositionMs,
                bpm = bpm,
            )
        }
        val clampedBpm = bpm.coerceIn(60.0, 200.0)
        val beatPeriodMs = 60_000.0 / clampedBpm
        val phase = ((audioPositionMs.coerceAtLeast(0L).toDouble() % beatPeriodMs) / beatPeriodMs)
            .toFloat()
            .coerceIn(0f, 1f)
        return ReplayAudioFrame(
            rmsEnv = rmsEnv.coerceIn(0f, 1f),
            bassHit = bassHit.coerceIn(0f, 1f),
            beatPhase = phase,
            playing = true,
        )
    }
}
