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
import android.system.Os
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

    fun analyze(context: Context, openSource: () -> MediaDataSource?, abort: () -> Boolean): List<Float> {
        if (Looper.myLooper() == Looper.getMainLooper() || abort()) return emptyList()
        val model = ApprovedRankingStore.file(context)
        if (!model.isFile || !lock.tryLock()) {
            IntelligenceReports.record("inference", fallback = true)
            return emptyList()
        }
        return try {
            val head = ranker ?: BalancedMusicRanker.open(model, threads = 2)?.also {
                ranker = it
                IntelligenceReports.record("model_load", verifiedModel = true)
            } ?: return fallback()
            val features = encode(context, openSource, abort) ?: return fallback()
            if (abort()) emptyList() else head.infer(features)?.vector?.toList() ?: fallback()
        } catch (_: OrtException) {
            fallback(IntelligenceReportError.INFERENCE_FAILED)
        } catch (_: IOException) {
            fallback(IntelligenceReportError.IO)
        } catch (_: ErrnoException) {
            fallback(IntelligenceReportError.IO)
        } catch (_: LinkageError) {
            fallback(IntelligenceReportError.UNSUPPORTED)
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
    ): FloatArray? {
        val slots = IntelligenceComputeBudget.reserveUpTo(2)
        if (slots < 2) {
            if (slots > 0) IntelligenceComputeBudget.release(slots)
            return null
        }
        try {
            val environment = OrtEnvironment.getEnvironment()
            val session = encoder ?: openEncoder(context, environment)?.also { encoder = it } ?: return null
            val mean = FloatArray(256)
            for (start in listOf(0.0, 15.0)) {
                if (abort()) return null
                val decoded = openSource()?.use { AudioDecoder.decodeRegion(it, start, start + 10.0, abort) }
                    ?: return null
                if (kotlin.math.abs(decoded.second - start) > 0.10) return null
                val mono = TrackFeatures.resample(decoded.first.samples, decoded.first.sampleRate, RATE.toDouble()) ?: return null
                if (mono.size < SAMPLES) return null
                val waveform = FloatArray(SAMPLES) { mono[it].coerceIn(-1f, 1f) }
                if (waveform.any { !it.isFinite() }) return null
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(waveform), longArrayOf(1, SAMPLES.toLong())).use { input ->
                    session.run(mapOf("waveform" to input)).use { result ->
                        val row = (result.get("embedding").orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
                            ?: return null
                        if (row.size != mean.size || row.any { !it.isFinite() }) return null
                        for (index in mean.indices) mean[index] += .5f * row[index]
                    }
                }
            }
            return mean
        } finally {
            IntelligenceComputeBudget.release(slots)
        }
    }

    private fun openEncoder(context: Context, environment: OrtEnvironment): OrtSession? {
        val root = checkNotNull(ApprovedRankingStore.file(context).parentFile)
        val file = File(root, "ced-mini-v${BundledIntelligenceModel.VERSION}.onnx")
        if (!file.isFile || file.length() != BundledIntelligenceModel.SIZE_BYTES ||
            file.inputStream().use(::sha256) != BundledIntelligenceModel.SHA_256
        ) {
            val staged = File.createTempFile("ced-", ".onnx", root)
            try {
                context.assets.open(BundledIntelligenceModel.ASSET_PATH).use { input ->
                    staged.outputStream().use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                if (staged.length() != BundledIntelligenceModel.SIZE_BYTES ||
                    staged.inputStream().use(::sha256) != BundledIntelligenceModel.SHA_256
                ) return null
                Os.rename(staged.absolutePath, file.absolutePath)
            } finally {
                staged.delete()
            }
        }
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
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
