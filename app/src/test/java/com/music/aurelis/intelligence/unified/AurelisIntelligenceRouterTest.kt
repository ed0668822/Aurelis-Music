// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AurelisIntelligenceRouterTest {

    private class FakeFunctionGemmaEngine(
        private val responder: suspend (String) -> RawModelToolResponse?,
    ) : FunctionGemmaEngine {
        override var isLoaded: Boolean = true
        override val activeBackend: String = "CPU"
        var calls: Int = 0
        override suspend fun inferToolCall(prompt: String): RawModelToolResponse? {
            calls++
            return responder(prompt)
        }
        override fun close() { isLoaded = false }
    }

    @Test
    fun validatorAcceptsAllNineClosedTypedTools() {
        val cases = listOf(
            "playback_control" to mapOf("action" to "PAUSE", "queue_mode" to "KEEP"),
            "autoplay_select_next" to mapOf("seed_track_id" to "vid123", "continuity_mode" to "HARMONIC_FLOW", "discovery_ratio" to 0.3),
            "automix_plan_transition" to mapOf("current_track_id" to "t1", "next_track_id" to "t2", "energy_target" to "LIFT", "style_hint" to "HARMONIC_LONG_BLEND"),
            "provider_route_action" to mapOf("action" to "FAILOVER_NEXT", "preferred_provider" to "newpipe", "quality_tier" to "HIGH", "failure_code" to 403),
            "music_search" to mapOf("query" to "Daft Punk", "scope" to "ARTISTS", "filters" to mapOf("genre" to "electronic")),
            "recommend_tracks" to mapOf("surface" to "TOP_PICKS", "seed_type" to "MOOD", "mood_or_genre" to "chill", "limit" to 15),
            "eq_apply_preset" to mapOf("preset_id" to "BASS_BOOST", "acoustic_profile" to "edm"),
            "lyrics_transcribe_offline" to mapOf("track_id" to "t99", "language_hint" to "es"),
            "preferences_update" to mapOf("setting_key" to "SMART_MIX_ENABLED", "value" to "true"),
        )
        assertEquals(9, Aui2ToolName.entries.size)
        for ((name, args) in cases) {
            val result = Aui2ToolValidator.validate(name, args)
            assertTrue("Expected valid tool call for $name, got $result", result is Aui2ValidationResult.Valid)
        }
    }

    @Test
    fun validatorRejectsHallucinatedToolsInvalidEnumsAndOutOfRangeValues() {
        assertTrue(Aui2ToolValidator.validate("delete_database", emptyMap()) is Aui2ValidationResult.Invalid)
        assertTrue(Aui2ToolValidator.validate("playback_control", mapOf("action" to "EXPLODE")) is Aui2ValidationResult.Invalid)
        assertTrue(Aui2ToolValidator.validate("autoplay_select_next", mapOf("seed_track_id" to "t1", "discovery_ratio" to 2.5)) is Aui2ValidationResult.Invalid)
        assertTrue(Aui2ToolValidator.validate("provider_route_action", mapOf("action" to "SELECT_PRIMARY", "preferred_provider" to "pirate_source")) is Aui2ValidationResult.Invalid)
        assertTrue(Aui2ToolValidator.validate("recommend_tracks", mapOf("surface" to "HOME", "limit" to 999)) is Aui2ValidationResult.Invalid)
        assertTrue(Aui2ToolValidator.validate("eq_apply_preset", mapOf("preset_id" to "ULTRA_MEGA_BASS")) is Aui2ValidationResult.Invalid)
        assertTrue(Aui2ToolValidator.validate("preferences_update", mapOf("setting_key" to "INTELLIGENCE_ENABLED", "value" to "maybe")) is Aui2ValidationResult.Invalid)
    }

    @Test
    fun routerFallsBackDeterministicallyOnHallucinationAndTimeoutAndCachesValidCalls() = runTest {
        val scheduler = AurelisUnifiedIntelligenceScheduler()
        try {
            // 1. Hallucination triggers deterministic fallback
            val hallucinatingEngine = FakeFunctionGemmaEngine {
                RawModelToolResponse("non_existent_tool", mapOf("foo" to "bar"))
            }
            val router1 = AurelisIntelligenceRouter(scheduler, { hallucinatingEngine }, timeoutMs = 800L)
            val d1 = router1.route(Aui2RouteRequest("sube los graves en el ecualizador"))
            assertEquals(UnifiedExecutionPath.DETERMINISTIC_RULES, d1.path)
            assertTrue(d1.call is Aui2ToolCall.EqApplyPreset)
            assertEquals(EqPresetId.BASS_BOOST, (d1.call as Aui2ToolCall.EqApplyPreset).presetId)
            assertEquals(1L, router1.metrics().validationRejections)

            // 2. Timeout (> 800ms; tested with 80ms bound) triggers deterministic fallback
            val slowEngine = FakeFunctionGemmaEngine {
                delay(400L)
                RawModelToolResponse("playback_control", mapOf("action" to "PAUSE"))
            }
            val router2 = AurelisIntelligenceRouter(scheduler, { slowEngine }, timeoutMs = 80L)
            val d2 = router2.route(Aui2RouteRequest("pausa la música"))
            assertEquals(UnifiedExecutionPath.DETERMINISTIC_RULES, d2.path)
            assertEquals(PlaybackAction.PAUSE, (d2.call as Aui2ToolCall.PlaybackControl).action)
            assertEquals(1L, router2.metrics().timeouts)

            // 3. Valid neural response is cached on second identical call
            val goodEngine = FakeFunctionGemmaEngine {
                RawModelToolResponse("music_search", mapOf("query" to "Soda Stereo", "scope" to "ARTISTS"))
            }
            val router3 = AurelisIntelligenceRouter(scheduler, { goodEngine }, timeoutMs = 800L)
            val first = router3.route(Aui2RouteRequest("busca Soda Stereo"))
            val second = router3.route(Aui2RouteRequest("busca Soda Stereo"))
            assertEquals(UnifiedExecutionPath.UNIFIED_NEURAL, first.path)
            assertFalse(first.fromCache)
            assertTrue(second.fromCache)
            assertEquals(1, goodEngine.calls)
            assertEquals(1L, router3.metrics().cacheHits)

            // 4. Cold-start engine (isLoaded == false) receives coldStartTimeoutMs instead of failing at warm timeoutMs
            val coldEngine = object : FunctionGemmaEngine {
                override var isLoaded: Boolean = false
                override val activeBackend: String = "ONNX_CPU"
                override suspend fun inferToolCall(prompt: String): RawModelToolResponse {
                    delay(120L)
                    isLoaded = true
                    return RawModelToolResponse("playback_control", mapOf("action" to "PAUSE"))
                }
                override fun close() { isLoaded = false }
            }
            val router4 = AurelisIntelligenceRouter(
                scheduler = scheduler,
                engineProvider = { coldEngine },
                timeoutMs = 50L,
                coldStartTimeoutMs = 500L,
            )
            val d4 = router4.route(Aui2RouteRequest("pausa"))
            assertEquals(UnifiedExecutionPath.UNIFIED_NEURAL, d4.path)
            assertEquals(PlaybackAction.PAUSE, (d4.call as Aui2ToolCall.PlaybackControl).action)
        } finally {
            scheduler.shutdown()
        }
    }

    @Test
    fun exactToolCallingEquivalenceGatePasses92PercentAndZeroHallucination() = runTest {
        val scheduler = AurelisUnifiedIntelligenceScheduler()
        try {
            val router = AurelisIntelligenceRouter(scheduler, { null })
            val benchmark: List<Pair<Aui2RouteRequest, Aui2ToolName>> = listOf(
                Aui2RouteRequest("pausa la canción") to Aui2ToolName.PLAYBACK_CONTROL,
                Aui2RouteRequest("siguiente pista") to Aui2ToolName.PLAYBACK_CONTROL,
                Aui2RouteRequest("pause playback") to Aui2ToolName.PLAYBACK_CONTROL,
                Aui2RouteRequest("skip to next song") to Aui2ToolName.PLAYBACK_CONTROL,
                Aui2RouteRequest("pon ecualizador de rock") to Aui2ToolName.EQ_APPLY_PRESET,
                Aui2RouteRequest("apply vocal clarity equalizer") to Aui2ToolName.EQ_APPLY_PRESET,
                Aui2RouteRequest("transcribe la letra en español", contextTrackId = "t1") to Aui2ToolName.LYRICS_TRANSCRIBE_OFFLINE,
                Aui2RouteRequest("offline lyrics english", contextTrackId = "t2") to Aui2ToolName.LYRICS_TRANSCRIBE_OFFLINE,
                Aui2RouteRequest("planifica transición automix", contextTrackId = "t1", nextTrackId = "t2") to Aui2ToolName.AUTOMIX_PLAN_TRANSITION,
                Aui2RouteRequest("error 403 failover a newpipe", providerFailureCode = 403) to Aui2ToolName.PROVIDER_ROUTE_ACTION,
                Aui2RouteRequest("recomienda música para explorar") to Aui2ToolName.RECOMMEND_TRACKS,
                Aui2RouteRequest("recommend top picks") to Aui2ToolName.RECOMMEND_TRACKS,
                Aui2RouteRequest("activa automix") to Aui2ToolName.PREFERENCES_UPDATE,
                Aui2RouteRequest("disable autoplay") to Aui2ToolName.PREFERENCES_UPDATE,
                Aui2RouteRequest("busca Radiohead") to Aui2ToolName.MUSIC_SEARCH,
                Aui2RouteRequest("autoplay siguiente parecida", contextTrackId = "t3") to Aui2ToolName.AUTOPLAY_SELECT_NEXT,
            )

            var exactMatches = 0
            var hallucinations = 0
            for ((req, expectedTool) in benchmark) {
                val decision = router.route(req)
                if (decision.call.tool == expectedTool) exactMatches++
                if (decision.call.tool !in Aui2ToolName.entries) hallucinations++
            }
            val accuracy = exactMatches.toDouble() / benchmark.size.toDouble()
            val hallucinationRate = hallucinations.toDouble() / benchmark.size.toDouble()
            assertTrue("Tool-calling accuracy $accuracy must be >= 0.92", accuracy >= 0.92)
            assertTrue("Hallucination rate $hallucinationRate must be < 0.01", hallucinationRate < 0.01)
        } finally {
            scheduler.shutdown()
        }
    }
}
