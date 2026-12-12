// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback.cast

import android.content.Context
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Real-time dual-deck stereo mix bus for streaming Aurelis's full processed
 * audio engine (AutoMix crossfade, LoopMix, EQ, Loudness normalization, and
 * Spatial Audio) to Chromecast and DLNA televisions as a lossless 48 kHz
 * 16-bit stereo WAV/LPCM live stream.
 *
 * Each ExoPlayer deck's [com.music.aurelis.playback.audio.PrecisionAudioSink]
 * pushes its post-DSP Float32 frames here (scaled by that deck's live volume
 * envelope) and mutes its local AudioTrack output so the phone stays silent
 * while keeping hardware-paced 1.0x timing for AutoMix, Replay, and lyrics.
 */
class LiveCastMixBus {

    @Volatile
    var active: Boolean = false
        private set

    @Volatile
    private var streamGeneration: Int = 0

    private val nextDeckId = AtomicInteger(0)
    private val decks = ConcurrentHashMap<Int, DeckBuffer>()
    private val signal = Object()

    /** Allocates a unique deck identifier for a [com.music.aurelis.playback.audio.PrecisionAudioSink]. */
    fun allocateDeckId(): Int = nextDeckId.getAndIncrement()

    /** Enables live capture and resets all deck buffers for a fresh TV stream. */
    fun start() {
        synchronized(signal) {
            streamGeneration++
            decks.values.forEach { it.allocateAndClear() }
            active = true
            signal.notifyAll()
        }
    }

    /** Stops live capture, wakes any active HTTP reader to EOF, and frees buffers. */
    fun stop() {
        synchronized(signal) {
            active = false
            streamGeneration++
            decks.values.forEach { it.release() }
            decks.clear()
            signal.notifyAll()
        }
    }

    /** Flushes buffered audio on all decks (e.g. on user seek or manual skip). */
    fun flush() {
        decks.values.forEach { it.clear() }
    }

    /** Flushes a single deck's ring buffer when its AudioSink flushes. */
    fun flushDeck(deckId: Int) {
        decks[deckId]?.clear()
    }

    /** Releases a deck's buffer when its AudioSink resets. */
    fun unregisterDeck(deckId: Int) {
        decks.remove(deckId)?.release()
    }

    /**
     * Ingests post-DSP interleaved Float32 frames from one deck's audio thread.
     * Downmixes to stereo, linearly resamples to [OUTPUT_SAMPLE_RATE], applies
     * the deck's live crossfade [gain], and stores into the bounded ring buffer.
     */
    fun writeDeck(
        deckId: Int,
        samples: FloatArray,
        frameCount: Int,
        channelCount: Int,
        sampleRate: Int,
        gain: Float,
    ) {
        if (!active || deckId < 0) return
        if (frameCount <= 0 || channelCount <= 0 || sampleRate <= 0) return
        if (samples.size < frameCount * channelCount) return

        val deck = decks.computeIfAbsent(deckId) {
            DeckBuffer().apply { allocateAndClear() }
        }
        val wrote = deck.write(
            samples = samples,
            frameCount = frameCount,
            channelCount = channelCount,
            sampleRate = sampleRate,
            gain = gain.coerceIn(0f, 1f),
        )
        if (wrote > 0) {
            synchronized(signal) {
                signal.notifyAll()
            }
        }
    }

    /**
     * Opens a live, continuous 48 kHz 16-bit stereo RIFF/WAVE [InputStream]
     * bound to the current streaming generation. Returns EOF when [stop] is
     * called or a newer stream session starts.
     */
    fun openWavStream(): InputStream {
        val gen = streamGeneration
        return WavLiveInputStream(gen)
    }

    private fun hasAnyAvailableAudio(): Boolean {
        for (deck in decks.values) {
            if (deck.available() > 0) return true
        }
        return false
    }

