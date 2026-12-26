// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.stats

import com.music.aurelis.ui.replay.v2.data.ReplayPeriodSpec
import com.music.aurelis.ui.replay.v2.data.ReplayQuery
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class AnnualListeningDetailsTest {
    @Test
    fun combinesMonthsAndCountsActualDailyRecords() {
        val january = StoredBucket(
            month = "2026-01",
            tracks = listOf(TrackEntry("one", title = "First", ms = 70_000, first = 10L)),
            artists = listOf(
                NameEntry(name = "Returning", ms = 70_000, days = mutableMapOf("2026-01-31" to DayStats(70_000, 1))),
            ),
            days = mapOf(31 to 70_000),
        )
        val february = StoredBucket(
            month = "2026-02",
            tracks = listOf(
                TrackEntry(
                    "two",
                    title = "Repeat",
                    ms = 180_000,
                    days = mutableMapOf("2026-02-01" to DayStats(180_000, 4)),
                ),
            ),
            artists = listOf(
                NameEntry(name = "Returning", ms = 70_000, days = mutableMapOf("2026-02-01" to DayStats(70_000, 1))),
                NameEntry(name = "New", ms = 110_000, days = mutableMapOf("2026-02-02" to DayStats(110_000, 1))),
            ),
            days = mapOf(1 to 70_000, 2 to 110_000),
        )

        val result = requireNotNull(annualListeningDetails(listOf(february, january), setOf("returning")))

        assertEquals(listOf("Returning", "New"), result.months.map { it.topArtist })
        assertEquals("First", result.firstSong)
        assertEquals("Repeat", result.mostRepeatedSong)
        assertEquals(4, result.mostRepeatedCount)
        assertEquals("Returning", result.loyalArtist)
        assertEquals(2, result.loyalArtistDays)
        assertEquals(1, result.discoveredArtists)
        assertEquals(3, result.longestStreak)
        assertNull(result.comeback)
    }

    @Test
    fun leavesUnsupportedHighlightsOutOfLegacyHistory() {
        val result = requireNotNull(
            annualListeningDetails(
                listOf(
                    StoredBucket(
                        month = "2026-01",
                        tracks = listOf(TrackEntry("one", title = "Old track", ms = 45_000, plays = 7)),
                        days = mapOf(10 to 45_000),
                    ),
                ),
                earlierArtists = emptySet(),
            ),
        )

        assertNull(result.firstSong)
        assertNull(result.mostRepeatedSong)
        assertNull(result.loyalArtist)
        assertNull(result.discoveredArtists)
        assertNull(result.comeback)
        assertEquals(1, result.longestStreak)
    }

    @Test
    fun separatesLocalAndStreamingSourcesAndIgnoresSkips() {
        val tracks = listOf(
            TrackEntry(id = "local:101", title = "Local Song", artist = "Indie", ms = 240_000, plays = 2),
            TrackEntry(id = "custom_flag", title = "Device Song", artist = "Indie", ms = 120_000, plays = 1, local = true),
            TrackEntry(id = "yt_abc123", title = "Streamed Hit", artist = "Pop", ms = 300_000, plays = 3),
            TrackEntry(id = "yt_skip", title = "Short Skip", artist = "Pop", ms = 12_000, plays = 0),
        )

        val breakdown = computeSourceBreakdown(tracks)

        assertEquals(360_000L, breakdown.localMs)
        assertEquals(3, breakdown.localPlays)
        assertEquals(2, breakdown.localTracks)
        assertEquals(300_000L, breakdown.streamingMs)
        assertEquals(3, breakdown.streamingPlays)
        assertEquals(1, breakdown.streamingTracks)
        assertTrue(breakdown.hasLocal)
        assertTrue(breakdown.hasStreaming)
        assertEquals(660_000L, breakdown.totalMs)
        assertEquals(6, breakdown.totalPlays)
    }

    @Test
    fun detectsComebackAcrossPeriodsOnlyAtSixtyDaysOrMore() {
        val earlier = StoredBucket(
            month = "2026-01",
            tracks = listOf(
                TrackEntry(
                    id = "comeback_song",
                    title = "Old Favorite",
                    artist = "Synth",
                    ms = 200_000,
                    plays = 1,
                    days = mutableMapOf("2026-01-01" to DayStats(200_000, 1)),
                ),
                TrackEntry(
                    id = "too_recent",
                    title = "Recent Song",
                    artist = "Synth",
                    ms = 200_000,
                    plays = 1,
                    days = mutableMapOf("2026-02-20" to DayStats(200_000, 1)),
                ),
            ),
            days = mapOf(1 to 200_000),
        )
        val current = StoredBucket(
            month = "2026-03",
            tracks = listOf(
                TrackEntry(
                    id = "comeback_song",
                    title = "Old Favorite",
                    artist = "Synth",
                    ms = 210_000,
                    plays = 1,
                    days = mutableMapOf("2026-03-10" to DayStats(210_000, 1)),
                ),
                TrackEntry(
                    id = "too_recent",
                    title = "Recent Song",
                    artist = "Synth",
                    ms = 210_000,
                    plays = 1,
                    days = mutableMapOf("2026-03-10" to DayStats(210_000, 1)),
                ),
            ),
            artists = listOf(
                NameEntry(name = "Synth", ms = 420_000, plays = 2, days = mutableMapOf("2026-03-10" to DayStats(420_000, 2))),
                NameEntry(name = "Fresh Artist", ms = 180_000, plays = 1, days = mutableMapOf("2026-03-10" to DayStats(180_000, 1))),
            ),
            days = mapOf(10 to 600_000),
        )

        val details = requireNotNull(
            annualListeningDetails(
                buckets = listOf(current),
                earlierArtists = setOf("synth"),
                earlierBuckets = listOf(earlier),
            ),
        )

        val comeback = details.comeback
        assertNotNull(comeback)
        assertEquals("Old Favorite", comeback?.title)
        assertEquals(68, comeback?.gapDays)

        val summary = ReplaySummary(
            period = ReplayPeriod.THIS_MONTH,
            label = "March 2026",
            totalMs = 600_000,
            totalPlays = 3,
            songs = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            genres = emptyList(),
            hourOfDay = List(24) { 0L },
            busiestDay = "2026-03-10",
            busiestDayMs = 600_000,
            distinctSongs = 10,
            distinctArtists = 2,
            distinctAlbums = 1,
            since = "2026-01",
            annual = details,
            targetMonth = YearMonth.of(2026, 3),
        )
        assertNotNull(summary.annual?.comeback)
        assertEquals(1, summary.annual?.discoveredArtists)
    }

    @Test
    fun resolvesPeriodAnchorsAndAdaptiveThresholds() {
        val anchor = LocalDate.of(2026, 3, 18)
        val zone = ZoneOffset.UTC

        assertEquals(
            listOf(
                ReplayPeriod.TODAY,
                ReplayPeriod.THIS_WEEK,
                ReplayPeriod.THIS_MONTH,
                ReplayPeriod.THIS_YEAR,
                ReplayPeriod.ALL_TIME,
            ),
            ReplayPeriodSpec.ALL_PERIODS,
        )

        val todayQuery = ReplayQuery(ReplayPeriod.TODAY, anchor, zone)
        assertEquals(anchor, ReplayPeriodSpec.effectiveRange(todayQuery).start)
        assertEquals(anchor, ReplayPeriodSpec.effectiveRange(todayQuery).endInclusive)
        assertEquals("TODAY:2026-03-18", ReplayPeriodSpec.periodKey(todayQuery))

        val weekQuery = ReplayQuery(ReplayPeriod.THIS_WEEK, anchor, zone)
        assertEquals(LocalDate.of(2026, 3, 16), ReplayPeriodSpec.effectiveRange(weekQuery).start)
        assertEquals(anchor, ReplayPeriodSpec.effectiveRange(weekQuery).endInclusive)
        assertEquals("THIS_WEEK:2026-03-16..2026-03-18", ReplayPeriodSpec.periodKey(weekQuery))

        val monthQuery = ReplayQuery(ReplayPeriod.THIS_MONTH, anchor, zone, targetMonth = YearMonth.of(2026, 2))
        assertEquals(LocalDate.of(2026, 2, 1), ReplayPeriodSpec.effectiveRange(monthQuery).start)
        assertEquals(LocalDate.of(2026, 2, 28), ReplayPeriodSpec.effectiveRange(monthQuery).endInclusive)
        assertEquals("THIS_MONTH:2026-02", ReplayPeriodSpec.periodKey(monthQuery))

        val yearQuery = ReplayQuery(ReplayPeriod.THIS_YEAR, anchor, zone, targetYear = 2025)
        assertEquals(LocalDate.of(2025, 1, 1), ReplayPeriodSpec.effectiveRange(yearQuery).start)
        assertEquals(LocalDate.of(2025, 12, 31), ReplayPeriodSpec.effectiveRange(yearQuery).endInclusive)
        assertEquals("THIS_YEAR:2025", ReplayPeriodSpec.periodKey(yearQuery))

        val allTimeQuery = ReplayQuery(ReplayPeriod.ALL_TIME, anchor, zone)
        assertNull(ReplayPeriodSpec.effectiveRange(allTimeQuery).start)
        assertEquals(anchor, ReplayPeriodSpec.effectiveRange(allTimeQuery).endInclusive)
        assertEquals("ALL_TIME", ReplayPeriodSpec.periodKey(allTimeQuery))

        val baseSize = ReplayTypographyTokens.heroFigureSize(textLength = 5, fontScale = 1.0f).value
        val thresholdSize = ReplayTypographyTokens.heroFigureSize(textLength = 5, fontScale = 1.35f).value
        val scaledSize = ReplayTypographyTokens.heroFigureSize(textLength = 5, fontScale = 2.0f).value
        assertEquals(baseSize, thresholdSize, 0.001f)
        assertTrue(scaledSize < baseSize)
        assertTrue(scaledSize >= 44f)
    }
}
