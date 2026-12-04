// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.*
import kotlin.math.exp

internal class NeuralCore(directory: Path, private val runtime: ModelRuntime) {
    private val policy = directory.resolve("configuration.json").takeIf { Files.isRegularFile(it) }?.let { runCatching { readJson(it) }.getOrNull() }
    val eqEnabled get() = allowed("neural_eq_enabled")
    val routingEnabled get() = allowed("neural_router_enabled")
    val available get() = runtime.modelOrNull(ExpertId.FUSION) != null

    private fun allowed(key: String): Boolean = policy?.get(key)?.jsonPrimitive?.booleanOrNull == true

    private fun tensor(values: FloatArray, vararg shape: Long) = Tensor.Floats(values, shape)

    private fun routeIndex(id: ExpertId) = when (id) {
        ExpertId.BEAT -> 0
        ExpertId.YAMNET -> 1
        ExpertId.PITCH -> 2
        ExpertId.MUSICNN -> 3
        ExpertId.WHISPER -> 4
        ExpertId.CED -> 5
        ExpertId.RANKER -> 6
        ExpertId.EQ -> 7
        ExpertId.FUSION -> error("Fusion is not its own expert input")
    }

    private fun classify(task: Task, features: FloatArray, present: FloatArray, context: WorkContext) =
        runtime.using(ExpertId.FUSION, context) { _, graph ->
            val intent = FloatArray(7).also { it[task.ordinal] = 1f }
            graph.run(0, tensor(features, 1, 9, 32), tensor(present, 1, 9), tensor(intent, 1, 7)).map { it.data }
        }

    fun route(task: Task, soleAuthorizedExpert: ExpertId, context: WorkContext): ExpertId {
        if (!routingEnabled || !available) return soleAuthorizedExpert
        val present = FloatArray(9).also { it[routeIndex(soleAuthorizedExpert)] = 1f; it[8] = 1f }
        val raw = classify(task, FloatArray(9 * 32), present, context)[0]
        val top = raw.indices.maxBy { raw[it] }
        val selected = ExpertId.entries.firstOrNull { it != ExpertId.FUSION && routeIndex(it) == top }
        // Task capability and explicit transcription authorization still own the final route.
        return selected?.takeIf { it == soleAuthorizedExpert } ?: soleAuthorizedExpert
    }

    fun observe(task: Task, expert: ExpertId, result: Result?, memory: FloatArray, context: WorkContext): NeuralAssessment {
        val slot = routeIndex(expert)
        val values = FloatArray(9 * 32)
        val available = FloatArray(9).also { it[8] = 1f }
        memory.copyInto(values, destinationOffset = 8 * 32 + 2, endIndex = minOf(8, memory.size))
        if (result != null) {
            val beginning = slot * 32
            available[slot] = 1f
            values[beginning] = result.confidence?.toFloat() ?: .5f
            values[beginning + 1] = 1f
            val signals = when (val evidence = result.evidence) {
                is Evidence.Vector -> summarize(evidence.values)
                is Evidence.Rhythm -> floatArrayOf((evidence.bpm ?: 0.0).toFloat() / 200, evidence.beats.size / 120f)
                is Evidence.Harmony -> evidence.chroma.map(Double::toFloat).toFloatArray()
                is Evidence.Tags -> evidence.values.map { it.score.toFloat() }.toFloatArray()
                is Evidence.Acoustic -> summarize(evidence.embedding)
                is Evidence.Transcript -> floatArrayOf((evidence.text.length / 300f).coerceAtMost(1f))
                is Evidence.Equalization -> evidence.gainsDb.map { (it / 6).toFloat() }.toFloatArray()
                is Evidence.Similarity -> floatArrayOf(evidence.score.toFloat())
            }
            signals.copyInto(values, destinationOffset = beginning + 2, endIndex = minOf(30, signals.size))
        }
        val prediction = classify(task, values, available, context)
        val action = NeuralProposal.entries[prediction[2].indices.maxBy { prediction[2][it] }]
        return NeuralAssessment(action, sigmoid(prediction[4].single()), prediction[1].toList(), prediction[3].toList())
    }

    fun representation(ced: FloatArray, ranker: FloatArray, context: WorkContext): FloatArray {
        val features = FloatArray(9 * 32)
        summarize(ced).copyInto(features, 5 * 32)
        summarize(ranker).copyInto(features, 6 * 32)
        val present = FloatArray(9).also { it[5] = 1f; it[6] = 1f }
        val representation = classify(Task.SIMILARITY, features, present, context)[5]
        val length = kotlin.math.sqrt(ranker.sumOf { it.toDouble() * it }).coerceAtLeast(1e-10)
        return FloatArray(ranker.size) { i -> (ranker[i] / length).toFloat() + .25f * representation[i] }
    }

    private fun summarize(values: FloatArray) = FloatArray(32) { bucket ->
        (0 until 8).sumOf { values.getOrNull(bucket * 8 + it)?.toDouble() ?: 0.0 }.toFloat() / 2.828427f
    }

    private fun sigmoid(value: Float): Double = 1 / (1 + exp(-value.toDouble()))
}

enum class NeuralProposal { USE_EXPERT, UNAVAILABLE, ABSTAIN }

data class NeuralAssessment(
    val proposal: NeuralProposal, val confidence: Double, val attention: List<Float>, val recalled: List<Float>,
)
