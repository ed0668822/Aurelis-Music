// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * ARE Neural v2: a real, locally trained 78-24-12-1 MLP.
 * Feature hashing for known artist/album IDs, 15 acoustic values and presence
 * masks. Explicit feedback and observed plays/skips only; unobserved tracks
 * are never fabricated as negative labels. Class-balanced weighted BCE,
 * deterministic initialization, clipped logits and L2 regularization.
 * Weights live only in the immutable memory snapshot's lazy cache.
 */
internal class NeuralPreferenceModel private constructor(
    private val network: Network,
    private val artists: Set<String>,
    private val albums: Set<String>,
    val examples: Int,
    val trainingLoss: Double,
) {
    fun boost(artist: String, album: String?, acoustic: AcousticSignature? = null): Double {
        val a = key(artist)
        val b = albumKey(a, album)
        val knownArtist = a in artists
        val knownAlbum = b in albums
        val vector = features(a.takeIf { knownArtist }, b.takeIf { knownAlbum }, acoustic)
        if (!knownArtist && !knownAlbum && (63 until INPUT).none { vector[it] != 0.0 }) return 0.0
        val probability = network.predict(vector)
        return (12.0 * (2.0 * probability - 1.0)).takeIf { it.isFinite() } ?: 0.0
    }

    companion object {
        private const val INPUT = 78
        private const val H1 = 24
        private const val H2 = 12
        const val PARAMETERS = INPUT * H1 + H1 + H1 * H2 + H2 + H2 + 1
        private const val EPOCHS = 16
        private const val LR = 0.025
        private const val L2 = 0.001

        private data class Example(val row: LearnedTrack, val target: Double, val weight: Double)
        private data class Sample(val x: DoubleArray, val y: Double, val weight: Double)

        fun fit(rows: Collection<LearnedTrack>, limit: Int): NeuralPreferenceModel? {
            if (limit < 4) return null
            val observed = rows.sortedByDescending { it.last }.mapNotNull { row ->
                when {
                    row.rating == -1 -> Example(row, 0.0, 2.0)
                    row.rating == 1 -> Example(row, 1.0, 2.0)
                    row.plays > 0 && row.plays > row.skips -> Example(row, 1.0, 1.0)
                    row.skips >= 2 && row.skips > row.plays -> Example(row, 0.0, 0.65)
                    else -> null
                }
            }
            val cap = limit.coerceAtMost(128) / 2
            val positive = observed.filter { it.target == 1.0 }.take(cap)
            val negative = observed.filter { it.target == 0.0 }.take(cap)
            if (positive.size < 2 || negative.size < 2) return null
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
            repeat(EPOCHS) {
                for (sample in samples.shuffled(random)) network.train(sample)
            }
            val loss = samples.map {
                val p = network.predict(it.x).coerceIn(1e-6, 1.0 - 1e-6)
                -it.y * ln(p) - (1.0 - it.y) * ln(1.0 - p)
            }.average()
            // Do not use a divergent or worse-than-uninformative model.
            if (!loss.isFinite() || loss >= ln(2.0)) return null
            return NeuralPreferenceModel(network, artists, albums, samples.size, loss)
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
        private fun weights(n: Int, fanIn: Int, fanOut: Int): DoubleArray {
            val bound = sqrt(6.0 / (fanIn + fanOut))
            return DoubleArray(n) { random.nextDouble(-bound, bound) }
        }
        private val w1 = weights(INPUT * H1, INPUT, H1)
        private val b1 = DoubleArray(H1)
        private val w2 = weights(H1 * H2, H1, H2)
        private val b2 = DoubleArray(H2)
        private val w3 = weights(H2, H2, 1)
        private var b3 = 0.0

        private fun hidden(x: DoubleArray, w: DoubleArray, b: DoubleArray): DoubleArray =
            DoubleArray(b.size) { j ->
                var sum = b[j]
                for (i in x.indices) sum += x[i] * w[j * x.size + i]
                tanh(sum)
            }

        fun predict(x: DoubleArray): Double {
            val h1 = hidden(x, w1, b1)
            val h2 = hidden(h1, w2, b2)
            return sigmoid(b3 + h2.indices.sumOf { w3[it] * h2[it] })
        }

        fun train(sample: Sample) {
            val h1 = hidden(sample.x, w1, b1)
            val h2 = hidden(h1, w2, b2)
            val output = sigmoid(b3 + h2.indices.sumOf { w3[it] * h2[it] })
            val d3 = ((output - sample.y) * sample.weight).coerceIn(-2.0, 2.0)
            val d2 = DoubleArray(H2) { j -> d3 * w3[j] * (1.0 - h2[j] * h2[j]) }
            val d1 = DoubleArray(H1) { i ->
                (0 until H2).sumOf { j -> d2[j] * w2[j * H1 + i] } * (1.0 - h1[i] * h1[i])
            }
            fun adjust(w: DoubleArray, i: Int, gradient: Double) {
                w[i] = (w[i] - LR * (gradient + L2 * w[i])).coerceIn(-3.0, 3.0)
            }
            for (j in 0 until H2) {
                adjust(w3, j, d3 * h2[j])
                for (i in 0 until H1) adjust(w2, j * H1 + i, d2[j] * h1[i])
                b2[j] = (b2[j] - LR * d2[j]).coerceIn(-3.0, 3.0)
            }
            for (j in 0 until H1) {
                for (i in 0 until INPUT) adjust(w1, j * INPUT + i, d1[j] * sample.x[i])
                b1[j] = (b1[j] - LR * d1[j]).coerceIn(-3.0, 3.0)
            }
            b3 = (b3 - LR * d3).coerceIn(-3.0, 3.0)
        }
    }
}
