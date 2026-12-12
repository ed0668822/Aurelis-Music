// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * ARE Neural v3 Compact: locally trained 112-64-24-1 SiLU MLP in Float32.
 * Uses collision-resistant signed double feature hashing (count-sketch) for
 * known artist/album IDs, 15 conventional acoustic values + masks, and a 16-d
 * pooled projection of the verified 256-d CED-Mini embedding.
 * Explicit feedback and observed plays/skips only; unobserved tracks are never
 * fabricated as negative labels. Stratified validation hold-out prevents
 * memorizing conflicting noise on larger profiles.
 */
internal class NeuralPreferenceModel private constructor(
    private val network: Network,
    private val artists: Set<String>,
    private val albums: Set<String>,
    private val trainedWithApproved: Boolean,
    val positiveExamples: Int,
    val negativeExamples: Int,
    val trainingLoss: Double,
) {
    val examples: Int get() = positiveExamples + negativeExamples

    fun boost(artist: String, album: String?, acoustic: AcousticSignature? = null): Double {
        val vector = preparedVector(artist, album, acoustic) ?: return 0.0
        val reserved = IntelligenceComputeBudget.reserveUpTo(1)
        if (reserved == 0) return 0.0
        try {
            return scoreVector(vector)
        } finally {
            IntelligenceComputeBudget.release(reserved)
        }
    }

    /** Evaluates preference when the caller already holds a batch compute-budget permit. */
    internal fun boostPermitted(artist: String, album: String?, acoustic: AcousticSignature? = null): Double {
        val vector = preparedVector(artist, album, acoustic) ?: return 0.0
        return scoreVector(vector)
    }

    private fun preparedVector(artist: String, album: String?, acoustic: AcousticSignature?): FloatArray? {
        val a = key(artist)
        val b = albumKey(a, album)
        val knownArtist = a != null && a in artists
        val knownAlbum = b != null && b in albums
        val vector = features(
            artist = a.takeIf { knownArtist },
            album = b.takeIf { knownAlbum },
            acoustic = acoustic,
            includeApproved = trainedWithApproved,
        )
        val hasAcoustic = (CONVENTIONAL_MASK_OFFSET until CONVENTIONAL_MASK_OFFSET + CONVENTIONAL_DIM)
            .any { vector[it] != 0f } || vector[APPROVED_MASK_INDEX] != 0f
        return if (!knownArtist && !knownAlbum && !hasAcoustic) null else vector
    }

    private fun scoreVector(vector: FloatArray): Double {
        val probability = network.predict(vector).toDouble()
        return (12.0 * (2.0 * probability - 1.0)).takeIf { it.isFinite() } ?: 0.0
    }

    companion object {
        private const val ARTIST_BUCKETS = 48
        private const val ALBUM_OFFSET = 48
        private const val ALBUM_BUCKETS = 16
        private const val CONVENTIONAL_OFFSET = 64
        private const val CONVENTIONAL_DIM = 15
        private const val CONVENTIONAL_MASK_OFFSET = 79
        private const val APPROVED_OFFSET = 94
        private const val APPROVED_POOLED_DIM = 16
        private const val APPROVED_MASK_INDEX = 110
        private const val APPROVED_ENERGY_INDEX = 111
        private const val INPUT = 112
        private const val INV_SQRT2 = 0.70710677f

        private val LAYER_SIZES = intArrayOf(INPUT, 64, 24, 1)
        val ARCHITECTURE = LAYER_SIZES.joinToString(" → ")
        val PARAMETERS = (1 until LAYER_SIZES.size).sumOf { i -> (LAYER_SIZES[i - 1] + 1) * LAYER_SIZES[i] }

        private const val EPOCHS = 16
        private const val SMALL_DATA_EPOCHS = 24
        private const val EARLY_STOP_PATIENCE = 5
        private const val BATCH_SIZE = 4
        private const val LR = 0.004f
        private const val L2 = 0.001f

        const val MIN_EXAMPLES_PER_CLASS = 2

        // Keep diagnostics and training in agreement about what qualifies as evidence.
        fun evidenceClass(row: LearnedTrack): Int = when {
            row.rating == -1 -> -1
            row.rating == 1 -> 1
            row.plays > 0 && row.plays > row.skips -> 1
            row.skips >= 2 && row.skips > row.plays -> -1
            else -> 0
        }

        private data class Example(val row: LearnedTrack, val target: Float, val weight: Float)
        private data class Sample(val x: FloatArray, val y: Float, val weight: Float)

        fun fit(rows: Collection<LearnedTrack>, limit: Int, checkpoint: () -> Unit = {}): NeuralPreferenceModel? {
            if (limit < 4) return null
            val observed = rows.sortedByDescending { it.last }.mapNotNull { row ->
                when (evidenceClass(row)) {
                    -1 -> Example(row, 0f, if (row.rating == -1) 2.0f else 0.65f)
                    1 -> Example(row, 1f, if (row.rating == 1) 2.0f else 1.0f)
                    else -> null
                }
            }
            val cap = limit.coerceAtMost(128) / 2
            val positive = observed.filter { it.target == 1f }.take(cap)
            val negative = observed.filter { it.target == 0f }.take(cap)
            if (positive.size < MIN_EXAMPLES_PER_CLASS || negative.size < MIN_EXAMPLES_PER_CLASS) return null

            val selected = positive + negative
            val hasApproved = selected.any { ex ->
                ex.row.acoustic?.approvedVector?.let { it.size == 256 && it.all(Float::isFinite) } == true
            }
            val artists = selected.mapNotNull { key(it.row.artist) }.toSet()
            val albums = selected.mapNotNull { albumKey(key(it.row.artist), it.row.album) }.toSet()

            fun toSample(ex: Example): Sample {
                val classSize = if (ex.target == 1f) positive.size else negative.size
                val aKey = key(ex.row.artist)
                return Sample(
                    x = features(aKey, albumKey(aKey, ex.row.album), ex.row.acoustic, hasApproved),
                    y = ex.target,
                    weight = (ex.weight * selected.size / (2.0f * classSize)),
                )
            }

            val (trainExamples, valExamples) = splitHoldout(positive, negative)
            val trainSamples = trainExamples.map(::toSample)
            val valSamples = valExamples.map(::toSample)
            val allSamples = if (valSamples.isEmpty()) trainSamples else trainSamples + valSamples

            val network = Network()
            val random = Random(1337)
            network.train(trainSamples, valSamples, random, checkpoint)

            val maxAcceptableLoss = ln(2.0) - 1e-4
            val overallLoss = meanBce(network, allSamples)
            if (!overallLoss.isFinite() || overallLoss >= maxAcceptableLoss) return null
            if (valSamples.isNotEmpty()) {
                val holdoutLoss = meanBce(network, valSamples)
                if (!holdoutLoss.isFinite() || holdoutLoss >= maxAcceptableLoss) return null
            }
            return NeuralPreferenceModel(
                network = network,
                artists = artists,
                albums = albums,
                trainedWithApproved = hasApproved,
                positiveExamples = positive.size,
                negativeExamples = negative.size,
                trainingLoss = overallLoss,
            )
        }

        private fun splitHoldout(
            positive: List<Example>,
            negative: List<Example>,
        ): Pair<List<Example>, List<Example>> {
            if (positive.size < 5 || negative.size < 5) return (positive + negative) to emptyList()
            val trainPos = positive.filterIndexed { idx, _ -> idx % 5 != 4 }.toMutableList()
            val candPos = positive.filterIndexed { idx, _ -> idx % 5 == 4 }
            val trainNeg = negative.filterIndexed { idx, _ -> idx % 5 != 4 }.toMutableList()
            val candNeg = negative.filterIndexed { idx, _ -> idx % 5 == 4 }

            val baseTrain = trainPos + trainNeg
            val trainArtists = baseTrain.mapNotNull { key(it.row.artist) }.toSet()
            val trainAlbums = baseTrain.mapNotNull { albumKey(key(it.row.artist), it.row.album) }.toSet()
            val trainHasAudio = baseTrain.any { it.row.acoustic != null }

            fun canValidate(ex: Example): Boolean {
                val a = key(ex.row.artist)
                val b = albumKey(a, ex.row.album)
                return (a != null && a in trainArtists) ||
                    (b != null && b in trainAlbums) ||
                    (trainHasAudio && ex.row.acoustic != null)
            }

            val valPos = ArrayList<Example>()
            for (ex in candPos) if (canValidate(ex)) valPos.add(ex) else trainPos.add(ex)
            val valNeg = ArrayList<Example>()
            for (ex in candNeg) if (canValidate(ex)) valNeg.add(ex) else trainNeg.add(ex)

            return if (valPos.isEmpty() || valNeg.isEmpty()) {
                (positive + negative) to emptyList()
            } else {
                (trainPos + trainNeg) to (valPos + valNeg)
            }
        }

        private fun meanBce(network: Network, samples: List<Sample>): Double =
            samples.map {
                val p = network.predict(it.x).toDouble().coerceIn(1e-6, 1.0 - 1e-6)
                val y = it.y.toDouble()
                -y * ln(p) - (1.0 - y) * ln(1.0 - p)
            }.average()

        private fun key(s: String?): String? = s?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "unknown artist" && it != "<unknown>" && it != "unknown album" }

        private fun albumKey(artist: String?, album: String?): String? =
            if (artist == null) null else key(album)?.let { "$artist\u0001$it" }

        private fun mix32(seed: Int): Int {
            var z = seed
            z = (z xor (z ushr 16)) * 0x85ebca6b.toInt()
            z = (z xor (z ushr 13)) * 0xc2b2ae35.toInt()
            return z xor (z ushr 16)
        }

        private fun sketchInto(x: FloatArray, offset: Int, buckets: Int, token: String) {
            val base = token.hashCode()
            val h1 = mix32(base xor 0x27d4eb2d)
            val h2 = mix32(base xor 0x165667b1)
            val idx1 = (h1 and Int.MAX_VALUE) % buckets
            var idx2 = (h2 and Int.MAX_VALUE) % (buckets - 1)
            if (idx2 >= idx1) idx2 += 1
            x[offset + idx1] += if ((h1 and 1) == 0) INV_SQRT2 else -INV_SQRT2
            x[offset + idx2] += if ((h2 and 1) == 0) INV_SQRT2 else -INV_SQRT2
        }

        private fun features(
            artist: String?,
            album: String?,
            acoustic: AcousticSignature?,
            includeApproved: Boolean,
        ): FloatArray {
            val x = FloatArray(INPUT)
            artist?.let { sketchInto(x, 0, ARTIST_BUCKETS, it) }
            album?.let { sketchInto(x, ALBUM_OFFSET, ALBUM_BUCKETS, it) }

            val values = listOf(
                acoustic?.bpm?.let { (it - 45.0) / 185.0 },
                acoustic?.dynamics,
                acoustic?.vocalActivity,
            ) + (acoustic?.neural?.values?.take(12).orEmpty())

            for ((i, value) in values.withIndex()) {
                // The beat detector's confidence is not an audio preference.
                if (i >= 3 && NeuralMusicEmbedding.isBeatConfidence(i - 3)) continue
                if (value != null && value.isFinite() && value in 0.0..1.0) {
                    x[CONVENTIONAL_OFFSET + i] = (2.0 * value - 1.0).toFloat()
                    x[CONVENTIONAL_MASK_OFFSET + i] = 1f
                }
            }

            if (includeApproved) {
                val approved = acoustic?.approvedVector
                if (approved != null && approved.size == 256 && approved.all(Float::isFinite)) {
                    val pooled = DoubleArray(APPROVED_POOLED_DIM)
                    for (block in 0 until APPROVED_POOLED_DIM) {
                        val start = block * 16
                        var sum = 0.0
                        for (k in 0 until 16) sum += approved[start + k].toDouble()
                        pooled[block] = sum / 16.0
                    }
                    val norm = sqrt(pooled.sumOf { it * it })
                    if (norm > 1e-6 && norm.isFinite()) {
                        for (block in 0 until APPROVED_POOLED_DIM) {
                            x[APPROVED_OFFSET + block] = (pooled[block] / norm).coerceIn(-1.0, 1.0).toFloat()
                        }
                        x[APPROVED_MASK_INDEX] = 1f
                        x[APPROVED_ENERGY_INDEX] = (norm * 4.0).coerceIn(0.0, 1.0).toFloat()
                    }
                }
            }
            return x
        }

        private fun sigmoid(v: Float): Float =
            (1.0 / (1.0 + exp(-v.coerceIn(-12f, 12f).toDouble()))).toFloat()
    }

    private class Network {
        private val random = Random(71)

        private class Layer(val input: Int, val output: Int, random: Random) {
            private val bound = sqrt(6.0 / (input + output)).toFloat()
            val weights = FloatArray(input * output) { (random.nextDouble(-1.0, 1.0) * bound).toFloat() }
            val biases = FloatArray(output)

            fun forward(x: FloatArray, last: Boolean): FloatArray = FloatArray(output) { j ->
                var sum = biases[j]
                val offset = j * input
                for (i in 0 until input) sum += x[i] * weights[offset + i]
                if (last) {
                    sigmoid(sum)
                } else {
                    val s = sigmoid(sum)
                    sum * s
                }
            }

            fun forwardWithGrad(x: FloatArray, out: FloatArray, deriv: FloatArray?) {
                for (j in 0 until output) {
                    var sum = biases[j]
                    val offset = j * input
                    for (i in 0 until input) sum += x[i] * weights[offset + i]
                    val s = sigmoid(sum)
                    if (deriv == null) {
                        out[j] = s
                    } else {
                        out[j] = sum * s
                        deriv[j] = s * (1f + sum * (1f - s))
                    }
                }
            }
        }

        private class AdamState(size: Int) {
            val gradient = FloatArray(size)
            private val first = FloatArray(size)
            private val second = FloatArray(size)

            fun update(values: FloatArray, count: Int, correction1: Float, correction2: Float, decay: Float) {
                for (i in values.indices) {
                    val g = (gradient[i] / count).coerceIn(-2f, 2f)
                    first[i] = 0.9f * first[i] + 0.1f * g
                    second[i] = 0.999f * second[i] + 0.001f * g * g
                    val direction = (first[i] / correction1) / (sqrt(second[i] / correction2) + 1e-8f)
                    values[i] = (values[i] - LR * (direction + decay * values[i])).coerceIn(-3f, 3f)
                    gradient[i] = 0f
                }
            }
        }

        private val layers = Array(LAYER_SIZES.size - 1) { i ->
            Layer(LAYER_SIZES[i], LAYER_SIZES[i + 1], random)
        }

        fun predict(x: FloatArray): Float {
            var activation = x
            for (i in layers.indices) activation = layers[i].forward(activation, i == layers.lastIndex)
            return activation[0]
        }

        fun train(
            trainSamples: List<Sample>,
            valSamples: List<Sample>,
            random: Random,
            checkpoint: () -> Unit,
        ) {
            // Optimizer state and activation buffers are temporary; cached inference keeps only FloatArray weights.
            val weightState = layers.map { AdamState(it.weights.size) }
            val biasState = layers.map { AdamState(it.biases.size) }
            val hiddenBuffers = Array(layers.size - 1) { i -> FloatArray(layers[i].output) }
            val derivBuffers = Array(layers.size - 1) { i -> FloatArray(layers[i].output) }
            val outBuffer = FloatArray(1)
            val deltaBuffers = Array(layers.size) { i -> FloatArray(layers[i].output) }

            val useEarlyStopping = valSamples.isNotEmpty()
            var bestValObjective = Double.POSITIVE_INFINITY
            var bestWeights: List<FloatArray>? = null
            var bestBiases: List<FloatArray>? = null
            var staleEpochs = 0

            var step = 0
            val epochs = if (trainSamples.size <= 16) SMALL_DATA_EPOCHS else EPOCHS
            for (epoch in 1..epochs) {
                checkpoint()
                for (batch in trainSamples.shuffled(random).chunked(BATCH_SIZE)) {
                    for (sample in batch) {
                        for (i in layers.indices) {
                            val inputVec = if (i == 0) sample.x else hiddenBuffers[i - 1]
                            if (i == layers.lastIndex) {
                                layers[i].forwardWithGrad(inputVec, outBuffer, null)
                            } else {
                                layers[i].forwardWithGrad(inputVec, hiddenBuffers[i], derivBuffers[i])
                            }
                        }
                        deltaBuffers[layers.lastIndex][0] =
                            ((outBuffer[0] - sample.y) * sample.weight).coerceIn(-2f, 2f)
                        for (index in layers.indices.reversed()) {
                            val layer = layers[index]
                            val previous = if (index == 0) sample.x else hiddenBuffers[index - 1]
                            val delta = deltaBuffers[index]
                            val prevDelta = if (index > 0) deltaBuffers[index - 1].also { it.fill(0f) } else null
                            val wg = weightState[index].gradient
                            val bg = biasState[index].gradient
                            for (j in 0 until layer.output) {
                                val d = delta[j]
                                bg[j] += d
                                val offset = j * layer.input
                                for (i in 0 until layer.input) {
                                    wg[offset + i] += d * previous[i]
                                    if (prevDelta != null) prevDelta[i] += d * layer.weights[offset + i]
                                }
                            }
                            if (prevDelta != null) {
                                val deriv = derivBuffers[index - 1]
                                for (i in prevDelta.indices) prevDelta[i] *= deriv[i]
                            }
                        }
                    }
                    step++
                    val correction1 = (1.0 - 0.9.pow(step)).toFloat()
                    val correction2 = (1.0 - 0.999.pow(step)).toFloat()
                    for (i in layers.indices) {
                        weightState[i].update(layers[i].weights, batch.size, correction1, correction2, L2)
                        biasState[i].update(layers[i].biases, batch.size, correction1, correction2, 0f)
                    }
                }

                if (useEarlyStopping) {
                    val valLoss = meanBce(this, valSamples)
                    if (valLoss.isFinite() && valLoss + 1e-4 < bestValObjective) {
                        bestValObjective = valLoss
                        bestWeights = layers.map { it.weights.copyOf() }
                        bestBiases = layers.map { it.biases.copyOf() }
                        staleEpochs = 0
                    } else if (++staleEpochs >= EARLY_STOP_PATIENCE) {
                        break
                    }
                }
            }

            val savedWeights = bestWeights
            val savedBiases = bestBiases
            if (savedWeights != null && savedBiases != null) {
                for (i in layers.indices) {
                    savedWeights[i].copyInto(layers[i].weights)
                    savedBiases[i].copyInto(layers[i].biases)
                }
            }
        }
    }
}
