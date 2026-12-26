// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.DayStats
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.NameEntry
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.StoredBucket
import com.music.aurelis.data.stats.TrackEntry
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.replay.v2.data.DefaultReplayDataEngine
import com.music.aurelis.ui.replay.v2.data.DefaultReplayFactsRepository
import com.music.aurelis.ui.replay.v2.data.ListeningStatsBucketSource
import com.music.aurelis.ui.replay.v2.data.NoOpLocalTrackResolver
import com.music.aurelis.ui.replay.v2.data.ReplayArtistMetadataProvider
import com.music.aurelis.ui.replay.v2.data.ReplayBucketSource
import com.music.aurelis.ui.replay.v2.data.ReplayDataEngine
import com.music.aurelis.ui.replay.v2.data.ReplayMemoryTrimLevel
import com.music.aurelis.ui.replay.v2.data.ReplayPeriodSpec
import com.music.aurelis.ui.replay.v2.data.ReplayQuery
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.data.ReplayStoreRevision
import com.music.aurelis.ui.replay.v2.data.buildExtendedM3uContent
import com.music.aurelis.ui.replay.v2.data.partitionReplayPlaylistTracks
import com.music.aurelis.ui.replay.v2.design.ArtworkPaletteResolver
import com.music.aurelis.ui.replay.v2.design.PaletteSwatchSample
import com.music.aurelis.ui.replay.v2.design.ReplayContrast
import com.music.aurelis.ui.replay.v2.design.ReplayDefaultPalettes
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.export.ReplayExportManifest
import com.music.aurelis.ui.replay.v2.export.ReplayExportStore
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAIIntegration
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAiRuntimeProbe
import com.music.aurelis.ui.replay.v2.motion.MonotonicReplaySceneClock
import com.music.aurelis.ui.replay.v2.motion.ReplayDeviceCapabilities
import com.music.aurelis.ui.replay.v2.motion.ReplayHapticPriority
import com.music.aurelis.ui.replay.v2.motion.ReplayHapticsCoalescer
import com.music.aurelis.ui.replay.v2.motion.ReplayMotionProfile
import com.music.aurelis.ui.replay.v2.motion.ReplayProfileHysteresis
import com.music.aurelis.ui.replay.v2.motion.ReplayThermalLevel
import com.music.aurelis.ui.replay.v2.motion.resolveMotionProfile
import com.music.aurelis.ui.replay.v2.navigation.ReplayContinuityBundle
import com.music.aurelis.ui.replay.v2.navigation.ReplayContinuityStore
import com.music.aurelis.ui.replay.v2.navigation.ReplayController
import com.music.aurelis.ui.replay.v2.navigation.ReplayError
import com.music.aurelis.ui.replay.v2.navigation.ReplayIntent
import com.music.aurelis.ui.replay.v2.navigation.ReplayModal
import com.music.aurelis.ui.replay.v2.navigation.ReplaySurface
import com.music.aurelis.ui.replay.v2.render.ReplayExportAspect
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import com.music.aurelis.ui.replay.v2.render.ReplayExportTimeline
import com.music.aurelis.ui.replay.v2.render.ReplayRenderCopy
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlanBuilder
import com.music.aurelis.ui.replay.v2.story.DefaultReplayStoryEngine
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ReplayAcceptanceAndRegressionTest {

    private val utc = ZoneOffset.UTC
    private val anchorDate = LocalDate.of(2026, 12, 26)

    private fun epochUtc(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute, 0).toInstant(utc).toEpochMilli()

    private val emptyMetadata = object : ReplayArtistMetadataProvider {
        override val revision: Int = 1
        override val genresEnabled: Boolean = false
        override fun genresFor(artist: String): List<String> = emptyList()
        override fun imageFor(artist: String): String? = null
        override fun browseIdFor(artist: String): String? = null
    }

    private class MemoryContinuityStore : ReplayContinuityStore {
        private var bundle = ReplayContinuityBundle()
        val writes = AtomicInteger(0)

        override fun read(): ReplayContinuityBundle = bundle

        override fun write(bundle: ReplayContinuityBundle) {
            writes.incrementAndGet()
            this.bundle = bundle
        }

        override fun clear() {
            bundle = ReplayContinuityBundle()
        }
    }

    private class RecordingBucketSource(
        private val buckets: Map<YearMonth, StoredBucket>,
    ) : ReplayBucketSource {
        val streamCalls = AtomicInteger(0)
        val monthsStreamed = AtomicInteger(0)

        override suspend fun readRevision(): ReplayStoreRevision = ReplayStoreRevision(
            generation = 1L,
            version = 1L,
            availableMonths = buckets.keys.sorted(),
            hasUnpersisted = false,
        )

        override suspend fun streamBuckets(
            months: Set<YearMonth>?,
            consumer: (YearMonth, StoredBucket) -> Unit,
        ): ReplayStoreRevision {
            streamCalls.incrementAndGet()
            val selected = if (months == null) buckets.keys.sorted() else buckets.keys.filter { it in months }.sorted()
            selected.forEach { ym ->
                buckets[ym]?.let {
                    monthsStreamed.incrementAndGet()
                    consumer(ym, it)
                }
            }
            return readRevision()
        }
    }

    private class SpyDataEngine(
        private val delegate: ReplayDataEngine,
    ) : ReplayDataEngine {
        val trimLevels = mutableListOf<ReplayMemoryTrimLevel>()
        val loadCount = AtomicInteger(0)

        override suspend fun load(query: ReplayQuery): ReplaySnapshot {
            loadCount.incrementAndGet()
            return delegate.load(query)
        }

        override fun invalidate() = delegate.invalidate()

        override fun trimMemory(level: ReplayMemoryTrimLevel) {
            trimLevels += level
            delegate.trimMemory(level)
        }
    }

    @After
    fun tearDown() {
        ListeningStats.resetForTest()
        ArtworkPaletteResolver.clearCache()
    }

    @Test
    fun allFivePeriodsLoadEndToEndThroughDataStoryAndController() = runTest {
        val dir = Files.createTempDirectory("aurelis-p7-five-periods").toFile()
        try {
            val anchorMs = epochUtc(2026, 12, 26, 20, 0)
            ListeningStats.initForTest(dir = dir, clock = { anchorMs }, zone = { utc })

            // Today (Dec 26)
            ListeningStats.record(Song("t_today", "Dawn Echo", "Artist One", null), 240_000L, true, epochUtc(2026, 12, 26, 19, 30))
            // Earlier this week (Dec 22)
            ListeningStats.record(Song("t_week", "Signal Drift", "Artist One", null), 180_000L, true, epochUtc(2026, 12, 22, 18, 0))
            // Earlier this month (Dec 05)
            ListeningStats.record(Song("t_month", "Quiet Room", "Artist Two", null), 300_000L, true, epochUtc(2026, 12, 5, 14, 0))
            // Earlier this year (Aug 10)
            ListeningStats.record(Song("t_year", "Summer Pulse", "Artist Three", null), 420_000L, true, epochUtc(2026, 8, 10, 21, 0))
            // Prior year (May 02, 2025)
            ListeningStats.record(Song("t_old", "Archive Tape", "Artist One", null), 600_000L, true, epochUtc(2025, 5, 2, 12, 0))
            ListeningStats.flushAndAwaitForTest()
            val persistedBuckets = ListeningStats.exportAll().associateBy { YearMonth.parse(it.month) }

            val dataEngine = DefaultReplayDataEngine(
                repository = DefaultReplayFactsRepository(
                    bucketSource = RecordingBucketSource(persistedBuckets),
                    artistMetadata = emptyMetadata,
                    localTrackResolver = NoOpLocalTrackResolver,
                ),
            )
            val controller = ReplayController(
                scope = this,
                dataEngine = dataEngine,
                storyEngine = DefaultReplayStoryEngine(),
                sceneClock = MonotonicReplaySceneClock(),
                continuityStore = MemoryContinuityStore(),
                todayProvider = { anchorDate },
                zoneProvider = { utc },
            )

            val expectedTotals = mapOf(
                ReplayPeriod.TODAY to 240_000L,
                ReplayPeriod.THIS_WEEK to 420_000L,
                ReplayPeriod.THIS_MONTH to 720_000L,
                ReplayPeriod.THIS_YEAR to 1_140_000L,
                ReplayPeriod.ALL_TIME to 1_740_000L,
            )

            for (period in ReplayPeriodSpec.ALL_PERIODS) {
                controller.handleIntent(ReplayIntent.SelectPeriod(period))
                advanceUntilIdle()
                val state = controller.state.value
                assertEquals(period, state.selectedPeriod)
                assertFalse("Expected non-empty snapshot for $period", state.empty)
                assertNull(state.error)
                val snap = requireNotNull(state.snapshot)
                assertEquals(expectedTotals[period], snap.totalMs.value)
                assertTrue("Expected story scenes for $period", state.scenes.isNotEmpty())
                assertEquals(ReplaySceneKind.INTRO, state.scenes.first().kind)
                assertEquals(ReplaySceneKind.FINAL, state.scenes.last().kind)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun recordedOnlyVsEmptyAndErrorRetryWorkDeterministically() = runTest {
        val dir = Files.createTempDirectory("aurelis-p7-recorded-only").toFile()
        try {
            val anchorMs = epochUtc(2026, 12, 26, 12, 0)
            ListeningStats.initForTest(dir = dir, clock = { anchorMs }, zone = { utc })

            // Short skip: plays == 0, recordedMs == 15_000L
            ListeningStats.record(Song("skip_1", "Brief Listen", "Artist S", null), 15_000L, false, epochUtc(2026, 12, 26, 11, 50))
            ListeningStats.flushAndAwaitForTest()
            val persistedBuckets = ListeningStats.exportAll().associateBy { YearMonth.parse(it.month) }

            val realEngine = DefaultReplayDataEngine(
                repository = DefaultReplayFactsRepository(
                    bucketSource = RecordingBucketSource(persistedBuckets),
                    artistMetadata = emptyMetadata,
                    localTrackResolver = NoOpLocalTrackResolver,
                ),
            )
            var failNext = true
            val flakyEngine = object : ReplayDataEngine {
                override suspend fun load(query: ReplayQuery): ReplaySnapshot {
                    if (failNext) {
                        failNext = false
                        throw IOException("temporary read failure")
                    }
                    return realEngine.load(query)
                }

                override fun invalidate() = realEngine.invalidate()
                override fun trimMemory(level: ReplayMemoryTrimLevel) = realEngine.trimMemory(level)
            }

            val controller = ReplayController(
                scope = this,
                dataEngine = flakyEngine,
                storyEngine = DefaultReplayStoryEngine(),
                sceneClock = MonotonicReplaySceneClock(),
                continuityStore = MemoryContinuityStore(),
                todayProvider = { anchorDate },
                zoneProvider = { utc },
            )

            controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.TODAY))
            advanceUntilIdle()
            assertTrue(controller.state.value.error is ReplayError.DataLoadFailed)

            controller.handleIntent(ReplayIntent.Retry)
            advanceUntilIdle()
            val retryState = controller.state.value
            assertNull(retryState.error)
            val snap = requireNotNull(retryState.snapshot)
            assertEquals(15_000L, snap.totalMs.value)
            assertEquals(0L, snap.qualifiedMs.value)
            assertEquals(0L, snap.plays.value)
            assertFalse(snap.isEmpty)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mixedPlaylistPreservesAllProvenanceTracksWithZeroSilentDrops() {
        val streamSong = Song("yt_101", "Stream Track", "Artist S", null)
        val localSong = Song("local:42", "Device Track", "Artist L", null, localUri = "content://media/external/audio/media/42")

        val snap = ReplaySnapshot(
            key = "ALL_TIME",
            range = com.music.aurelis.ui.replay.v2.data.ReplayRange(LocalDate.of(2025, 1, 1), anchorDate),
            totalMs = com.music.aurelis.ui.replay.v2.data.Metric.complete(540_000L),
            plays = com.music.aurelis.ui.replay.v2.data.Metric.complete(6L),
            tracks = listOf(
                ReplayRow("yt_101", "Stream Track", 200_000L, 2, "Artist S", isLocal = false, playable = true, song = streamSong),
                ReplayRow("local:42", "Device Track", 200_000L, 2, "Artist L", isLocal = true, playable = true, song = localSong),
                ReplayRow("local:missing", "Unresolved Local", 140_000L, 2, "Artist U", isLocal = true, playable = false, song = null),
            ),
            artists = emptyList(),
            albums = emptyList(),
            genres = com.music.aurelis.ui.replay.v2.data.Metric.unavailable(),
            days = com.music.aurelis.ui.replay.v2.data.Metric.unavailable(),
            hours = com.music.aurelis.ui.replay.v2.data.Metric.unavailable(),
            period = ReplayPeriod.ALL_TIME,
            qualifiedMs = com.music.aurelis.ui.replay.v2.data.Metric.complete(540_000L),
            signature = "mixed-sig",
        )

        val partition = partitionReplayPlaylistTracks(snap)
        assertTrue(partition.isMixed)
        assertTrue(partition.hasAnySaveable)
        assertEquals(listOf(streamSong), partition.streamingSongs)
        assertEquals(listOf(localSong), partition.localSongs)
        assertEquals(1, partition.unresolvedLocalCount)
        assertEquals(2, partition.totalPlayableCount)

        val m3u = buildExtendedM3uContent(partition.localSongs)
        assertTrue(m3u.startsWith("#EXTM3U"))
        assertTrue(m3u.contains("content://media/external/audio/media/42"))
        assertFalse(m3u.contains("Unresolved Local"))
    }

    @Test
    fun accessibilityContrastFontScaleAndMinTouchTargetsMeetContract() {
        val palettes = listOf(
            ReplayDefaultPalettes.neutral(amoled = false),
            ReplayDefaultPalettes.neutral(amoled = true),
            ArtworkPaletteResolver.resolvePaletteFromSwatches(
                listOf(
                    PaletteSwatchSample(0xFF141824.toInt(), population = 900),
                    PaletteSwatchSample(0xFFE07A5F.toInt(), population = 100),
                ),
                amoled = false,
            ),
        )
        palettes.forEach { p ->
            assertTrue(ReplayContrast.contrastRatio(p.primaryInk, p.background) >= ReplayContrast.MIN_NORMAL_TEXT)
            assertTrue(ReplayContrast.contrastRatio(p.secondaryInk, p.background) >= ReplayContrast.MIN_NORMAL_TEXT)
            assertTrue(ReplayContrast.contrastRatio(p.accentInk, p.accent) >= ReplayContrast.MIN_NORMAL_TEXT)
            assertTrue(ReplayContrast.contrastRatio(p.chartAccent, p.surface) >= ReplayContrast.MIN_LARGE_TEXT_OR_ICON)
        }

        val largeScaleSize = ReplayTypographyTokens.heroFigureSize(textLength = 12, fontScale = 2.0f).value
        assertTrue(largeScaleSize >= 44f)
        assertTrue(ReplayLayoutTokens.MinTouchTarget.value >= 48f)
    }

    @Test
    fun performanceMatrixHysteresisAndHapticsCoalescingHold() {
        fun caps(
            api: Int = 35,
            ramMb: Long = 8_192L,
            hz: Float = 120f,
            lowRam: Boolean = false,
            powerSave: Boolean = false,
            thermal: ReplayThermalLevel = ReplayThermalLevel.NONE,
            is32Bit: Boolean = false,
            animScale: Float = 1f,
            userReduced: Boolean = false,
        ) = ReplayDeviceCapabilities(
            apiLevel = api,
            totalRamMb = ramMb,
            refreshRateHz = hz,
            isLowRam = lowRam,
            isPowerSave = powerSave,
            thermalLevel = thermal,
            is32Bit = is32Bit,
            animatorDurationScale = animScale,
            userReducedMotion = userReduced,
        )

        assertEquals(ReplayMotionProfile.ULTRA, resolveMotionProfile(caps()))
        assertEquals(ReplayMotionProfile.BALANCED, resolveMotionProfile(caps(api = 31, hz = 60f)))
        assertEquals(ReplayMotionProfile.BALANCED, resolveMotionProfile(caps(ramMb = 4_096L, is32Bit = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(ramMb = 3_072L, is32Bit = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(lowRam = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(powerSave = true)))
        assertEquals(ReplayMotionProfile.LITE, resolveMotionProfile(caps(thermal = ReplayThermalLevel.MODERATE)))
        assertTrue(caps(animScale = 0f).effectiveReducedMotion)

        val hysteresis = ReplayProfileHysteresis(ReplayMotionProfile.ULTRA)
        assertEquals(ReplayMotionProfile.LITE, hysteresis.update(ReplayMotionProfile.LITE, nowMs = 1_000L))
        assertEquals(ReplayMotionProfile.LITE, hysteresis.update(ReplayMotionProfile.ULTRA, nowMs = 20_000L))
        assertEquals(ReplayMotionProfile.ULTRA, hysteresis.update(ReplayMotionProfile.ULTRA, nowMs = 50_000L))

        val coalescer = ReplayHapticsCoalescer(minIntervalMs = 80L)
        coalescer.enqueue(ReplayHapticPriority.TICK, Haptic.Tick)
        coalescer.enqueue(ReplayHapticPriority.IMPACT, Haptic.Slam)
        assertEquals(Haptic.Slam, coalescer.flushFrame(1_000L))
        coalescer.enqueue(ReplayHapticPriority.TAP, Haptic.Tap)
        assertNull(coalescer.flushFrame(1_050L))
        coalescer.enqueue(ReplayHapticPriority.TAP, Haptic.Tap)
        assertEquals(Haptic.Tap, coalescer.flushFrame(1_100L))
    }

    @Test
    fun tenOpenNavigateBackgroundExitCyclesPreserveContinuityAndTrimCaches() = runTest {
        val buckets = (1..6).associate { month ->
            val ym = YearMonth.of(2026, month)
            val dayKey = "%04d-%02d-15".format(java.util.Locale.ROOT, ym.year, ym.monthValue)
            ym to StoredBucket(
                month = ym.toString(),
                tracks = listOf(TrackEntry("t_$month", "Track $month", "Artist $month", ms = 180_000L, plays = 2, days = mutableMapOf(dayKey to DayStats(180_000L, 2)))),
                artists = listOf(NameEntry("Artist $month", ms = 180_000L, plays = 2, days = mutableMapOf(dayKey to DayStats(180_000L, 2)))),
                days = mapOf(15 to 180_000L),
            )
        }
        val bucketSource = RecordingBucketSource(buckets)
        val realEngine = DefaultReplayDataEngine(
            repository = DefaultReplayFactsRepository(
                bucketSource = bucketSource,
                artistMetadata = emptyMetadata,
                localTrackResolver = NoOpLocalTrackResolver,
            ),
            maxEntries = 2,
        )
        val spyEngine = SpyDataEngine(realEngine)
        val continuity = MemoryContinuityStore()
        val controller = ReplayController(
            scope = this,
            dataEngine = spyEngine,
            storyEngine = DefaultReplayStoryEngine(),
            sceneClock = MonotonicReplaySceneClock(),
            continuityStore = continuity,
            todayProvider = { LocalDate.of(2026, 6, 20) },
            zoneProvider = { utc },
        )

        repeat(10) { cycle ->
            controller.handleIntent(ReplayIntent.Enter)
            advanceUntilIdle()
            controller.handleIntent(ReplayIntent.SelectPeriod(ReplayPeriod.THIS_MONTH, targetMonth = YearMonth.of(2026, (cycle % 6) + 1)))
            advanceUntilIdle()
            controller.handleIntent(ReplayIntent.OpenDashboard)
            advanceUntilIdle()
            assertEquals(ReplaySurface.DASHBOARD, controller.state.value.surface)
            controller.handleIntent(ReplayIntent.OnAppBackgrounded)
            advanceUntilIdle()
            controller.handleIntent(ReplayIntent.Close)
            advanceUntilIdle()
        }

        assertTrue(continuity.writes.get() >= 10)
        assertTrue(spyEngine.trimLevels.count { it == ReplayMemoryTrimLevel.MODERATE } >= 20)
        assertEquals(ReplayModal.NONE, controller.state.value.modal)
    }

    @Test
    fun readOnlyAuiFallbackOn32BitRejectsFabricatedFactsAndBpms() = runTest {
        val dir = Files.createTempDirectory("aurelis-p7-aui").toFile()
        try {
            val anchorMs = epochUtc(2026, 12, 26, 22, 0)
            ListeningStats.initForTest(dir = dir, clock = { anchorMs }, zone = { utc })
            ListeningStats.record(Song("t1", "Midnight Tape", "Artist A", null), 300_000L, true, epochUtc(2026, 12, 26, 21, 30))

            val engine = DefaultReplayDataEngine(
                repository = DefaultReplayFactsRepository(
                    bucketSource = ListeningStatsBucketSource(),
                    artistMetadata = emptyMetadata,
                    localTrackResolver = NoOpLocalTrackResolver,
                ),
            )
            val snapshot = engine.load(ReplayQuery(ReplayPeriod.TODAY, anchorDate, utc))
            val probe32BitOffline = object : ReplayAiRuntimeProbe {
                override fun readOnlyIsNeuralReady(): Boolean = false
                override fun is64BitSupported(): Boolean = false
            }
            val insight = ReplayAIIntegration(probe32BitOffline).resolve(
                snapshot = snapshot,
                candidateFactIds = listOf("metric:total_ms", "invented:bpm_132", "invented:cloud_claim"),
            )
            assertTrue(insight.isLocalRuleFallback)
            assertFalse(insight.neuralRuntimeActive)
            assertTrue("metric:total_ms" in insight.verifiedFactIds)
            assertFalse("invented:bpm_132" in insight.verifiedFactIds)
            assertFalse("invented:cloud_claim" in insight.verifiedFactIds)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun exportFourFormatsPtsMathFallbackAndManifestRecoveryHold() = runTest {
        val dir = Files.createTempDirectory("aurelis-p7-export").toFile()
        try {
            val anchorMs = epochUtc(2026, 12, 26, 15, 0)
            ListeningStats.initForTest(dir = dir, clock = { anchorMs }, zone = { utc })
            ListeningStats.record(Song("t1", "Orbit", "Artist One", null), 300_000L, true, epochUtc(2026, 12, 26, 14, 30))

            val engine = DefaultReplayDataEngine(
                repository = DefaultReplayFactsRepository(
                    bucketSource = ListeningStatsBucketSource(),
                    artistMetadata = emptyMetadata,
                    localTrackResolver = NoOpLocalTrackResolver,
                ),
            )
            val snapshot = engine.load(ReplayQuery(ReplayPeriod.TODAY, anchorDate, utc))
            val scenes = DefaultReplayStoryEngine().build(snapshot)
            val palette = ReplayDefaultPalettes.neutral(amoled = false)
            val copy = ReplayRenderCopy(
                periodLabel = "Today",
                kickersByKind = ReplaySceneKind.entries.associateWith { it.name },
                totalDurationText = "5 min",
                playsText = "1 play",
                activeDaysText = "1 day",
                finalHeadline = "Your Replay",
                hiddenLabel = "—",
            )

            for (format in ReplayExportFormat.entries) {
                for (aspect in ReplayExportAspect.entries) {
                    val plan = ReplayRenderPlanBuilder.build(
                        planId = "p7_${format}_${aspect}",
                        snapshot = snapshot,
                        availableScenes = scenes,
                        selectedSceneIds = emptyList(),
                        format = format,
                        aspect = aspect,
                        palette = palette,
                        copy = copy,
                    )
                    assertEquals(format, plan.format)
                    assertEquals(aspect, plan.aspect)
                    if (format == ReplayExportFormat.MP4) {
                        val rawManifest = ReplayExportStore.encodeManifest(
                            ReplayExportManifest(
                                requestId = "req_${aspect.name}",
                                plan = plan,
                                status = ReplayExportManifest.STATUS_PROCESSING,
                                progress = 40,
                            ),
                        )
                        val restored = ReplayExportStore.decodeManifestOrNull(rawManifest)
                        assertNotNull(restored)
                        assertEquals(ReplayExportManifest.STATUS_PROCESSING, restored?.status)
                        assertEquals(40, restored?.progress)
                    }
                }
            }

            assertEquals(0L, ReplayExportTimeline.framePresentationTimeUs(0, fps = 30))
            assertEquals(33_333L, ReplayExportTimeline.framePresentationTimeUs(1, fps = 30))
            assertEquals(1_000_000L, ReplayExportTimeline.framePresentationTimeUs(30, fps = 30))
            assertEquals(ReplayExportTimeline.BITRATE_1080P, ReplayExportTimeline.bitrateFor(1080, 1920))
            assertEquals(ReplayExportTimeline.BITRATE_720P, ReplayExportTimeline.bitrateFor(720, 1280))
            assertEquals(ReplayExportTimeline.BITRATE_720P, ReplayExportTimeline.bitrateFor(720, 720))
            assertFalse(ReplayExportStore.hasEnoughStorageBytes(10L, ReplayExportFormat.MP4))
            assertTrue(ReplayExportStore.hasEnoughStorageBytes(ReplayExportStore.MIN_FREE_BYTES_MP4, ReplayExportFormat.MP4))
            assertTrue(ReplayExportStore.hasEnoughStorageBytes(ReplayExportStore.MIN_FREE_BYTES_PNG, ReplayExportFormat.PNG))
        } finally {
            dir.deleteRecursively()
        }
    }
}
