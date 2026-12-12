// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.data.model.Song
import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceLibraryRanker
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.MusicRankingGoal
import com.music.aurelis.playback.smart.TrackAnalysis

/**
 * Phase 5: Unified Music Preference Engine facade connecting
 * [BalancedMusicRanker] + [AdaptiveTasteModel] + [NeuralPreferenceModel] + [AcousticTasteProfile]
 * to Home, Top Picks, Explore, Library, and AutoPlay.
 */
internal object MusicPreferenceEngine {

    /**
     * Ranks library/home/explore candidates using the existing local preference models
     * (AdaptiveTasteModel + NeuralPreferenceModel + AcousticTasteProfile) and reports
     * decision telemetry to [AurelisUnifiedIntelligence].
     */
    fun rankForSurface(
        surface: RecommendSurface,
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot,
        budget: IntelligenceBudget,
        nowMs: Long,
        includeOnline: Boolean = surface != RecommendSurface.LIBRARY,
    ): List<Song> {
        if (candidates.size < 2) return candidates
        var mode = DecisionMode.RULES
        val goal = when (surface) {
            RecommendSurface.HOME, RecommendSurface.TOP_PICKS -> MusicRankingGoal.HOME
            RecommendSurface.EXPLORE -> MusicRankingGoal.EXPLORE
            RecommendSurface.AUTOPLAY -> MusicRankingGoal.AUTOPLAY
            RecommendSurface.LIBRARY -> MusicRankingGoal.LIBRARY
        }
        val ranked = IntelligenceLibraryRanker.rank(
            conventional = candidates,
            snapshot = snapshot,
            budget = budget,
            nowMs = nowMs,
            includeOnline = includeOnline,
            goal = goal,
        ) { mode = it }
        val worker = when (surface) {
            RecommendSurface.HOME, RecommendSurface.TOP_PICKS -> IntelligenceWorker.HOME
            RecommendSurface.EXPLORE -> IntelligenceWorker.DISCOVERY
            RecommendSurface.AUTOPLAY -> IntelligenceWorker.AUTOPLAY
            RecommendSurface.LIBRARY -> IntelligenceWorker.LIBRARY
        }
        AurelisUnifiedIntelligence.recordDecision(worker, mode)
        if (ranked !== candidates) AurelisUnifiedIntelligence.recordActivity(worker)
        return ranked
    }

    /**
     * Ranks AutoPlay candidates by combining personal preference scores with smooth-mix
     * harmonic/tempo/energy compatibility from [Aui2AutoMixAdvisor].
     */
    fun rankAutoPlayCandidates(
        currentTrack: TrackAnalysis?,
        currentMeta: Aui2EnrichedTrackMetadata?,
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot,
        budget: IntelligenceBudget,
        nowMs: Long,
        analysisOf: (Song) -> TrackAnalysis? = { null },
        metaOf: (Song) -> Aui2EnrichedTrackMetadata? = { null },
    ): List<Song> {
        if (candidates.size < 2) return candidates
        val preferenceRanked = rankForSurface(
            surface = RecommendSurface.AUTOPLAY,
            candidates = candidates,
            snapshot = snapshot,
            budget = budget,
            nowMs = nowMs,
            includeOnline = true,
        )
        if (currentTrack == null || !currentTrack.isUsable) return preferenceRanked
        val total = preferenceRanked.size.coerceAtLeast(1)
        val prefScoreById = preferenceRanked.withIndex().associate { (idx, song) ->
            song.videoId to (1.0 - idx.toDouble() / total.toDouble()).coerceIn(0.05, 1.0)
        }
        return Aui2AutoMixAdvisor.rankAutoPlayForSmoothMix(
            currentTrack = currentTrack,
            currentMeta = currentMeta,
            candidates = preferenceRanked,
            analysisOf = analysisOf,
            metaOf = metaOf,
            basePreferenceScoreOf = { song -> prefScoreById[song.videoId] ?: 0.5 },
        )
    }

    /** Convenience hook to verify Home/Explore feed ranker availability. */
    fun hasLearnedPreference(snapshot: IntelligenceSnapshot): Boolean =
        snapshot.tracks.isNotEmpty() || snapshot.revision > 0L
}