    private inner class WavLiveInputStream(private val generation: Int) : InputStream() {
        private val header = buildWavHeader()
        private var headerOffset = 0
        private val mixL = FloatArray(CHUNK_FRAMES)
        private val mixR = FloatArray(CHUNK_FRAMES)
        private val scratchL = FloatArray(CHUNK_FRAMES)
        private val scratchR = FloatArray(CHUNK_FRAMES)
        private val pendingPcm = ByteArray(CHUNK_FRAMES * BYTES_PER_FRAME)
        private var pendingOffset = 0
        private var pendingLength = 0
        private val singleByte = ByteArray(1)

        override fun read(): Int {
            val n = read(singleByte, 0, 1)
            return if (n < 0) -1 else (singleByte[0].toInt() and 0xFF)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len <= 0) return 0
            if (!isAlive()) return -1

            // 1. Emit the 44-byte RIFF/WAVE header first.
            if (headerOffset < header.size) {
                val count = minOf(len, header.size - headerOffset)
                System.arraycopy(header, headerOffset, b, off, count)
                headerOffset += count
                return count
            }

            // 2. Drain any leftover PCM bytes from the previous mixed chunk.
            if (pendingOffset < pendingLength) {
                val count = minOf(len, pendingLength - pendingOffset)
                System.arraycopy(pendingPcm, pendingOffset, b, off, count)
                pendingOffset += count
                return count
            }

            // 3. Mix the next chunk across all active decks (or paced silence while paused).
            val frames = mixNextChunk()
            if (frames < 0) return -1

            val byteCount = frames * BYTES_PER_FRAME
            var outIdx = 0
            for (i in 0 until frames) {
                val l = floatToPcm16(softLimit(mixL[i]))
                val r = floatToPcm16(softLimit(mixR[i]))
                pendingPcm[outIdx++] = (l and 0xFF).toByte()
                pendingPcm[outIdx++] = ((l ushr 8) and 0xFF).toByte()
                pendingPcm[outIdx++] = (r and 0xFF).toByte()
                pendingPcm[outIdx++] = ((r ushr 8) and 0xFF).toByte()
            }
            pendingOffset = 0
            pendingLength = byteCount

            val toCopy = minOf(len, pendingLength)
            System.arraycopy(pendingPcm, 0, b, off, toCopy)
            pendingOffset = toCopy
            return toCopy
        }

        private fun mixNextChunk(): Int {
            if (!isAlive()) return -1
            if (!hasAnyAvailableAudio()) {
                synchronized(signal) {
                    if (!isAlive()) return -1
                    if (!hasAnyAvailableAudio()) {
                        try {
                            signal.wait(SILENCE_CHUNK_MS)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return -1
                        }
                    }
                }
                if (!isAlive()) return -1
                if (!hasAnyAvailableAudio()) {
                    // Emit 20 ms of digital silence while paused or buffering so
                    // the TV keeps the live HTTP stream open cleanly.
                    mixL.fill(0f, 0, CHUNK_FRAMES)
                    mixR.fill(0f, 0, CHUNK_FRAMES)
                    return CHUNK_FRAMES
                }
            }

            var minAvailable = CHUNK_FRAMES
            var activeCount = 0
            val readyDecks = ArrayList<DeckBuffer>(2)
            for (deck in decks.values) {
                val avail = deck.available()
                if (avail > 0) {
                    readyDecks.add(deck)
                    if (avail < minAvailable) minAvailable = avail
                    activeCount++
                }
            }
            if (activeCount == 0) {
                mixL.fill(0f, 0, CHUNK_FRAMES)
                mixR.fill(0f, 0, CHUNK_FRAMES)
                return CHUNK_FRAMES
            }

            val frames = minAvailable
            mixL.fill(0f, 0, frames)
            mixR.fill(0f, 0, frames)

            for (deck in readyDecks) {
                val readCount = deck.read(scratchL, scratchR, frames)
                for (i in 0 until readCount) {
                    mixL[i] += scratchL[i]
                    mixR[i] += scratchR[i]
                }
            }
            return frames
        }

