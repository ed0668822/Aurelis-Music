// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.TrackAnalysis
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/** Compact features from existing AutoMix results, never a new decode or model run. */
@Serializable
internal data class AcousticSignature(
    val bpm: Double? = null,
    val dynamics: Double? = null,
    val vocalActivity: Double? = null,
    val neural: NeuralMusicEmbedding? = null,
    val approvedVector: List<Float> = emptyList(),
    val key: String? = null,
    val topTags: List<Int> = emptyList(),
    val tagLabels: List<String> = emptyList(),
) {
    companion object {
        private const val TAG_COUNT = 98

        fun from(analysis: TrackAnalysis): AcousticSignature? {
            val approved = analysis.approvedRankingVector.takeIf { it.size == 256 && it.all(Float::isFinite) }.orEmpty()
            val topTags = analysis.approvedTopTags.filter { it in 0 until TAG_COUNT }.distinct().take(4)
            val tagLabels = analysis.approvedTagLabels.filter { it.isNotBlank() }.distinct().take(4)
            if (!analysis.isUsable && approved.isEmpty() && topTags.isEmpty() && tagLabels.isEmpty()) return null
            val bpm = analysis.bpm.takeIf { it.isFinite() && it in 45.0..230.0 && analysis.beatConfidence >= 0.35 }
            // Relative variation is less dependent on the analyzer's absolute energy scale.
            val energy = analysis.energyCurve.asSequence().map { it.energy }
                .filter { it.isFinite() && it >= 0.0 }.take(240).toList()
            val mean = energy.average()
            val dynamics = if (energy.size >= 8 && mean.isFinite() && mean > 1e-9) {
                (sqrt(energy.sumOf { (it - mean) * (it - mean) } / energy.size) / mean)
                    .takeIf { it.isFinite() }?.coerceIn(0.0, 2.0)?.div(2.0)
            } else null
            val vocal = analysis.vocalActivityMask.asSequence().filter { it.isFinite() && it in 0.0..1.0 }
                .take(240).toList().takeIf { it.size >= 8 }?.average()
            val neural = NeuralMusicEmbedding.from(analysis)
            val key = analysis.key.trim().takeIf {
                it.isNotEmpty() && analysis.keyConfidence.isFinite() && analysis.keyConfidence >= 0.65
            }
            val allEmpty = bpm == null && dynamics == null && vocal == null && neural == null &&
                approved.isEmpty() && key == null && topTags.isEmpty() && tagLabels.isEmpty()
            return if (allEmpty) null
                else AcousticSignature(bpm, dynamics, vocal, neural, approved, key, topTags, tagLabels)
        }
    }
}

/**
 * Signed, bounded kernel affinity plus multi-centroid 256-d prototypes so diverse
 * listener tastes (e.g. ambient + electronic) coexist without averaging to zero.
 */
