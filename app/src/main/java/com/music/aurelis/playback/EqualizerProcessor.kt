// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.music.aurelis.playback.audio.AudioBlock
import com.music.aurelis.playback.audio.PcmBoundary
import com.music.aurelis.playback.equalizer.MornyeEqualizerDsp
import com.music.aurelis.playback.equalizer.MornyeEqualizerSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Single unified equalizer audio processor in Aurelis's [com.music.aurelis.playback.audio.DspChain],
 * powered by [MornyeEqualizerDsp].
 *
 * Supports:
 * - 5, 10, 15, and 31-band graphic equalization with Bass/Treble tone merging
 * - Up to 20 parametric RBJ Audio EQ Cookbook filters (Peak, Low Shelf, High Shelf)
 * - Preamp & Mornye automatic headroom compensation
 * - Stereo L/R balance
 * - Optional stereo-linked compressor & −0.5 dBFS peak limiter
 * - Zero-touch passthrough when disabled and settled
 */
@UnstableApi
class EqualizerProcessor : BaseAudioProcessor() {

    private val dsp = MornyeEqualizerDsp()
    private var channelCount = 0
    private var sampleRate = 0
    private var pcmBlock = AudioBlock(channelCount = 2, capacityFrames = 1024)

    val isEnabled: Boolean
        get() = dsp.isEnabled

    val isShaping: Boolean
        get() = dsp.isShaping

    val hasInternalLimiter: Boolean
        get() = dsp.hasInternalLimiter

    fun setSettings(settings: MornyeEqualizerSettings) {
        dsp.configureSettings(settings)
    }

    fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate
        this.channelCount = channelCount
        dsp.prepare(sampleRate, channelCount)
    }

    fun process(block: AudioBlock) {
        dsp.process(block)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
            Log.w(
                TAG,
                "Equalizer inactive: encoding=${inputAudioFormat.encoding} " +
                    "channels=${inputAudioFormat.channelCount} is not 16-bit PCM",
            )
            return AudioProcessor.AudioFormat.NOT_SET
        }
        configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun onFlush() {
        dsp.flush()
    }

    override fun onReset() {
        dsp.reset()
        channelCount = 0
        sampleRate = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytesPerFrame = BYTES_PER_SAMPLE * channelCount
        if (bytesPerFrame <= 0) return
        val frameCount = inputBuffer.remaining() / bytesPerFrame
        if (frameCount <= 0) return
        val outputBuffer = replaceOutputBuffer(frameCount * bytesPerFrame)

        if (!dsp.isEnabled && !dsp.isShaping) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        inputBuffer.order(ByteOrder.nativeOrder())
        outputBuffer.order(ByteOrder.nativeOrder())

        if (pcmBlock.channelCount != channelCount || pcmBlock.capacityFrames < frameCount) {
            pcmBlock = AudioBlock(channelCount = channelCount, capacityFrames = frameCount)
        }
        val invScale = 1.0f / 32768.0f
        val totalSamples = frameCount * channelCount
        for (i in 0 until totalSamples) {
            pcmBlock.samples[i] = inputBuffer.short.toFloat() * invScale
        }
        pcmBlock.reset(frameCount)

        dsp.process(pcmBlock)

        for (i in 0 until totalSamples) {
            outputBuffer.putShort(PcmBoundary.clamp16FromFloat(pcmBlock.samples[i]))
        }
        outputBuffer.flip()
    }

    companion object {
        private const val TAG = "AurelisEqualizer"
        private const val BYTES_PER_SAMPLE = 2
    }
}
