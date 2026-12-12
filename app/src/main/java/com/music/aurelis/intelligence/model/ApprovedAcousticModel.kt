// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.MediaDataSource
import android.os.Looper
import android.system.ErrnoException
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.intelligence.unified.Aui2ModelId
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligenceReportError
import com.music.aurelis.intelligence.IntelligenceReports
import com.music.aurelis.playback.smart.AudioDecoder
import com.music.aurelis.playback.smart.EnergySample
import com.music.aurelis.playback.smart.TrackFeatures
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.math.abs
import kotlin.math.exp

/** Invoked by the existing analysis executor, using the app-private installed release. */
internal object ApprovedAcousticModel {
    const val WINDOW_VERSION = 3
    internal const val TAG_COUNT = 98
    private const val MAX_TOP_TAGS = 4
    private const val MIN_TAG_PROBABILITY = 0.55
    private const val RATE = 16_000
    private const val SAMPLES = RATE * 10
    private val DEFAULT_WINDOWS = listOf(0.0, 15.0)

    /** 98-tag acoustic vocabulary aligned with BalancedMusicRanker `tag_logits` output head. */
    private val TAG_VOCABULARY: List<String> = listOf(
        "Pop", "Rock", "Electronic", "Hip Hop", "R&B", "Indie", "Alternative", "Metal", "Jazz", "Classical",
        "Soul", "Funk", "Reggae", "Latin", "Reggaeton", "Salsa", "Bachata", "Cumbia", "Bossa Nova", "Flamenco",
        "House", "Techno", "Trance", "Drum & Bass", "Dubstep", "Lo-Fi", "Synthwave", "Ambient", "Chillout", "Downtempo",
        "Folk", "Country", "Blues", "Acoustic", "Singer-Songwriter", "Punk", "Grunge", "Shoegaze", "Post-Rock", "Progressive",
        "K-Pop", "J-Pop", "Afrobeats", "Dancehall", "Trap", "Drill", "Boom Bap", "Neo-Soul", "Disco", "New Wave",
        "Soundtrack", "Orchestral", "Cinematic", "Instrumental", "Piano", "Guitar", "Strings", "Brass", "Synthesizer", "Percussion",
        "Energetic", "Chill", "Melancholic", "Happy", "Romantic", "Dark", "Uplifting", "Dreamy", "Aggressive", "Peaceful",
        "Workout", "Focus", "Party", "Sleep", "Late Night", "Driving", "Summer", "Nostalgic", "Epic", "Groovy",
        "Fast Tempo", "Mid Tempo", "Slow Tempo", "Vocal", "Female Vocal", "Male Vocal", "Choir", "Live", "Remix", "Unplugged",
        "Warm", "Bright", "Bass Heavy", "Atmospheric", "Minimal", "Experimental", "Psychedelic", "Dance",
    )

    private val lock = ReentrantLock()
    private var encoder: OrtSession? = null
    private var ranker: BalancedMusicRanker? = null
    private var sessionThreads = 0

    private val tuningKey = "pipeline-v2-${BundledIntelligenceModel.VERSION}-${BalancedMusicRanker.SHA256.take(12)}"

    data class AnalysisOutput(
        val vector: List<Float>,
        val topTags: List<Int> = emptyList(),
        val tagLabels: List<String> = emptyList(),
        val windowVersion: Int = WINDOW_VERSION,
        val eqGainsDb: List<Float> = emptyList(),
    )

    fun selectedThreads(context: Context, maximum: Int): Int {
        val prefs = tuningPreferences(context)
        val samples = listOf(1, 2, 4).filter { it <= maximum }.mapNotNull { count ->
            prefs.getLong("$tuningKey-$count", 0L).takeIf { it > 0 }?.let { count to it }
        }.toMap()
        return AcousticThreadEfficiency.choose(samples).coerceAtMost(maximum)
    }

    private fun tuningPreferences(context: Context) =
        context.getSharedPreferences("approved_acoustic_runtime", Context.MODE_PRIVATE)

    fun hasCalibration(context: Context) = tuningPreferences(context).contains(tuningKey)

    /** Release native allocators off the audio thread, once no inference owns the sessions. */
    fun releaseIdle() {
        if (!lock.tryLock()) return
        try {
            resetSessions(0)
        } finally {
            lock.unlock()
        }
    }

