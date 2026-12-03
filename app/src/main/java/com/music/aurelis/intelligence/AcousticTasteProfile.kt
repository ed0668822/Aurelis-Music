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
) {
    companion object {
        fun from(analysis: TrackAnalysis): AcousticSignature? {
            val approved = analysis.approvedRankingVector.takeIf { it.size == 256 && it.all(Float::isFinite) }.orEmpty()
            if (!analysis.isUsable && approved.isEmpty()) return null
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
            return if (bpm == null && dynamics == null && vocal == null && neural == null && approved.isEmpty()) null
                else AcousticSignature(bpm, dynamics, vocal, neural, approved)
        }
    }
}

/** Signed, bounded kernel affinity; missing dimensions contribute no evidence. */
internal class AcousticTasteProfile private constructor(
    private val examples: List<Pair<AcousticSignature, Double>>,
    private val preferred: List<Float>,
    private val avoided: List<Float>,
) {
    val sampleCount: Int get() = examples.size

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
        val like = approvedSimilarity(preferred, candidate.approvedVector)?.let { 2 * it - 1 } ?: 0.0
        val dislike = approvedSimilarity(avoided, candidate.approvedVector)?.let { (2 * it - 1).coerceAtLeast(0.0) } ?: 0.0
        return (conventional + 4.0 * (like - dislike)).coerceIn(-10.0, 10.0)
    }

    companion object {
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
            return AcousticTasteProfile(examples, centroid(examples, 1), centroid(examples, -1))
        }

        private fun centroid(samples: List<Pair<AcousticSignature, Double>>, sign: Int): List<Float> {
            val sum = DoubleArray(256)
            var mass = 0.0
            for ((signature, weight) in samples) {
                val vector = signature.approvedVector
                if (weight * sign <= 0 || vector.size != sum.size || vector.any { !it.isFinite() }) continue
                val norm = sqrt(vector.sumOf { it.toDouble() * it })
                if (norm <= 1e-6) continue
                for (index in sum.indices) sum[index] += abs(weight) * vector[index] / norm
                mass += abs(weight)
            }
            return if (mass == 0.0) emptyList() else sum.map { (it / mass).toFloat() }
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
