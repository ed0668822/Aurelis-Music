// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.json.JSONArray

internal data class MusiCnnTagResult(
    val tags: List<String>,
    val fromOnnx: Boolean,
)

internal data class BasicPitchKeyResult(
    val camelotKey: String?,
    val confidence: Double,
    val fromOnnx: Boolean,
)

internal data class WhisperTranscriptResult(
    val text: String?,
    val language: String,
    val fromOnnx: Boolean,
)

/**
 * Specialist compatibility layer for AUI 2.0.
 * MusiCNN, Basic Pitch, and Whisper Tiny ONNX models were retired so RAM/CPU stay focused on
 * AutoMix (Beat This! + Vocals UMX-HQ), SmolLM2-135M brain, CED-Tiny, and Balanced Music Ranker.
 */
internal object Aui2Specialists {
    private const val TAG = "Aui2Specialists"
    private const val MAX_CACHE_ENTRIES = 256

    private const val WHISPER_SAMPLE_RATE = 16_000
    private const val WHISPER_N_FFT = 512
    private const val WHISPER_WIN_LENGTH = 400
    private const val WHISPER_HOP_LENGTH = 160
    private const val WHISPER_N_MELS = 80
    private const val WHISPER_N_FRAMES = 3_000

    private val tagCache = ConcurrentHashMap<String, MusiCnnTagResult>()
    private val keyCache = ConcurrentHashMap<String, BasicPitchKeyResult>()
    private val lyricsCache = ConcurrentHashMap<String, WhisperTranscriptResult>()

    private val whisperMelFilters: Array<FloatArray> by lazy { buildWhisperMelFilterbank() }
    private val whisperHannWindow: FloatArray by lazy {
        FloatArray(WHISPER_WIN_LENGTH) { n ->
            (0.5 * (1.0 - cos(2.0 * PI * n / WHISPER_WIN_LENGTH))).toFloat()
        }
    }
    private val gpt2UnicodeToByte: Map<Char, Int> by lazy { buildGpt2UnicodeToByteMap() }

    suspend fun extractMusiCnnTags(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        melOrWaveFeatures: FloatArray,
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): MusiCnnTagResult {
        tagCache[trackId]?.let { return it }
        // MusiCNN retired to preserve RAM/CPU headroom for AutoMix; CED-Tiny already provides track tags.
        val result = MusiCnnTagResult(emptyList(), fromOnnx = false)
        if (melOrWaveFeatures.isNotEmpty() && melOrWaveFeatures.all { it.isFinite() }) {
            if (tagCache.size >= MAX_CACHE_ENTRIES) tagCache.clear()
            tagCache[trackId] = result
        }
        return result
    }

    suspend fun detectBasicPitchKey(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        audioWindow: FloatArray,
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): BasicPitchKeyResult {
        keyCache[trackId]?.let { return it }
        // Basic Pitch retired to avoid duplicate audio decoding; TrackAnalyzer computes key natively.
        val result = BasicPitchKeyResult(null, 0.0, fromOnnx = false)
        if (audioWindow.isNotEmpty() && audioWindow.all { it.isFinite() }) {
            if (keyCache.size >= MAX_CACHE_ENTRIES) keyCache.clear()
            keyCache[trackId] = result
        }
        return result
    }

    suspend fun transcribeOfflineLyrics(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        languageHint: String? = null,
        @Suppress("UNUSED_PARAMETER") pcm16k: FloatArray = FloatArray(0),
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): WhisperTranscriptResult {
        lyricsCache[trackId]?.let { return it }
        val lang = languageHint?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: "en"
        // Whisper Tiny retired to preserve RAM/thermal headroom for AutoMix and SmolLM2-135M.
        val result = WhisperTranscriptResult(null, lang, fromOnnx = false)
        if (lyricsCache.size >= MAX_CACHE_ENTRIES) lyricsCache.clear()
        lyricsCache[trackId] = result
        return result
    }

    fun cachedTags(trackId: String): List<String> = tagCache[trackId]?.tags.orEmpty()
    fun cachedKey(trackId: String): BasicPitchKeyResult? = keyCache[trackId]
    fun clearCaches() {
        tagCache.clear()
        keyCache.clear()
        lyricsCache.clear()
    }

