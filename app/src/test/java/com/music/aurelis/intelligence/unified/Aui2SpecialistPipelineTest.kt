// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.intelligence.IntelligenceAutoMix
import com.music.aurelis.intelligence.IntelligenceAutoMixProfile
import com.music.aurelis.playback.smart.EnergySample
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import com.music.aurelis.playback.smart.TransitionStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aui2SpecialistPipelineTest {

    private fun sampleAnalysis(
        bpm: Double,
        key: String,
        energy: Double = 0.72,
    ): TrackAnalysis = TrackAnalysis(
        status = TrackAnalysis.STATUS_READY,
        duration = 210.0,
        bpm = bpm,
        beatConfidence = 0.92,
        key = key,
        keyConfidence = 0.88,
        energyCurve = List(12) { idx -> EnergySample(idx * 15.0, energy) },
        vocalActivityMask = List(12) { 0.0 },
    )

    @Test
    fun adviseTransitionWithCachedMetadataConsumesRememberedSpecialistsData() {
        AurelisUnifiedIntelligence.rememberTrackMetadata(
            Aui2EnrichedTrackMetadata(
                trackId = "out-1",
                cedEmbedding = floatArrayOf(1f, 0f, 0f, 0f),
                musicnnTags = listOf("electronic", "synth"),
                basicPitchKey = "8A",
                basicPitchKeyConfidence = 0.92,
            ),
        )
        AurelisUnifiedIntelligence.rememberTrackMetadata(
            Aui2EnrichedTrackMetadata(
                trackId = "in-2",
                cedEmbedding = floatArrayOf(0.95f, 0.1f, 0f, 0f),
                musicnnTags = listOf("electronic", "techno"),
                basicPitchKey = "9A",
                basicPitchKeyConfidence = 0.89,
            ),
        )

        val outgoing = sampleAnalysis(bpm = 124.0, key = "8A", energy = 0.72)
        val incoming = sampleAnalysis(bpm = 124.0, key = "9A", energy = 0.70)
        val basePlan = TransitionPlan(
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

        val rec = Aui2SpecialistPipeline.adviseTransitionWithCachedMetadata(
            plan = basePlan,
            outgoingTrackId = "out-1",
            incomingTrackId = "in-2",
            outgoing = outgoing,
            incoming = incoming,
            profile = IntelligenceAutoMixProfile(revision = 5L, gentleBlend = 0.14f),
            revision = 5L,
        )

        assertEquals(AutoMixStyleHint.HARMONIC_LONG_BLEND, rec.recommendedStyleHint)
        assertTrue("Expected high harmonic compatibility for 8A -> 9A", rec.harmonicCompatibility >= 0.75)
        assertTrue("Expected safe bounded ease", rec.safeGentleBlend in 0f..IntelligenceAutoMix.MAX_EASE)
    }

    @Test
    fun p0UrgentPlaybackBlocksDeferrableNeuralInference() = runBlocking {
        val scheduler = AurelisUnifiedIntelligenceScheduler()
        try {
            scheduler.onPlaybackUrgent(true)
            assertTrue(scheduler.shouldYieldForPlayback())
            assertFalse(scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P3_DEFERRABLE))
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun retiredOfflineLyricsToolFallsBackEvenWhenPcmIsSupplied() = runBlocking {
        val decision = Aui2RouteDecision(
            call = Aui2ToolCall.LyricsTranscribeOffline(trackId = "retired-track", languageHint = "es"),
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = 0.2,
            backend = "test",
        )
        val result = Aui2ToolExecutor.execute(
            decision,
            Aui2ExecutionContext(pcm16kForLyrics = FloatArray(16_000) { 0.25f }),
        )

        assertFalse(result.executed)
        assertEquals("lyrics_offline_retired", result.detail)
    }
}
