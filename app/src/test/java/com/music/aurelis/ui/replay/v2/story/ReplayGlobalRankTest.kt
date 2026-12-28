package com.music.aurelis.ui.replay.v2.story

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGlobalRankTest {
    private val scope = RankScope("fixture", "2026-01", 1769904000000L)
    private val rank = ConsolidatedRankV31(scope, 17, 50, true, true, true)

    @Test fun scopeAndCoverage() {
        assertNull(replayGlobalRank(null, null))
        assertNull(replayGlobalRank(scope, null))
        assertNull(replayGlobalRank(scope.copy(periodUtc = "2026-02"), rank))
        assertNull(replayGlobalRank(scope.copy(viewerKey = "other"), rank))
        assertNull(replayGlobalRank(scope.copy(cutoffEpochMs = 1), rank))
        assertNull(replayGlobalRank(scope, rank.copy(covered = false)))
        assertNull(replayGlobalRank(scope, rank.copy(consolidated = false)))
        assertNull(replayGlobalRank(scope, rank.copy(tieValidated = false)))
        ReplaySceneKind.values().forEach { scene ->
            assertEquals(scene.name, 17, replayGlobalRank(scope, rank))
            assertNull(scene.name, replayGlobalRank(scope, null))
        }
    }

    @Test fun thresholds() {
        for (position in 0..51) {
            val minimum = when (position) {
                in 1..20 -> 50
                in 21..30 -> 60
                in 31..40 -> 80
                in 41..50 -> 100
                else -> null
            }
            val sample = rank.copy(position = position, eligibleListeners = minimum ?: 500)
            if (minimum == null) assertNull(replayGlobalRank(scope, sample))
            else {
                assertEquals(position, replayGlobalRank(scope, sample))
                assertNull(replayGlobalRank(scope, sample.copy(eligibleListeners = minimum - 1)))
            }
        }
    }
}
