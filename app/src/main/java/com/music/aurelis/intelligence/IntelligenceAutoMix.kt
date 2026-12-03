// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import com.music.aurelis.playback.smart.TransitionStyle

/** Music-derived render preference, never a rating of individual transitions. */
internal data class IntelligenceAutoMixProfile(
    val revision: Long,
    val gentleBlend: Float,
)

internal object IntelligenceAutoMix {
    private const val MAX_TRACKS = 64
    private const val MIN_MEASURED_TRACKS = 3
    private const val MIN_ANALYSIS_CONFIDENCE = 0.72
    private const val MAX_LOW_CONFLICT_OVERLAP = 0.20
    internal const val MAX_EASE = 0.18f

    /** Run on a worker. Only affirmative music signals contribute; skips aren't mix feedback. */
    fun learn(snapshot: IntelligenceSnapshot): IntelligenceAutoMixProfile {
        val tracks = snapshot.tracks.values.asSequence()
            .filter { it.rating != -1 && (it.rating == 1 || it.plays >= 3) }
            .sortedByDescending { it.last }.take(MAX_TRACKS).toList()
        val samples = tracks.mapNotNull { track ->
            val signature = track.acoustic ?: return@mapNotNull null
            val value = signature.dynamics?.takeIf { it.isFinite() && it in 0.0..1.0 } ?: return@mapNotNull null
            value to if (track.rating == 1) 2 else 1
        }
        if (samples.size < MIN_MEASURED_TRACKS || samples.size * 2 < tracks.size) {
            return IntelligenceAutoMixProfile(snapshot.revision, 0f)
        }
        // Stronger user ratings carry more weight. A few outlying tracks
        // should not override a clear, repeated preference.
        val totalWeight = samples.sumOf { it.second }
        var cumulative = 0
        val median = samples.sortedBy { it.first }.first {
            cumulative += it.second
            cumulative * 2 >= totalWeight
        }.first
        val strength = ((0.42 - median) / 0.30).coerceIn(0.0, 1.0)
        return IntelligenceAutoMixProfile(snapshot.revision, strength.toFloat() * MAX_EASE)
    }

    /**
     * Called by the existing planner ticker, with constant-time checks only.
     * Respect the planner's classification and its precautions, never extend
     * the overlap, move the cue, or alter the beat/phase/filter plan.
     */
    fun renderEase(
        profile: IntelligenceAutoMixProfile?,
        revision: Long,
        plan: TransitionPlan,
        outgoing: TrackAnalysis,
        incoming: TrackAnalysis,
        acousticAffinity: Double? = null,
    ): Float {
        if (profile == null || profile.revision != revision || plan.blocked ||
            plan.transitionStyle != TransitionStyle.DJ_BLEND || !plan.phaseLock || !plan.bassSwap ||
            !plan.vocalOverlap.isFinite() || plan.vocalOverlap !in 0.0..MAX_LOW_CONFLICT_OVERLAP ||
            !plan.beatSeconds.isFinite() || plan.beatSeconds <= 0.0 ||
            !plan.fadeSeconds.isFinite() || plan.fadeSeconds / plan.beatSeconds < 8.0 ||
            !measured(outgoing) || !measured(incoming)
        ) return 0f
        val preference = profile.gentleBlend.takeIf(Float::isFinite)?.coerceIn(0f, MAX_EASE) ?: return 0f
        // Apply less personalization as the pair approaches either safety limit.
        val weakerGrid = minOf(outgoing.beatConfidence, incoming.beatConfidence)
        val gridSupport = ((weakerGrid - MIN_ANALYSIS_CONFIDENCE) / (1.0 - MIN_ANALYSIS_CONFIDENCE))
            .coerceIn(0.0, 1.0)
        val voiceSupport = (1.0 - plan.vocalOverlap / MAX_LOW_CONFLICT_OVERLAP).coerceIn(0.0, 1.0)
        val acousticSupport = acousticAffinity?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?.let { .75 + .25 * it } ?: 1.0
        return preference * ((0.5 + 0.5 * gridSupport) * voiceSupport * acousticSupport).toFloat()
    }

    private fun measured(analysis: TrackAnalysis): Boolean =
        analysis.isUsable && analysis.beatConfidence in MIN_ANALYSIS_CONFIDENCE..1.0 &&
            analysis.vocalActivityMask.size >= 8 && analysis.vocalActivityMask.size == analysis.energyCurve.size

    /** Pull the fader toward the existing constant-power baseline, never beyond it. */
    fun easeFader(styled: Float, equalPower: Float, ease: Float): Float =
        styled + (equalPower - styled) * ease
}
