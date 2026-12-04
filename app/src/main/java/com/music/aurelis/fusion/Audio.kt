// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import org.jtransforms.fft.FloatFFT_1D
import pl.edu.icm.jlargearrays.ConcurrencyUtils
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal class MemoryCache<K, V>(private val capacity: Long) {
    private class Entry<V>(val value: V, val bytes: Long)
    private val entries = LinkedHashMap<K, Entry<V>>(16, 0.75f, true)
    private var used = 0L

    @Synchronized fun get(key: K): V? = entries[key]?.value

    @Synchronized fun put(key: K, value: V, bytes: Long) {
        if (bytes > capacity) return
        entries.put(key, Entry(value, bytes))?.let { used -= it.bytes }
        used += bytes
        val iterator = entries.values.iterator()
        while (used > capacity) {
            used -= iterator.next().bytes
            iterator.remove()
        }
    }
}

internal fun hash(path: Path): String {
    val digest = MessageDigest.getInstance("SHA-256")
    Files.newInputStream(path).use { file ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = file.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal data class Audio(val pcm: FloatArray, val sampleRate: Int, val key: String) {
    val duration: Double get() = pcm.size.toDouble() / sampleRate

    fun atRate(rate: Int): FloatArray {
        if (rate == sampleRate) return pcm
        return FloatArray((pcm.size.toLong() * rate / sampleRate).toInt().coerceAtLeast(1)) { i ->
            val source = i.toDouble() * sampleRate / rate
            val first = source.toInt()
            val second = (first + 1).coerceAtMost(pcm.lastIndex)
            (pcm[first] + (pcm[second] - pcm[first]) * (source - first)).toFloat()
        }
    }
}

internal class Features {
    private val decoded = MemoryCache<List<Any?>, Audio>(24L * 1024 * 1024)
    private val rates = MemoryCache<Pair<String, Int>, FloatArray>(24L * 1024 * 1024)

    @Synchronized
    fun audio(input: AudioInput, context: WorkContext): Audio {
        val path = input.file.toRealPath()
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java)
        val key = listOf(path, attributes.fileKey(), attributes.lastModifiedTime(), attributes.size(),
            input.startSeconds, input.durationSeconds)
        decoded.get(key)?.let { return it }
        val result = decode(path, input, context)
        decoded.put(key, result, result.pcm.size * 4L)
        return result
    }

    @Synchronized
    fun pcm(audio: Audio, rate: Int): FloatArray {
        val key = audio.key to rate
        return rates.get(key) ?: audio.atRate(rate).also { rates.put(key, it, it.size * 4L) }
    }

    private fun decode(path: Path, input: AudioInput, context: WorkContext): Audio = RandomAccessFile(path.toFile(), "r").use { file ->
        fun ascii() = ByteArray(4).also(file::readFully).decodeToString()
        fun short() = java.lang.Short.reverseBytes(file.readShort()).toInt() and 65535
        fun uint() = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()))
        require(ascii() == "RIFF") { "Expected PCM16 WAV" }
        uint()
        require(ascii() == "WAVE")
        var encoding = 0
        var channels = 0
        var rate = 0
        var bits = 0
        var dataOffset = -1L
        var dataBytes = 0L
        while (file.filePointer <= file.length() - 8) {
            context.check()
            val chunk = ascii()
            val bytes = uint()
            val start = file.filePointer
            require(bytes <= file.length() - start) { "Truncated WAV chunk" }
            when (chunk) {
                "fmt " -> {
                    require(bytes >= 16)
                    encoding = short()
                    channels = short()
                    rate = uint().toInt()
                    uint()
                    short()
                    bits = short()
                }
                "data" -> {
                    dataOffset = start
                    dataBytes = bytes
                }
            }
            if (bits != 0 && dataOffset >= 0) break
            file.seek(start + bytes + (bytes and 1))
        }
        require(encoding == 1 && bits == 16 && channels in 1..8 && rate in 8000..192000 && dataOffset >= 0) {
            "Only little-endian PCM16 WAV (8–192 kHz, 1–8 channels) is supported"
        }
        val firstFrame = input.startSeconds.toLong() * rate
        val frameBytes = 2 * channels
        val selectedFrames = minOf(rate.toLong() * input.durationSeconds, dataBytes / frameBytes - firstFrame)
        require(selectedFrames > 0) { "Empty audio interval" }
        val frames = selectedFrames.toInt()
        file.seek(dataOffset + firstFrame * frameBytes)
        val pcm = FloatArray(frames)
        val bytes = ByteArray(4096 * frameBytes)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(ByteBuffer.allocate(8).putInt(rate).putInt(channels).array())
        for (start in 0 until frames step 4096) {
            context.check()
            val count = minOf(4096, frames - start)
            file.readFully(bytes, 0, count * frameBytes)
            digest.update(bytes, 0, count * frameBytes)
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (index in start until start + count) {
                var summed = 0
                repeat(channels) { summed += data.short.toInt() }
                pcm[index] = summed.toFloat() / (32768 * channels)
            }
        }
        Audio(pcm, rate, digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
    }
}