    internal fun decodeWhisperTokens(tokenIds: List<Int>, vocab: Array<String>): String {
        if (tokenIds.isEmpty()) return ""
        val bytes = ByteArrayOutputStream(tokenIds.size * 4)
        for (id in tokenIds) {
            if (id !in vocab.indices) continue
            val piece = vocab[id]
            for (ch in piece) {
                val mapped = gpt2UnicodeToByte[ch]
                if (mapped != null) {
                    bytes.write(mapped)
                } else {
                    for (b in ch.toString().toByteArray(Charsets.UTF_8)) {
                        bytes.write(b.toInt() and 0xff)
                    }
                }
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun computeWhisperLogMel(pcm16k: FloatArray): FloatArray {
        val mel = FloatArray(WHISPER_N_MELS * WHISPER_N_FRAMES)
        val nFreqs = WHISPER_N_FFT / 2 + 1
        val real = FloatArray(WHISPER_N_FFT)
        val imag = FloatArray(WHISPER_N_FFT)
        val magSq = FloatArray(nFreqs)
        val activeFrames = min(
            WHISPER_N_FRAMES,
            ((pcm16k.size + WHISPER_HOP_LENGTH - 1) / WHISPER_HOP_LENGTH).coerceAtLeast(1),
        )
        var maxLog = Float.NEGATIVE_INFINITY

        for (frame in 0 until WHISPER_N_FRAMES) {
            if (frame < activeFrames) {
                val center = frame * WHISPER_HOP_LENGTH
                val start = center - WHISPER_WIN_LENGTH / 2
                real.fill(0f)
                imag.fill(0f)
                for (i in 0 until WHISPER_WIN_LENGTH) {
                    val idx = start + i
                    val sample = if (idx in pcm16k.indices) pcm16k[idx].coerceIn(-1f, 1f) else 0f
                    real[i] = sample * whisperHannWindow[i]
                }
                fftRadix2(real, imag)
                for (k in 0 until nFreqs) {
                    magSq[k] = real[k] * real[k] + imag[k] * imag[k]
                }
                for (m in 0 until WHISPER_N_MELS) {
                    val weights = whisperMelFilters[m]
                    var sum = 0.0
                    for (k in 0 until nFreqs) {
                        sum += weights[k] * magSq[k]
                    }
                    val logVal = log10(max(sum, 1e-10)).toFloat()
                    mel[m * WHISPER_N_FRAMES + frame] = logVal
                    if (logVal > maxLog) maxLog = logVal
                }
            } else {
                val floor = -10f
                for (m in 0 until WHISPER_N_MELS) {
                    mel[m * WHISPER_N_FRAMES + frame] = floor
                }
                if (floor > maxLog) maxLog = floor
            }
        }

        val minLog = maxLog - 8.0f
        for (i in mel.indices) {
            val clamped = max(mel[i], minLog)
            mel[i] = (clamped + 4.0f) / 4.0f
        }
        return mel
    }

    private fun buildWhisperMelFilterbank(): Array<FloatArray> {
        val nFreqs = WHISPER_N_FFT / 2 + 1
        val fMin = 0.0
        val fMax = WHISPER_SAMPLE_RATE / 2.0
        fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
        fun melToHz(mel: Double): Double = 700.0 * (Math.pow(10.0, mel / 2595.0) - 1.0)

        val melMin = hzToMel(fMin)
        val melMax = hzToMel(fMax)
        val melPoints = DoubleArray(WHISPER_N_MELS + 2) { i ->
            melMin + (melMax - melMin) * i / (WHISPER_N_MELS + 1)
        }
        val hzPoints = DoubleArray(melPoints.size) { melToHz(melPoints[it]) }
        val binFreqs = DoubleArray(nFreqs) { k -> k.toDouble() * WHISPER_SAMPLE_RATE / WHISPER_N_FFT }

        return Array(WHISPER_N_MELS) { m ->
            val left = hzPoints[m]
            val center = hzPoints[m + 1]
            val right = hzPoints[m + 2]
            val enorm = 2.0 / max(right - left, 1e-6)
            FloatArray(nFreqs) { k ->
                val f = binFreqs[k]
                val w = when {
                    f < left || f > right -> 0.0
                    f <= center -> (f - left) / max(center - left, 1e-6)
                    else -> (right - f) / max(right - center, 1e-6)
                }
                (w * enorm).toFloat()
            }
        }
    }

    private fun fftRadix2(real: FloatArray, imag: FloatArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenR = cos(ang).toFloat()
            val wLenI = sin(ang).toFloat()
            val half = len shr 1
            var i = 0
            while (i < n) {
                var wr = 1f
                var wi = 0f
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wr - imag[i + k + half] * wi
                    val vI = real[i + k + half] * wi + imag[i + k + half] * wr
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWr = wr * wLenR - wi * wLenI
                    wi = wr * wLenI + wi * wLenR
                    wr = nextWr
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun buildGpt2UnicodeToByteMap(): Map<Char, Int> {
        val bs = ArrayList<Int>(256)
        for (b in 33..126) bs.add(b)
        for (b in 161..172) bs.add(b)
        for (b in 174..255) bs.add(b)
        val cs = ArrayList<Int>(bs)
        var n = 0
        for (b in 0..255) {
            if (b !in bs) {
                bs.add(b)
                cs.add(256 + n)
                n++
            }
        }
        val map = HashMap<Char, Int>(256)
        for (i in bs.indices) {
            map[cs[i].toChar()] = bs[i]
        }
        return map
    }
}
