// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.data.model.Song
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.playback.smart.EnergySample
import com.music.aurelis.playback.smart.TrackAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class Aui2UnifiedRankingAndTelemetryTest {

    private fun song(id: String, artist: String) =
        Song(videoId = id, title = "Track $id", artist = artist, thumbnailUrl = null)

    private fun analysis(bpm: Double, key: String, energy: Double): TrackAnalysis = TrackAnalysis(
        status = TrackAnalysis.STATUS_READY,
        duration = 200.0,
        bpm = bpm,
        beatConfidence = 0.9,
        key = key,
        keyConfidence = 0.9,
        energyCurve = List(10) { idx -> EnergySample(idx * 15.0, energy) },
        vocalActivityMask = List(10) { 0.0 },
    )

    @Test
    fun telemetryCollectorComputesHitAndFallbackRatesSafely() {
        val empty = Aui2TelemetryCollector.captureFrom(
            scheduler = AurelisUnifiedIntelligenceScheduler.SchedulerSnapshot(),
            router = Aui2RouterMetrics(),
            adaptiveEqPreset = EqPresetId.FLAT,
        )
        assertEquals(0f, empty.neuralHitRate, 0.001f)
        assertEquals(0f, empty.fallbackRate, 0.001f)

        val active = Aui2TelemetryCollector.captureFrom(
            scheduler = AurelisUnifiedIntelligenceScheduler.SchedulerSnapshot(
                effectiveWorkerLimit = 2,
                activeWorkers = 1,
                thermalTier = AurelisUnifiedIntelligenceScheduler.ThermalTier.MODERATE,
            ),
            router = Aui2RouterMetrics(
                totalRequests = 10L,
                neuralHits = 5L,
                cacheHits = 2L,
                deterministicFallbacks = 3L,
            ),
            adaptiveEqPreset = EqPresetId.BASS_BOOST,
        )
        assertEquals(0.7f, active.neuralHitRate, 0.001f)
        assertEquals(0.3f, active.fallbackRate, 0.001f)
        assertEquals(EqPresetId.BASS_BOOST, active.adaptiveEqPreset)
        assertEquals(AurelisUnifiedIntelligenceScheduler.ThermalTier.MODERATE, active.scheduler.thermalTier)
    }

    @Test
    fun surfaceCoordinatorPreservesOrderWhenDisabledAndPromotesHarmonicAutoPlayMatch() {
        val a = song("clash", "Artist A")
        val b = song("smooth", "Artist B")
        val input = listOf(a, b)

        val disabled = Aui2SurfaceCoordinator.rankSurface(
            surface = RecommendSurface.HOME,
            candidates = input,
            snapshot = IntelligenceSnapshot(),
            enabled = false,
        )
        assertSame(input, disabled)

        val seed = analysis(bpm = 124.0, key = "8A", energy = 0.72)
        val clashAnalysis = analysis(bpm = 82.0, key = "2B", energy = 0.20)
        val smoothAnalysis = analysis(bpm = 125.0, key = "9A", energy = 0.74)

        val ranked = Aui2SurfaceCoordinator.rankAutoPlayWithSpecialists(
            seedTrackId = "seed",
            currentTrack = seed,
            candidates = input,
            snapshot = IntelligenceSnapshot(),
            enabled = true,
            analysisOf = { s -> if (s.videoId == "smooth") smoothAnalysis else clashAnalysis },
        )
        assertEquals(2, ranked.size)
        assertEquals("smooth", ranked.first().videoId)
    }
}
