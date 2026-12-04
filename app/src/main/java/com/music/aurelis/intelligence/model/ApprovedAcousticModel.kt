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
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligenceReportError
import com.music.aurelis.intelligence.IntelligenceReports
import com.music.aurelis.playback.smart.AudioDecoder
import com.music.aurelis.playback.smart.TrackFeatures
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock

/** Invoked by the existing analysis executor, using the app-private installed release. */
internal object ApprovedAcousticModel {
    private const val RATE = 16_000
    private const val SAMPLES = RATE * 10
    private val lock = ReentrantLock()
    private var encoder: OrtSession? = null
    private var ranker: BalancedMusicRanker? = null
    private var sessionThreads = 0
    private val tuningKey = "pipeline-v2-${BundledIntelligenceModel.VERSION}-${BalancedMusicRanker.SHA256.take(12)}"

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
                    if (abort() || head.embedding(ced) == null) return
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

    enum class FallbackReason { MODEL_MISSING, BUSY, RANKER_SESSION, WORKER_BUDGET, ENCODER_SESSION,
        SOURCE_UNAVAILABLE, DECODE, WINDOW, TENSOR, INFERENCE, IO, NATIVE }

    fun analyze(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int = selectedThreads(context, 2),
        onFallback: (FallbackReason) -> Unit = {},
    ): List<Float> {
        if (Looper.myLooper() == Looper.getMainLooper() || abort()) return emptyList()
        val model = ApprovedRankingStore.file(context)
        val missing = !model.isFile
        if (missing || !lock.tryLock()) {
            onFallback(if (missing) FallbackReason.MODEL_MISSING else FallbackReason.BUSY)
            IntelligenceReports.record("inference", fallback = true)
            return emptyList()
        }
        return try {
            resetSessions(threads)
            val head = ranker ?: BalancedMusicRanker.open(model, threads)?.also {
                ranker = it
                IntelligenceReports.record("model_load", verifiedModel = true)
            } ?: return fallback().also { onFallback(FallbackReason.RANKER_SESSION) }
            val features = encode(context, openSource, abort, threads, onFallback) ?: return fallback()
            if (abort()) emptyList() else head.embedding(features)?.also {
                AndroidFusionCore.observeApproved(context, it)
            }?.toList() ?: fallback().also { onFallback(FallbackReason.TENSOR) }
        } catch (_: OrtException) {
            fallback(IntelligenceReportError.INFERENCE_FAILED).also { onFallback(FallbackReason.INFERENCE) }
        } catch (_: IOException) {
            fallback(IntelligenceReportError.IO).also { onFallback(FallbackReason.IO) }
        } catch (_: ErrnoException) {
            fallback(IntelligenceReportError.IO).also { onFallback(FallbackReason.IO) }
        } catch (_: LinkageError) {
            fallback(IntelligenceReportError.UNSUPPORTED).also { onFallback(FallbackReason.NATIVE) }
        } finally {
            lock.unlock()
        }
    }

    private fun fallback(error: IntelligenceReportError? = null): List<Float> {
        IntelligenceReports.record("inference", fallback = true, error = error)
        return emptyList()
    }

    private fun encode(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int,
        onFallback: (FallbackReason) -> Unit = {},
    ): FloatArray? {
        fun reject(reason: FallbackReason): FloatArray? {
            onFallback(reason)
            return null
        }
        val slots = IntelligenceComputeBudget.reserveUpTo(threads)
        if (slots < threads) {
            if (slots > 0) IntelligenceComputeBudget.release(slots)
            return reject(FallbackReason.WORKER_BUDGET)
        }
        try {
            val environment = OrtEnvironment.getEnvironment()
            val session = encoder ?: openEncoder(context, environment, threads)?.also { encoder = it } ?: return reject(FallbackReason.ENCODER_SESSION)
            val mean = FloatArray(256)
            for (start in listOf(0.0, 15.0)) {
                if (abort()) return null
                val source = openSource() ?: return reject(FallbackReason.SOURCE_UNAVAILABLE)
                val decoded = source.use { AudioDecoder.decodeRegion(it, start, start + 10.0, abort) }
                    ?: return reject(FallbackReason.DECODE)
                if (kotlin.math.abs(decoded.second - start) > 0.10) return reject(FallbackReason.WINDOW)
                val mono = TrackFeatures.resample(decoded.first.samples, decoded.first.sampleRate, RATE.toDouble())
                    ?: return reject(FallbackReason.WINDOW)
                if (mono.size < SAMPLES) return reject(FallbackReason.WINDOW)
                val waveform = FloatArray(SAMPLES) { mono[it].coerceIn(-1f, 1f) }
                if (waveform.any { !it.isFinite() }) return reject(FallbackReason.TENSOR)
                val row = embed(environment, session, waveform) ?: return reject(FallbackReason.TENSOR)
                for (index in mean.indices) mean[index] += .5f * row[index]
            }
            return mean
        } finally {
            IntelligenceComputeBudget.release(slots)
        }
    }

    private fun embed(environment: OrtEnvironment, session: OrtSession, waveform: FloatArray): FloatArray? =
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(waveform), longArrayOf(1, SAMPLES.toLong())).use { input ->
            session.run(mapOf("waveform" to input)).use { result ->
                val row = (result.get("embedding").orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
                row?.takeIf { it.size == 256 && it.all(Float::isFinite) }
            }
        }

    private fun openEncoder(context: Context, environment: OrtEnvironment, threads: Int): OrtSession? {
        val file = AndroidFusionCore.encoder() ?: File(
            context.noBackupFilesDir, "intelligence/ced-mini-v${BundledIntelligenceModel.VERSION}.onnx",
        )
        if (!file.isFile || file.length() != BundledIntelligenceModel.SIZE_BYTES ||
            file.inputStream().use(::sha256) != BundledIntelligenceModel.SHA_256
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
