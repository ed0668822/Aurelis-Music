// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story

import com.music.aurelis.data.stats.GenreCoverage
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.Metric
import com.music.aurelis.ui.replay.v2.data.PersonalityTraitKind
import com.music.aurelis.ui.replay.v2.data.ReplayComebackFact
import com.music.aurelis.ui.replay.v2.data.ReplayDiscoverySummary
import com.music.aurelis.ui.replay.v2.data.ReplayEvolutionPoint
import com.music.aurelis.ui.replay.v2.data.ReplayFactCategory
import com.music.aurelis.ui.replay.v2.data.ReplayFactRef
import com.music.aurelis.ui.replay.v2.data.ReplayHero
import com.music.aurelis.ui.replay.v2.data.ReplayHeroKind
import com.music.aurelis.ui.replay.v2.data.ReplayPersonalitySignal
import com.music.aurelis.ui.replay.v2.data.ReplayRange
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.data.ReplaySourceSummary
import com.music.aurelis.ui.replay.v2.data.ReplayStreakFact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReplayStoryEngineTest {

    private val engine = DefaultReplayStoryEngine()

    private fun baseCatalog(vararg ids: String): Map<String, ReplayFactRef> =
        ids.associateWith { id -> ReplayFactRef(id = id, category = ReplayFactCategory.SUMMARY, label = id) }

    private fun fullEligibleSnapshot(period: ReplayPeriod = ReplayPeriod.THIS_YEAR): ReplaySnapshot {
        val track = ReplayRow("t1", "Song 1", 300_000L, 5)
        val artist = ReplayRow("a1", "Artist 1", 300_000L, 5)
        val album = ReplayRow("alb1", "Album 1", 300_000L, 5)
        val g1 = ReplayRow("rock", "Rock", 150_000L, 3)
        val g2 = ReplayRow("indie", "Indie", 150_000L, 2)
        val signals = listOf(
            ReplayPersonalitySignal("night_owl", PersonalityTraitKind.NIGHT_OWL, listOf("metric:hours"), 0.8),
            ReplayPersonalitySignal("deep_repeater", PersonalityTraitKind.DEEP_REPEATER, listOf("track:t1"), 0.7),
            ReplayPersonalitySignal("consistent_streaker", PersonalityTraitKind.CONSISTENT_STREAKER, listOf("metric:streak"), 0.6),
        )
        val catalog = baseCatalog(
            "intro:period",
            "final:summary",
            "metric:total_ms",
            "metric:active_days",
            "track:t1",
            "artist:a1",
            "album:alb1",
            "genre:rock",
            "genre:indie",
            "metric:hours",
            "metric:evolution",
            "metric:discovery",
            "metric:comeback",
            "metric:streak",
            "metric:source",
            "signal:night_owl",
            "signal:deep_repeater",
            "signal:consistent_streaker",
        )
        return ReplaySnapshot(
            key = "THIS_YEAR:2026",
            range = ReplayRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 25)),
            totalMs = Metric.complete(300_000L),
            plays = Metric.complete(5L),
            tracks = listOf(track),
            artists = listOf(artist),
            albums = listOf(album),
            genres = Metric.complete(listOf(g1, g2)),
            days = Metric.complete(
                mapOf(
                    LocalDate.of(2026, 12, 24) to 120_000L,
                    LocalDate.of(2026, 12, 25) to 180_000L,
                ),
            ),
            hours = Metric.complete(List(24) { if (it == 23) 300_000L else 0L }),
            period = period,
            qualifiedMs = Metric.complete(300_000L),
            genreCoverage = GenreCoverage(classifiedMs = 300_000L, totalArtistMs = 300_000L),
            evolution = Metric.complete(
                listOf(
                    ReplayEvolutionPoint("2026-11", LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), 100_000L, 2, Coverage.COMPLETE),
                    ReplayEvolutionPoint("2026-12", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 25), 200_000L, 3, Coverage.COMPLETE),
                ),
            ),
            discovery = Metric.complete(ReplayDiscoverySummary(listOf(artist), 1, 12, Coverage.COMPLETE)),
            comeback = Metric.complete(
                ReplayComebackFact("t1", "Song 1", "Artist 1", null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 2), 60),
            ),
            streak = Metric.complete(ReplayStreakFact(2, LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25))),
            source = Metric.complete(ReplaySourceSummary(100_000L, 2, 1, 200_000L, 3, 1, false)),
            personalitySignals = signals,
            hero = ReplayHero(ReplayHeroKind.TRACK, "t1", "Song 1", "Artist 1", null, 300_000L, 5, "track:t1"),
            factCatalog = catalog,
        )
    }

    @Test
    fun emptySnapshotProducesNoScenes() {
        val empty = ReplaySnapshot(
            key = "EMPTY",
            range = ReplayRange(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25)),
            totalMs = Metric.complete(0L),
            plays = Metric.complete(0L),
            tracks = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            genres = Metric.unavailable(),
            days = Metric.complete(emptyMap()),
            hours = Metric.complete(List(24) { 0L }),
            period = ReplayPeriod.TODAY,
            qualifiedMs = Metric.complete(0L),
        )
        assertTrue(engine.build(empty).isEmpty())
    }

    @Test
    fun recordedTodaySkipsRedundantActivityWithoutRankings() {
        val snapshot = ReplaySnapshot(
            key = "TODAY:2026-12-25",
            range = ReplayRange(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25)),
            totalMs = Metric.complete(42_000L),
            plays = Metric.complete(0L),
            tracks = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            genres = Metric.unavailable(),
            days = Metric.complete(mapOf(LocalDate.of(2026, 12, 25) to 42_000L)),
            hours = Metric.partial(List(24) { if (it == 10) 42_000L else 0L }),
            period = ReplayPeriod.TODAY,
            qualifiedMs = Metric.complete(0L),
            hero = ReplayHero(ReplayHeroKind.TIME, "total_ms", "TODAY", null, null, 42_000L, 0, "metric:total_ms"),
            factCatalog = baseCatalog("intro:period", "final:summary", "metric:total_ms", "metric:active_days"),
        )
        val scenes = engine.build(snapshot)
        assertEquals(listOf("INTRO", "TIME", "FINAL"), scenes.map { it.id })
        assertFalse(scenes.last().autoAdvance)
    }

    @Test
    fun all15ScenesGateCorrectlyAndCapAt14WithTimeArtistThenHeroAndFinalLast() {
        val full = fullEligibleSnapshot()
        val scenes = engine.build(full)
        assertEquals(SceneSpec.MAX_SCENES, scenes.size)
        assertEquals("INTRO", scenes.first().id)
        assertEquals("TIME", scenes[1].id)
        assertEquals("ARTIST", scenes[2].id)
        assertEquals("TRACK", scenes[3].id)
        assertEquals("FINAL", scenes.last().id)
        assertFalse(scenes.last().autoAdvance)
        scenes.forEach { scene ->
            assertTrue("All factIds must exist in catalog for ${scene.id}", scene.factIds.all { it in full.factCatalog })
            assertEquals("No duplicate factIds inside ${scene.id}", scene.factIds.distinct().size, scene.factIds.size)
        }
        val middleFactSets = scenes.drop(1).dropLast(1).map { it.factIds.toSet() }
        assertEquals("No duplicated middle scene fact sets", middleFactSets.size, middleFactSets.distinct().size)

        // Negative gates: omit every conditional scene whose threshold isn't met.
        val degraded = full.copy(
            tracks = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            genres = Metric.complete(listOf(ReplayRow("rock", "Rock", 300_000L, 5))),
            days = Metric.complete(mapOf(LocalDate.of(2026, 12, 25) to 300_000L)),
            hours = Metric.partial(List(24) { if (it == 23) 300_000L else 0L }),
            evolution = Metric.complete(
                listOf(ReplayEvolutionPoint("2026-12", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 25), 300_000L, 5, Coverage.COMPLETE)),
            ),
            discovery = Metric.complete(ReplayDiscoverySummary(emptyList(), 0, 12, Coverage.COMPLETE)),
            comeback = Metric.complete(
                ReplayComebackFact("t1", "Song 1", "Artist 1", null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 1), 59),
            ),
            streak = Metric.complete(ReplayStreakFact(1, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25))),
            source = Metric.unavailable(),
            personalitySignals = full.personalitySignals.take(2),
            hero = ReplayHero(ReplayHeroKind.TIME, "total_ms", "THIS_YEAR:2026", null, null, 300_000L, 0, "metric:total_ms"),
        )
        assertEquals(listOf("INTRO", "TIME", "FINAL"), engine.build(degraded).map { it.id })
    }

    @Test
    fun adaptiveDurationClampsAndRequiresManualAdvanceWhenOver12s() {
        val snapshot = fullEligibleSnapshot()
        val scenes = engine.build(
            snapshot,
            ReplayStoryConfig(
                accessibilityExtraMs = 2_000L,
                estimatedWordCountByKind = mapOf(
                    ReplaySceneKind.TRACK to 40, // 6500 + 28*250 + 2000 = 15500 -> clamp 12000, manual
                    ReplaySceneKind.INTRO to 12, // 3000 + 0 + 2000 = 5000
                ),
            ),
        )
        val intro = scenes.first { it.id == "INTRO" }
        val track = scenes.first { it.id == "TRACK" }
        assertEquals(5_000L, intro.durationMs)
        assertTrue(intro.autoAdvance)
        assertFalse(intro.requiresManualAdvance)

        assertEquals(SceneSpec.MAX_DURATION_MS, track.durationMs)
        assertTrue(track.requiresManualAdvance)
        assertFalse(track.autoAdvance)

        // Determinism check: identical inputs yield identical specs.
        assertEquals(scenes, engine.build(
            snapshot,
            ReplayStoryConfig(
                accessibilityExtraMs = 2_000L,
                estimatedWordCountByKind = mapOf(
                    ReplaySceneKind.TRACK to 40,
                    ReplaySceneKind.INTRO to 12,
                ),
            ),
        ))
    }
}
