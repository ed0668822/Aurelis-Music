// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.TrackAnalysis
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.sqrt

/** Compact features from existing AutoMix results, never a new decode or model run. */
@Serializable
internal data class AcousticSignature(
    val bpm: Double? = null,
    val dynamics: Double? = null,
    val vocalActivity: Double? = null,
    val neural: NeuralMusicEmbedding? = null,
) {
    companion object {
        fun from(analysis: TrackAnalysis): AcousticSignature? {
            if (!analysis.isUsable) return null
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
            return if (bpm == null && dynamics == null && vocal == null && neural == null) null
                else AcousticSignature(bpm, dynamics, vocal, neural)
        }
    }
}

/** Signed, bounded kernel affinity; missing dimensions contribute no evidence. */
internal class AcousticTasteProfile private constructor(
    private val examples: List<Pair<AcousticSignature, Double>>,
) {
    val sampleCount: Int get() = examples.size

    fun boost(candidate: AcousticSignature?): Double {
        if (candidate == null) return 0.0
        var total = 0.0
        var weight = 0.0
        for ((signature, preference) in examples) {
            val similarity = similarity(signature, candidate) ?: continue
            total += preference * similarity
            weight += abs(preference)
        }
        if (weight == 0.0) return 0.0
        return (10.0 * total / weight).coerceIn(-10.0, 10.0)
    }

    companion object {
        fun fit(rows: Collection<LearnedTrack>, limit: Int = 64): AcousticTasteProfile {
            val examples = rows.asSequence().sortedByDescending { it.last }.mapNotNull { row ->
                val signature = row.acoustic ?: return@mapNotNull null
                val observed = row.plays.coerceIn(0, 4) - row.skips.coerceIn(0, 4) * 0.5
                val weight = when (row.rating) {
                    1 -> 3.0 + observed.coerceAtLeast(0.0)
                    -1 -> -4.0 + observed.coerceAtMost(0.0)
                    else -> observed
                }
                if (abs(weight) < 0.01) null else signature to weight
            }.take(limit.coerceIn(0, 128)).toList()
            return AcousticTasteProfile(examples)
        }

        private fun similarity(a: AcousticSignature, b: AcousticSignature): Double? {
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
    }
}
