// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.intelligence.IntelligenceAutoMix
import com.music.aurelis.intelligence.IntelligenceAutoMixProfile
import com.music.aurelis.playback.smart.EnergySample
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import com.music.aurelis.playback.smart.TransitionStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Aui2AutoMixAdvisorTest {

    private fun sampleAnalysis(
        bpm: Double,
        key: String,
        energy: Double = 0.7,
        vocalMask: List<Double> = List(12) { 0.0 },
    ): TrackAnalysis = TrackAnalysis(
        status = TrackAnalysis.STATUS_READY,
        duration = 210.0,
        bpm = bpm,
        beatConfidence = 0.92,
        key = key,
        keyConfidence = 0.85,
        energyCurve = List(12) { idx -> EnergySample(idx * 15.0, energy) },
        vocalActivityMask = vocalMask,
    )

    @Test
    fun harmonicMatchedTracksWithLowVocalOverlapRecommendLongHarmonicBlendAndBoundedEase() {
        val outTrack = sampleAnalysis(bpm = 124.0, key = "8A", energy = 0.72)
        val inTrack = sampleAnalysis(bpm = 124.0, key = "9A", energy = 0.70)
        val plan = TransitionPlan(
            transitionStart = 185.0,
            transitionEnd = 201.0,
            incomingCueTime = 4.0,
            fadeSeconds = 16.0,
            beatSeconds = 60.0 / 124.0,
            transitionStyle = TransitionStyle.DJ_BLEND,
            phaseLock = true,
            bassSwap = true,
            vocalOverlap = 0.04,
            blocked = false,
        )
        val profile = IntelligenceAutoMixProfile(revision = 5L, gentleBlend = 0.14f)
        val rec = Aui2AutoMixAdvisor.adviseTransition(
            plan = plan,
            outgoing = outTrack,
            incoming = inTrack,
            outgoingMeta = Aui2EnrichedTrackMetadata("a", cedEmbedding = floatArrayOf(1f, 0f, 0f, 0f)),
            incomingMeta = Aui2EnrichedTrackMetadata("b", cedEmbedding = floatArrayOf(0.95f, 0.1f, 0f, 0f)),
            profile = profile,
            revision = 5L,
        )
        assertEquals(AutoMixStyleHint.HARMONIC_LONG_BLEND, rec.recommendedStyleHint)
        assertEquals(TransitionStyle.DJ_BLEND, rec.suggestedTransitionStyle)
        assertTrue(rec.vocalClashAvoided)
        assertTrue(rec.safeGentleBlend in 0f..IntelligenceAutoMix.MAX_EASE)
        assertTrue(rec.harmonicCompatibility >= 0.75)
    }

    @Test
    fun highVocalOverlapForcesFilterStyleToAvoidVocalClash() {
        val outTrack = sampleAnalysis(bpm = 124.0, key = "8A")
        val inTrack = sampleAnalysis(bpm = 124.0, key = "8A")
        val plan = TransitionPlan(
            transitionStart = 185.0,
            transitionEnd = 201.0,
            incomingCueTime = 4.0,
            fadeSeconds = 16.0,
            beatSeconds = 60.0 / 124.0,
            transitionStyle = TransitionStyle.DJ_BLEND,
            phaseLock = true,
            bassSwap = true,
            vocalOverlap = 0.55, // Exceeds MAX_LOW_CONFLICT_OVERLAP (0.20)
            blocked = false,
        )
        val rec = Aui2AutoMixAdvisor.adviseTransition(plan, outTrack, inTrack)
        assertEquals(AutoMixStyleHint.SMOOTH_EQ_FILTER, rec.recommendedStyleHint)
        assertEquals(TransitionStyle.DJ_FILTER, rec.suggestedTransitionStyle)
        assertTrue(rec.prefersInstrumentalWindow)
        assertEquals(0f, rec.safeGentleBlend, 1e-6f)
    }

    @Test
    fun autoPlayRankingPrioritizesHarmonicAndTempoCompatibleTracks() {
        val current = sampleAnalysis(bpm = 120.0, key = "8A", energy = 0.70)
        val clash = "track_clash" to sampleAnalysis(bpm = 172.0, key = "2B", energy = 0.20)
        val smooth = "track_smooth" to sampleAnalysis(bpm = 121.0, key = "8A", energy = 0.72)

        val ordered = Aui2AutoMixAdvisor.rankAutoPlayForSmoothMix(
            currentTrack = current,
            currentMeta = null,
            candidates = listOf(clash, smooth),
            analysisOf = { it.second },
            basePreferenceScoreOf = { 0.5 },
        )
        assertEquals("track_smooth", ordered.first().first)
    }
}
