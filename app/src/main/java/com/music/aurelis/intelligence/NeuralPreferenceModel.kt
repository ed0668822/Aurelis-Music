// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * ARE Neural v2 Power: a locally trained 78-128-64-32-16-8-1 MLP.
 * Feature hashing for known artist/album IDs, 15 acoustic values and presence
 * masks. Explicit feedback and observed plays/skips only; unobserved tracks
 * are never fabricated as negative labels. Class-balanced weighted BCE,
 * deterministic Xavier initialization, clipped logits and mini-batch AdamW.
 * Weights live only in the immutable memory snapshot's lazy cache.
 */
internal class NeuralPreferenceModel private constructor(
    private val network: Network,
    private val artists: Set<String>,
    private val albums: Set<String>,
    val positiveExamples: Int,
    val negativeExamples: Int,
    val trainingLoss: Double,
) {
    val examples: Int get() = positiveExamples + negativeExamples

    fun boost(artist: String, album: String?, acoustic: AcousticSignature? = null): Double {
        val a = key(artist)
        val b = albumKey(a, album)
        val knownArtist = a in artists
        val knownAlbum = b in albums
        val vector = features(a.takeIf { knownArtist }, b.takeIf { knownAlbum }, acoustic)
        if (!knownArtist && !knownAlbum && (63 until INPUT).none { vector[it] != 0.0 }) return 0.0
        val reserved = IntelligenceComputeBudget.reserveUpTo(1)
        if (reserved == 0) return 0.0
        try {
            val probability = network.predict(vector)
            return (12.0 * (2.0 * probability - 1.0)).takeIf { it.isFinite() } ?: 0.0
        } finally {
            IntelligenceComputeBudget.release(reserved)
        }
    }

    companion object {
        private const val INPUT = 78
        private val LAYER_SIZES = intArrayOf(INPUT, 128, 64, 32, 16, 8, 1)
        val ARCHITECTURE = LAYER_SIZES.joinToString(" → ")
        val PARAMETERS = (1 until LAYER_SIZES.size).sumOf { i -> (LAYER_SIZES[i - 1] + 1) * LAYER_SIZES[i] }
        private const val EPOCHS = 12
        private const val SMALL_DATA_EPOCHS = 24
        private const val BATCH_SIZE = 4
        private const val LR = 0.003
        private const val L2 = 0.001

        const val MIN_EXAMPLES_PER_CLASS = 2

        // Keep diagnostics and training in agreement about what qualifies as evidence.
        fun evidenceClass(row: LearnedTrack): Int = when {
            row.rating == -1 -> -1
            row.rating == 1 -> 1
            row.plays > 0 && row.plays > row.skips -> 1
            row.skips >= 2 && row.skips > row.plays -> -1
            else -> 0
        }

        private data class Example(val row: LearnedTrack, val target: Double, val weight: Double)
        private data class Sample(val x: DoubleArray, val y: Double, val weight: Double)

        fun fit(rows: Collection<LearnedTrack>, limit: Int, checkpoint: () -> Unit = {}): NeuralPreferenceModel? {
            if (limit < 4) return null
            val observed = rows.sortedByDescending { it.last }.mapNotNull { row ->
                when (evidenceClass(row)) {
                    -1 -> Example(row, 0.0, if (row.rating == -1) 2.0 else 0.65)
                    1 -> Example(row, 1.0, if (row.rating == 1) 2.0 else 1.0)
                    else -> null
                }
            }
            val cap = limit.coerceAtMost(128) / 2
            val positive = observed.filter { it.target == 1.0 }.take(cap)
            val negative = observed.filter { it.target == 0.0 }.take(cap)
            if (positive.size < MIN_EXAMPLES_PER_CLASS || negative.size < MIN_EXAMPLES_PER_CLASS) return null
            val selected = positive + negative
            val artists = selected.mapNotNull { key(it.row.artist) }.toSet()
            val albums = selected.mapNotNull { albumKey(key(it.row.artist), it.row.album) }.toSet()
            val samples = selected.map {
                val classSize = if (it.target == 1.0) positive.size else negative.size
                Sample(features(key(it.row.artist), albumKey(key(it.row.artist), it.row.album), it.row.acoustic),
                    it.target, it.weight * selected.size / (2.0 * classSize))
            }
            val network = Network()
            val random = Random(1337)
            network.train(samples, random, checkpoint)
            val loss = samples.map {
                val p = network.predict(it.x).coerceIn(1e-6, 1.0 - 1e-6)
                -it.y * ln(p) - (1.0 - it.y) * ln(1.0 - p)
            }.average()
            // Do not use a divergent or worse-than-uninformative model.
            if (!loss.isFinite() || loss >= ln(2.0)) return null
            return NeuralPreferenceModel(network, artists, albums, positive.size, negative.size, loss)
        }

        private fun key(s: String?): String? = s?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "unknown artist" && it != "<unknown>" && it != "unknown album" }
        private fun albumKey(artist: String?, album: String?): String? =
            if (artist == null) null else key(album)?.let { "$artist\u0001$it" }

        private fun features(artist: String?, album: String?, acoustic: AcousticSignature?): DoubleArray {
            val x = DoubleArray(INPUT)
            artist?.let { x[(it.hashCode() and Int.MAX_VALUE) % 32] = 1.0 }
            album?.let { x[32 + (it.hashCode() and Int.MAX_VALUE) % 16] = 1.0 }
            val values = listOf(acoustic?.bpm?.let { (it - 45.0) / 185.0 },
                acoustic?.dynamics, acoustic?.vocalActivity) +
                (acoustic?.neural?.values?.take(12).orEmpty())
            for ((i, value) in values.withIndex()) {
                // The beat detector's confidence is not an audio preference.
                if (i >= 3 && NeuralMusicEmbedding.isBeatConfidence(i - 3)) continue
                if (value != null && value.isFinite() && value in 0.0..1.0) {
                    x[48 + i] = 2.0 * value - 1.0
                    x[63 + i] = 1.0
                }
            }
            return x
        }

        private fun sigmoid(v: Double) = 1.0 / (1.0 + exp(-v.coerceIn(-12.0, 12.0)))
    }

    private class Network {
        private val random = Random(71)

        private class Layer(val input: Int, val output: Int, random: Random) {
            private val bound = sqrt(6.0 / (input + output))
            val weights = DoubleArray(input * output) { random.nextDouble(-bound, bound) }
            val biases = DoubleArray(output)

            fun forward(x: DoubleArray, last: Boolean): DoubleArray = DoubleArray(output) { j ->
                var sum = biases[j]
                val offset = j * input
                for (i in 0 until input) sum += x[i] * weights[offset + i]
                if (last) sigmoid(sum) else tanh(sum)
            }
        }

        private class AdamState(size: Int) {
            val gradient = DoubleArray(size)
            private val first = DoubleArray(size)
            private val second = DoubleArray(size)

            fun update(values: DoubleArray, count: Int, correction1: Double, correction2: Double, decay: Double) {
                for (i in values.indices) {
                    val g = (gradient[i] / count).coerceIn(-2.0, 2.0)
                    first[i] = 0.9 * first[i] + 0.1 * g
                    second[i] = 0.999 * second[i] + 0.001 * g * g
                    val direction = (first[i] / correction1) / (sqrt(second[i] / correction2) + 1e-8)
                    values[i] = (values[i] - LR * (direction + decay * values[i])).coerceIn(-3.0, 3.0)
                    gradient[i] = 0.0
                }
            }
        }

        private val layers = Array(LAYER_SIZES.size - 1) { i ->
            Layer(LAYER_SIZES[i], LAYER_SIZES[i + 1], random)
        }

        fun predict(x: DoubleArray): Double {
            var activation = x
            for (i in layers.indices) activation = layers[i].forward(activation, i == layers.lastIndex)
            return activation[0]
        }

        fun train(samples: List<Sample>, random: Random, checkpoint: () -> Unit) {
            // Optimizer state is temporary; cached inference retains only weights and biases.
            val weightState = layers.map { AdamState(it.weights.size) }
            val biasState = layers.map { AdamState(it.biases.size) }
            var step = 0
            val epochs = if (samples.size <= 16) SMALL_DATA_EPOCHS else EPOCHS
            repeat(epochs) {
                checkpoint()
                for (batch in samples.shuffled(random).chunked(BATCH_SIZE)) {
                    for (sample in batch) {
                        val activations = ArrayList<DoubleArray>(layers.size + 1)
                        activations.add(sample.x)
                        for (i in layers.indices) {
                            activations.add(layers[i].forward(activations[i], i == layers.lastIndex))
                        }
                        var delta = doubleArrayOf(((activations.last()[0] - sample.y) * sample.weight).coerceIn(-2.0, 2.0))
                        for (index in layers.indices.reversed()) {
                            val layer = layers[index]
                            val previous = activations[index]
                            val previousDelta = if (index > 0) DoubleArray(layer.input) else null
                            val wg = weightState[index].gradient
                            val bg = biasState[index].gradient
                            for (j in 0 until layer.output) {
                                val d = delta[j]
                                bg[j] += d
                                val offset = j * layer.input
                                for (i in 0 until layer.input) {
                                    wg[offset + i] += d * previous[i]
                                    if (previousDelta != null) previousDelta[i] += d * layer.weights[offset + i]
                                }
                            }
                            if (previousDelta != null) {
                                for (i in previousDelta.indices) previousDelta[i] *= 1.0 - previous[i] * previous[i]
                                delta = previousDelta
                            }
                        }
                    }
                    step++
                    val correction1 = 1.0 - 0.9.pow(step)
                    val correction2 = 1.0 - 0.999.pow(step)
                    for (i in layers.indices) {
                        weightState[i].update(layers[i].weights, batch.size, correction1, correction2, L2)
                        biasState[i].update(layers[i].biases, batch.size, correction1, correction2, 0.0)
                    }
                }
            }
        }
    }
}
