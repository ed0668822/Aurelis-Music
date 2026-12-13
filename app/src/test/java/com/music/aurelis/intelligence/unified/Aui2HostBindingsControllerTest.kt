// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.data.model.SearchFilter
import com.music.aurelis.playback.EqCurve
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Aui2HostBindingsControllerTest {

    @After
    fun tearDown() {
        Aui2HostBindingsController.clearPlaybackBindings()
        Aui2HostBindingsController.clearSearchBinding()
    }

    @Test
    fun searchBindingRoutesLocalAndOnlineScopesAndCleansUp() = runTest {
        val captured = mutableListOf<Pair<String, Boolean>>()
        Aui2HostBindingsController.registerSearchBinding(this) { query, localOnly ->
            captured += query to localOnly
        }

        val decisionLocal = Aui2RouteDecision(
            call = Aui2ToolCall.MusicSearch(query = "Cerati", scope = SearchScope.LOCAL),
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = 0.2,
        )
        val resLocal = Aui2ToolExecutor.execute(decisionLocal)
        advanceUntilIdle()
        assertTrue(resLocal.executed)
        assertEquals(listOf("Cerati" to true), captured)

        val decisionOnline = Aui2RouteDecision(
            call = Aui2ToolCall.MusicSearch(query = "Daft Punk", scope = SearchScope.ALL),
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = 0.2,
        )
        val resOnline = Aui2ToolExecutor.execute(decisionOnline)
        advanceUntilIdle()
        assertTrue(resOnline.executed)
        assertEquals(listOf("Cerati" to true, "Daft Punk" to false), captured)

        Aui2HostBindingsController.clearSearchBinding()
        val afterClear = Aui2ToolExecutor.execute(decisionOnline)
        assertFalse(afterClear.executed)
    }

    @Test
    fun searchBindingWithFiltersMapsScopeToSearchFilterAndPropagatesFilters() = runTest {
        var capturedFilter: SearchFilter? = null
        var capturedFilters: Map<String, String> = emptyMap()
        var capturedLocal = true

        Aui2HostBindingsController.registerSearchBindingWithFilters(this) { _, localOnly, filter, filters ->
            capturedLocal = localOnly
            capturedFilter = filter
            capturedFilters = filters
        }

        val decision = Aui2RouteDecision(
            call = Aui2ToolCall.MusicSearch(
                query = "Radiohead",
                scope = SearchScope.ARTISTS,
                filters = mapOf("era" to "90s"),
            ),
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = 0.1,
        )
        val res = Aui2ToolExecutor.execute(decision)
        advanceUntilIdle()
        assertTrue(res.executed)
        assertFalse(capturedLocal)
        assertEquals(SearchFilter.ARTISTS, capturedFilter)
        assertEquals(mapOf("era" to "90s"), capturedFilters)
    }

    @Test
    fun eqBindingReceivesResolvedCurveAndPlaybackReturnsFalseWithoutPlayer() = runTest {
        var appliedPreset: EqPresetId? = null
        var appliedCurve: EqCurve? = null

        Aui2HostBindingsController.registerPlaybackBindings(
            scope = this,
            playerProvider = { null },
            isShuffleEnabled = { false },
            onToggleShuffle = {},
            onCycleRepeat = {},
            onApplyEqCurve = { preset, curve ->
                appliedPreset = preset
                appliedCurve = curve
            },
            onRefreshAutoPlay = {},
        )

        val eqDecision = Aui2RouteDecision(
            call = Aui2ToolCall.EqApplyPreset(EqPresetId.BASS_BOOST),
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = 0.2,
        )
        val eqRes = Aui2ToolExecutor.execute(eqDecision)
        advanceUntilIdle()
        assertTrue(eqRes.executed)
        assertEquals(EqPresetId.BASS_BOOST, appliedPreset)
        assertNotNull(appliedCurve)

        val playDecision = Aui2RouteDecision(
            call = Aui2ToolCall.PlaybackControl(PlaybackAction.PAUSE),
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = 0.2,
        )
        val playRes = Aui2ToolExecutor.execute(playDecision)
        assertFalse(playRes.executed)
        assertEquals("playback_binding_unbound", playRes.detail)
    }
}
