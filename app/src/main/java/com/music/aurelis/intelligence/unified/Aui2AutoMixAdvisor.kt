// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.intelligence.IntelligenceAutoMix
import com.music.aurelis.intelligence.IntelligenceAutoMixProfile
import com.music.aurelis.intelligence.musicalTempoSimilarity
import com.music.aurelis.playback.smart.MusicalHarmony
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import com.music.aurelis.playback.smart.TransitionStyle
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lightweight AUI 2.0 specialist metadata attached to a track alongside the factory
 * AutoMix [TrackAnalysis] (beat_this_final0_q8.onnx + vocals_umxhq_int8.onnx + native/analyzer).
 */
internal data class Aui2EnrichedTrackMetadata(
    val trackId: String,
    val cedEmbedding: FloatArray? = null,
    val musicnnTags: List<String> = emptyList(),
    val basicPitchKey: String? = null,
    val basicPitchKeyConfidence: Double = 0.0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Aui2EnrichedTrackMetadata) return false
        return trackId == other.trackId &&
            musicnnTags == other.musicnnTags &&
            basicPitchKey == other.basicPitchKey &&
            basicPitchKeyConfidence == other.basicPitchKeyConfidence
    }

    override fun hashCode(): Int = trackId.hashCode()
}

/**
 * Advisory transition recommendation from AUI 2.0.
 *
 * SAFETY GUARANTEE:
 * - Never touches PCM buffers, audio decoders, or sample-level phase/tempo.
 * - All suggested adjustments are strictly bounded within deterministic planner limits
 *   and must pass [CrossfadeController] / [IntelligenceAutoMix] validation.
 */
internal data class Aui2AutoMixRecommendation(
    val recommendedStyleHint: AutoMixStyleHint,
    val suggestedTransitionStyle: TransitionStyle,
    val safeGentleBlend: Float,
    val vocalClashAvoided: Boolean,
    val harmonicCompatibility: Double,
    val tempoCompatibility: Double,
    val timbreCompatibility: Double,
    val energyDelta: Double,
    val confidence: Double,
    val prefersInstrumentalWindow: Boolean,
)

/**
 * Phase 4: Enriches AutoMix transitions and AutoPlay queue ordering by combining
 * factory AutoMix models (`beat_this_final0_q8.onnx`, `vocals_umxhq_int8.onnx`,
 * `native/analyzer/`) with lightweight AUI 2.0 specialist metadata (`CED-Tiny`,
 * `CED-Tiny` acoustic embeddings/tags + `MusicalHarmony`).
 */
internal object Aui2AutoMixAdvisor {
    private const val MAX_LOW_CONFLICT_OVERLAP = 0.20
    private const val MIN_BEAT_CONFIDENCE = 0.72
    private const val MIN_KEY_CONFIDENCE = 0.65

