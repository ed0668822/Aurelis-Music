// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.BeatSide
import com.music.aurelis.playback.smart.TrackAnalysis
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.sqrt

/**
 * ARE Neural descriptor v1: pooled outputs of the existing Beat This! and
 * vocal-mask ONNX models. This is NOT a separate pretrained embedding model.
 * No audio decode, tensor allocation, new inference session or network call.
 * Nullable dimensions distinguish unavailable inference from a genuine zero.
 */
@Serializable
internal data class NeuralMusicEmbedding(val values: List<Double?>) {
    fun similarity(other: NeuralMusicEmbedding): Double? {
        if (values.size != SIZE || other.values.size != SIZE) return null
        var distance = 0.0
        var overlap = 0
        var totalWeight = 0.0
        for (i in 0 until SIZE) {
            // These slots describe detector reliability, not the music.
            if (isBeatConfidence(i)) continue
            val a = values.validAt(i) ?: continue
            val b = other.values.validAt(i) ?: continue
            val error = if (i == 0 || i == 4) {
                1.0 - musicalTempoSimilarity(45.0 + 185.0 * a, 45.0 + 185.0 * b)
            } else abs(a - b)
            val weight = when (i) {
                in 0..2 -> minOf(values.validAt(3) ?: 0.5, other.values.validAt(3) ?: 0.5)
                in 4..6 -> minOf(values.validAt(7) ?: 0.5, other.values.validAt(7) ?: 0.5)
                else -> 1.0
            }
            if (weight <= 0.0) continue
            distance += weight * error * error
            totalWeight += weight
            overlap++
        }
        if (overlap < 2 || totalWeight <= 0.0) return null
        val coverage = (overlap / 4.0).coerceAtMost(1.0)
        return coverage * (1.0 - sqrt(distance / totalWeight)).coerceIn(0.0, 1.0)
    }

    private fun List<Double?>.validAt(index: Int): Double? =
        this[index]?.takeIf { it.isFinite() && it in 0.0..1.0 }

    companion object {
        const val SIZE = 12

        internal fun isBeatConfidence(index: Int): Boolean = index == 3 || index == 7

        private fun rhythm(side: BeatSide?): List<Double?> {
            if (side == null || !side.confidence.isFinite() || side.confidence < 0.35 ||
                !side.bpm.isFinite() || side.bpm !in 45.0..230.0
            ) return List(4) { null }
            val beats = side.beats.asSequence().filter { it.isFinite() }.take(512).toList()
            val gaps = beats.zipWithNext { a, b -> b - a }.filter { it in 0.2..2.0 }
            val mean = gaps.average()
            val variation = if (gaps.size >= 4 && mean.isFinite() && mean > 0)
                (sqrt(gaps.sumOf { (it - mean) * (it - mean) } / gaps.size) / mean).coerceIn(0.0, 1.0)
                else null
            val downbeats = side.downbeats.asSequence().filter { it.isFinite() }.take(512).count()
            return listOf((side.bpm - 45.0) / 185.0,
                variation, if (beats.size >= 4 && downbeats > 0) (downbeats.toDouble() / beats.size).coerceIn(0.0, 1.0) else null,
                side.confidence.coerceIn(0.0, 1.0))
        }

        fun from(analysis: TrackAnalysis): NeuralMusicEmbedding? {
            if (!analysis.isUsable) return null
            // Only vocalWindows carries the actual ONNX output, not a DSP fallback.
            val voice = analysis.vocalWindows.asSequence().take(4)
                .flatMap { it.values.asSequence().take(512) }
                .map { it.toDouble() }.filter { it.isFinite() && it in 0.0..1.0 }.toList()
            val vocal = if (voice.size >= 8) {
                val mean = voice.average()
                listOf(mean, sqrt(voice.sumOf { (it - mean) * (it - mean) } / voice.size).coerceIn(0.0, 1.0),
                    voice.count { it >= 0.5 }.toDouble() / voice.size,
                    voice.zipWithNext { a, b -> abs(a - b) }.average().coerceIn(0.0, 1.0))
            } else List<Double?>(4) { null }
            val values = rhythm(analysis.headBeats) + rhythm(analysis.tailBeats) + vocal
            val available = values.indices.count { !isBeatConfidence(it) && values[it] != null }
            return if (available < 2) null else NeuralMusicEmbedding(values)
        }
    }
}

/** Half/double time is plausible, but weaker than a direct tempo match. */
internal fun musicalTempoSimilarity(a: Double, b: Double): Double {
    if (a !in 45.0..230.0 || b !in 45.0..230.0) return 0.0
    val interval = abs(log2(a / b))
    val direct = (1.0 - interval / 0.45).coerceIn(0.0, 1.0)
    val octave = 0.78 * (1.0 - abs(interval - 1.0) / 0.24).coerceIn(0.0, 1.0)
    return maxOf(direct, octave)
}