internal class AcousticTasteProfile private constructor(
    private val examples: List<Pair<AcousticSignature, Double>>,
    private val preferred: List<Prototype>,
    private val avoided: List<Prototype>,
    private val tagWeights: DoubleArray,
) {
    internal class Prototype(val vector: FloatArray, val strength: Double)

    val sampleCount: Int get() = examples.size
    val prototypeCount: Int get() = preferred.size

    fun boost(candidate: AcousticSignature?): Double {
        if (candidate == null) return 0.0
        var total = 0.0
        var weight = 0.0
        for ((signature, preference) in examples) {
            val similarity = conventionalSimilarity(signature, candidate) ?: continue
            total += preference * similarity
            weight += abs(preference)
        }
        val conventional = if (weight == 0.0) 0.0 else 6.0 * total / weight
        val candidateVec = normalizedVector(candidate.approvedVector)
        val like = if (candidateVec == null || preferred.isEmpty()) 0.0 else {
            preferred.maxOf { proto -> proto.strength * dot(proto.vector, candidateVec) }
        }
        val dislike = if (candidateVec == null || avoided.isEmpty()) 0.0 else {
            avoided.maxOf { proto -> (proto.strength * dot(proto.vector, candidateVec)).coerceAtLeast(0.0) }
        }
        val tagAffinity = tagScore(candidate.topTags)
        return (conventional + 4.0 * (like - dislike) + 1.5 * tagAffinity).coerceIn(-10.0, 10.0)
    }

    private fun tagScore(tags: List<Int>): Double {
        if (tags.isEmpty() || tagWeights.isEmpty()) return 0.0
        var sum = 0.0
        var count = 0
        for (tag in tags) {
            if (tag in tagWeights.indices) {
                sum += tagWeights[tag]
                count++
            }
        }
        return if (count == 0) 0.0 else (sum / count).coerceIn(-1.0, 1.0)
    }

    companion object {
        private const val EMBEDDING_DIM = 256
        private const val TAG_COUNT = 98
        private const val MAX_PROTOTYPES = 4
        private const val CLUSTER_SPLIT_COSINE = 0.72
        private const val KMEANS_STEPS = 2

        private class WeightedVector(val vector: FloatArray, val mass: Double)

        fun fit(
            rows: Collection<LearnedTrack>,
            limit: Int = 64,
            nowMs: Long = System.currentTimeMillis(),
            hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY),
        ): AcousticTasteProfile {
            val examples = rows.asSequence().sortedByDescending { it.last }.mapNotNull { row ->
                val signature = row.acoustic ?: return@mapNotNull null
                val observed = row.plays.coerceIn(0, 4) + row.completed.coerceIn(0, 4) * 1.5 -
                    row.skips.coerceIn(0, 4) * 0.5
                val weight = when (row.rating) {
                    1 -> 3.0 + observed.coerceAtLeast(0.0)
                    -1 -> -4.0 + observed.coerceAtMost(0.0)
                    else -> observed
                }
                val elapsed = if (row.last > 0) (nowMs - row.last).coerceAtLeast(0) else 0
                val decay = 0.5.pow(elapsed / (30.0 * 24 * 60 * 60 * 1_000))
                val timeAffinity = if (row.lastPlayPeriod == hour / 6) 1.25 else 1.0
                val effectiveWeight = weight * decay * timeAffinity
                if (abs(effectiveWeight) < 0.01) null else signature to effectiveWeight
            }.take(limit.coerceIn(0, 128)).toList()
            return AcousticTasteProfile(
                examples = examples,
                preferred = prototypes(examples, 1),
                avoided = prototypes(examples, -1),
                tagWeights = buildTagWeights(examples),
            )
        }

        private fun buildTagWeights(samples: List<Pair<AcousticSignature, Double>>): DoubleArray {
            val signed = DoubleArray(TAG_COUNT)
            val totalAbs = DoubleArray(TAG_COUNT)
            for ((signature, weight) in samples) {
                if (signature.topTags.isEmpty()) continue
                for (tag in signature.topTags) {
                    if (tag in 0 until TAG_COUNT) {
                        signed[tag] += weight
                        totalAbs[tag] += abs(weight)
                    }
                }
            }
            val peakAbs = totalAbs.maxOrNull()?.takeIf { it > 1e-6 } ?: return DoubleArray(TAG_COUNT)
            return DoubleArray(TAG_COUNT) { idx ->
                val mass = totalAbs[idx]
                if (mass <= 1e-6) 0.0
                else {
                    val polarity = signed[idx] / mass
                    val confidence = (mass / peakAbs).coerceIn(0.0, 1.0)
                    (polarity * confidence).coerceIn(-1.0, 1.0)
                }
            }
        }

        private fun normalizedVector(values: List<Float>): FloatArray? {
            if (values.size != EMBEDDING_DIM) return null
            var normSq = 0.0
            for (i in 0 until EMBEDDING_DIM) {
                val v = values[i].toDouble()
                if (!v.isFinite()) return null
                normSq += v * v
            }
            val norm = sqrt(normSq)
            if (norm <= 1e-6 || !norm.isFinite()) return null
            return FloatArray(EMBEDDING_DIM) { i -> (values[i] / norm).toFloat() }
        }

        private fun dot(a: FloatArray, b: FloatArray): Double {
            var sum = 0.0
            for (i in 0 until EMBEDDING_DIM) sum += a[i].toDouble() * b[i].toDouble()
            return sum.coerceIn(-1.0, 1.0)
        }

        private fun prototypes(samples: List<Pair<AcousticSignature, Double>>, sign: Int): List<Prototype> {
            val items = ArrayList<WeightedVector>(samples.size)
            for ((signature, weight) in samples) {
                if (weight * sign <= 0.0) continue
                val unit = normalizedVector(signature.approvedVector) ?: continue
                items.add(WeightedVector(unit, abs(weight)))
            }
            if (items.isEmpty()) return emptyList()
            val maxItemMass = items.maxOf { it.mass }
            if (items.size == 1) return listOf(Prototype(items[0].vector, 1.0))

            val centers = ArrayList<FloatArray>(MAX_PROTOTYPES)
            val firstIdx = items.indices.maxBy { items[it].mass }
            centers.add(items[firstIdx].vector)

            while (centers.size < MAX_PROTOTYPES) {
                var bestIdx = -1
                var bestScore = 0.0
                for (i in items.indices) {
                    val candidate = items[i]
                    if (candidate.mass < 0.05 * maxItemMass) continue
                    val closestCosine = centers.maxOf { center -> dot(candidate.vector, center) }
                    if (closestCosine >= CLUSTER_SPLIT_COSINE) continue
                    val score = candidate.mass * (1.0 - closestCosine)
                    if (score > bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                }
                if (bestIdx < 0) break
                centers.add(items[bestIdx].vector)
            }

            var currentCenters = centers.toList()
            var clusterMasses = DoubleArray(currentCenters.size)
            repeat(KMEANS_STEPS) {
                val sums = Array(currentCenters.size) { DoubleArray(EMBEDDING_DIM) }
                val masses = DoubleArray(currentCenters.size)
                for (item in items) {
                    var bestCluster = 0
                    var bestSim = Double.NEGATIVE_INFINITY
                    for (k in currentCenters.indices) {
                        val sim = dot(item.vector, currentCenters[k])
                        if (sim > bestSim) {
                            bestSim = sim
                            bestCluster = k
                        }
                    }
                    val acc = sums[bestCluster]
                    val m = item.mass
                    for (d in 0 until EMBEDDING_DIM) acc[d] += m * item.vector[d]
                    masses[bestCluster] += m
                }
                val updatedCenters = ArrayList<FloatArray>(currentCenters.size)
                val updatedMasses = ArrayList<Double>(currentCenters.size)
                for (k in currentCenters.indices) {
                    if (masses[k] <= 0.0) continue
                    val acc = sums[k]
                    val norm = sqrt(acc.sumOf { it * it })
                    if (norm <= 1e-6 || !norm.isFinite()) continue
                    updatedCenters.add(FloatArray(EMBEDDING_DIM) { d -> (acc[d] / norm).toFloat() })
                    updatedMasses.add(masses[k])
                }
                if (updatedCenters.isEmpty()) return emptyList()
                currentCenters = updatedCenters
                clusterMasses = updatedMasses.toDoubleArray()
            }

            val peakMass = clusterMasses.maxOrNull()?.takeIf { it > 0.0 } ?: return emptyList()
            return currentCenters.indices.map { k ->
                Prototype(currentCenters[k], (clusterMasses[k] / peakMass).coerceIn(0.0, 1.0))
            }
        }

        fun similarity(a: AcousticSignature, b: AcousticSignature): Double? {
            val conventional = conventionalSimilarity(a, b)
            val approved = approvedSimilarity(a.approvedVector, b.approvedVector) ?: return conventional
            return if (conventional == null) approved else .75 * conventional + .25 * approved
        }

        private fun conventionalSimilarity(a: AcousticSignature, b: AcousticSignature): Double? {
            var total = 0.0
            var dimensions = 0
            fun add(x: Double?, y: Double?, range: Double) {
                if (x == null || y == null || !x.isFinite() || !y.isFinite()) return
                total += (1.0 - abs(x - y) / range).coerceIn(0.0, 1.0)
                dimensions++
            }
            val aBpm = a.bpm?.takeIf { it in 45.0..230.0 }
            val bBpm = b.bpm?.takeIf { it in 45.0..230.0 }
            if (aBpm != null && bBpm != null) {
                total += musicalTempoSimilarity(aBpm, bBpm)
                dimensions++
            }
            add(a.dynamics, b.dynamics, 0.7)
            add(a.vocalActivity, b.vocalActivity, 0.7)
            val scalar = if (dimensions == 0) null else total / dimensions
            val neural = a.neural?.let { left -> b.neural?.let(left::similarity) }
            return when {
                scalar != null && neural != null -> 0.6 * scalar + 0.4 * neural
                neural != null -> neural
                else -> scalar
            }
        }

        internal fun approvedSimilarity(a: List<Float>, b: List<Float>): Double? {
            if (a.size != 256 || b.size != 256) return null
            var dot = 0.0
            var aa = 0.0
            var bb = 0.0
            for (i in a.indices) {
                val x = a[i].toDouble()
                val y = b[i].toDouble()
                if (!x.isFinite() || !y.isFinite()) return null
                dot += x * y
                aa += x * x
                bb += y * y
            }
            if (aa <= 1e-12 || bb <= 1e-12) return null
            return ((1.0 + dot / sqrt(aa * bb)) * .5).coerceIn(0.0, 1.0)
        }
    }
}
