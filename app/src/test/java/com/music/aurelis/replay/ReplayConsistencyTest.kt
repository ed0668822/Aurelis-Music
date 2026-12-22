// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.replay

import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.replay.DurationEquivalent
import com.music.aurelis.ui.replay.REPLAY_MIN_SONGS
import com.music.aurelis.ui.replay.computeDurationEquivalent
import com.music.aurelis.ui.replay.computeDurationEquivalentFromMinutes
import com.music.aurelis.ui.replay.formatMinutesMilestoneBadge
import com.music.aurelis.ui.replay.hasEnoughSongsForReplay
import com.music.aurelis.ui.replay.matchingSummaryForKey
import com.music.aurelis.ui.replay.normalizeForReplay
import com.music.aurelis.ui.replay.periodHighlights
import com.music.aurelis.ui.replay.replayRemainingSongs
import com.music.aurelis.ui.replay.shouldAnimateReplayReveal
import com.music.aurelis.ui.replay.summaryKeyFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class ReplayConsistencyTest {

    private fun summary(
        period: ReplayPeriod,
        totalMs: Long,
        targetMonth: YearMonth? = if (period == ReplayPeriod.THIS_MONTH) YearMonth.of(2026, 12) else null,
        targetYear: Int? = if (period == ReplayPeriod.THIS_YEAR) 2026 else null,
        distinctSongs: Int = 0,
        totalPlays: Int = 10,
    ): ReplaySummary = ReplaySummary(
        period = period,
        label = period.name,
        totalMs = totalMs,
        totalPlays = totalPlays,
        songs = emptyList(),
        artists = emptyList(),
        albums = emptyList(),
        genres = emptyList(),
        hourOfDay = List(24) { 0L },
        busiestDay = null,
        busiestDayMs = 0L,
        distinctSongs = distinctSongs,
        distinctArtists = 0,
        distinctAlbums = 0,
        since = "2026-12",
        targetMonth = targetMonth,
        targetYear = targetYear,
    )

    @Test
    fun `786 minutes matches 13h 6m equivalent across exact and partial minutes`() {
        val exactMs = 786L * 60_000L
        val partialMs = exactMs + 59_999L
        val exactSummary = summary(ReplayPeriod.THIS_YEAR, exactMs)
        val partialSummary = summary(ReplayPeriod.THIS_YEAR, partialMs)

        assertEquals(786L, exactSummary.minutes)
        assertEquals(786L, partialSummary.minutes)
        assertEquals(786L, exactSummary.periodHighlights("2026").minutes)

        val expected = DurationEquivalent.HoursMinutes(hours = 13L, minutes = 6L)
        assertEquals(expected, computeDurationEquivalentFromMinutes(exactSummary.minutes))
        assertEquals(expected, computeDurationEquivalent(exactSummary.totalMs))
        assertEquals(expected, computeDurationEquivalent(partialSummary.totalMs))
        assertEquals(786L, expected.hours * 60L + expected.minutes)
    }

    @Test
    fun `duration equivalent boundaries stay consistent with minutes`() {
        assertNull(computeDurationEquivalentFromMinutes(0L))
        assertNull(computeDurationEquivalentFromMinutes(59L))
        assertEquals(DurationEquivalent.HoursMinutes(1L, 0L), computeDurationEquivalentFromMinutes(60L))
        assertEquals(DurationEquivalent.DaysHours(1L, 0L), computeDurationEquivalentFromMinutes(1_440L))
        assertEquals(DurationEquivalent.MonthsDays(1L, 0L), computeDurationEquivalentFromMinutes(43_200L))
    }

    @Test
    fun `minutes milestone badge uses localized minutes unit instead of uppercase M`() {
        assertEquals("786 min", formatMinutesMilestoneBadge(786L, "0 min"))
        assertEquals("1,250 min", formatMinutesMilestoneBadge(1_250L, "0 min"))
        assertEquals("786分", formatMinutesMilestoneBadge(786L, "0分"))
        assertEquals("786 мин", formatMinutesMilestoneBadge(786L, "0 мин"))
        assertEquals("0 min", formatMinutesMilestoneBadge(-5L, "0 min"))
        assertFalse(formatMinutesMilestoneBadge(786L, "0 min").endsWith("M"))
    }

    @Test
    fun `summary lookup never leaks data from another tab period`() {
        val month = YearMonth.of(2026, 12)
        val monthKey = summaryKeyFor(ReplayPeriod.THIS_MONTH, month, 2026)
        val yearKey = summaryKeyFor(ReplayPeriod.THIS_YEAR, month, 2026)
        val lifeKey = summaryKeyFor(ReplayPeriod.ALL_TIME, month, 2026)

        val yearSummary = summary(ReplayPeriod.THIS_YEAR, 786L * 60_000L, targetMonth = null, targetYear = 2026)
        val cache = mapOf(yearKey to yearSummary)

        assertEquals(yearSummary, matchingSummaryForKey(cache, yearKey))
        assertNull(matchingSummaryForKey(cache, monthKey))
        assertNull(matchingSummaryForKey(cache, lifeKey))

        val mismatched = mapOf(monthKey to yearSummary)
        assertNull(matchingSummaryForKey(mismatched, monthKey))
    }

    @Test
    fun `reveal animation only runs on unseen period when motion enabled`() {
        assertTrue(shouldAnimateReplayReveal(motionEnabled = true, alreadySeen = false))
        assertFalse(shouldAnimateReplayReveal(motionEnabled = true, alreadySeen = true))
        assertFalse(shouldAnimateReplayReveal(motionEnabled = false, alreadySeen = false))
        assertFalse(shouldAnimateReplayReveal(motionEnabled = false, alreadySeen = true))
    }

    @Test
    fun `lifetime greater or equal yearly greater or equal monthly invariant holds`() {
        val singleMonth = summary(ReplayPeriod.THIS_MONTH, 786L * 60_000L)
        val singleYear = summary(ReplayPeriod.THIS_YEAR, 786L * 60_000L)
        val singleLifetime = summary(ReplayPeriod.ALL_TIME, 786L * 60_000L)
        assertTrue(singleLifetime.minutes >= singleYear.minutes && singleYear.minutes >= singleMonth.minutes)

        val monthly = summary(ReplayPeriod.THIS_MONTH, 120L * 60_000L)
        val yearly = summary(ReplayPeriod.THIS_YEAR, 786L * 60_000L)
        val lifetime = summary(ReplayPeriod.ALL_TIME, 1_900L * 60_000L)
        assertTrue(lifetime.minutes >= yearly.minutes && yearly.minutes >= monthly.minutes)
    }

    @Test
    fun `this week normalizes to this month across replay helpers`() {
        val month = YearMonth.of(2026, 12)
        assertEquals(ReplayPeriod.THIS_MONTH, ReplayPeriod.THIS_WEEK.normalizeForReplay())
        assertEquals(ReplayPeriod.THIS_MONTH, ReplayPeriod.THIS_MONTH.normalizeForReplay())
        assertEquals(ReplayPeriod.THIS_YEAR, ReplayPeriod.THIS_YEAR.normalizeForReplay())
        assertEquals(ReplayPeriod.ALL_TIME, ReplayPeriod.ALL_TIME.normalizeForReplay())

        val weekKey = summaryKeyFor(ReplayPeriod.THIS_WEEK, month, 2026)
        val monthKey = summaryKeyFor(ReplayPeriod.THIS_MONTH, month, 2026)
        assertEquals(monthKey, weekKey)
        assertEquals(ReplayPeriod.THIS_MONTH, weekKey.period)
    }

    @Test
    fun `minimum ten distinct songs gates replay independently of total plays`() {
        val nullSummary: ReplaySummary? = null
        assertFalse(nullSummary.hasEnoughSongsForReplay())
        assertFalse(summary(ReplayPeriod.THIS_MONTH, 120_000L, distinctSongs = 0, totalPlays = 50).hasEnoughSongsForReplay())
        assertFalse(summary(ReplayPeriod.THIS_MONTH, 120_000L, distinctSongs = 1, totalPlays = 50).hasEnoughSongsForReplay())
        assertFalse(summary(ReplayPeriod.THIS_MONTH, 120_000L, distinctSongs = 9, totalPlays = 90).hasEnoughSongsForReplay())
        assertTrue(summary(ReplayPeriod.THIS_MONTH, 600_000L, distinctSongs = 10, totalPlays = 10).hasEnoughSongsForReplay())
        assertTrue(summary(ReplayPeriod.ALL_TIME, 1_800_000L, distinctSongs = 25, totalPlays = 40).hasEnoughSongsForReplay())
    }

    @Test
    fun `remaining songs count is clamped cleanly between zero and minimum threshold`() {
        assertEquals(REPLAY_MIN_SONGS, replayRemainingSongs(-3))
        assertEquals(REPLAY_MIN_SONGS, replayRemainingSongs(0))
        assertEquals(6, replayRemainingSongs(4))
        assertEquals(1, replayRemainingSongs(9))
        assertEquals(0, replayRemainingSongs(10))
        assertEquals(0, replayRemainingSongs(42))
    }
}