    private fun resetSessions(threads: Int) {
        if (threads == sessionThreads) return
        try {
            encoder?.close()
        } finally {
            encoder = null
            try {
                ranker?.close()
            } finally {
                ranker = null
                sessionThreads = threads
            }
        }
    }

    /** Benchmarks the two frozen stages on an in-memory reference waveform during idle charging. */
    fun calibrate(context: Context, abort: () -> Boolean) {
        if (Aui2RuntimeState.isArm32Locked) return
        if (Looper.myLooper() == Looper.getMainLooper() || abort() || hasCalibration(context) || !lock.tryLock()) return
        try {
            val file = ApprovedRankingStore.file(context)
            if (!file.isFile) return
            val environment = OrtEnvironment.getEnvironment()
            val waveform = FloatArray(SAMPLES) { index ->
                (0.25 * kotlin.math.sin(2.0 * kotlin.math.PI * 440 * index / RATE)).toFloat()
            }
            val times = linkedMapOf<Int, Long>()
            for (threads in listOf(1, 2, 4).filter { it <= Runtime.getRuntime().availableProcessors() }) {
                if (abort()) return
                resetSessions(threads)
                val head = BalancedMusicRanker.open(file, threads)?.also { ranker = it } ?: return
                val slots = IntelligenceComputeBudget.reserveUpTo(threads)
                if (slots != threads) {
                    if (slots > 0) IntelligenceComputeBudget.release(slots)
                    return
                }
                val native = try {
                    openEncoder(context, environment, threads)?.also { encoder = it } ?: return
                } finally {
                    IntelligenceComputeBudget.release(slots)
                }
                val rows = mutableListOf<Long>()
                repeat(4) { iteration ->
                    if (abort()) return
                    val start = android.os.SystemClock.elapsedRealtimeNanos()
                    val inputSlots = IntelligenceComputeBudget.reserveUpTo(threads)
                    if (inputSlots != threads) {
                        if (inputSlots > 0) IntelligenceComputeBudget.release(inputSlots)
                        return
                    }
                    val ced = try {
                        embed(environment, native, waveform) ?: return
                    } finally {
                        IntelligenceComputeBudget.release(inputSlots)
                    }
                    if (abort() || head.infer(ced) == null) return
                    if (iteration > 0) rows += android.os.SystemClock.elapsedRealtimeNanos() - start
                }
                times[threads] = rows.sorted()[1]
            }
            if (times.isNotEmpty() && !abort()) {
                val editor = tuningPreferences(context).edit().putBoolean(tuningKey, true)
                times.forEach { (threadCount, nanos) -> editor.putLong("$tuningKey-$threadCount", nanos) }
                editor.apply()
            }
        } catch (error: Exception) {
            android.util.Log.w("AurelisAcoustic", "Idle calibration did not complete", error)
        } catch (_: OutOfMemoryError) {
            android.util.Log.w("AurelisAcoustic", "Insufficient memory for idle calibration")
        } finally {
            try {
                resetSessions(0)
            } finally {
                lock.unlock()
            }
        }
    }

    enum class FallbackReason {
        MODEL_MISSING, BUSY, RANKER_SESSION, WORKER_BUDGET, ENCODER_SESSION,
        SOURCE_UNAVAILABLE, DECODE, WINDOW, TENSOR, INFERENCE, IO, NATIVE,
    }

    fun analyze(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int = selectedThreads(context, 2),
        onFallback: (FallbackReason) -> Unit = {},
    ): List<Float> = analyzeDetailed(
        context = context,
        openSource = openSource,
        abort = abort,
        threads = threads,
        onFallback = onFallback,
    )?.vector.orEmpty()