    /**
     * Evaluates a pair of tracks and produces a strictly bounded advisory transition
     * recommendation for [IntelligenceAutoMix] / [CrossfadeController].
     */
    fun adviseTransition(
        plan: TransitionPlan,
        outgoing: TrackAnalysis,
        incoming: TrackAnalysis,
        outgoingMeta: Aui2EnrichedTrackMetadata? = null,
        incomingMeta: Aui2EnrichedTrackMetadata? = null,
        profile: IntelligenceAutoMixProfile? = null,
        revision: Long = 0L,
        routerStyleHint: AutoMixStyleHint? = null,
    ): Aui2AutoMixRecommendation {
        val tempoCompat = musicalTempoSimilarity(outgoing.bpm, incoming.bpm)
        val outKey = resolveEffectiveKey(outgoing, outgoingMeta)
        val inKey = resolveEffectiveKey(incoming, incomingMeta)
        val harmonicCompat = if (outKey != null && inKey != null) {
            MusicalHarmony.compatibilityOrNull(outKey, inKey) ?: 0.5
        } else 0.5

        val hasBothTimbre = outgoingMeta?.cedEmbedding != null && incomingMeta?.cedEmbedding != null
        val rawTimbre = computeTimbreSimilarity(outgoingMeta?.cedEmbedding, incomingMeta?.cedEmbedding)
        val tagAffinity = computeTagAffinity(outgoingMeta?.musicnnTags, incomingMeta?.musicnnTags)
        val timbreCompat = if (tagAffinity != null) {
            (rawTimbre * 0.75 + tagAffinity * 0.25).coerceIn(0.0, 1.0)
        } else {
            rawTimbre
        }
        val outEnergy = tailEnergy(outgoing)
        val inEnergy = headEnergy(incoming)
        val energyDelta = abs(outEnergy - inEnergy)

        val vocalClashRisk = !plan.vocalOverlap.isFinite() || plan.vocalOverlap > MAX_LOW_CONFLICT_OVERLAP
        val hasReliableBeats = outgoing.isUsable && incoming.isUsable &&
            outgoing.beatConfidence >= MIN_BEAT_CONFIDENCE && incoming.beatConfidence >= MIN_BEAT_CONFIDENCE
        val minBeatConf = minOf(outgoing.beatConfidence, incoming.beatConfidence).coerceIn(0.0, 1.0)
        val confidence = if (hasBothTimbre) {
            (minBeatConf * 0.45 + harmonicCompat * 0.30 + timbreCompat * 0.25).coerceIn(0.0, 1.0)
        } else {
            (minBeatConf * 0.55 + tempoCompat * 0.25 + harmonicCompat * 0.20).coerceIn(0.0, 1.0)
        }

        // Determine safe style hint without ever violating deterministic planner constraints.
        val styleHint = when {
            plan.blocked || !hasReliableBeats -> AutoMixStyleHint.SAFE_STANDARD
            vocalClashRisk -> AutoMixStyleHint.SMOOTH_EQ_FILTER
            routerStyleHint != null && routerStyleHint != AutoMixStyleHint.SAFE_STANDARD -> routerStyleHint
            tempoCompat >= 0.85 && harmonicCompat >= 0.75 && energyDelta <= 0.25 -> AutoMixStyleHint.HARMONIC_LONG_BLEND
            tempoCompat >= 0.80 && energyDelta > 0.30 -> AutoMixStyleHint.RHYTHMIC_CUT
            else -> AutoMixStyleHint.SMOOTH_EQ_FILTER
        }

        // Map advisory hint onto planner's TransitionStyle (respecting blocked/gapless plans)
        val suggestedStyle = when {
            plan.blocked -> plan.transitionStyle
            plan.transitionStyle == TransitionStyle.GAPLESS -> TransitionStyle.GAPLESS
            !hasReliableBeats -> TransitionStyle.EQUAL_POWER
            vocalClashRisk -> TransitionStyle.DJ_FILTER
            styleHint == AutoMixStyleHint.HARMONIC_LONG_BLEND && plan.phaseLock -> TransitionStyle.DJ_BLEND
            styleHint == AutoMixStyleHint.RHYTHMIC_CUT && plan.phaseLock -> TransitionStyle.DJ_BLEND
            styleHint == AutoMixStyleHint.SMOOTH_EQ_FILTER -> TransitionStyle.DJ_FILTER
            else -> plan.transitionStyle
        }

        val safeEase = IntelligenceAutoMix.renderEase(
            profile = profile,
            revision = revision,
            plan = plan,
            outgoing = outgoing,
            incoming = incoming,
            acousticAffinity = timbreCompat,
        ).coerceIn(0f, IntelligenceAutoMix.MAX_EASE)

        return Aui2AutoMixRecommendation(
            recommendedStyleHint = styleHint,
            suggestedTransitionStyle = suggestedStyle,
            safeGentleBlend = safeEase,
            vocalClashAvoided = !vocalClashRisk || suggestedStyle == TransitionStyle.DJ_FILTER,
            harmonicCompatibility = harmonicCompat,
            tempoCompatibility = tempoCompat,
            timbreCompatibility = timbreCompat,
            energyDelta = energyDelta,
            confidence = confidence,
            prefersInstrumentalWindow = vocalClashRisk || plan.vocalOverlap > 0.10,
        )
    }

