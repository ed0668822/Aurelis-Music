// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import com.music.aurelis.data.model.Song
import com.music.aurelis.ui.replay.normalizeForReplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

class ListeningStatsReplayPeriodsTest {

    private val utc = ZoneOffset.UTC
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private fun epochUtc(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute, second).toInstant(utc).toEpochMilli()

    private fun song(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist $id",
        localUri: String? = null,
    ): Song = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = null,
        localUri = localUri,
    )

    private fun writeBucket(dir: File, bucket: StoredBucket) {
        File(dir, "${bucket.month}.json").writeText(json.encodeToString(StoredBucket.serializer(), bucket))
    }

    @After
    fun tearDown() {
        ListeningStats.resetForTest()
    }

    @Test
    fun dayHoursPersistDeepCopyAndRoundTripInBackup() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-dayhours").toFile()
        try {
            var now = epochUtc(2026, 12, 10, 9, 10)
            ListeningStats.initForTest(dir = dir, clock = { now }, zone = { utc })

            ListeningStats.record(song("s1"), playedMs = 120_000L, countsAsPlay = true, atMillis = now)
            now = epochUtc(2026, 12, 10, 21, 5)
            ListeningStats.record(song("s2"), playedMs = 240_000L, countsAsPlay = true, atMillis = now)
            now = epochUtc(2026, 12, 11, 8, 5)
            ListeningStats.record(song("s1"), playedMs = 60_000L, countsAsPlay = true, atMillis = now)

            ListeningStats.flushAndAwaitForTest()
            val exported = ListeningStats.exportAll()
            assertEquals(1, exported.size)
            val day10 = requireNotNull(exported.single().dayHours?.get("2026-12-10"))
            assertEquals(24, day10.size)
            assertEquals(120_000L, day10[9])
            assertEquals(240_000L, day10[21])

            // Backup round-trip WITH dayHours
            val encodedWithDayHours = json.encodeToString(
                Backup.BackupFile.serializer(),
                Backup.BackupFile(listening = exported),
            )
            val parsedWithDayHours = Backup.parse(encodedWithDayHours)
            assertEquals(120_000L, parsedWithDayHours.listening.single().dayHours?.get("2026-12-10")?.get(9))

            // Backup round-trip WITHOUT dayHours (legacy JSON)
            val legacyJson = """{"app":"aurelis","version":1,"settings":{},"listening":[{"month":"2026-11","days":{"5":60000},"hours":[0,0,0,0,0,0,0,0,0,0,60000,0,0,0,0,0,0,0,0,0,0,0,0,0]}]}"""
            val parsedLegacy = Backup.parse(legacyJson)
            assertNull(parsedLegacy.listening.single().dayHours)

            // Restart reload preserves dayHours and isolates TODAY
            ListeningStats.resetForTest()
            now = epochUtc(2026, 12, 10, 23, 0)
            ListeningStats.initForTest(dir = dir, clock = { now }, zone = { utc })
            val todaySummary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(DataCoverage.COMPLETE, todaySummary.coverage.hours)
            assertEquals(120_000L, todaySummary.hourOfDay[9])
            assertEquals(240_000L, todaySummary.hourOfDay[21])
            assertEquals(21, todaySummary.peakHour)
            assertEquals(360_000L, todaySummary.totalMs)
            assertEquals("2026-12", todaySummary.since)
            assertNotNull(todaySummary.annual)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun invalidDayHoursAreRejectedAndFlagUnknownHourlyDetail() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-invalid-dayhours").toFile()
        try {
            val badRaw = mapOf(
                "2026-11-30" to List(24) { 10_000L }, // wrong month
                "2026-12-02" to List(23) { 1_000L },  // wrong length
                "2026-12-03" to List(24) { if (it == 1) -5L else 0L }, // negative
                "2026-12-04" to List(24) { if (it == 0) Long.MAX_VALUE else if (it == 1) 1L else 0L }, // overflow
            )
            val validated = validateDayHours("2026-12", badRaw)
            assertTrue(validated.validByDate.isEmpty())
            assertEquals(4, validated.invalidEntries)

            writeBucket(
                dir,
                StoredBucket(
                    month = "2026-12",
                    tracks = listOf(
                        TrackEntry(
                            id = "t1",
                            title = "Good",
                            artist = "A",
                            ms = 60_000L,
                            plays = 1,
                            days = mutableMapOf("2026-12-10" to DayStats(60_000L, 1)),
                        ),
                    ),
                    days = mapOf(10 to 60_000L),
                    dayHours = badRaw + mapOf("2026-12-10" to List(24) { if (it == 8) 60_000L else 0L }),
                ),
            )
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 10, 12, 0) }, zone = { utc })
            val summary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(60_000L, summary.hourOfDay[8])
            assertEquals(DataCoverage.PARTIAL, summary.coverage.hours)
            assertTrue(summary.coverage.hasUnknownHourlyDetail)
            assertNull(summary.peakHour)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyAndMidMonthUpdatedBucketsNeverBackfillHourlyDetail() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-partial-month").toFile()
        try {
            // Day 1 recorded before dayHours existed; day 12 has full dayHours; day 13 updated mid-day
            val bucket = StoredBucket(
                month = "2026-12",
                tracks = listOf(
                    TrackEntry(
                        id = "t1",
                        title = "Track 1",
                        artist = "A",
                        ms = 660_000L,
                        plays = 3,
                        days = mutableMapOf(
                            "2026-12-01" to DayStats(120_000L, 1),
                            "2026-12-12" to DayStats(240_000L, 1),
                            "2026-12-13" to DayStats(300_000L, 1),
                        ),
                    ),
                ),
                hours = List(24) { if (it == 22) 660_000L else 0L },
                days = mapOf(1 to 120_000L, 12 to 240_000L, 13 to 300_000L),
                dayHours = mapOf(
                    "2026-12-12" to List(24) { if (it == 14) 240_000L else 0L },
                    "2026-12-13" to List(24) { if (it == 15) 200_000L else 0L }, // mid-day partial
                ),
            )
            writeBucket(dir, bucket)

            // Day 1 (no dayHours): UNAVAILABLE, 24 zeros, no backfill from bucket.hours
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 1, 20, 0) }, zone = { utc })
            val day1 = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(DataCoverage.UNAVAILABLE, day1.coverage.hours)
            assertTrue(day1.hourOfDay.all { it == 0L })
            assertNull(day1.peakHour)
            assertTrue(day1.coverage.hasUnknownHourlyDetail)

            // Day 12 (complete dayHours): COMPLETE + exact peakHour
            ListeningStats.resetForTest()
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 12, 20, 0) }, zone = { utc })
            val day12 = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(DataCoverage.COMPLETE, day12.coverage.hours)
            assertEquals(240_000L, day12.hourOfDay[14])
            assertEquals(14, day12.peakHour)
            assertFalse(day12.coverage.hasUnknownHourlyDetail)

            // Day 13 (mid-day partial dayHours: 200s < 300s): PARTIAL + peakHour null
            ListeningStats.resetForTest()
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 13, 20, 0) }, zone = { utc })
            val day13 = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(DataCoverage.PARTIAL, day13.coverage.hours)
            assertEquals(200_000L, day13.hourOfDay[15])
            assertNull(day13.peakHour)
            assertTrue(day13.coverage.hasUnknownHourlyDetail)

            // Week covering days 12 + 13 (2026-12-13 is Sunday -> week is 2026-12-07..2026-12-13)
            val week = ListeningStats.summary(ReplayPeriod.THIS_WEEK, resolveMissingArtistFacts = false)
            assertEquals(DataCoverage.PARTIAL, week.coverage.hours)
            assertNull(week.peakHour)
            assertTrue(week.coverage.hasUnknownHourlyDetail)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyWeekRangeReturnsZeroAndFlagsUnknownInsteadOfLeakingWholeMonth() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-legacy-weekrange").toFile()
        try {
            val range = LocalDate.of(2026, 12, 7) to LocalDate.of(2026, 12, 10)
            val legacyTrack = TrackEntry(id = "legacy", title = "Old", ms = 500_000L, plays = 5)
            val legacyArtist = NameEntry(name = "Old Artist", ms = 500_000L, plays = 5)
            assertEquals(0L to 0, legacyTrack.weekRange(range))
            assertEquals(0L to 0, legacyArtist.weekRange(range))

            writeBucket(
                dir,
                StoredBucket(
                    month = "2026-12",
                    tracks = listOf(legacyTrack),
                    artists = listOf(legacyArtist),
                    albums = listOf(NameEntry(name = "Old Album", ms = 500_000L, plays = 5)),
                    hours = List(24) { if (it == 10) 500_000L else 0L },
                    days = emptyMap(),
                ),
            )
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 10, 12, 0) }, zone = { utc })

            val week = ListeningStats.summary(ReplayPeriod.THIS_WEEK, resolveMissingArtistFacts = false)
            assertTrue(week.songs.isEmpty())
            assertEquals(0L, week.totalMs)
            assertEquals(DataCoverage.UNAVAILABLE, week.coverage.tracks)
            assertEquals(DataCoverage.UNAVAILABLE, week.coverage.artists)
            assertEquals(DataCoverage.UNAVAILABLE, week.coverage.albums)
            assertEquals(DataCoverage.UNAVAILABLE, week.coverage.days)
            assertEquals(DataCoverage.UNAVAILABLE, week.coverage.hours)
            assertTrue(week.coverage.hasUnknownLegacyDays)
            assertTrue(week.hourOfDay.all { it == 0L })

            val today = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertTrue(today.songs.isEmpty())
            assertEquals(DataCoverage.UNAVAILABLE, today.coverage.tracks)
            assertTrue(today.coverage.hasUnknownLegacyDays)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun allFivePeriodsWorkAcrossMonthAndYearBoundariesAndTodayCompatibilityHolds() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-five-periods").toFile()
        try {
            // Week 2026-11-30 (Mon) .. 2026-12-02 (Wed) spans two months
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 2, 18, 0) }, zone = { utc })
            ListeningStats.record(song("nov_old"), 60_000L, countsAsPlay = true, atMillis = epochUtc(2026, 11, 29, 10, 10))
            ListeningStats.record(song("w_mon"), 120_000L, countsAsPlay = true, atMillis = epochUtc(2026, 11, 30, 10, 10))
            ListeningStats.record(song("w_wed"), 180_000L, countsAsPlay = true, atMillis = epochUtc(2026, 12, 2, 15, 10))

            val crossMonthWeek = ListeningStats.summary(ReplayPeriod.THIS_WEEK, resolveMissingArtistFacts = false)
            assertEquals(300_000L, crossMonthWeek.totalMs)
            assertEquals(2, crossMonthWeek.distinctSongs)
            assertEquals(120_000L, crossMonthWeek.hourOfDay[10])
            assertEquals(180_000L, crossMonthWeek.hourOfDay[15])
            assertEquals("2026-11", crossMonthWeek.since)

            val today = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(180_000L, today.totalMs)
            assertEquals(1, today.distinctSongs)
            assertEquals(15, today.peakHour)

            // Week 2026-12-28 (Mon) .. 2027-01-01 (Fri) spans two years
            ListeningStats.record(song("y_old"), 90_000L, countsAsPlay = true, atMillis = epochUtc(2026, 12, 28, 9, 10))
            ListeningStats.record(song("y_new"), 150_000L, countsAsPlay = true, atMillis = epochUtc(2027, 1, 1, 11, 10))
            ListeningStats.flushAndAwaitForTest()
            ListeningStats.resetForTest()
            ListeningStats.initForTest(dir, clock = { epochUtc(2027, 1, 1, 12, 0) }, zone = { utc })

            val crossYearWeek = ListeningStats.summary(ReplayPeriod.THIS_WEEK, resolveMissingArtistFacts = false)
            assertEquals(240_000L, crossYearWeek.totalMs)
            assertEquals(90_000L, crossYearWeek.hourOfDay[9])
            assertEquals(150_000L, crossYearWeek.hourOfDay[11])

            val monthJan = ListeningStats.summary(ReplayPeriod.THIS_MONTH, resolveMissingArtistFacts = false, month = YearMonth.of(2027, 1))
            assertEquals(150_000L, monthJan.totalMs)
            val year2026 = ListeningStats.summary(ReplayPeriod.THIS_YEAR, resolveMissingArtistFacts = false, year = 2026)
            assertEquals(450_000L, year2026.totalMs)
            val allTime = ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = false)
            assertEquals(600_000L, allTime.totalMs)

            // TODAY appended last to preserve legacy ordinals and guarded in legacy normalizeForReplay
            assertEquals(ReplayPeriod.TODAY, ReplayPeriod.entries.last())
            assertEquals(5, ReplayPeriod.entries.size)
            val sampleDay = LocalDate.of(2027, 1, 1)
            for (period in ReplayPeriod.entries) {
                assertTrue(period.chip.isNotBlank())
                assertTrue(period.label(sampleDay).isNotBlank())
            }
            assertEquals(ReplayPeriod.THIS_MONTH, ReplayPeriod.TODAY.normalizeForReplay())
            assertEquals(sampleDay to sampleDay, ReplayPeriod.TODAY.range(sampleDay))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dstTransitionsThirtyMinuteOffsetLeapYearAndTimezoneInvalidation() = runBlocking {
        // 1) America/New_York fall-back: 2026-11-01T05:30Z (01:30 EDT) -> 06:30Z (01:30 EST)
        val nyDir = Files.createTempDirectory("aurelis-p1-dst-ny").toFile()
        val nyZone = ZoneId.of("America/New_York")
        try {
            val endFallBack = Instant.parse("2026-11-01T06:30:00Z").toEpochMilli()
            ListeningStats.initForTest(nyDir, clock = { endFallBack }, zone = { nyZone })
            ListeningStats.record(song("fb"), playedMs = 3_600_000L, countsAsPlay = true, atMillis = endFallBack)
            val fallBackSummary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(3_600_000L, fallBackSummary.hourOfDay[1])
            assertEquals(DataCoverage.COMPLETE, fallBackSummary.coverage.hours)

            // 2) America/New_York spring-forward: 2026-03-08T06:30Z (01:30 EST) -> 07:30Z (03:30 EDT)
            val endSpring = Instant.parse("2026-03-08T07:30:00Z").toEpochMilli()
            ListeningStats.resetForTest()
            ListeningStats.initForTest(nyDir, clock = { endSpring }, zone = { nyZone })
            ListeningStats.record(song("sf"), playedMs = 3_600_000L, countsAsPlay = true, atMillis = endSpring)
            val springSummary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(1_800_000L, springSummary.hourOfDay[1])
            assertEquals(0L, springSummary.hourOfDay[2])
            assertEquals(1_800_000L, springSummary.hourOfDay[3])

            // 3) Cache invalidation when timezone flips day around midnight
            val boundary = Instant.parse("2026-12-10T01:00:00Z").toEpochMilli()
            ListeningStats.resetForTest()
            ListeningStats.initForTest(nyDir, clock = { boundary }, zone = { utc })
            ListeningStats.record(song("tz"), playedMs = 60_000L, countsAsPlay = true, atMillis = boundary)
            val utcToday = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(60_000L, utcToday.totalMs)

            // In NY at 01:00Z it is 2026-12-09 20:00 -> cache must not return UTC Dec 10 result
            ListeningStats.zoneIdProvider = { nyZone }
            val nyToday = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(0L, nyToday.totalMs)
        } finally {
            nyDir.deleteRecursively()
        }

        // 4) Australia/Lord_Howe 30-min DST fall-back on 2026-04-05
        val lhDir = Files.createTempDirectory("aurelis-p1-dst-lh").toFile()
        try {
            val lhZone = ZoneId.of("Australia/Lord_Howe")
            val endLh = Instant.parse("2026-04-04T15:45:00Z").toEpochMilli() // 2026-04-05 02:15 AEST
            ListeningStats.resetForTest()
            ListeningStats.initForTest(lhDir, clock = { endLh }, zone = { lhZone })
            ListeningStats.record(song("lh"), playedMs = 3_600_000L, countsAsPlay = true, atMillis = endLh)
            val lhSummary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(2_700_000L, lhSummary.hourOfDay[1])
            assertEquals(900_000L, lhSummary.hourOfDay[2])
            assertEquals(3_600_000L, lhSummary.totalMs)
        } finally {
            lhDir.deleteRecursively()
        }

        // 5) Leap day window clamping
        val leapYearPrev = computePreviousEquivalentWindow(ReplayPeriod.THIS_YEAR, LocalDate.of(2024, 2, 29))
        assertEquals(DateWindow(LocalDate.of(2023, 1, 1), LocalDate.of(2023, 2, 28)), leapYearPrev)
        val marchLeapPrev = computePreviousEquivalentWindow(ReplayPeriod.THIS_MONTH, LocalDate.of(2024, 3, 31))
        assertEquals(DateWindow(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 2, 29)), marchLeapPrev)
    }

    @Test
    fun recordedMsAndQualifiedMsAreSeparatedWithoutInventingDiscardedSamples() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-recorded-vs-qualified").toFile()
        try {
            val now = epochUtc(2026, 12, 15, 14, 10)
            ListeningStats.initForTest(dir, clock = { now }, zone = { utc })

            // 42s recorded with countsAsPlay = false (no qualified play)
            ListeningStats.record(song("short42"), playedMs = 42_000L, countsAsPlay = false, atMillis = now)
            val onlyShort = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(0L, onlyShort.totalMs)
            assertEquals(0, onlyShort.totalPlays)
            assertTrue(onlyShort.songs.isEmpty())
            assertTrue(onlyShort.isEmpty)
            assertEquals(42_000L, onlyShort.recordedMs)
            assertTrue(onlyShort.hasRecordedListening)
            assertEquals(42_000L, onlyShort.recordedDailyMs["2026-12-15"])
            assertEquals(0L, onlyShort.annual?.months?.single()?.milliseconds)
            assertEquals(42_000L, onlyShort.annual?.months?.single()?.recordedMilliseconds)

            // Add a qualified play: totalMs tracks qualified, recordedMs tracks both
            ListeningStats.record(song("full"), playedMs = 180_000L, countsAsPlay = true, atMillis = now + 60_000L)
            val combined = ListeningStats.summary(ReplayPeriod.THIS_MONTH, resolveMissingArtistFacts = false)
            assertEquals(180_000L, combined.totalMs)
            assertEquals(1, combined.totalPlays)
            assertEquals(222_000L, combined.recordedMs)
            assertEquals(180_000L, combined.annual?.months?.single()?.milliseconds)
            assertEquals(222_000L, combined.annual?.months?.single()?.recordedMilliseconds)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun truncationAndRetentionLimitsAreReportedHonesty() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-limits").toFile()
        try {
            val tracks = List(ListeningStats.MAX_TRACKS) { i ->
                TrackEntry(
                    id = "t$i",
                    title = "Track $i",
                    artist = "A",
                    ms = 60_000L,
                    plays = 1,
                    days = mutableMapOf("2026-12-10" to DayStats(60_000L, 1)),
                )
            }
            writeBucket(
                dir,
                StoredBucket(
                    month = "2026-12",
                    tracks = tracks,
                    hours = List(24) { if (it == 10) ListeningStats.MAX_TRACKS * 60_000L else 0L },
                    days = mapOf(10 to ListeningStats.MAX_TRACKS * 60_000L),
                ),
            )
            ListeningStats.initForTest(dir, clock = { epochUtc(2026, 12, 10, 12, 0) }, zone = { utc })
            val truncatedSummary = ListeningStats.summary(ReplayPeriod.THIS_MONTH, resolveMissingArtistFacts = false)
            assertTrue(truncatedSummary.coverage.mayBeTruncated)
            assertEquals(DataCoverage.PARTIAL, truncatedSummary.coverage.tracks)
            assertFalse(truncatedSummary.coverage.mayHitRetentionLimit)
        } finally {
            dir.deleteRecursively()
        }

        val retentionDir = Files.createTempDirectory("aurelis-p1-retention").toFile()
        try {
            var ym = YearMonth.of(2017, 1)
            repeat(ListeningStats.KEEP_MONTHS) {
                File(retentionDir, "$ym.json").writeText("""{"month":"$ym"}""")
                ym = ym.plusMonths(1)
            }
            ListeningStats.resetForTest()
            ListeningStats.initForTest(retentionDir, clock = { epochUtc(2026, 12, 15, 12, 0) }, zone = { utc })
            val allTime = ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = false)
            assertTrue(allTime.coverage.mayHitRetentionLimit)

            val prunedComparison = comparePeriodTotals(
                period = ReplayPeriod.THIS_YEAR,
                today = LocalDate.of(2026, 12, 15),
                currentMs = 60_000L,
                currentCoverage = DataCoverage.COMPLETE,
                previousMs = 0L,
                previousCoverage = DataCoverage.COMPLETE,
                targetYear = 2017,
                earliestRetainedMonth = YearMonth.of(2017, 1),
                reachedRetentionLimit = true,
            )
            assertEquals(ComparisonStatus.UNKNOWN_BASELINE, prunedComparison.status)
            assertNull(prunedComparison.percentDelta)
        } finally {
            retentionDir.deleteRecursively()
        }
    }

    @Test
    fun deterministicGenreProrationConservesMsAndPlaysWithCoverage() {
        val artists = listOf(
            RankedEntry("Artist A", null, null, null, ms = 100L, plays = 5),
            RankedEntry("Artist B", null, null, null, ms = 50L, plays = 2),
        )
        val result = prorateArtistGenres(artists) { name ->
            if (name == "Artist A") listOf("Rock", "Indie", "rock", "Alt", "  ") else emptyList()
        }
        assertEquals(3, result.rankedGenres.size)
        // Sorted keys: alt (idx 0), indie (idx 1), rock (idx 2) -> ms: 34, 33, 33; plays: 2, 2, 1
        assertEquals(100L, result.rankedGenres.sumOf { it.ms })
        assertEquals(5, result.rankedGenres.sumOf { it.plays })
        assertEquals("Alt", result.rankedGenres[0].title)
        assertEquals(34L, result.rankedGenres[0].ms)
        assertEquals(2, result.rankedGenres[0].plays)
        assertEquals("Indie", result.rankedGenres[1].title)
        assertEquals(33L, result.rankedGenres[1].ms)
        assertEquals(2, result.rankedGenres[1].plays)
        assertEquals("Rock", result.rankedGenres[2].title)
        assertEquals(33L, result.rankedGenres[2].ms)
        assertEquals(1, result.rankedGenres[2].plays)

        assertEquals(DataCoverage.PARTIAL, result.coverage.coverage)
        assertEquals(100L, result.coverage.classifiedMs)
        assertEquals(150L, result.coverage.totalArtistMs)
        assertEquals(1, result.coverage.classifiedArtists)
        assertEquals(2, result.coverage.totalArtists)
        assertEquals(1, result.coverage.unclassifiedArtists)
        assertEquals(34.0, result.coverage.sharePercentOf(34L)!!, 0.0001)
    }

    @Test
    fun mostRepeatedSongAccumulatesAcrossDaysAndMonthsAndComebackChecksGaps() {
        val jan = StoredBucket(
            month = "2026-01",
            tracks = listOf(
                TrackEntry(
                    id = "multi",
                    title = "Multi Day Hit",
                    artist = "A",
                    ms = 400_000L,
                    plays = 4,
                    days = mutableMapOf(
                        "2026-01-01" to DayStats(200_000L, 2),
                        "2026-01-05" to DayStats(200_000L, 2),
                    ),
                ),
                TrackEntry(
                    id = "single",
                    title = "Single Day Peak",
                    artist = "B",
                    ms = 400_000L,
                    plays = 4,
                    days = mutableMapOf("2026-01-02" to DayStats(400_000L, 4)),
                ),
                TrackEntry(
                    id = "gap59",
                    title = "Gap 59",
                    artist = "C",
                    ms = 100_000L,
                    plays = 1,
                    days = mutableMapOf("2026-01-01" to DayStats(100_000L, 1)),
                ),
                TrackEntry(
                    id = "gap60",
                    title = "Gap 60",
                    artist = "C",
                    ms = 100_000L,
                    plays = 1,
                    days = mutableMapOf("2026-01-01" to DayStats(100_000L, 1)),
                ),
                TrackEntry(
                    id = "gap61",
                    title = "Gap 61",
                    artist = "C",
                    ms = 100_000L,
                    plays = 1,
                    days = mutableMapOf("2026-01-01" to DayStats(100_000L, 1)),
                ),
            ),
            days = mapOf(1 to 500_000L, 2 to 400_000L, 5 to 200_000L),
        )
        val feb = StoredBucket(
            month = "2026-02",
            tracks = listOf(
                TrackEntry(
                    id = "multi",
                    title = "Multi Day Hit",
                    artist = "A",
                    ms = 200_000L,
                    plays = 2,
                    days = mutableMapOf("2026-02-01" to DayStats(200_000L, 2)),
                ),
            ),
            days = mapOf(1 to 200_000L),
        )
        val details = requireNotNull(annualListeningDetails(listOf(jan, feb), earlierArtists = emptySet()))
        assertEquals("Multi Day Hit", details.mostRepeatedSong)
        assertEquals(6, details.mostRepeatedCount)

        // Comeback boundaries: 59 -> null, 60 -> found, 61 -> found
        val mar59 = StoredBucket(
            month = "2026-03",
            tracks = listOf(TrackEntry("gap59", title = "Gap 59", ms = 100_000L, days = mutableMapOf("2026-03-01" to DayStats(100_000L, 1)))),
        )
        val mar60 = StoredBucket(
            month = "2026-03",
            tracks = listOf(TrackEntry("gap60", title = "Gap 60", ms = 100_000L, days = mutableMapOf("2026-03-02" to DayStats(100_000L, 1)))),
        )
        val mar61 = StoredBucket(
            month = "2026-03",
            tracks = listOf(TrackEntry("gap61", title = "Gap 61", ms = 100_000L, days = mutableMapOf("2026-03-03" to DayStats(100_000L, 1)))),
        )
        assertNull(findComebackHighlight(listOf(mar59), earlierBuckets = listOf(jan)))
        assertEquals(60, findComebackHighlight(listOf(mar60), earlierBuckets = listOf(jan))?.gapDays)
        assertEquals(61, findComebackHighlight(listOf(mar61), earlierBuckets = listOf(jan))?.gapDays)

        // Unknown intermediate legacy bucket suppresses comeback
        val febLegacy = StoredBucket(
            month = "2026-02",
            tracks = listOf(TrackEntry("gap60", title = "Gap 60", ms = 100_000L, plays = 1)), // empty days
        )
        assertNull(findComebackHighlight(listOf(mar60), earlierBuckets = listOf(jan, febLegacy)))
    }

    @Test
    fun localUriResolutionNeverFabricatesUrisAndFlagsHybridSources() = runBlocking {
        val localUri = "content://media/external/audio/media/42"
        val songs = listOf(
            RankedSong(song("local_missing", title = "Deleted"), ms = 100_000L, plays = 1),
            RankedSong(song(localUri, title = "Present"), ms = 120_000L, plays = 1),
            RankedSong(song("dQw4w9WgXcQ", title = "Downloaded"), ms = 150_000L, plays = 1),
        )
        val resolved = resolveLocalTracks(
            songs = songs,
            localTrackIds = setOf("local_missing", localUri, "dQw4w9WgXcQ"),
            localLibrarySongs = listOf(song(localUri, title = "Present", localUri = localUri)),
            downloadedSongs = listOf(song("dQw4w9WgXcQ", title = "Downloaded", localUri = "content://media/external/audio/media/99")),
        )
        assertTrue(resolved[0].isLocalClassified)
        assertNull(resolved[0].resolvedLocalUri)
        assertFalse(resolved[0].playable)

        assertTrue(resolved[1].isLocalClassified)
        assertEquals(localUri, resolved[1].resolvedLocalUri)
        assertTrue(resolved[1].playable)

        assertTrue(resolved[2].isLocalClassified)
        assertEquals("content://media/external/audio/media/99", resolved[2].resolvedLocalUri)
        assertTrue(resolved[2].playable)

        val dir = Files.createTempDirectory("aurelis-p1-hybrid-source").toFile()
        try {
            val now = epochUtc(2026, 12, 18, 15, 10)
            ListeningStats.initForTest(dir, clock = { now }, zone = { utc })
            ListeningStats.record(
                song("dQw4w9WgXcQ", title = "Downloaded", localUri = "content://media/external/audio/media/99"),
                playedMs = 90_000L,
                countsAsPlay = true,
                atMillis = now,
            )
            val summary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(DataCoverage.PARTIAL, summary.coverage.source)
            assertTrue("dQw4w9WgXcQ" in summary.localTrackIds)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun comparisonWindowsHandleZeroBaselineNoPrecedentAndUnknownBaseline() {
        val allTime = comparePeriodTotals(
            period = ReplayPeriod.ALL_TIME,
            today = LocalDate.of(2026, 12, 25),
            currentMs = 120_000L,
            currentCoverage = DataCoverage.COMPLETE,
            previousMs = null,
            previousCoverage = DataCoverage.UNAVAILABLE,
        )
        assertEquals(ComparisonStatus.NO_PRECEDENT, allTime.status)
        assertNull(allTime.percentDelta)

        val zeroBase = comparePeriodTotals(
            period = ReplayPeriod.TODAY,
            today = LocalDate.of(2026, 12, 25),
            currentMs = 120_000L,
            currentCoverage = DataCoverage.COMPLETE,
            previousMs = 0L,
            previousCoverage = DataCoverage.COMPLETE,
        )
        assertEquals(ComparisonStatus.ZERO_BASELINE, zeroBase.status)
        assertEquals(120_000L, zeroBase.deltaMs)
        assertNull(zeroBase.percentDelta)

        val unknownBase = comparePeriodTotals(
            period = ReplayPeriod.THIS_WEEK,
            today = LocalDate.of(2026, 12, 25),
            currentMs = 120_000L,
            currentCoverage = DataCoverage.COMPLETE,
            previousMs = 60_000L,
            previousCoverage = DataCoverage.UNAVAILABLE,
        )
        assertEquals(ComparisonStatus.UNKNOWN_BASELINE, unknownBase.status)
        assertNull(unknownBase.deltaMs)
        assertNull(unknownBase.percentDelta)

        val available = comparePeriodTotals(
            period = ReplayPeriod.TODAY,
            today = LocalDate.of(2026, 12, 25),
            currentMs = 150_000L,
            currentCoverage = DataCoverage.COMPLETE,
            previousMs = 100_000L,
            previousCoverage = DataCoverage.COMPLETE,
        )
        assertEquals(ComparisonStatus.AVAILABLE, available.status)
        assertEquals(50_000L, available.deltaMs)
        assertEquals(50.0, available.percentDelta!!, 0.0001)
    }

    @Test
    fun concurrentWritesFlushAndReadsStayConsistent() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p1-concurrency").toFile()
        try {
            val base = epochUtc(2026, 12, 20, 12, 10)
            ListeningStats.initForTest(dir, clock = { base }, zone = { utc })
            val writers = (0 until 20).map { idx ->
                async(Dispatchers.Default) {
                    ListeningStats.record(
                        song("c$idx", title = "Concurrent $idx", artist = "Artist"),
                        playedMs = 30_000L,
                        countsAsPlay = true,
                        atMillis = base + idx * 1_000L,
                    )
                    if (idx % 5 == 0) ListeningStats.flush()
                }
            }
            val readers = (0 until 5).map {
                async(Dispatchers.Default) {
                    ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
                }
            }
            writers.awaitAll()
            readers.awaitAll()
            val finalSummary = ListeningStats.summary(ReplayPeriod.TODAY, resolveMissingArtistFacts = false)
            assertEquals(600_000L, finalSummary.totalMs)
            assertEquals(20, finalSummary.totalPlays)
            assertEquals(600_000L, finalSummary.hourOfDay[12])
            assertEquals(DataCoverage.COMPLETE, finalSummary.coverage.hours)
        } finally {
            dir.deleteRecursively()
        }
    }
}
