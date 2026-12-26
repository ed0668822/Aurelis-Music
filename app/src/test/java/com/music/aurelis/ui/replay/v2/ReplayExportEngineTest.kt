// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Metric
import com.music.aurelis.ui.replay.v2.data.ReplayHero
import com.music.aurelis.ui.replay.v2.data.ReplayHeroKind
import com.music.aurelis.ui.replay.v2.data.ReplayRange
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayDefaultPalettes
import com.music.aurelis.ui.replay.v2.render.ReplayExportAspect
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import com.music.aurelis.ui.replay.v2.render.ReplayExportTimeline
import com.music.aurelis.ui.replay.v2.render.ReplayRenderCopy
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlanBuilder
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReplayExportEngineTest {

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
    }
}
