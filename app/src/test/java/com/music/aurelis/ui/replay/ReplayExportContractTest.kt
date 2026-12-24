// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.RankedSong
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayExportContractTest {
    private val allPages = ReplayStoryPage.ordered

    private fun song(id: String, title: String = "Track $id", artist: String = "Artist $id") =
        Song(videoId = id, title = title, artist = artist, duration = "3:30", thumbnailUrl = null)

    private fun sampleSummary(vararg ids: String) = ReplaySummary(
        period = ReplayPeriod.THIS_YEAR,
        label = "2026",
        totalMs = 120_000L,
        totalPlays = ids.size,
        songs = ids.mapIndexed { idx, id -> RankedSong(song(id), ms = (500 - idx * 50).toLong(), plays = 5 - idx) },
        artists = emptyList(),
        albums = emptyList(),
        genres = emptyList(),
        hourOfDay = List(24) { 0L },
        busiestDay = null,
        busiestDayMs = 0L,
        distinctSongs = ids.size,
        distinctArtists = 1,
        distinctAlbums = 1,
        since = null,
    )

    @Test
    fun posterDimensionsHeroHoldAndFooterMatchContract() {
        assertEquals(1080, POSTER_W)
        assertEquals(1920, POSTER_H)
        allPages.forEach { page ->
            val hold = page.heroHoldMillis()
            assertTrue("heroHoldMillis must be positive for $page", hold > 0L)
            assertTrue("heroHoldMillis must stay inside duration for $page", hold <= page.storyDurationMillis())
        }
        assertEquals("AURELIS · 2026", replayPosterFooterLabel("2026"))
        assertEquals("AURELIS · ABRIL 2026", replayPosterFooterLabel("  Abril 2026  "))
        assertEquals("AURELIS", replayPosterFooterLabel("   "))
    }

    @Test
    fun exportQualitiesMatch720pAnd1080pBitrateContract() {
        assertEquals(720, ReplayExportQuality.STANDARD_720P.width)
        assertEquals(1280, ReplayExportQuality.STANDARD_720P.height)
        assertEquals(30, ReplayExportQuality.STANDARD_720P.fps)
        assertEquals(3_500_000, ReplayExportQuality.STANDARD_720P.bitRate)

        assertEquals(1080, ReplayExportQuality.HIGH_1080P.width)
        assertEquals(1920, ReplayExportQuality.HIGH_1080P.height)
        assertEquals(30, ReplayExportQuality.HIGH_1080P.fps)
        assertEquals(6_000_000, ReplayExportQuality.HIGH_1080P.bitRate)
    }

    @Test
    fun exportModesProduceSummaryAround15sAndReelAround45s() {
        val summaryPages = selectReplayExportPages(allPages, ReplayExportMode.SUMMARY_15S)
        val summaryDurationMs = replayExportTotalDurationMs(allPages, ReplayExportMode.SUMMARY_15S)
        assertTrue("Summary mode should include at least 2 chapters", summaryPages.size >= 2)
        assertTrue("Summary duration should be ~15s (got $summaryDurationMs)", summaryDurationMs in 12_000L..18_000L)

        val reelPages = selectReplayExportPages(allPages, ReplayExportMode.REEL_45S)
        val reelDurationMs = replayExportTotalDurationMs(allPages, ReplayExportMode.REEL_45S)
        assertEquals(allPages, reelPages)
        assertTrue("Full reel duration should be ~45s (got $reelDurationMs)", reelDurationMs in 40_000L..48_000L)
    }

    @Test
    fun presentationTimestampsAreStrictlyMonotonicAt30Fps() {
        var prevNs = -1L
        var prevUs = -1L
        for (frame in 0 until 450) {
            val ptsNs = replayExportPresentationTimeNs(frame, REPLAY_EXPORT_FPS)
            val ptsUs = replayExportPresentationTimeUs(frame, REPLAY_EXPORT_FPS)
            assertTrue("PTS ns must strictly increase at frame $frame", ptsNs > prevNs)
            assertTrue("PTS us must strictly increase at frame $frame", ptsUs > prevUs)
            prevNs = ptsNs
            prevUs = ptsUs
        }
        assertEquals(1_000_000_000L, replayExportPresentationTimeNs(30, 30))
        assertEquals(1_000_000L, replayExportPresentationTimeUs(30, 30))
    }

    @Test
    fun progressMapsZeroToSeventyRenderAndSeventyToHundredAudio() {
        assertEquals(0, replayRenderProgressPercent(0, 100))
        assertEquals(35, replayRenderProgressPercent(50, 100))
        assertEquals(70, replayRenderProgressPercent(100, 100))
        assertEquals(70, replayRenderProgressPercent(150, 100))

        assertEquals(70, replayAudioProgressPercent(0))
        assertEquals(85, replayAudioProgressPercent(50))
        assertEquals(100, replayAudioProgressPercent(100))
        assertEquals(100, replayAudioProgressPercent(140))
    }

    @Test
    fun silentVideoNoticeAndLocalOrCacheSchemeContract() {
        assertTrue(shouldShowSilentVideoNotice(includeAudioRequested = true, audibleSections = 0))
        assertFalse(shouldShowSilentVideoNotice(includeAudioRequested = false, audibleSections = 0))
        assertFalse(shouldShowSilentVideoNotice(includeAudioRequested = true, audibleSections = 3))

        assertTrue(isAuthorizedLocalExportScheme("file"))
        assertTrue(isAuthorizedLocalExportScheme("content"))
        assertTrue(isAuthorizedLocalExportScheme("aurelis"))
        assertFalse(isAuthorizedLocalExportScheme("https"))
        assertFalse(isAuthorizedLocalExportScheme("http"))
        assertFalse(isAuthorizedLocalExportScheme(null))
    }

    @Test
    fun audioPlanAndVideoAudioHelpersStayAligned() {
        val summary = sampleSummary("s1", "s2", "s3")
        val localLibrary = buildMatchingLocalLibrary(
            summary = summary,
            librarySongs = listOf(song("local_1", title = "Track s1", artist = "Artist s1")),
        )
        assertTrue(localLibrary.containsKey("s1"))

        val cached = mapOf("s2" to "aurelis://replay?key=s2")
        val planned = replaySoundtrack(
            summary = summary,
            pages = allPages,
            library = localLibrary,
            cachedSources = cached,
        )
        assertTrue(planned.isNotEmpty())

        val filled = fillExportAudioGaps(allPages, planned)
        assertEquals(allPages.size, filled.size)

        val segments = replayAudioSegments(allPages, filled)
        assertEquals(allPages.sumOf { it.durationMillis() }, segments.sumOf { it.durationMs })

        val totalAudioFrames = replayExportTotalAudioFrames(allPages)
        val expectedFrames = (allPages.sumOf { it.durationMillis() } * REPLAY_EXPORT_SAMPLE_RATE / 1000L).toInt()
        assertEquals(expectedFrames, totalAudioFrames)

        assertEquals(0f, replayExportFadeIn(0, 38_400), 0.0001f)
        assertEquals(1f, replayExportFadeIn(38_400, 38_400), 0.0001f)
        val srcPos = replayExportSourceFramePosition(
            startUs = 0L,
            targetFrame = 48_000,
            bufferPresentationTimeUs = 0L,
            sourceSampleRate = 44_100,
            targetSampleRate = 48_000,
        )
        assertEquals(44_100.0, srcPos, 0.01)
    }
}
