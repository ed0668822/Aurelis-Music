// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackRouteIntelligenceTest {
    @Test
    fun coldStartKeepsConventionalPrimaryRoute() {
        PlaybackRouteIntelligence.reset()
        assertFalse(PlaybackRouteIntelligence.shouldPreferNewPipe())
    }

    @Test
    fun repeatedPrimaryFailuresAndHealthyAlternateSelectNewPipe() {
        PlaybackRouteIntelligence.reset()
        repeat(3) {
            PlaybackRouteIntelligence.record("innertubex", 3_000, false)
            PlaybackRouteIntelligence.record("newpipe", 350, true)
        }
        assertTrue(PlaybackRouteIntelligence.shouldPreferNewPipe())
    }

    @Test
    fun aggregateSnapshotCanBeRestoredAcrossSessions() {
        PlaybackRouteIntelligence.reset()
        PlaybackRouteIntelligence.restore(
            mapOf(
                "innertubex" to ProviderRouteSnapshot(3, 0, 3_000.0),
                "newpipe" to ProviderRouteSnapshot(3, 3, 350.0),
                "source_addon" to ProviderRouteSnapshot(100, 100, 1.0),
            ),
        )
        val snapshot = PlaybackRouteIntelligence.detailedSnapshot()
        assertEquals(3, snapshot.getValue("innertubex").attempts)
        assertEquals(3, snapshot.getValue("newpipe").successes)
        // Restored source categories are valid learning keys, not a two-provider whitelist.
        assertEquals(100, snapshot.getValue("source_addon").attempts)
        assertTrue(PlaybackRouteIntelligence.shouldPreferNewPipe())
    }

    @Test
    fun recordingPublishesOnlyAggregateProviderStatistics() {
        PlaybackRouteIntelligence.reset()
        var published: Map<String, ProviderRouteSnapshot>? = null
        PlaybackRouteIntelligence.onSnapshot = { published = it }
        PlaybackRouteIntelligence.record("newpipe", 420, true)
        assertEquals(1, published?.get("newpipe")?.attempts)
        assertEquals(1, published?.get("newpipe")?.successes)
        assertEquals(420.0, published?.get("newpipe")?.latencyEwmaMs)
        assertFalse(published.orEmpty().keys.any { it.contains("track") || it.contains("account") })
        PlaybackRouteIntelligence.onSnapshot = null
        PlaybackRouteIntelligence.reset()
    }

    @Test
    fun liveObserverReceivesUpdatedAggregateSnapshot() {
        PlaybackRouteIntelligence.reset()
        val updates = mutableListOf<Map<String, ProviderRouteSnapshot>>()
        val observer: (Map<String, ProviderRouteSnapshot>) -> Unit = { updates += it }
        PlaybackRouteIntelligence.addObserver(observer)
        PlaybackRouteIntelligence.record("innertubex", 900, true)
        PlaybackRouteIntelligence.removeObserver(observer)
        assertTrue(updates.size >= 2)
        assertEquals(1, updates.last().getValue("innertubex").attempts)
        PlaybackRouteIntelligence.reset()
    }

    @Test
    fun successfulRouteLearnsDeliveredAudioQuality() {
        PlaybackRouteIntelligence.reset()
        PlaybackRouteIntelligence.record("newpipe", 420, true, 256)
        val learned = PlaybackRouteIntelligence.detailedSnapshot().getValue("newpipe")
        assertEquals(256.0, learned.qualityEwmaKbps)
        PlaybackRouteIntelligence.reset()
    }

    @Test
    fun sourceProviderCategoryLearnsReliabilitySpeedAndQuality() {
        PlaybackRouteIntelligence.reset()
        repeat(4) { PlaybackRouteIntelligence.record("source_addon", 180, true, 320) }
        assertTrue(PlaybackRouteIntelligence.score("source_addon") > 0.5)
        assertEquals(320.0, PlaybackRouteIntelligence.detailedSnapshot()
            .getValue("source_addon").qualityEwmaKbps)
        assertFalse(PlaybackRouteIntelligence.shouldPreferNewPipe())
        PlaybackRouteIntelligence.reset()
    }
}
