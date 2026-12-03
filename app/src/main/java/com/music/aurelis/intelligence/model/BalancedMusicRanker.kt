// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.security.MessageDigest

/** Private ranking candidate. Open and infer on an intelligence worker, off the audio thread. */
internal class BalancedMusicRanker private constructor(
    private val environment: OrtEnvironment,
    private val session: OrtSession,
    private val threads: Int,
) : Closeable {
    data class Prediction(val tagLogits: FloatArray, val vector: FloatArray)

    private var closed = false

    @Synchronized
    fun infer(embedding: FloatArray): Prediction? {
        if (closed || embedding.size != EMBEDDING_DIMENSION || embedding.any { !it.isFinite() }) return null
        val slots = IntelligenceComputeBudget.reserveUpTo(threads)
        if (slots < threads) {
            if (slots > 0) IntelligenceComputeBudget.release(slots)
            return null
        }
        return try {
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(embedding), inputShape).use { input ->
                session.run(mapOf("ced_embedding" to input)).use { result ->
                    val tags = result.vector("tag_logits", TAG_DIMENSION) ?: return null
                    val vector = result.vector("vector", EMBEDDING_DIMENSION) ?: return null
                    Prediction(tags, vector)
                }
            }
        } catch (_: OrtException) {
            null
        } finally {
            IntelligenceComputeBudget.release(slots)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        session.close()
    }

    companion object {
        const val SHA256 = "5a95e4ccba5f1651f3a0bd40a671c1c9cf99a043d33d1ae8ea245c835b5c51c7"
        private const val EMBEDDING_DIMENSION = 256
        private const val TAG_DIMENSION = 98
        private const val MAX_MODEL_BYTES = 1_000_000L
        private val inputShape = longArrayOf(1, EMBEDDING_DIMENSION.toLong())

        fun open(model: File, threads: Int = 1): BalancedMusicRanker? {
            require(threads in 1..2)
            if (model.length() !in 1..MAX_MODEL_BYTES) return null
            val slots = IntelligenceComputeBudget.reserveUpTo(threads)
            if (slots < threads) {
                if (slots > 0) IntelligenceComputeBudget.release(slots)
                return null
            }
            return try {
                val bytes = model.readBytes()
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                if (hash != SHA256) return null
                val environment = OrtEnvironment.getEnvironment()
                val session = OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(threads)
                    options.setInterOpNumThreads(1)
                    options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    environment.createSession(bytes, options)
                }
                if (session.inputNames == setOf("ced_embedding") &&
                    session.outputNames == setOf("tag_logits", "vector") &&
                    isFloatRow(session.inputInfo["ced_embedding"]?.info as? TensorInfo, EMBEDDING_DIMENSION) &&
                    isFloatRow(session.outputInfo["tag_logits"]?.info as? TensorInfo, TAG_DIMENSION) &&
                    isFloatRow(session.outputInfo["vector"]?.info as? TensorInfo, EMBEDDING_DIMENSION)
                ) {
                    BalancedMusicRanker(environment, session, threads)
                } else {
                    session.close()
                    null
                }
            } catch (_: IOException) {
                null
            } catch (_: OrtException) {
                null
            } catch (_: LinkageError) {
                null
            } finally {
                IntelligenceComputeBudget.release(slots)
            }
        }

        private fun isFloatRow(info: TensorInfo?, width: Int): Boolean =
            info?.type == OnnxJavaType.FLOAT && info.shape.contentEquals(longArrayOf(1, width.toLong()))

        private fun OrtSession.Result.vector(name: String, width: Int): FloatArray? {
            val row = (get(name).orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
            return row?.takeIf { it.size == width && it.all(Float::isFinite) }
        }
    }
}
