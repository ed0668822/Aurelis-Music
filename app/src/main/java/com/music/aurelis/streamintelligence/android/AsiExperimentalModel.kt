// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.android

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.music.aurelis.streamintelligence.packaging.CompressedDataPayload
import java.io.ByteArrayOutputStream
import java.nio.FloatBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException

/** Simulation-only model. A local self-test, never a provider routing decision. */
internal object AsiExperimentalModel {
    private const val ASSET = "aurelis_stream_intelligence/asi_lab_fp32.onnx.gz"
    private const val SIZE = 77552L
    private const val SHA = "883e92577d21ec6311eb59c8d971040c8fa9e1a022f938d7ca5d6453798e2c06"
    private val mutex = Mutex()
    enum class Result { PASSED, FAILED }

    suspend fun selfTest(context: Context): Result = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val bytes = ByteArrayOutputStream(SIZE.toInt()).use { output ->
                    context.assets.open(ASSET).use { input ->
                        CompressedDataPayload.inflateVerified(input, output,
                            CompressedDataPayload.Manifest(SIZE, SHA))
                    }
                    output.toByteArray()
                }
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
                            session.outputNames == setOf("predictions"))
                        check(input?.type == OnnxJavaType.FLOAT && input.shape.size == 2 && input.shape[1] == 64L)
                        check(output?.type == OnnxJavaType.FLOAT && output.shape.size == 2 && output.shape[1] == 8L)
                        // Synthetic integrity probe, not an actual device or provider prediction.
                        OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(64)), longArrayOf(1,64)).use { tensor ->
                            session.run(mapOf("features" to tensor)).use { result ->
                                val row = (result.get("predictions").orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
                                check(row != null && row.size == 8 && row.all { it.isFinite() && it >= 0f })
                                check(listOf(0,3,4,7).all { row[it] <= 1f })
                            }
                        }
                    }
                }
                Result.PASSED
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Result.FAILED
            } catch (_: LinkageError) {
                Result.FAILED
            }
        }
    }
}