        private fun isAlive(): Boolean = active && generation == streamGeneration
    }

    private class DeckBuffer {
        private val lock = Any()
        private var left: FloatArray? = null
        private var right: FloatArray? = null
        private var readPos = 0
        private var writePos = 0
        private var count = 0

        // Linear resampler state for non-48kHz sources (e.g. 44.1kHz, 96kHz).
        private var lastInputRate = 0
        private var prevL = 0f
        private var prevR = 0f
        private var fracPos = 0.0

        fun allocateAndClear() = synchronized(lock) {
            if (left == null) left = FloatArray(DECK_CAPACITY_FRAMES)
            if (right == null) right = FloatArray(DECK_CAPACITY_FRAMES)
            resetLocked()
        }

        fun clear() = synchronized(lock) {
            resetLocked()
        }

        fun release() = synchronized(lock) {
            resetLocked()
            left = null
            right = null
        }

        private fun resetLocked() {
            readPos = 0
            writePos = 0
            count = 0
            lastInputRate = 0
            prevL = 0f
            prevR = 0f
            fracPos = 0.0
        }

        fun available(): Int = synchronized(lock) { count }

        fun write(
            samples: FloatArray,
            frameCount: Int,
            channelCount: Int,
            sampleRate: Int,
            gain: Float,
        ): Int = synchronized(lock) {
            val bufL = left ?: return 0
            val bufR = right ?: return 0

            if (sampleRate == OUTPUT_SAMPLE_RATE) {
                lastInputRate = sampleRate
                fracPos = 0.0
                for (i in 0 until frameCount) {
                    val base = i * channelCount
                    val l = downmixLeft(samples, base, channelCount) * gain
                    val r = downmixRight(samples, base, channelCount) * gain
                    pushSampleLocked(bufL, bufR, l, r)
                }
                return frameCount
            }

            if (sampleRate != lastInputRate) {
                lastInputRate = sampleRate
                fracPos = 0.0
                prevL = downmixLeft(samples, 0, channelCount) * gain
                prevR = downmixRight(samples, 0, channelCount) * gain
            }

            val step = sampleRate.toDouble() / OUTPUT_SAMPLE_RATE.toDouble()
            var pos = fracPos
            var written = 0
            while (pos < frameCount) {
                val idx = pos.toInt()
                val frac = (pos - idx).toFloat()
                val l0: Float
                val r0: Float
                if (idx == 0) {
                    l0 = prevL
                    r0 = prevR
                } else {
                    val b0 = (idx - 1) * channelCount
                    l0 = downmixLeft(samples, b0, channelCount) * gain
                    r0 = downmixRight(samples, b0, channelCount) * gain
                }
                val b1 = idx * channelCount
                val l1 = downmixLeft(samples, b1, channelCount) * gain
                val r1 = downmixRight(samples, b1, channelCount) * gain

                pushSampleLocked(
                    bufL,
                    bufR,
                    l0 + (l1 - l0) * frac,
                    r0 + (r1 - r0) * frac,
                )
                pos += step
                written++
            }

            val lastBase = (frameCount - 1) * channelCount
            prevL = downmixLeft(samples, lastBase, channelCount) * gain
            prevR = downmixRight(samples, lastBase, channelCount) * gain
            fracPos = pos - frameCount
            return written
        }

        private fun pushSampleLocked(bufL: FloatArray, bufR: FloatArray, l: Float, r: Float) {
            if (count == DECK_CAPACITY_FRAMES) {
                // Drop oldest frame so TV latency never grows unbounded.
                readPos = (readPos + 1) % DECK_CAPACITY_FRAMES
                count--
            }
            bufL[writePos] = l
            bufR[writePos] = r
            writePos = (writePos + 1) % DECK_CAPACITY_FRAMES
            count++
        }

        fun read(destL: FloatArray, destR: FloatArray, maxFrames: Int): Int = synchronized(lock) {
            val bufL = left ?: return 0
            val bufR = right ?: return 0
            val toRead = minOf(maxFrames, count)
            for (i in 0 until toRead) {
                destL[i] = bufL[readPos]
                destR[i] = bufR[readPos]
                readPos = (readPos + 1) % DECK_CAPACITY_FRAMES
            }
            count -= toRead
            return toRead
        }
    }

    companion object {
        /** Process-wide live mix bus shared by both ExoPlayer decks and TV speakers. */
        val default = LiveCastMixBus()

        private val serverLock = Any()
        private var appContext: Context? = null
        private var liveMediaServer: LocalCastMediaServer? = null

        /** Binds the application context so Chromecast/DLNA can publish the LAN live stream. */
        fun bindContext(context: Context) {
            synchronized(serverLock) {
                appContext = context.applicationContext
            }
        }

        /** Starts live capture and publishes a 48 kHz lossless WAV URL on the active LAN interface. */
        fun openLiveStream(): CastStream? {
            synchronized(serverLock) {
                val ctx = appContext ?: return null
                default.start()
                val server = liveMediaServer ?: LocalCastMediaServer(ctx).also { liveMediaServer = it }
                val stream = server.liveStreamFor(default)
                if (stream == null) {
                    default.stop()
                }
                return stream
            }
        }

        /** Stops live capture and closes the temporary LAN live HTTP server. */
        fun stopLiveStream() {
            synchronized(serverLock) {
                default.stop()
                liveMediaServer?.stop()
                liveMediaServer = null
            }
        }

        const val DECK_A = 0
        const val DECK_B = 1

        const val OUTPUT_SAMPLE_RATE = 48_000
        const val OUTPUT_CHANNELS = 2
        const val BITS_PER_SAMPLE = 16
        const val BYTES_PER_FRAME = OUTPUT_CHANNELS * (BITS_PER_SAMPLE / 8)
        const val MIME_TYPE = "audio/wav"

        /** 20 ms per mixed chunk at 48 kHz keeps TV latency low and jitter-free. */
        private const val CHUNK_FRAMES = 960
        private const val SILENCE_CHUNK_MS = 20L

        /** 2 seconds of Float32 stereo headroom per deck (~768 KB per deck while active). */
        private const val DECK_CAPACITY_FRAMES = OUTPUT_SAMPLE_RATE * 2

        /**
         * Positive signed-32-bit RIFF/data sizes (~2.14 GB, >3 hours of continuous
         * 48 kHz 16-bit stereo PCM) accepted by both Chromecast and DLNA TVs.
         */
        internal const val WAV_DATA_SIZE = 0x7FFFFF00
        internal const val WAV_RIFF_SIZE = WAV_DATA_SIZE + 36

        private const val LIMITER_THRESHOLD = 0.92f
        private const val LIMITER_HEADROOM = 1f - LIMITER_THRESHOLD
        private const val SURROUND_COEFFICIENT = 0.70710677f

        /** Transparent soft-knee peak limiter preventing digital clipping during dual-deck crossfades. */
        internal fun softLimit(sample: Float): Float {
            if (!sample.isFinite()) return 0f
            val magnitude = abs(sample)
            if (magnitude <= LIMITER_THRESHOLD) return sample
            val excess = (magnitude - LIMITER_THRESHOLD) / LIMITER_HEADROOM
            val limited = LIMITER_THRESHOLD + LIMITER_HEADROOM * tanh(excess.toDouble()).toFloat()
            return sign(sample) * limited.coerceAtMost(1f)
        }

        internal fun floatToPcm16(sample: Float): Int =
            (sample.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)

        internal fun buildWavHeader(): ByteArray {
            val byteRate = OUTPUT_SAMPLE_RATE * BYTES_PER_FRAME
            return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put('R'.code.toByte()); put('I'.code.toByte()); put('F'.code.toByte()); put('F'.code.toByte())
                putInt(WAV_RIFF_SIZE)
                put('W'.code.toByte()); put('A'.code.toByte()); put('V'.code.toByte()); put('E'.code.toByte())
                put('f'.code.toByte()); put('m'.code.toByte()); put('t'.code.toByte()); put(' '.code.toByte())
                putInt(16) // PCM fmt chunk size
                putShort(1) // AudioFormat = 1 (PCM)
                putShort(OUTPUT_CHANNELS.toShort())
                putInt(OUTPUT_SAMPLE_RATE)
                putInt(byteRate)
                putShort(BYTES_PER_FRAME.toShort())
                putShort(BITS_PER_SAMPLE.toShort())
                put('d'.code.toByte()); put('a'.code.toByte()); put('t'.code.toByte()); put('a'.code.toByte())
                putInt(WAV_DATA_SIZE)
            }.array()
        }

        private fun downmixLeft(samples: FloatArray, base: Int, channels: Int): Float = when {
            channels == 1 -> samples[base]
            channels >= 6 -> {
                // ITU-R 5.1 / 7.1 folddown: FL + 0.707*FC + 0.707*SL
                (samples[base] +
                    samples[base + 2] * SURROUND_COEFFICIENT +
                    samples[base + 4] * SURROUND_COEFFICIENT) * 0.70710677f
            }
            else -> samples[base]
        }

        private fun downmixRight(samples: FloatArray, base: Int, channels: Int): Float = when {
            channels == 1 -> samples[base]
            channels >= 6 -> {
                // ITU-R 5.1 / 7.1 folddown: FR + 0.707*FC + 0.707*SR
                (samples[base + 1] +
                    samples[base + 2] * SURROUND_COEFFICIENT +
                    samples[base + 5] * SURROUND_COEFFICIENT) * 0.70710677f
            }
            else -> samples[base + 1]
        }
    }
}
