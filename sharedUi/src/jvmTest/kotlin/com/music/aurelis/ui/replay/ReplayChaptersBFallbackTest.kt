// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayChaptersBFallbackTest {

    @Test
    fun chapter6_genresFallbackTriggersWhenFewerThanTwoValidGenreTracks() {
        assertTrue(shouldFallbackGenresToHours(0))
        assertTrue(shouldFallbackGenresToHours(1))
        assertFalse(shouldFallbackGenresToHours(2))
        assertFalse(shouldFallbackGenresToHours(12))
    }

    @Test
    fun chapter7_xAxisMatchesMonthlyYearlyAndAllTimePeriods() {
        assertEquals(
            listOf("S1", "S2", "S3", "S4"),
            buildMomentsXAxisLabels(ReplayMomentsPeriodKind.MONTHLY),
        )
        assertEquals(
            listOf("E", "F", "M", "A", "M", "J", "J", "A", "S", "O", "N", "D"),
            buildMomentsXAxisLabels(ReplayMomentsPeriodKind.YEARLY),
        )
        assertEquals(
            listOf("2023", "2024", "2025", "2026"),
            buildMomentsXAxisLabels(ReplayMomentsPeriodKind.ALL_TIME, years = listOf(2026, 2024, 2023, 2025, 2024)),
        )
        assertEquals(
            12,
            buildMomentsXAxisLabels(ReplayMomentsPeriodKind.ALL_TIME, years = emptyList()).size,
        )
    }

    @Test
    fun chapter7_receiptLabelsRespect16CharLimitWithoutEllipsis() {
        assertEquals("MES PICO", formatReceiptLabel("  MES   PICO  ", 16))
        val clamped = formatReceiptLabel("Racha récord más larga del año", 16)
        assertTrue("Expected <= 16 chars, got '$clamped'", clamped.length <= 16)
        assertFalse("Must not use ellipsis truncation", clamped.contains("…") || clamped.contains("..."))
    }

    @Test
    fun chapter8_personalityPillsNeverInventBpmAndCapAtThree() {
        val withoutBpm = buildPersonalityPills(
            meanBpm = null,
            explorationPercent = 42,
            distinctSongs = 80,
            peakHourLabel = "22:00",
            loyaltyLabel = "Top 5%",
        )
        assertEquals(3, withoutBpm.size)
        assertTrue(withoutBpm.none { it.kind == ReplayPersonalityPill.Kind.BPM })

        val zeroBpm = buildPersonalityPills(
            meanBpm = 0,
            explorationPercent = 30,
            distinctSongs = 10,
            peakHourLabel = "09:00",
        )
        assertEquals(2, zeroBpm.size)
        assertTrue(zeroBpm.none { it.kind == ReplayPersonalityPill.Kind.BPM })

        val withRealBpm = buildPersonalityPills(
            meanBpm = 122,
            explorationPercent = 55,
            distinctSongs = 40,
            peakHourLabel = "21:00",
            loyaltyLabel = "Extra",
        )
        assertEquals(3, withRealBpm.size)
        assertEquals("122 BPM", withRealBpm.first().text)
        assertEquals(ReplayPersonalityPill.Kind.BPM, withRealBpm.first().kind)
    }

    @Test
    fun chapter9_discoverySecondaryPrefers60DayComebackElseFirstSong() {
        val comeback = resolveDiscoverySecondary(
            comebackTitle = "Midnight City",
            comebackGapDays = 60,
            firstSongTitle = "Opening Track",
        )
        assertEquals(ReplayDiscoverySecondary(isComeback = true, title = "Midnight City", gapDays = 60), comeback)

        val tooShortComeback = resolveDiscoverySecondary(
            comebackTitle = "Recent Return",
            comebackGapDays = 59,
            firstSongTitle = "Opening Track",
        )
        assertEquals(ReplayDiscoverySecondary(isComeback = false, title = "Opening Track", gapDays = null), tooShortComeback)

        val noComeback = resolveDiscoverySecondary(
            comebackTitle = null,
            comebackGapDays = null,
            firstSongTitle = "First Song of Year",
        )
        assertEquals(ReplayDiscoverySecondary(isComeback = false, title = "First Song of Year", gapDays = null), noComeback)

        assertNull(resolveDiscoverySecondary(null, null, "   "))
    }

    @Test
    fun chapter10_allSummaryPalettesMeetWcagContrastFloor() {
        for (preset in ReplaySummaryPalettePreset.entries) {
            val inkOnBg = ReplayAdaptivePalette.contrastRatio(preset.inkArgb, preset.bgArgb)
            val inkOnCard = ReplayAdaptivePalette.contrastRatio(preset.inkArgb, preset.cardArgb)
            val accentOnBg = ReplayAdaptivePalette.contrastRatio(preset.accentArgb, preset.bgArgb)
            val pillTextOnPill = ReplayAdaptivePalette.contrastRatio(preset.pillTextArgb, preset.pillArgb)
            assertTrue("${preset.name} ink/bg contrast $inkOnBg < 7.0", inkOnBg >= 7.0)
            assertTrue("${preset.name} ink/card contrast $inkOnCard < 4.5", inkOnCard >= 4.5)
            assertTrue("${preset.name} accent/bg contrast $accentOnBg < 4.5", accentOnBg >= 4.5)
            assertTrue("${preset.name} pillText/pill contrast $pillTextOnPill < 4.5", pillTextOnPill >= 4.5)
        }
    }

    @Test
    fun gestures_tapZonesAndPlaybackSpeedCycleMatchSpec() {
        assertEquals(ReplayStoryTapAction.NEXT, resolveStoryTapAction(fractionX = 0.35f, elapsedMs = 2_000L))
        assertEquals(ReplayStoryTapAction.NEXT, resolveStoryTapAction(fractionX = 0.80f, elapsedMs = 100L))
        assertEquals(ReplayStoryTapAction.RESTART_CHAPTER, resolveStoryTapAction(fractionX = 0.34f, elapsedMs = 1_201L))
        assertEquals(ReplayStoryTapAction.PREVIOUS, resolveStoryTapAction(fractionX = 0.34f, elapsedMs = 1_200L))
        assertEquals(ReplayStoryTapAction.PREVIOUS, resolveStoryTapAction(fractionX = 0.10f, elapsedMs = 0L))

        assertEquals(ReplayPlaybackSpeed.FAST, ReplayPlaybackSpeed.NORMAL.next())
        assertEquals(ReplayPlaybackSpeed.SLOW, ReplayPlaybackSpeed.FAST.next())
        assertEquals(ReplayPlaybackSpeed.NORMAL, ReplayPlaybackSpeed.SLOW.next())
    }

    @Test
    fun chapter6_threeHourBlocksMatchSinglePeakHourEvenWhenAnotherBlockSumsHigher() {
        val hours = MutableList(24) { 0L }
        hours[14] = 35L * 60_000L
        hours[21] = 25L * 60_000L
        hours[22] = 25L * 60_000L
        hours[23] = 25L * 60_000L

        val blocks = buildHourlyBlocksForPeak(hours, peakHour = 14)
        assertEquals(8, blocks.size)
        val peak = blocks.single { it.isPeak }
        assertEquals("12h", peak.label)
        assertEquals((35L * 60_000L).toFloat(), peak.value, 0.01f)
        assertTrue(blocks.all { it.value <= peak.value })
    }

    @Test
    fun chapter7_monthlyWeekSeriesAggregatesRealDailyMsIntoWeeks() {
        val daily = mapOf(
            "2026-12-02" to 60_000L,
            "2026-12-10" to 180_000L,
            "2026-12-19" to 120_000L,
            "2026-12-28" to 240_000L,
            "2026-11-30" to 999_000L,
        )
        val series = buildMonthlyWeekSeries(daily, targetYearMonth = "2026-12")
        assertEquals(listOf("S1", "S2", "S3", "S4"), series.map { it.first })
        assertEquals(listOf(60_000f, 180_000f, 120_000f, 240_000f), series.map { it.second })
    }
}
