// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.playback.smart.MusicalHarmony
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * Read-only ranking for future feature adapters. It never changes playback, media,
 * playlists, settings or network. Call [prepare] and [PreparedMusicRanker.rank]
 * on a worker thread. Supply elapsedRealtime, not a wall clock, and use cached
 * acoustic inputs. Feature adapters must discard outputs when the snapshot revision
 * or their setting changes while a result is being prepared.
 */
internal object LocalMusicIntelligence {
    fun prepare(
        snapshot: IntelligenceSnapshot,
        enabled: Boolean = true,
        nowMs: Long,
        budget: IntelligenceBudget,
    ): PreparedMusicRanker {
        val tracks = if (enabled) snapshot.tracks else emptyMap()
        return PreparedMusicRanker(
            sourceRevision = snapshot.revision,
            enabled = enabled,
            history = tracks,
            taste = if (tracks.isNotEmpty()) snapshot.model() else AdaptiveTasteModel.EMPTY,
            acousticTaste = if (budget.candidates > 0 && tracks.isNotEmpty()) {
                snapshot.acousticTaste(budget.examples)
            } else null,
            neural = if (budget.candidates > 0 && tracks.isNotEmpty()) snapshot.neural(budget.examples) else null,
            session = if (enabled) snapshot.session.recent(nowMs) else emptyList(),
            nowMs = nowMs,
            acousticLimit = budget.candidates.coerceIn(0, MAX_CANDIDATES),
        ).also { if (enabled) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.CORE) }
    }

    internal const val MAX_CANDIDATES = 850
}

internal enum class MusicRankingGoal { HOME, EXPLORE, LIBRARY, AUTOPLAY, AUTOMIX }
internal enum class MusicConfidence { NONE, LOW, MODERATE, HIGH }
internal enum class MusicReason {
    EXPLICIT_RATING, TRACK_HISTORY, ARTIST_OR_ALBUM, THIS_SESSION,
    ACOUSTIC_TASTE, TRANSITION_FIT, NEURAL_PREFERENCE,
}

internal data class MusicCandidate(
    val id: String,
    val artist: String,
    val album: String? = null,
    val acoustic: AcousticSignature? = null,
)

internal data class MusicRankingRequest(
    val goal: MusicRankingGoal,
    /** Callers should shortlist candidates before ranking; only the first 850 are considered. */
    val candidates: List<MusicCandidate>,
    val excludedIds: Set<String> = emptySet(),
    val current: AcousticSignature? = null,
    val limit: Int = 25,
)

internal data class MusicRankingSignal(val reason: MusicReason, val points: Double)

internal data class RankedMusicCandidate(
    val candidate: MusicCandidate,
    val signals: List<MusicRankingSignal>,
    val confidence: MusicConfidence,
) {
    val score: Double get() = signals.sumOf { it.points }
}

internal fun List<RankedMusicCandidate>.decisionMode(): DecisionMode {
    val signals = asSequence().flatMap { it.signals.asSequence() }.map { it.reason }.toSet()
    return when {
        MusicReason.NEURAL_PREFERENCE in signals -> DecisionMode.NEURAL
        signals.any { it != MusicReason.TRANSITION_FIT } -> DecisionMode.LEARNING
        signals.isNotEmpty() -> DecisionMode.RULES
        else -> DecisionMode.FALLBACK
    }
}