    fun analyzeDetailed(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int = selectedThreads(context, 2),
        durationSeconds: Double = 0.0,
        energyCurve: List<EnergySample> = emptyList(),
        onFallback: (FallbackReason) -> Unit = {},
    ): AnalysisOutput? {
        if (Looper.myLooper() == Looper.getMainLooper() || abort()) return null
        val model = ApprovedRankingStore.file(context)
        val missing = !model.isFile
        if (missing || !lock.tryLock()) {
            onFallback(if (missing) FallbackReason.MODEL_MISSING else FallbackReason.BUSY)
            IntelligenceReports.record("inference", fallback = true)
            return null
        }
        return try {
            resetSessions(threads)
            val head = ranker ?: BalancedMusicRanker.open(model, threads)?.also {
                ranker = it
                IntelligenceReports.record("model_load", verifiedModel = true)
            } ?: return fallbackNull().also { onFallback(FallbackReason.RANKER_SESSION) }
            val encoded = encode(context, openSource, abort, threads, durationSeconds, energyCurve, onFallback)
                ?: return fallbackNull()
            if (abort()) return null
            val prediction = head.infer(encoded.first)
                ?: return fallbackNull().also { onFallback(FallbackReason.TENSOR) }
            val topTags = extractTopTags(prediction.tagLogits)
            val labels = resolveTagLabels(topTags)
            AnalysisOutput(
                vector = prediction.vector.toList(),
                topTags = topTags,
                tagLabels = labels,
                windowVersion = encoded.second,
            )
        } catch (_: OrtException) {
            fallbackNull(IntelligenceReportError.INFERENCE_FAILED).also { onFallback(FallbackReason.INFERENCE) }
        } catch (_: IOException) {
            fallbackNull(IntelligenceReportError.IO).also { onFallback(FallbackReason.IO) }
        } catch (_: ErrnoException) {
            fallbackNull(IntelligenceReportError.IO).also { onFallback(FallbackReason.IO) }
        } catch (_: LinkageError) {
            fallbackNull(IntelligenceReportError.UNSUPPORTED).also { onFallback(FallbackReason.NATIVE) }
        } finally {
            lock.unlock()
        }
    }

    private fun fallbackNull(error: IntelligenceReportError? = null): AnalysisOutput? {
        IntelligenceReports.record("inference", fallback = true, error = error)
        return null
    }

    internal fun selectWindowStarts(
        durationSeconds: Double,
        energyCurve: List<EnergySample> = emptyList(),
    ): List<Double> {
        if (!durationSeconds.isFinite() || durationSeconds < 50.0) {
            return DEFAULT_WINDOWS
        }
        val minStart = (0.10 * durationSeconds).coerceAtMost(durationSeconds - 25.0).coerceAtLeast(0.0)
        val maxStart = (durationSeconds - 11.5).coerceAtLeast(15.0)
        if (maxStart - minStart >= 14.0 && energyCurve.size >= 12) {
            val energetic = selectEnergeticStarts(energyCurve, minStart, maxStart)
            if (energetic != null) return energetic
        }
        val first = (0.25 * durationSeconds - 5.0).coerceIn(0.0, durationSeconds - 24.0)
        val second = (0.58 * durationSeconds - 5.0).coerceIn(first + 12.0, maxStart)
        return listOf(first, second)
    }

    private fun selectEnergeticStarts(
        curve: List<EnergySample>,
        minStart: Double,
        maxStart: Double,
    ): List<Double>? {
        val candidates = ArrayList<Pair<Double, Double>>()
        for (anchor in curve) {
            val start = anchor.time
            if (!start.isFinite() || start < minStart || start > maxStart) continue
            val end = start + 10.0
            var sum = 0.0
            var count = 0
            for (pt in curve) {
                if (pt.time.isFinite() && pt.energy.isFinite() && pt.energy > 1e-6 && pt.time in start..end) {
                    sum += pt.energy
                    count++
                }
            }
            if (count >= 2) candidates.add(start to (sum / count))
        }
        if (candidates.size < 2) return null
        val first = candidates.maxByOrNull { it.second } ?: return null
        val second = candidates
            .filter { abs(it.first - first.first) >= 12.0 }
            .maxByOrNull { it.second }
            ?: return null
        return if (first.first <= second.first) {
            listOf(first.first, second.first)
        } else {
            listOf(second.first, first.first)
        }
    }

    internal fun extractTopTags(tagLogits: FloatArray): List<Int> {
        if (tagLogits.size != TAG_COUNT) return emptyList()
        return tagLogits.indices
            .filter { idx ->
                val logit = tagLogits[idx].toDouble()
                logit.isFinite() && (1.0 / (1.0 + exp(-logit.coerceIn(-12.0, 12.0)))) >= MIN_TAG_PROBABILITY
            }
            .sortedByDescending { tagLogits[it] }
            .take(MAX_TOP_TAGS)
    }

    internal fun resolveTagLabels(indices: List<Int>): List<String> {
        if (indices.isEmpty()) return emptyList()
        return indices.mapNotNull { idx -> TAG_VOCABULARY.getOrNull(idx) }.distinct()
    }

