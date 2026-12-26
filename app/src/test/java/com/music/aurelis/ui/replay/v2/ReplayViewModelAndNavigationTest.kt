// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.navigation

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.navigation.AppRoute
import com.music.aurelis.ui.replay.v2.data.Metric
import com.music.aurelis.ui.replay.v2.data.ReplayDataEngine
import com.music.aurelis.ui.replay.v2.data.ReplayFactCategory
import com.music.aurelis.ui.replay.v2.data.ReplayFactRef
import com.music.aurelis.ui.replay.v2.data.ReplayHero
import com.music.aurelis.ui.replay.v2.data.ReplayHeroKind
import com.music.aurelis.ui.replay.v2.data.ReplayMemoryTrimLevel
import com.music.aurelis.ui.replay.v2.data.ReplayQuery
import com.music.aurelis.ui.replay.v2.data.ReplayRange
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.motion.MonotonicReplaySceneClock
import com.music.aurelis.ui.replay.v2.story.DefaultReplayStoryEngine
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ReplayViewModelAndNavigationTest {

    private val anchor = LocalDate.of(2026, 12, 25)
    private val utc = ZoneOffset.UTC

    private class SpyContinuityStore(
        initial: ReplayContinuityBundle = ReplayContinuityBundle(),
    ) : ReplayContinuityStore {
        private var bundle: ReplayContinuityBundle = initial
        val writeCount = AtomicInteger(0)

        override fun read(): ReplayContinuityBundle = bundle

        override fun write(bundle: ReplayContinuityBundle) {
            writeCount.incrementAndGet()
            this.bundle = bundle
        }

        override fun clear() {
            bundle = ReplayContinuityBundle()
        }
    }

    private class FakeDataEngine(
        private val loader: suspend (ReplayQuery) -> ReplaySnapshot,
    ) : ReplayDataEngine {
        val trimLevels = mutableListOf<ReplayMemoryTrimLevel>()

        override suspend fun load(query: ReplayQuery): ReplaySnapshot = loader(query)

        override fun invalidate() = Unit

        override fun trimMemory(level: ReplayMemoryTrimLevel) {
            trimLevels += level
        }
    }

    private fun sampleSnapshot(
        period: ReplayPeriod,
        signature: String = "sig-${period.name}",
        isEmpty: Boolean = false,
        availableMonths: List<YearMonth> = listOf(YearMonth.of(2025, 1), YearMonth.of(2026, 12)),
        tracks: List<ReplayRow> = listOf(
            ReplayRow("t1", "Song 1", 180_000L, 3, "Artist A", playable = true, song = Song("t1", "Song 1", "Artist A", null)),
            ReplayRow("local:x", "Missing Local", 90_000L, 1, "Artist B", isLocal = true, playable = false, song = null),
        ),
    ): ReplaySnapshot {
        if (isEmpty) {
            return ReplaySnapshot(
                key = period.name,
                range = ReplayRange(anchor, anchor),
                totalMs = Metric.complete(0L),
                plays = Metric.complete(0L),
                tracks = emptyList(),
                artists = emptyList(),
                albums = emptyList(),
                genres = Metric.unavailable(),
                days = Metric.complete(emptyMap()),
                hours = Metric.complete(List(24) { 0L }),
                period = period,
                qualifiedMs = Metric.complete(0L),
                availableMonths = availableMonths,
                signature = signature,
            )
        }
        val catalog = buildMap<String, ReplayFactRef> {
            put("intro:period", ReplayFactRef("intro:period", ReplayFactCategory.SUMMARY, "intro"))
            put("final:summary", ReplayFactRef("final:summary", ReplayFactCategory.SUMMARY, "final"))
            put("metric:total_ms", ReplayFactRef("metric:total_ms", ReplayFactCategory.SUMMARY, "total"))
            tracks.forEach { put("track:${it.id}", ReplayFactRef("track:${it.id}", ReplayFactCategory.TRACK, it.title)) }
        }
        return ReplaySnapshot(
            key = "${period.name}:$anchor",
            range = ReplayRange(anchor.minusDays(7), anchor),
            totalMs = Metric.complete(270_000L),
            plays = Metric.complete(4L),
            tracks = tracks,
            artists = emptyList(),
            albums = emptyList(),
            genres = Metric.unavailable(),
            days = Metric.complete(mapOf(anchor to 270_000L)),
            hours = Metric.complete(List(24) { if (it == 19) 270_000L else 0L }),
            period = period,
            qualifiedMs = Metric.complete(270_000L),
            hero = tracks.firstOrNull()?.let {
                ReplayHero(ReplayHeroKind.TRACK, it.id, it.title, it.subtitle, null, it.ms, it.plays, "track:${it.id}")
            } ?: ReplayHero(ReplayHeroKind.TIME, "total_ms", period.name, null, null, 270_000L, 0, "metric:total_ms"),
            availableMonths = availableMonths,
            factCatalog = catalog,
            signature = signature,
        )
    }

    @Test
    fun firstVisitDefaultsToThisYearAndFallsBackToAllTimeOnlyOnce() = runTest {
        val loadedPeriods = mutableListOf<ReplayPeriod>()
        val engine = FakeDataEngine { query ->
            loadedPeriods += query.period
            if (query.period == ReplayPeriod.THIS_YEAR) {
                sampleSnapshot(query.period, isEmpty = true, availableMonths = listOf(YearMonth.of(2025, 5)))
            } else {
                sampleSnapshot(query.period, isEmpty = false, availableMonths = listOf(YearMonth.of(2025, 5)))
            }
        }
        val controller = ReplayController(
            scope = this,
            dataEngine = engine,
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = MonotonicReplaySceneClock(),
            continuityStore = SpyContinuityStore(),
            todayProvider = { anchor },
            zoneProvider = { utc },
        )

        controller.handleIntent(ReplayIntent.Enter)
        advanceUntilIdle()
        assertEquals(listOf(ReplayPeriod.THIS_YEAR, ReplayPeriod.ALL_TIME), loadedPeriods)
        assertEquals(ReplayPeriod.ALL_TIME, controller.state.value.selectedPeriod)
        assertFalse(controller.state.value.empty)

        // Explicit SelectPeriod(THIS_YEAR) must NEVER auto-fallback to ALL_TIME.
        loadedPeriods.clear()
        controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.THIS_YEAR))
        advanceUntilIdle()
        assertEquals(listOf(ReplayPeriod.THIS_YEAR), loadedPeriods)
        assertEquals(ReplayPeriod.THIS_YEAR, controller.state.value.selectedPeriod)
        assertTrue(controller.state.value.empty)
    }

    @Test
    fun rapidSelectPeriodCancelsSlowLoadAndNeverAppliesStaleResult() = runTest {
        val slowGate = CompletableDeferred<Unit>()
        val engine = FakeDataEngine { query ->
            if (query.period == ReplayPeriod.THIS_YEAR) {
                slowGate.await()
            }
            sampleSnapshot(query.period)
        }
        val controller = ReplayController(
            scope = this,
            dataEngine = engine,
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = MonotonicReplaySceneClock(),
            continuityStore = SpyContinuityStore(),
            todayProvider = { anchor },
            zoneProvider = { utc },
        )

        controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.THIS_YEAR))
        controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.TODAY))
        advanceUntilIdle()
        slowGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(ReplayPeriod.TODAY, controller.state.value.selectedPeriod)
        assertEquals(ReplayPeriod.TODAY, controller.state.value.snapshot?.period)
        assertFalse(controller.state.value.loading)
    }

    @Test
    fun zeroContinuityWritesPerFrameAndIndependentPerPeriodPointersAndBackHierarchy() = runTest {
        val store = SpyContinuityStore()
        val clock = MonotonicReplaySceneClock()
        val engine = FakeDataEngine { query -> sampleSnapshot(query.period) }
        val controller = ReplayController(
            scope = this,
            dataEngine = engine,
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = clock,
            continuityStore = store,
            todayProvider = { anchor },
            zoneProvider = { utc },
        )
        val effects = mutableListOf<ReplayEffect>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { controller.effects.toList(effects) }

        assertEquals(AppRoute.Replay, ReplayNavigation.ROUTE)
        controller.handleIntent(ReplayIntent.Enter)
        advanceUntilIdle()
        assertEquals("INTRO", controller.state.value.sceneId)

        // Advance clock 240 frames (simulating 2 seconds @ 120Hz) -> ZERO continuity writes.
        val writesBeforeFrames = store.writeCount.get()
        var nanos = 1_000_000_000L
        repeat(240) {
            clock.onFrame(nanos)
            nanos += 8_333_333L
        }
        assertEquals(writesBeforeFrames, store.writeCount.get())

        // Semantic step advances scene and persists pointer.
        controller.handleIntent(ReplayIntent.Next)
        assertEquals("TRACK", controller.state.value.sceneId)
        assertTrue(store.writeCount.get() > writesBeforeFrames)

        // Step to FINAL and press Next again -> stays on FINAL, never exits.
        repeat(10) { controller.handleIntent(ReplayIntent.Next) }
        assertEquals("FINAL", controller.state.value.sceneId)
        controller.handleIntent(ReplayIntent.Next)
        assertEquals("FINAL", controller.state.value.sceneId)
        assertTrue(effects.none { it is ReplayEffect.NavigateBack })

        // Dashboard + Export Preview back stack returns to exact origin surface.
        controller.handleIntent(ReplayIntent.OpenDashboard)
        assertEquals(ReplaySurface.DASHBOARD, controller.state.value.surface)
        controller.handleIntent(ReplayIntent.Export)
        assertEquals(ReplayModal.EXPORT_PREVIEW, controller.state.value.modal)
        controller.handleIntent(ReplayIntent.BackPressed)
        assertEquals(ReplayModal.NONE, controller.state.value.modal)
        assertEquals(ReplaySurface.DASHBOARD, controller.state.value.surface)
        controller.handleIntent(ReplayIntent.BackPressed)
        assertEquals(ReplaySurface.STORIES, controller.state.value.surface)
        assertEquals("FINAL", controller.state.value.sceneId)

        // Switching period saves independent pointer per period.
        controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.TODAY))
        advanceUntilIdle()
        assertEquals("INTRO", controller.state.value.sceneId)
        controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.THIS_YEAR))
        advanceUntilIdle()
        assertEquals("FINAL", controller.state.value.sceneId)

        // Explicit playback starts the selected period from INTRO, without changing the period.
        controller.handleIntent(ReplayIntent.OpenDashboard)
        controller.handleIntent(ReplayIntent.StartStory)
        assertEquals(ReplaySurface.STORIES, controller.state.value.surface)
        assertEquals(ReplayPeriod.THIS_YEAR, controller.state.value.selectedPeriod)
        assertEquals("INTRO", controller.state.value.sceneId)
        assertEquals(0L, clock.elapsedUs)
        assertFalse(clock.isPaused)

        // Back from STORIES emits NavigateBack and trims memory.
        controller.handleIntent(ReplayIntent.BackPressed)
        advanceUntilIdle()
        assertTrue(effects.any { it is ReplayEffect.NavigateBack })
        assertTrue(ReplayMemoryTrimLevel.MODERATE in engine.trimLevels)
        collector.cancel()
    }

    @Test
    fun corruptedContinuityJsonAndMissingSceneRemapSafely() {
        val decoded = ReplayContinuityBundle.decodeOrEmpty("{corrupt json!!!")
        assertNull(decoded.lastPeriod)
        assertTrue(decoded.pointers.isEmpty())

        val scenes = listOf(
            SceneSpec("INTRO", listOf("intro:period"), 3_000L, ReplaySceneKind.INTRO),
            SceneSpec("TIME", listOf("metric:total_ms"), 5_000L, ReplaySceneKind.TIME),
            SceneSpec("FINAL", listOf("final:summary"), 8_000L, ReplaySceneKind.FINAL, autoAdvance = false),
        )
        // Matched scene with oversized elapsedMs clamps cleanly.
        val clamped = resolveRestoredScene(
            ReplayContinuityPointer("THIS_YEAR", "TIME", 99_999L, "old-sig", paused = true),
            scenes,
            currentSignature = "new-sig",
        )
        assertEquals("TIME", clamped?.sceneId)
        assertEquals(5_000L, clamped?.elapsedMs)
        assertEquals(true, clamped?.paused)
        assertEquals(true, clamped?.wasRemapped)

        // Disappeared scene ARTIST advances to next valid editorial scene (FINAL, ordinal > ARTIST).
        val remapped = resolveRestoredScene(
            ReplayContinuityPointer("THIS_YEAR", "ARTIST", 2_000L, "old-sig", paused = false),
            scenes,
            currentSignature = "new-sig",
        )
        assertEquals("FINAL", remapped?.sceneId)
        assertEquals(0L, remapped?.elapsedMs)
        assertEquals(true, remapped?.wasRemapped)
    }

    @Test
    fun playTopAndSavePlaylistFilterPlayableOnlyAndNeverAutoplay() = runTest {
        val effects = mutableListOf<ReplayEffect>()
        val engine = FakeDataEngine { query -> sampleSnapshot(query.period) }
        val controller = ReplayController(
            scope = this,
            dataEngine = engine,
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = MonotonicReplaySceneClock(),
            continuityStore = SpyContinuityStore(),
            todayProvider = { anchor },
            zoneProvider = { utc },
        )
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { controller.effects.toList(effects) }

        controller.handleIntent(ReplayIntent.Enter)
        advanceUntilIdle()
        assertTrue("Entering Replay must never autoplay", effects.isEmpty())

        controller.handleIntent(ReplayIntent.PlayTop)
        controller.handleIntent(ReplayIntent.SavePlaylist)
        advanceUntilIdle()

        val playEffect = effects.filterIsInstance<ReplayEffect.PlayTracks>().single()
        assertEquals(listOf("t1"), playEffect.songs.map { it.videoId })
        val saveEffect = effects.filterIsInstance<ReplayEffect.SavePlaylistRequested>().single()
        assertEquals(listOf("t1"), saveEffect.songs.map { it.videoId })

        // Unresolved-local-only snapshot rejects PlayTop / SavePlaylist cleanly.
        val unplayableController = ReplayController(
            scope = this,
            dataEngine = FakeDataEngine { q ->
                sampleSnapshot(
                    q.period,
                    tracks = listOf(ReplayRow("local:x", "Missing", 60_000L, 1, isLocal = true, playable = false, song = null)),
                )
            },
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = MonotonicReplaySceneClock(),
            continuityStore = SpyContinuityStore(),
            todayProvider = { anchor },
            zoneProvider = { utc },
        )
        val rejectedEffects = mutableListOf<ReplayEffect>()
        val rejectedCollector = launch(UnconfinedTestDispatcher(testScheduler)) { unplayableController.effects.toList(rejectedEffects) }
        unplayableController.handleIntent(ReplayIntent.Enter)
        advanceUntilIdle()
        unplayableController.handleIntent(ReplayIntent.PlayTop)
        advanceUntilIdle()
        assertEquals(
            ReplayEffect.ActionRejected(ReplayActionErrorReason.NO_PLAYABLE_TRACKS),
            rejectedEffects.single(),
        )

        collector.cancel()
        rejectedCollector.cancel()
    }

    @Test
    fun retryRecoversAndBackgroundOrClearedTrimsMemory() = runTest {
        var shouldFail = true
        val engine = FakeDataEngine { query ->
            if (shouldFail) throw IllegalStateException("IO failure")
            sampleSnapshot(query.period)
        }
        val store = SpyContinuityStore()
        val clock = MonotonicReplaySceneClock()
        val controller = ReplayController(
            scope = this,
            dataEngine = engine,
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = clock,
            continuityStore = store,
            todayProvider = { anchor },
            zoneProvider = { utc },
        )

        controller.handleIntent(ReplayIntent.Enter)
        advanceUntilIdle()
        assertTrue(controller.state.value.error is ReplayError.DataLoadFailed)

        shouldFail = false
        controller.handleIntent(ReplayIntent.Retry)
        advanceUntilIdle()
        assertNull(controller.state.value.error)
        assertFalse(controller.state.value.loading)

        controller.handleIntent(ReplayIntent.OnAppBackgrounded)
        assertTrue(controller.state.value.paused)
        assertTrue(clock.isPaused)
        assertTrue(ReplayMemoryTrimLevel.MODERATE in engine.trimLevels)

        controller.releaseOnCleared()
        assertTrue(ReplayMemoryTrimLevel.COMPLETE in engine.trimLevels)
    }
}
