// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightweightIntelligenceEngineTest {

    @Test
    fun `normalize strips diacritics and lowercases`() {
        assertEquals("ecualizacion proxima musica", LightweightIntelligenceEngine.normalize("  Ecualización Próxima Música "))
    }

    @Test
    fun `fuzzy intent routing handles Spanish typos without ML models`() {
        val eqCall = LightweightIntelligenceEngine.classifyIntent(
            Aui2RouteRequest(userPrompt = "Pon el ecualisador con graves"),
        )
        assertEquals(Aui2ToolCall.EqApplyPreset(EqPresetId.BASS_BOOST), eqCall)

        val nextCall = LightweightIntelligenceEngine.classifyIntent(
            Aui2RouteRequest(userPrompt = "siguente cancion"),
        )
        assertEquals(Aui2ToolCall.PlaybackControl(PlaybackAction.NEXT), nextCall)

        val recCall = LightweightIntelligenceEngine.classifyIntent(
            Aui2RouteRequest(userPrompt = "recomendame algo para explorar"),
        )
        assertEquals(
            Aui2ToolCall.RecommendTracks(
                surface = RecommendSurface.EXPLORE,
                seedType = SeedType.RECENT_HISTORY,
                limit = 20,
            ),
            recCall,
        )
    }

    @Test
    fun `preference toggle and playback shuffle are disambiguated`() {
        val toggle = LightweightIntelligenceEngine.classifyIntent(
            Aui2RouteRequest(userPrompt = "enciende automix"),
        )
        assertEquals(Aui2ToolCall.PreferencesUpdate(PreferenceKey.SMART_MIX_ENABLED, "true"), toggle)

        val shuffleOff = LightweightIntelligenceEngine.classifyIntent(
            Aui2RouteRequest(userPrompt = "apaga aleatorio"),
        )
        assertEquals(Aui2ToolCall.PlaybackControl(PlaybackAction.SHUFFLE_OFF), shuffleOff)
    }

    @Test
    fun `heuristic track scorer rewards affinity and penalizes fast skips`() {
        val strongCandidate = LightweightIntelligenceEngine.scoreTrack(
            LightweightIntelligenceEngine.TrackSignals(
                sameArtistAsSeed = true,
                isLiked = true,
                playCount = 12,
                fastSkipCount = 0,
                hoursSinceLastPlay = 36.0,
                energyLevel = 0.7f,
                localHourOfDay = 15,
            ),
        )
        val skippedCandidate = LightweightIntelligenceEngine.scoreTrack(
            LightweightIntelligenceEngine.TrackSignals(
                sameArtistAsSeed = false,
                isLiked = false,
                playCount = 2,
                fastSkipCount = 4,
                hoursSinceLastPlay = 0.2,
                energyLevel = 0.9f,
                localHourOfDay = 2,
            ),
        )
        assertTrue("Expected affinity candidate ($strongCandidate) > skipped ($skippedCandidate)", strongCandidate > skippedCandidate)
    }
}