    private fun encode(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int,
        durationSeconds: Double,
        energyCurve: List<EnergySample>,
        onFallback: (FallbackReason) -> Unit = {},
    ): Pair<FloatArray, Int>? {
        fun reject(reason: FallbackReason): Pair<FloatArray, Int>? {
            onFallback(reason)
            return null
        }
        var slots = IntelligenceComputeBudget.reserveUpTo(threads)
        if (slots < threads) {
            if (slots > 0) IntelligenceComputeBudget.release(slots)
            return reject(FallbackReason.WORKER_BUDGET)
        }
        if (Aui2RuntimeState.isArm32Locked) return reject(FallbackReason.ENCODER_SESSION)
        try {
            val environment = OrtEnvironment.getEnvironment()
            val session = encoder ?: openEncoder(context, environment, threads)?.also { encoder = it }
                ?: return reject(FallbackReason.ENCODER_SESSION)
            val preferredStarts = selectWindowStarts(durationSeconds, energyCurve)
            var lastReason = FallbackReason.WINDOW
            val primary = encodeWindows(environment, session, openSource, preferredStarts, abort) { lastReason = it }
            if (primary != null) {
                return primary to WINDOW_VERSION
            }
            if (abort()) return null
            if (preferredStarts != DEFAULT_WINDOWS) {
                val fallbackVec = encodeWindows(environment, session, openSource, DEFAULT_WINDOWS, abort) { lastReason = it }
                if (fallbackVec != null) return fallbackVec to 2
            }
            return reject(lastReason)
        } finally {
            IntelligenceComputeBudget.release(slots)
        }
    }

    private fun encodeWindows(
        environment: OrtEnvironment,
        session: OrtSession,
        openSource: () -> MediaDataSource?,
        starts: List<Double>,
        abort: () -> Boolean,
        onError: (FallbackReason) -> Unit,
    ): FloatArray? {
        val mean = FloatArray(256)
        val scale = 1f / starts.size
        for (start in starts) {
            if (abort()) return null
            val source = openSource() ?: run {
                onError(FallbackReason.SOURCE_UNAVAILABLE)
                return null
            }
            val decoded = source.use { AudioDecoder.decodeRegion(it, start, start + 10.25, abort) } ?: run {
                onError(FallbackReason.DECODE)
                return null
            }
            val actualStart = decoded.second
            if (!actualStart.isFinite() || actualStart > start + 0.15 || start - actualStart > 5.0) {
                onError(FallbackReason.WINDOW)
                return null
            }
            val mono = TrackFeatures.resample(decoded.first.samples, decoded.first.sampleRate, RATE.toDouble()) ?: run {
                onError(FallbackReason.WINDOW)
                return null
            }
            val skipSamples = ((start - actualStart).coerceAtLeast(0.0) * RATE).toInt()
            if (skipSamples < 0 || mono.size - skipSamples < SAMPLES) {
                onError(FallbackReason.WINDOW)
                return null
            }
            val waveform = FloatArray(SAMPLES) { mono[skipSamples + it].coerceIn(-1f, 1f) }
            if (waveform.any { !it.isFinite() }) {
                onError(FallbackReason.TENSOR)
                return null
            }
            val row = embed(environment, session, waveform) ?: run {
                onError(FallbackReason.TENSOR)
                return null
            }
            for (index in mean.indices) mean[index] += scale * row[index]
        }
        return mean
    }

    private fun embed(environment: OrtEnvironment, session: OrtSession, waveform: FloatArray): FloatArray? =
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(waveform), longArrayOf(1, SAMPLES.toLong())).use { input ->
            session.run(mapOf("waveform" to input)).use { result ->
                val row = (result.get("embedding").orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
                row?.takeIf { it.size == 256 && it.all(Float::isFinite) }
            }
        }

    private fun openEncoder(context: Context, environment: OrtEnvironment, threads: Int): OrtSession? {
        val file = Aui2RuntimeState.encoder(context)
            ?: Aui2ModelCatalog.ensureLocalFile(context, Aui2ModelId.CED_TINY)
            ?: return null
        if (!file.isFile || file.length() != Aui2ModelCatalog.CED_TINY_BYTES ||
            file.inputStream().use(::sha256) != Aui2ModelCatalog.CED_TINY_SHA256
        ) return null
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(threads)
            options.addConfigEntry("session.intra_op.allow_spinning", "0")
            options.setCPUArenaAllocator(false)
            options.setMemoryPatternOptimization(false)
            options.setInterOpNumThreads(1)
            options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            environment.createSession(file.absolutePath, options)
        }
    }

    private fun sha256(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
