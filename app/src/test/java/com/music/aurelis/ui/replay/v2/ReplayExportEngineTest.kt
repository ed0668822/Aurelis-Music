// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.data.stats.DataCoverage
import com.music.aurelis.data.stats.GenreCoverage
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.Metric
import com.music.aurelis.ui.replay.v2.data.ReplayComebackFact
import com.music.aurelis.ui.replay.v2.data.ReplayDiscoverySummary
import com.music.aurelis.ui.replay.v2.data.ReplayEvolutionPoint
import com.music.aurelis.ui.replay.v2.data.ReplayHero
import com.music.aurelis.ui.replay.v2.data.ReplayHeroKind
import com.music.aurelis.ui.replay.v2.data.ReplayRange
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.data.ReplaySourceSummary
import com.music.aurelis.ui.replay.v2.data.ReplayStreakFact
import com.music.aurelis.ui.replay.v2.design.ReplayDefaultPalettes
import com.music.aurelis.ui.replay.v2.render.ReplayExportAspect
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import com.music.aurelis.ui.replay.v2.render.ReplayExportTimeline
import com.music.aurelis.ui.replay.v2.render.ReplayRenderCopy
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlanBuilder
import com.music.aurelis.ui.replay.v2.render.ReplaySceneAudioClip
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class ReplayExportEngineTest {
    @Test
    fun exportCounterMovesInsideTimeSceneAndLandsOnFrozenLabel() {
        val counter = requireNotNull(ReplayTimeCounter.parse("120 min"))
        val reveal = ReplaySceneKind.TIME.revealAtMs * 1_000L
        assertEquals("0 min", counter.at(reveal))
        assertEquals("105 min", counter.at(reveal + 750_000L))
        assertEquals("120 min", counter.at(reveal + 1_500_000L))
        assertEquals("0 min", counter.at(0L))
        assertNull(ReplayTimeCounter.parse("2 h 15 min"))
        assertNull(ReplayTimeCounter.parse("Private"))
        assertEquals("٥٢ ث", requireNotNull(ReplayTimeCounter.parse("٦٠ ث")).at(reveal + 750_000L))
    }


    private fun sampleSnapshot() = ReplaySnapshot(
        key = "THIS_YEAR:2026",
        range = ReplayRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 25)),
        totalMs = Metric.complete(7_200_000L),
        plays = Metric.complete(42L),
        tracks = listOf(ReplayRow("t1", "Signal Path", 600_000L, 6, "Artist One")),
        artists = listOf(ReplayRow("a1", "Artist One", 1_200_000L, 12)),
        albums = listOf(ReplayRow("alb1", "Orbit Record", 900_000L, 8, "Artist One")),
        genres = Metric.unavailable(),
        days = Metric.complete(mapOf(LocalDate.of(2026, 12, 25) to 7_200_000L)),
        hours = Metric.complete(List(24) { if (it == 21) 7_200_000L else 0L }),
        period = ReplayPeriod.THIS_YEAR,
        qualifiedMs = Metric.complete(7_200_000L),
        hero = ReplayHero(ReplayHeroKind.TRACK, "t1", "Signal Path", "Artist One", null, 600_000L, 6, "track:t1"),
        signature = "abcdef1234567890",
    )

    private fun sampleScenes() = listOf(
        SceneSpec("INTRO", listOf("intro:period"), 3_000L, ReplaySceneKind.INTRO),
        SceneSpec("TRACK", listOf("track:t1"), 5_000L, ReplaySceneKind.TRACK),
        SceneSpec("ARTIST", listOf("artist:a1"), 5_000L, ReplaySceneKind.ARTIST),
        SceneSpec("ALBUM", listOf("album:alb1"), 4_000L, ReplaySceneKind.ALBUM),
        SceneSpec("TIME", listOf("metric:total_ms"), 4_000L, ReplaySceneKind.TIME),
        SceneSpec("HOURS", listOf("metric:hours"), 5_000L, ReplaySceneKind.HOURS),
        SceneSpec("FINAL", listOf("final:summary"), 6_000L, ReplaySceneKind.FINAL, autoAdvance = false),
    )

    private fun sampleCopy() = ReplayRenderCopy(
        periodLabel = "2026",
        kickersByKind = ReplaySceneKind.entries.associateWith { it.name },
        totalDurationText = "2 h",
        playsText = "42 plays",
        activeDaysText = "12 days",
        finalHeadline = "Your story so far",
        hiddenLabel = "—",
    )

    @Test
    fun buildsAllFourFormatAspectCombinationsWithSafeMarginsAndFallback() {
        val snapshot = sampleSnapshot()
        val scenes = sampleScenes()
        val palette = ReplayDefaultPalettes.neutral(amoled = false)
        val copy = sampleCopy()

        for (format in ReplayExportFormat.entries) {
            for (aspect in ReplayExportAspect.entries) {
                val plan = ReplayRenderPlanBuilder.build(
                    planId = "plan_${format}_${aspect}",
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
                assertEquals(0.05f, plan.safeHorizontalFraction, 0.0001f)
                assertEquals(0.08f, plan.safeVerticalFraction, 0.0001f)
                if (format == ReplayExportFormat.PNG) {
                    assertEquals(1, plan.scenes.size)
                } else {
                    assertTrue(plan.scenes.size <= ReplayExportTimeline.MAX_SCENES_FOR_REEL)
                    assertTrue(plan.totalDurationMs in ReplayExportTimeline.MIN_REEL_MS..ReplayExportTimeline.MAX_REEL_MS)
                }
            }
        }

        assertEquals(720, ReplayExportAspect.PORTRAIT_9_16.fallbackWidth)
        assertEquals(1280, ReplayExportAspect.PORTRAIT_9_16.fallbackHeight)
        assertEquals(720, ReplayExportAspect.SQUARE_1_1.fallbackWidth)
        assertEquals(720, ReplayExportAspect.SQUARE_1_1.fallbackHeight)
        assertEquals(ReplayExportTimeline.BITRATE_1080P, ReplayExportTimeline.bitrateFor(1080, 1920))
        assertEquals(ReplayExportTimeline.BITRATE_720P, ReplayExportTimeline.bitrateFor(720, 1280))
    }

    @Test
    fun ptsTimelineIsStrictlyMonotonicAt30FpsAndManifestRoundTrips() {
        var prev = -1L
        repeat(100) { frame ->
            val pts = ReplayExportTimeline.framePresentationTimeUs(frame, fps = 30)
            assertEquals((frame.toLong() * 1_000_000L) / 30L, pts)
            assertTrue(pts > prev)
            prev = pts
        }
        assertEquals(450, ReplayExportTimeline.totalFrameCount(15_000L, fps = 30))
        assertEquals(1_350, ReplayExportTimeline.totalFrameCount(45_000L, fps = 30))

        val plan = ReplayRenderPlanBuilder.build(
            planId = "p1",
            snapshot = sampleSnapshot(),
            availableScenes = sampleScenes(),
            selectedSceneIds = listOf("TRACK"),
            format = ReplayExportFormat.PNG,
            aspect = ReplayExportAspect.SQUARE_1_1,
            palette = ReplayDefaultPalettes.neutral(amoled = true),
            copy = sampleCopy(),
            hideTotals = true,
            hideTopTracks = true,
        )
        assertEquals("—", plan.scenes.single().headline)
        assertNull(plan.scenes.single().artworkUrl)

        val manifest = ReplayExportManifest(
            requestId = "req_1",
            plan = plan,
            status = ReplayExportManifest.STATUS_READY,
            outputFilePath = "/tmp/out.png",
            usedFallback720p = true,
            outputWidth = 720,
            outputHeight = 720,
            createdAtMs = 123L,
        )
        val decoded = ReplayExportStore.decodeManifestOrNull(ReplayExportStore.encodeManifest(manifest))
        assertNotNull(decoded)
        assertEquals(manifest, decoded)
        assertNull(ReplayExportStore.decodeManifestOrNull("{bad json"))
    }

    @Test
    fun storageGuardAndWorkStateMachineCoverAllOutcomes() {
        assertFalse(ReplayExportStore.hasEnoughStorageBytes(ReplayExportStore.MIN_FREE_BYTES_PNG - 1L, ReplayExportFormat.PNG))
        assertTrue(ReplayExportStore.hasEnoughStorageBytes(ReplayExportStore.MIN_FREE_BYTES_PNG, ReplayExportFormat.PNG))
        assertFalse(ReplayExportStore.hasEnoughStorageBytes(ReplayExportStore.MIN_FREE_BYTES_MP4 - 1L, ReplayExportFormat.MP4))
        assertTrue(ReplayExportStore.hasEnoughStorageBytes(ReplayExportStore.MIN_FREE_BYTES_MP4, ReplayExportFormat.MP4))

        val plan = ReplayRenderPlanBuilder.build(
            planId = "p2",
            snapshot = sampleSnapshot(),
            availableScenes = sampleScenes(),
            selectedSceneIds = emptyList(),
            format = ReplayExportFormat.MP4,
            aspect = ReplayExportAspect.PORTRAIT_9_16,
            palette = ReplayDefaultPalettes.neutral(false),
            copy = sampleCopy(),
        )
        val readyManifest = ReplayExportManifest(
            requestId = "r1",
            plan = plan,
            outputFilePath = "/data/output.mp4",
            status = ReplayExportManifest.STATUS_READY,
            usedFallback720p = true,
            outputWidth = 720,
            outputHeight = 1280,
        )

        assertTrue(mapWorkInfoToExportState("r1", "ENQUEUED", null, null, null, null, readyManifest) is ReplayExportState.Queued)
        assertTrue(mapWorkInfoToExportState("r1", "RUNNING", 5, ReplayExportManifest.STATUS_PREPARING, null, null, readyManifest) is ReplayExportState.Preparing)
        assertEquals(
            ReplayExportState.Processing("r1", 64),
            mapWorkInfoToExportState("r1", "RUNNING", 64, ReplayExportManifest.STATUS_PROCESSING, null, null, readyManifest),
        )
        val ready = mapWorkInfoToExportState("r1", "SUCCEEDED", 100, ReplayExportManifest.STATUS_READY, null, null, readyManifest)
        assertTrue(ready is ReplayExportState.Ready)
        assertTrue((ready as ReplayExportState.Ready).usedFallback720p)
        assertTrue(ready.silentAudio)

        val cancelled = mapWorkInfoToExportState("r1", "CANCELLED", null, null, ReplayExportErrorReason.CANCELLED.name, null, readyManifest)
        assertTrue(cancelled is ReplayExportState.Cancelled)

        val quota = mapWorkInfoToExportState("r1", "CANCELLED", null, null, ReplayExportErrorReason.JOB_QUOTA_EXCEEDED.name, "quota", readyManifest)
        assertTrue(quota is ReplayExportState.Failed)
        assertEquals(ReplayExportErrorReason.JOB_QUOTA_EXCEEDED, (quota as ReplayExportState.Failed).reason)

        val audioManifest = readyManifest.copy(includeSceneAudio = true, exportedWithAudio = true)
        val audioReady = mapWorkInfoToExportState("r1", "SUCCEEDED", 100, ReplayExportManifest.STATUS_READY, null, null, audioManifest)
        assertTrue(audioReady is ReplayExportState.Ready)
        assertFalse((audioReady as ReplayExportState.Ready).silentAudio)

        val silentFallbackManifest = readyManifest.copy(includeSceneAudio = true, exportedWithAudio = false)
        val silentReady = mapWorkInfoToExportState("r1", "SUCCEEDED", 100, ReplayExportManifest.STATUS_READY, null, null, silentFallbackManifest)
        assertTrue(silentReady is ReplayExportState.Ready)
        assertTrue((silentReady as ReplayExportState.Ready).silentAudio)

        val wipedCancel = mapWorkInfoToExportState("r1", "CANCELLED", null, null, null, null, null)
        assertTrue(wipedCancel is ReplayExportState.Cancelled)
    }

    @Test
    fun mp4PreservesFullOrderExactTimingsColorsTextsAndAudioClips() {
        val d1 = LocalDate.of(2026, 12, 20)
        val d2 = LocalDate.of(2026, 12, 21)
        val d3 = LocalDate.of(2026, 12, 22)
        val richSnapshot = sampleSnapshot().copy(
            tracks = (1..6).map { i -> ReplayRow("t$i", "Track $i", i * 100_000L, i, "Artist $i", "https://art/t$i.jpg") },
            artists = (1..6).map { i -> ReplayRow("a$i", "Artist $i", i * 200_000L, i * 2, artworkUrl = "https://art/a$i.jpg") },
            albums = (1..4).map { i -> ReplayRow("alb$i", "Album $i", i * 150_000L, i, "Artist $i", "https://art/alb$i.jpg") },
            genres = Metric.complete(
                (1..6).map { i -> ReplayRow("g$i", "Genre $i", (7 - i) * 100_000L, i) },
            ),
            genreCoverage = GenreCoverage(
                classifiedMs = 2_100_000L,
                totalArtistMs = 2_100_000L,
                coverage = DataCoverage.COMPLETE,
            ),
            days = Metric.complete(mapOf(d1 to 1_000_000L, d2 to 2_500_000L, d3 to 500_000L)),
            busiestDay = d2,
            busiestDayMs = 2_500_000L,
            evolution = Metric.complete(
                listOf(
                    ReplayEvolutionPoint("Jan", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), 300_000L, 4, Coverage.COMPLETE),
                    ReplayEvolutionPoint("Jun", LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30), 900_000L, 12, Coverage.COMPLETE),
                ),
            ),
            discovery = Metric.complete(
                ReplayDiscoverySummary(
                    newArtists = listOf(ReplayRow("n1", "New Artist", 120_000L, 2, artworkUrl = "https://art/n1.jpg")),
                    newArtistCount = 1,
                    earlierHistoryMonths = 3,
                    coverage = Coverage.COMPLETE,
                ),
            ),
            comeback = Metric.complete(
                ReplayComebackFact("t2", "Returned Song", "Artist 2", "https://art/cb.jpg", d1, d3, 45),
            ),
            streak = Metric.complete(ReplayStreakFact(days = 3, startDate = d1, endDate = d3)),
            source = Metric.complete(
                ReplaySourceSummary(
                    localMs = 600_000L,
                    localPlays = 5,
                    localTracks = 2,
                    streamingMs = 1_400_000L,
                    streamingPlays = 10,
                    streamingTracks = 4,
                    hasHybridClassification = true,
                ),
            ),
        )
        val fourteenScenes = listOf(
            SceneSpec("INTRO", listOf("intro:period"), 3_000L, ReplaySceneKind.INTRO),
            SceneSpec("TIME", listOf("metric:total_ms"), 5_000L, ReplaySceneKind.TIME),
            SceneSpec("ACTIVITY", listOf("metric:days"), 6_000L, ReplaySceneKind.ACTIVITY),
            SceneSpec("ARTIST", listOf("artist:a1"), 6_500L, ReplaySceneKind.ARTIST),
            SceneSpec("TRACK", listOf("track:t1"), 6_500L, ReplaySceneKind.TRACK),
            SceneSpec("ALBUM", listOf("album:alb1"), 6_000L, ReplaySceneKind.ALBUM),
            SceneSpec("GENRES", listOf("metric:genres"), 6_500L, ReplaySceneKind.GENRES),
            SceneSpec("HOURS", listOf("metric:hours"), 6_000L, ReplaySceneKind.HOURS),
            SceneSpec("EVOLUTION", listOf("metric:evolution"), 6_500L, ReplaySceneKind.EVOLUTION),
            SceneSpec("DISCOVERY", listOf("metric:discovery"), 6_000L, ReplaySceneKind.DISCOVERY),
            SceneSpec("COMEBACK", listOf("metric:comeback"), 6_000L, ReplaySceneKind.COMEBACK),
            SceneSpec("STREAK", listOf("metric:streak"), 5_000L, ReplaySceneKind.STREAK),
            SceneSpec("SOURCE", listOf("metric:source"), 5_000L, ReplaySceneKind.SOURCE),
            SceneSpec("FINAL", listOf("final:summary"), 8_000L, ReplaySceneKind.FINAL, autoAdvance = false),
        )
        val richCopy = sampleCopy().copy(
            kickersByKind = ReplaySceneKind.entries.associateWith { "K_${it.name}" },
            introSubtitle = "Built locally",
            timeHeroText = "120 min",
            timeQualifiedNote = "Qualified: 2 h",
            activeDaysHeroText = "3",
            busiestDayTitle = "Top day",
            busiestDayValue = "Dec 21 · 41 min",
            topArtistDetail = "2 plays · 3 min",
            topTrackDetail = "1 play · 1 min",
            topAlbumDurationText = "2 min",
            peakHourSubtitle = "Peak hour",
            hoursTotalDurationText = "2 h",
            evolutionPeakTitle = "Jun",
            evolutionPeakValue = "15 min",
            discoveryHeroText = "1",
            discoveryText = "1 artist",
            comebackText = "45 days",
            comebackDateRange = "Dec 20 → Dec 22",
            streakHeroText = "3",
            streakText = "3 days",
            streakDateRange = "Dec 20 – Dec 22",
            sourceLocalLabel = "Local",
            sourceLocalValue = "10 min · 30%",
            sourceStreamingLabel = "Streaming",
            sourceStreamingValue = "23 min · 70%",
            sourceHybridNote = "Hybrid note",
            finalTopArtistsHeading = "Top artists",
            finalTopTracksHeading = "Top tracks",
        )
        val clips = fourteenScenes.associate { spec ->
            spec.kind to ReplaySceneAudioClip(
                videoId = "vid_${spec.kind.name}",
                startMs = 20_000L,
                trackDurationMs = 180_000L,
                playbackSpeed = 1.0f,
            )
        }
        val palette = ReplayDefaultPalettes.neutral(amoled = true)
        val plan = ReplayRenderPlanBuilder.build(
            planId = "full_14",
            snapshot = richSnapshot,
            availableScenes = fourteenScenes,
            selectedSceneIds = emptyList(),
            format = ReplayExportFormat.MP4,
            aspect = ReplayExportAspect.PORTRAIT_9_16,
            palette = palette,
            copy = richCopy,
            sceneAudioClips = clips,
            reduceMotion = true,
            reduceDynamicBlur = true,
        )

        assertEquals(fourteenScenes.map { it.id }, plan.scenes.map { it.sceneId })
        assertEquals(fourteenScenes.map { it.durationMs }, plan.scenes.map { it.durationMs })
        assertEquals(fourteenScenes.sumOf { it.durationMs }, plan.totalDurationMs)
        assertTrue(plan.reduceMotion)
        assertTrue(plan.palette.reduceDynamicBlur)
        assertTrue(plan.palette.isAmoled)

        var expectedOffset = 0L
        plan.scenes.forEachIndexed { idx, scene ->
            assertEquals(expectedOffset, scene.startOffsetMs)
            assertEquals("vid_${fourteenScenes[idx].kind.name}", scene.audioClip?.videoId)
            assertEquals(1.0f, scene.audioClip?.playbackSpeed ?: 0f, 0.0001f)
            expectedOffset += scene.durationMs
        }
        assertEquals("K_INTRO", plan.scenes.first { it.sceneId == "INTRO" }.kicker)
        assertEquals("Built locally", plan.scenes.first { it.sceneId == "INTRO" }.subtitle)
        assertEquals(5, plan.scenes.first { it.sceneId == "GENRES" }.bars.size)
        assertEquals(21, plan.scenes.first { it.sceneId == "HOURS" }.peakHourIndex)
        assertEquals(3, plan.scenes.first { it.sceneId == "ACTIVITY" }.dayGridCells.size)
        assertEquals(3, plan.scenes.first { it.sceneId == "STREAK" }.dayGridCells.count { it.highlighted })
        assertEquals("Local", plan.scenes.first { it.sceneId == "SOURCE" }.noteCardTitle)
        assertEquals("Hybrid note", plan.scenes.first { it.sceneId == "SOURCE" }.detail)
        assertEquals(2, plan.scenes.first { it.sceneId == "FINAL" }.summaryColumns.size)
        assertTrue(plan.scenes.first { it.sceneId == "FINAL" }.circularArtwork)
        assertEquals("Returned Song", plan.scenes.first { it.sceneId == "COMEBACK" }.secondaryHeadline)
        assertEquals("https://art/cb.jpg", plan.scenes.first { it.sceneId == "COMEBACK" }.artworkUrl)
    }

    @Test
    fun pngExportSupportsEverySceneAndCleanupRemovesAllTemporaries() {
        val scenes = sampleScenes() + SceneSpec("PERSONALITY", listOf("metric:profile"), 6_000L, ReplaySceneKind.PERSONALITY)
        val palette = ReplayDefaultPalettes.neutral(amoled = false)
        val copy = sampleCopy().copy(
            archetypeText = "Nocturnal Curator",
            personalitySubtitle = "Local rules",
            personalityEvidenceLabel = "Evidence",
            personalityEvidenceValue = "3 signals",
        )
        for (aspect in ReplayExportAspect.entries) {
            for (scene in scenes) {
                val plan = ReplayRenderPlanBuilder.build(
                    planId = "png_${scene.id}_${aspect.name}",
                    snapshot = sampleSnapshot(),
                    availableScenes = scenes,
                    selectedSceneIds = listOf(scene.id),
                    format = ReplayExportFormat.PNG,
                    aspect = aspect,
                    palette = palette,
                    copy = copy,
                )
                assertEquals(1, plan.scenes.size)
                assertEquals(scene.id, plan.scenes.single().sceneId)
                assertEquals(scene.durationMs, plan.totalDurationMs)
            }
        }

        val tempRoot = Files.createTempDirectory("aurelis-export-cleanup").toFile()
        try {
            File(tempRoot, "art").apply { mkdirs() }.let { File(it, "a.png").writeText("art") }
            File(tempRoot, "scenes").apply { mkdirs() }.let { File(it, "scene_0.png").writeText("scene") }
            File(tempRoot, "audio").apply { mkdirs() }.let { File(it, "soundtrack.wav").writeText("wav") }
            File(tempRoot, "output.mp4.tmp").writeText("partial")
            val finalVideo = File(tempRoot, "output.mp4").apply { writeText("ready") }
            val manifest = File(tempRoot, "manifest.json").apply { writeText("{}") }

            ReplayExportStore.cleanTempArtifacts(tempRoot)
            assertFalse(File(tempRoot, "art").exists())
            assertFalse(File(tempRoot, "scenes").exists())
            assertFalse(File(tempRoot, "audio").exists())
            assertFalse(File(tempRoot, "output.mp4.tmp").exists())
            assertTrue(finalVideo.isFile)
            assertTrue(manifest.isFile)

            // Full cancellation cleanup wipes the entire export directory.
            File(tempRoot, "scenes").apply { mkdirs() }.let { File(it, "scene_1.png").writeText("partial") }
            File(tempRoot, "audio").apply { mkdirs() }.let { File(it, "soundtrack.wav").writeText("wav") }
            ReplayExportStore.deleteWorkDirectory(tempRoot)
            assertFalse(tempRoot.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
