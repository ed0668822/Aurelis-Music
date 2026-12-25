// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import com.music.aurelis.data.stats.AnnualListeningMonth
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth
import java.util.Locale

class ReplayHubLayoutTest {

    private fun stubSummary(
        distinctSongs: Int,
        totalMs: Long,
        period: ReplayPeriod = ReplayPeriod.THIS_MONTH,
    ): ReplaySummary = ReplaySummary(
        period = period,
        label = "Dec 2026",
        totalMs = totalMs,
        totalPlays = distinctSongs,
        songs = emptyList(),
        artists = emptyList(),
        albums = emptyList(),
        genres = emptyList(),
        hourOfDay = List(24) { 0L },
        busiestDay = null,
        busiestDayMs = 0L,
        distinctSongs = distinctSongs,
        distinctArtists = if (distinctSongs > 0) 1 else 0,
        distinctAlbums = if (distinctSongs > 0) 1 else 0,
        since = null,
    )

    @Test
    fun availabilitySeparatesEmptyLowDataAndReady() {
        assertEquals(ReplayHubAvailability.EMPTY, resolveReplayHubAvailability(null))
        assertEquals(ReplayHubAvailability.EMPTY, resolveReplayHubAvailability(stubSummary(0, 0L)))
        assertEquals(ReplayHubAvailability.EMPTY, resolveReplayHubAvailability(stubSummary(3, 0L)))
        assertEquals(ReplayHubAvailability.LOW_DATA, resolveReplayHubAvailability(stubSummary(1, 180_000L)))
        assertEquals(ReplayHubAvailability.LOW_DATA, resolveReplayHubAvailability(stubSummary(9, 1_800_000L)))
        assertEquals(ReplayHubAvailability.READY, resolveReplayHubAvailability(stubSummary(10, 2_400_000L)))
    }

    @Test
    fun headerCollapseProgressClampsSmoothlyOnScroll() {
        assertEquals(0f, computeReplayHeaderCollapseProgress(0, 0, 200f), 0.0001f)
        assertEquals(0.5f, computeReplayHeaderCollapseProgress(0, 100, 200f), 0.0001f)
        assertEquals(1f, computeReplayHeaderCollapseProgress(0, 350, 200f), 0.0001f)
        assertEquals(1f, computeReplayHeaderCollapseProgress(1, 0, 200f), 0.0001f)
        assertEquals(1f, computeReplayHeaderCollapseProgress(3, 45, 200f), 0.0001f)
    }

    @Test
    fun monthlyInteractiveChartBuildsDailyPointsWithRealMinutes() {
        val daily = mapOf(
            "2026-12-02" to 1_200_000L, // 20 min
            "2026-12-05" to 3_600_000L, // 60 min
            "2026-12-06" to 600_000L,   // 10 min
        )
        val points = buildHubInteractiveChartPoints(
            period = ReplayPeriod.THIS_MONTH,
            dailyMs = daily,
            annualMonths = emptyList(),
            targetMonth = YearMonth.of(2026, 12),
            locale = Locale.US,
        )
        assertTrue(points.size >= 7)
        val dec5 = points.first { it.key == "2026-12-05" }
        assertEquals(60L, dec5.minutes)
        assertEquals("5", dec5.axisLabel)
        val dec3 = points.first { it.key == "2026-12-03" }
        assertEquals(0L, dec3.minutes)
    }

    @Test
    fun yearlyInteractiveChartBuildsTwelveMonthsWithExactTotals() {
        val months = listOf(
            AnnualListeningMonth(YearMonth.of(2026, 1), 1_800_000L, null),
            AnnualListeningMonth(YearMonth.of(2026, 12), 5_400_000L, null),
        )
        val points = buildHubInteractiveChartPoints(
            period = ReplayPeriod.THIS_YEAR,
            dailyMs = emptyMap(),
            annualMonths = months,
            targetYear = 2026,
            locale = Locale.US,
        )
        assertEquals(12, points.size)
        assertEquals(30L, points[0].minutes)
        assertEquals(0L, points[5].minutes)
        assertEquals(90L, points[11].minutes)
    }

    @Test
    fun allTimeInteractiveChartAggregatesMultipleYearsOrSingleYearMonths() {
        val multiYear = listOf(
            AnnualListeningMonth(YearMonth.of(2025, 11), 1_200_000L, null),
            AnnualListeningMonth(YearMonth.of(2025, 12), 1_800_000L, null),
            AnnualListeningMonth(YearMonth.of(2026, 1), 3_000_000L, null),
        )
        val yearPoints = buildHubInteractiveChartPoints(
            period = ReplayPeriod.ALL_TIME,
            dailyMs = emptyMap(),
            annualMonths = multiYear,
            locale = Locale.US,
        )
        assertEquals(2, yearPoints.size)
        assertEquals("2025", yearPoints[0].key)
        assertEquals(50L, yearPoints[0].minutes)
        assertEquals("2026", yearPoints[1].key)
        assertEquals(50L, yearPoints[1].minutes)

        val singleYear = listOf(
            AnnualListeningMonth(YearMonth.of(2026, 10), 900_000L, null),
            AnnualListeningMonth(YearMonth.of(2026, 12), 2_100_000L, null),
        )
        val monthPoints = buildHubInteractiveChartPoints(
            period = ReplayPeriod.ALL_TIME,
            dailyMs = emptyMap(),
            annualMonths = singleYear,
            locale = Locale.US,
        )
        assertEquals(2, monthPoints.size)
        assertEquals("2026-10", monthPoints[0].key)
        assertEquals(15L, monthPoints[0].minutes)
        assertEquals(35L, monthPoints[1].minutes)
    }

    @Test
    fun allThreeThemesResolveDistinctSurfaces() {
        val light = replayColorSpecFor(ReplayColorMode.LIGHT)
        val dark = replayColorSpecFor(ReplayColorMode.DARK)
        val amoled = replayColorSpecFor(ReplayColorMode.AMOLED)

        assertEquals(ReplayBrandPalette.OFF_WHITE_ARGB, light.backgroundArgb)
        assertEquals(ReplayBrandPalette.ELEVATED_DARK_ARGB, dark.surfaceContainerArgb)
        assertEquals(ReplayBrandPalette.PURE_BLACK_ARGB, amoled.backgroundArgb)
    }
}