    /**
     * Reorders AutoPlay suggestions (NEVER the user's manual queue) to maximize harmonic
     * (Camelot), tempo (BPM), energy, and timbre flow from [currentTrack].
     */
    fun <T> rankAutoPlayForSmoothMix(
        currentTrack: TrackAnalysis?,
        currentMeta: Aui2EnrichedTrackMetadata?,
        candidates: List<T>,
        analysisOf: (T) -> TrackAnalysis?,
        metaOf: (T) -> Aui2EnrichedTrackMetadata? = { null },
        basePreferenceScoreOf: (T) -> Double = { 0.5 },
    ): List<T> {
        if (currentTrack == null || !currentTrack.isUsable || candidates.size < 2) return candidates
        val indexed = candidates.withIndex().toList()
        return indexed.sortedWith(
            compareByDescending<IndexedValue<T>> { (_, candidate) ->
                val next = analysisOf(candidate)
                val base = basePreferenceScoreOf(candidate).coerceIn(0.0, 1.0)
                if (next == null || !next.isUsable) {
                    base * 0.65
                } else {
                    val tempo = musicalTempoSimilarity(currentTrack.bpm, next.bpm)
                    val outKey = resolveEffectiveKey(currentTrack, currentMeta)
                    val inKey = resolveEffectiveKey(next, metaOf(candidate))
                    val harmony = if (outKey != null && inKey != null) {
                        MusicalHarmony.compatibilityOrNull(outKey, inKey) ?: 0.5
                    } else 0.5
                    val rawTimbre = computeTimbreSimilarity(currentMeta?.cedEmbedding, metaOf(candidate)?.cedEmbedding)
                    val tagAffinity = computeTagAffinity(currentMeta?.musicnnTags, metaOf(candidate)?.musicnnTags)
                    val timbre = if (tagAffinity != null) (rawTimbre * 0.75 + tagAffinity * 0.25) else rawTimbre
                    val energyFlow = 1.0 - abs(tailEnergy(currentTrack) - headEnergy(next)).coerceIn(0.0, 1.0)
                    0.40 * base + 0.25 * tempo + 0.20 * harmony + 0.10 * energyFlow + 0.05 * timbre
                }
            }.thenBy { it.index },
        ).map { it.value }
    }

    private fun resolveEffectiveKey(analysis: TrackAnalysis, meta: Aui2EnrichedTrackMetadata?): String? {
        if (analysis.key.isNotBlank() && analysis.keyConfidence >= MIN_KEY_CONFIDENCE) {
            return analysis.key
        }
        if (meta != null && !meta.basicPitchKey.isNullOrBlank() && meta.basicPitchKeyConfidence >= MIN_KEY_CONFIDENCE) {
            return meta.basicPitchKey
        }
        return analysis.key.takeIf { it.isNotBlank() }
    }

    private fun computeTimbreSimilarity(a: FloatArray?, b: FloatArray?): Double {
        if (a == null || b == null || a.size != b.size || a.isEmpty()) return 0.5
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            if (!x.isFinite() || !y.isFinite()) return 0.5
            dot += x * y
            na += x * x
            nb += y * y
        }
        val denom = sqrt(na * nb)
        if (!denom.isFinite() || denom <= 1e-12) return 0.5
        return ((dot / denom + 1.0) * 0.5).coerceIn(0.0, 1.0)
    }

    private fun computeTagAffinity(a: List<String>?, b: List<String>?): Double? {
        if (a.isNullOrEmpty() || b.isNullOrEmpty()) return null
        val setA = a.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val setB = b.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return null
        val intersection = setA.intersect(setB).size
        val union = (setA + setB).size
        return if (union > 0) intersection.toDouble() / union.toDouble() else null
    }

    private fun tailEnergy(analysis: TrackAnalysis): Double {
        val values = analysis.energyCurve.map { it.energy }.filter { it.isFinite() && it > 0.0 }
        return if (values.isEmpty()) 0.5 else values.takeLast(4).average().coerceIn(0.0, 1.0)
    }

    private fun headEnergy(analysis: TrackAnalysis): Double {
        val values = analysis.energyCurve.map { it.energy }.filter { it.isFinite() && it > 0.0 }
        return if (values.isEmpty()) 0.5 else values.take(4).average().coerceIn(0.0, 1.0)
    }
}