internal class PreparedMusicRanker internal constructor(
    val sourceRevision: Long,
    private val enabled: Boolean,
    private val history: Map<String, LearnedTrack>,
    private val taste: AdaptiveTasteModel,
    private val acousticTaste: AcousticTasteProfile?,
    private val neural: NeuralPreferenceModel?,
    private val session: List<IntelligenceSession.Event>,
    private val nowMs: Long,
    private val acousticLimit: Int,
) {
    private val sessionById = session.associateBy { it.trackId }
    private val sessionByArtist = session.filter { it.artistKey != null }.groupBy { it.artistKey }

    fun isExplicitlyRejected(trackId: String): Boolean = enabled && history[trackId]?.rating == -1

    fun rank(request: MusicRankingRequest): List<RankedMusicCandidate> {
        val limit = request.limit.coerceIn(0, LocalMusicIntelligence.MAX_CANDIDATES)
        if (limit == 0) return emptyList()
        val candidates = request.candidates.asSequence().take(LocalMusicIntelligence.MAX_CANDIDATES)
            .filter { it.id.isNotBlank() && it.id !in request.excludedIds }
            .distinctBy { it.id }
        val neuralPermit = if (enabled && neural != null && acousticLimit > 0) {
            IntelligenceComputeBudget.reserveUpTo(1)
        } else 0
        val allowNeural = neuralPermit > 0
        val ranked = try {
            candidates.mapIndexed { index, c ->
                val useAudio = index < acousticLimit
                if (!enabled) neutral(c) else score(c, request.goal, request.current, useAudio, allowNeural)
            }.toList()
        } finally {
            if (neuralPermit > 0) IntelligenceComputeBudget.release(neuralPermit)
        }

        // Explicit dislikes always sort after non-disliked tracks, even if peer
        // signals disagree. Preserve source order for neutral scores and ties.
        return ranked.sortedWith(compareBy<RankedMusicCandidate> {
            enabled && history[it.candidate.id]?.rating == -1
        }.thenByDescending { it.score }).take(limit).also {
            if (enabled && it.isNotEmpty()) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.DISCOVERY)
        }
    }

    private fun score(
        c: MusicCandidate,
        goal: MusicRankingGoal,
        current: AcousticSignature?,
        useAudio: Boolean,
        allowNeural: Boolean,
    ): RankedMusicCandidate {
        val track = history[c.id]
        val signature = (c.acoustic ?: track?.acoustic).takeIf { useAudio }
        val signals = buildList {
            fun signal(reason: MusicReason, points: Double) {
                if (points.isFinite() && abs(points) >= .05) add(MusicRankingSignal(reason, points))
            }
            signal(MusicReason.EXPLICIT_RATING, when (track?.rating) { 1 -> 28.0; -1 -> -48.0; else -> 0.0 })
            if (track != null) {
                val positive = ln(1.0 + track.plays.coerceIn(0, 20))
                val negative = ln(1.0 + track.skips.coerceIn(0, 20))
                val playWeight = if (goal == MusicRankingGoal.EXPLORE) 0.9 else 2.0
                signal(MusicReason.TRACK_HISTORY, positive * playWeight - negative * 2.5)
            }
            signal(MusicReason.ARTIST_OR_ALBUM, taste.boost(c.artist, c.album))
            if (goal == MusicRankingGoal.AUTOPLAY || goal == MusicRankingGoal.AUTOMIX || goal == MusicRankingGoal.HOME) {
                val peers = sessionByArtist[intelligenceKey(c.artist)].orEmpty().filterNot { it.trackId == c.id }
                val sessionPoints = peers.sumOf { decay(it) * (if (it.played) 2.6 else -1.8) }
                val recent = sessionById[c.id]
                val repeatPenalty = if (recent != null) decay(recent) * (if (recent.played) 7.0 else 9.0) else 0.0
                signal(MusicReason.THIS_SESSION, (sessionPoints - repeatPenalty).coerceIn(-10.0, 8.0))
            }
            if (useAudio && signature != null) {
                signal(MusicReason.ACOUSTIC_TASTE, acousticTaste?.boost(signature) ?: 0.0)
            }
            if (useAudio && allowNeural) {
                signal(MusicReason.NEURAL_PREFERENCE, (neural?.boostPermitted(c.artist, c.album, signature) ?: 0.0) * .45)
            }
            if (useAudio && (goal == MusicRankingGoal.AUTOMIX || goal == MusicRankingGoal.AUTOPLAY ||
                    goal == MusicRankingGoal.HOME)
            ) {
                // A recommendation hint, not a change to the existing mix planner.
                signal(MusicReason.TRANSITION_FIT, transitionFit(current, signature) * if (goal == MusicRankingGoal.AUTOMIX) 8.0 else 4.0)
            }
        }
        val hasPreference = signals.any { it.reason != MusicReason.TRANSITION_FIT }
        val confidence = when {
            track?.rating == 1 || track?.rating == -1 -> MusicConfidence.HIGH
            !hasPreference -> MusicConfidence.NONE
            track != null && track.plays.coerceAtMost(20) + track.skips.coerceAtMost(20) >= 4 &&
                (track.plays == 0 || track.skips == 0 || abs(track.plays.toLong() - track.skips) >= 2) -> MusicConfidence.MODERATE
            else -> MusicConfidence.LOW
        }
        return RankedMusicCandidate(c, signals, confidence)
    }

    private fun neutral(c: MusicCandidate) = RankedMusicCandidate(c, emptyList(), MusicConfidence.NONE)

    private fun decay(event: IntelligenceSession.Event): Double =
        exp(-(nowMs - event.atMs).coerceAtLeast(0) / 600_000.0)

    private fun transitionFit(current: AcousticSignature?, next: AcousticSignature?): Double {
        val a = current?.bpm?.takeIf { it.isFinite() && it in 45.0..230.0 }
        val b = next?.bpm?.takeIf { it.isFinite() && it in 45.0..230.0 }
        val approved = if (current != null && next != null) {
            AcousticTasteProfile.approvedSimilarity(current.approvedVector, next.approvedVector)
                ?.let { 2.0 * it - 1.0 }
        } else null
        val harmonic = MusicalHarmony.compatibilityOrNull(current?.key, next?.key)
            ?.let { 2.0 * it - 1.0 }
        if (a == null || b == null) {
            return when {
                approved != null && harmonic != null -> 0.25 * approved + 0.20 * harmonic
                approved != null -> 0.30 * approved
                harmonic != null -> 0.25 * harmonic
                else -> 0.0
            }
        }
        val octave = log2(a / b)
        val alignedOctave = octave.roundToInt().coerceIn(-1, 1)
        val tempo = (1.0 - abs(octave - alignedOctave) / 0.18).coerceIn(-1.0, 1.0)
        return when {
            approved != null && harmonic != null -> 0.55 * tempo + 0.25 * approved + 0.20 * harmonic
            approved != null -> 0.70 * tempo + 0.30 * approved
            harmonic != null -> 0.75 * tempo + 0.25 * harmonic
            else -> tempo
        }
    }
}