internal class MelFrontend(val config: MelConfig, filtersPath: Path) {
    private val filters = FloatArray(config.bands * (config.fft / 2 + 1))
    private val fft = FloatFFT_1D(config.fft.toLong())
    private val window = FloatArray(config.length) { (0.5 - 0.5 * cos(2 * PI * it / config.length)).toFloat() }

    init {
        ConcurrencyUtils.setNumberOfThreads(1)
        val data = ByteBuffer.wrap(Files.readAllBytes(filtersPath)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        require(data.remaining() == filters.size) { "Unexpected mel filter dimensions" }
        data.get(filters)
    }

    fun compute(pcm: FloatArray, offset: Int, context: WorkContext): FloatArray {
        val frames = config.frames
        val bands = config.bands
        val bins = config.fft / 2 + 1
        val result = FloatArray(frames * bands)
        val buffer = FloatArray(config.fft * 2)
        val power = FloatArray(bins)
        var maximum = -Float.MAX_VALUE
        for (frame in 0 until frames) {
            if (frame % 16 == 0) context.check()
            buffer.fill(0f)
            val start = frame * config.hop + offset - if (config.center) config.length / 2 else 0
            for (i in window.indices) {
                val index = start + i
                val sample = when {
                    index in pcm.indices -> pcm[index]
                    config.center && index < 0 && -index in pcm.indices -> pcm[-index]
                    else -> 0f
                }
                buffer[i] = sample * window[i]
            }
            fft.realForwardFull(buffer)
            for (bin in 0 until bins) {
                val real = buffer[bin * 2]
                val imaginary = buffer[bin * 2 + 1]
                val squared = real * real + imaginary * imaginary
                power[bin] = when (config.transform) {
                    "beat" -> sqrt(squared / config.fft)
                    "yamnet" -> sqrt(squared)
                    else -> squared
                }
            }
            for (band in 0 until bands) {
                var energy = 0f
                for (bin in 0 until bins) energy += power[bin] * filters[band * bins + bin]
                val value = when (config.transform) {
                    "yamnet" -> ln(energy + 0.001f)
                    "beat" -> Math.log1p(1000.0 * energy).toFloat()
                    "whisper" -> log10(energy.coerceAtLeast(1e-10f))
                    "musicnn" -> log10(10000f * energy + 1f)
                    else -> error("Unknown mel transform")
                }
                result[frame * bands + band] = value
                maximum = maxOf(maximum, value)
            }
        }
        if (config.transform != "whisper") return result
        return FloatArray(result.size) { i ->
            val value = result[(i % frames) * bands + i / frames]
            (maxOf(value, maximum - 8f) + 4f) / 4f
        }
    }
}

internal data class MelConfig(
    val rate: Int, val length: Int, val fft: Int, val hop: Int, val frames: Int,
    val bands: Int, val transform: String, val center: Boolean, val file: String,
)

internal fun window(pcm: FloatArray, offset: Int, length: Int): FloatArray {
    val output = FloatArray(length)
    val start = offset.coerceIn(0, pcm.size)
    pcm.copyInto(output, startIndex = start, endIndex = minOf(pcm.size, start + length))
    return output
}

internal fun offsets(pcm: FloatArray, length: Int, maxWindows: Int): List<Int> {
    val end = (pcm.size - length).coerceAtLeast(0)
    val count = (1 + end / length + if (end % length == 0) 0 else 1).coerceAtMost(maxWindows)
    return if (count == 1) listOf(0) else List(count) { (end.toDouble() * it / (count - 1)).roundToInt() }
}

internal fun peak(pcm: FloatArray): Double = pcm.maxOf { abs(it) }.toDouble()
