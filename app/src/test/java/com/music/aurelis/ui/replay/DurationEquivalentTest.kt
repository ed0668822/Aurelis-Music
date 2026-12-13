// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.YearMonth

class DurationEquivalentTest {

    private fun msForMinutes(minutes: Long): Long = minutes * 60_000L

    @Test
    fun `under 60 minutes returns null to avoid redundancy`() {
        assertNull(computeDurationEquivalent(0L))
        assertNull(computeDurationEquivalent(msForMinutes(1)))
        assertNull(computeDurationEquivalent(msForMinutes(59)))
    }

    @Test
    fun `between 1 hour and 24 hours computes hours and minutes`() {
        assertEquals(
            DurationEquivalent.HoursMinutes(hours = 1, minutes = 0),
            computeDurationEquivalent(msForMinutes(60)),
        )
        assertEquals(
            DurationEquivalent.HoursMinutes(hours = 5, minutes = 22),
            computeDurationEquivalent(msForMinutes(322)),
        )
        assertEquals(
            DurationEquivalent.HoursMinutes(hours = 23, minutes = 59),
            computeDurationEquivalent(msForMinutes(1_439)),
        )
    }

    @Test
    fun `between 24 hours and 30 days computes days and hours`() {
        assertEquals(
            DurationEquivalent.DaysHours(days = 1, hours = 0),
            computeDurationEquivalent(msForMinutes(1_440)),
        )
        assertEquals(
            DurationEquivalent.DaysHours(days = 1, hours = 11),
            computeDurationEquivalent(msForMinutes(2_100)),
        )
        assertEquals(
            DurationEquivalent.DaysHours(days = 29, hours = 23),
            computeDurationEquivalent(msForMinutes(43_199)),
        )
    }

    @Test
    fun `30 days or more computes 30-day months and remaining days`() {
        assertEquals(
            DurationEquivalent.MonthsDays(months = 1, days = 0),
            computeDurationEquivalent(msForMinutes(43_200)),
        )
        assertEquals(
            DurationEquivalent.MonthsDays(months = 1, days = 6),
            computeDurationEquivalent(msForMinutes(51_840)),
        )
        assertEquals(
            DurationEquivalent.MonthsDays(months = 2, days = 15),
            computeDurationEquivalent(msForMinutes(108_000)),
        )
    }

    @Test
    fun `retention policy keeps 120 monthly buckets`() {
        assertEquals(120, ListeningStats.KEEP_MONTHS)
    }

    @Test
    fun `periodHighlights preserves period label for monthly and all-time summaries`() {
        val monthly = ReplaySummary(
            period = ReplayPeriod.THIS_MONTH,
            label = "March 2026",
            totalMs = msForMinutes(322),
            totalPlays = 48,
            songs = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            genres = emptyList(),
            hourOfDay = List(24) { if (it == 20) 500L else 0L },
            busiestDay = "2026-03-14",
            busiestDayMs = msForMinutes(95),
            distinctSongs = 21,
            distinctArtists = 9,
            distinctAlbums = 6,
            since = "2026-03",
            targetMonth = YearMonth.of(2026, 3),
        )
        val highlights = monthly.periodHighlights("March 2026")
        assertEquals("March 2026", highlights.periodLabel)
        assertEquals(2026, highlights.year)
        assertEquals(322L, highlights.minutes)
        assertEquals(AnnualListeningPersonality.GOLDEN_HOUR, highlights.personality)
    }
}
