// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import java.io.DataInputStream
import java.security.MessageDigest
import java.nio.FloatBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException

/** Simulation-only model. A local self-test, never a provider routing decision. */
internal object AsiExperimentalModel {
    // AAPT expands the checked-in .onnx.gz and removes .gz in the APK. Verify the raw bytes.
    private const val ASSET = "aurelis_stream_intelligence/asi_lab_fp32.onnx"
    const val ASSET_BYTES = 77_552
    private const val SHA = "883e92577d21ec6311eb59c8d971040c8fa9e1a022f938d7ca5d6453798e2c06"
    private val mutex = Mutex()
    enum class Result { PASSED, FAILED }

    suspend fun selfTest(context: Context, throwOnFailure: Boolean = false): Result = withContext(Dispatchers.IO) {
        if (Aui2RuntimeState.isArm32Locked) return@withContext Result.FAILED
        mutex.withLock {
            try {
                val bytes = ByteArray(ASSET_BYTES)
                DataInputStream(context.assets.open(ASSET)).use { input ->
                    input.readFully(bytes)
                    check(input.read() == -1) { "Unexpected ASI asset size" }
                }
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                val actual = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
                check(actual == SHA) { "ASI asset SHA-256 mismatch" }
                val env = OrtEnvironment.getEnvironment()
                OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(1)
                    options.setInterOpNumThreads(1)
                    options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    options.addConfigEntry("session.intra_op.allow_spinning", "0")
                    options.setCPUArenaAllocator(false)
                    options.setMemoryPatternOptimization(false)
                    env.createSession(bytes, options).use { session ->
                        val input = session.inputInfo["features"]?.info as? TensorInfo
                        val output = session.outputInfo["predictions"]?.info as? TensorInfo
                        check(session.inputNames == setOf("features") &&
                            session.outputNames == setOf("predictions")) { "Unexpected ASI tensor names" }
                        check(input?.type == OnnxJavaType.FLOAT && input.shape.size == 2 && input.shape[1] == 64L) { "Unexpected ASI input type or shape" }
                        check(output?.type == OnnxJavaType.FLOAT && output.shape.size == 2 && output.shape[1] == 8L) { "Unexpected ASI output type or shape" }
                        // Controlled synthetic probes test the frozen graph, not actual provider performance.
                        fun predict(features: FloatArray): FloatArray {
                            return OnnxTensor.createTensor(env, FloatBuffer.wrap(features), longArrayOf(1, 64)).use { tensor ->
                                session.run(mapOf("features" to tensor)).use { result ->
                                    val row = (result.get("predictions").orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
                                    check(row != null && row.size == 8 && row.all { it.isFinite() && it >= 0f }) {
                                        "Invalid ASI probe output"
                                    }
                                    check(listOf(0, 3, 4, 7).all { row[it] <= 1f }) { "ASI probability out of range" }
                                    row.copyOf()
                                }
                            }
                        }
                        val probes = listOf(FloatArray(64), FloatArray(64) { 0.5f },
                            FloatArray(64) { 1f }, FloatArray(64) { (it % 11) / 10f })
                        for (probe in probes) {
                            val first = predict(probe)
                            val second = predict(probe)
                            check(first.indices.all { kotlin.math.abs(first[it] - second[it]) <= 1e-5f }) {
                                "ASI repeated CPU inference differs"
                            }
                        }
                    }
                }
                Result.PASSED
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                if (throwOnFailure) throw error
                Log.w("AurelisAsi", "Local ASI self-test failed", error)
                Result.FAILED
            } catch (error: LinkageError) {
                if (throwOnFailure) throw error
                Log.w("AurelisAsi", "Local ASI runtime unavailable", error)
                Result.FAILED
            }
        }
    }
}
