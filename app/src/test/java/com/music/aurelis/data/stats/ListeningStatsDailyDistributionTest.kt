// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.stats

import com.music.aurelis.data.model.Song
import com.music.aurelis.ui.replay.v2.data.DefaultReplayDataEngine
import com.music.aurelis.ui.replay.v2.data.DefaultReplayFactsRepository
import com.music.aurelis.ui.replay.v2.data.ListeningStatsBucketSource
import com.music.aurelis.ui.replay.v2.data.NoOpLocalTrackResolver
import com.music.aurelis.ui.replay.v2.data.ReplayArtistMetadataProvider
import com.music.aurelis.ui.replay.v2.data.ReplayQuery
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAIIntegration
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAiRuntimeProbe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset

class ListeningStatsDailyDistributionTest {

    private val utc = ZoneOffset.UTC

    private fun epochUtc(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute, second).toInstant(utc).toEpochMilli()

    private fun song(id: String, title: String = "Track $id", artist: String = "Artist $id"): Song =
        Song(videoId = id, title = title, artist = artist, thumbnailUrl = null)

    @After
    fun tearDown() {
        ListeningStats.resetForTest()
    }

    @Test
    fun multiDayListeningMatchesExactPerDayTotalsAndOverallSum() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-stats-multiday").toFile()
        try {
            var now = epochUtc(2026, 12, 10, 14, 0, 0)
            ListeningStats.initForTest(dir = dir, clock = { now }, zone = { utc })

            // Day 10: 3 minutes (180_000 ms)
            now = epochUtc(2026, 12, 10, 14, 3, 0)
            ListeningStats.record(song("s1"), playedMs = 180_000L, countsAsPlay = true, atMillis = now)

            // Day 12: 5 minutes (300_000 ms)
            now = epochUtc(2026, 12, 12, 20, 5, 0)
            ListeningStats.record(song("s2"), playedMs = 300_000L, countsAsPlay = true, atMillis = now)

            // Day 15: 2 minutes (120_000 ms) + a short skip (10_000 ms, plays == 0)
            now = epochUtc(2026, 12, 15, 9, 2, 0)
            ListeningStats.record(song("s1"), playedMs = 120_000L, countsAsPlay = true, atMillis = now)
            now = epochUtc(2026, 12, 15, 9, 3, 0)
            ListeningStats.record(song("skip_only"), playedMs = 10_000L, countsAsPlay = false, atMillis = now)

            val summary = ListeningStats.summary(
                period = ReplayPeriod.THIS_MONTH,
                resolveMissingArtistFacts = false,
                month = YearMonth.of(2026, 12),
            )

            assertEquals(600_000L, summary.totalMs)
            assertEquals(180_000L, summary.dailyMs["2026-12-10"])
            assertEquals(300_000L, summary.dailyMs["2026-12-12"])
            assertEquals(120_000L, summary.dailyMs["2026-12-15"])
            assertEquals(summary.totalMs, summary.dailyMs.values.sum())
            assertEquals("2026-12-12", summary.busiestDay)
            assertEquals(300_000L, summary.busiestDayMs)
            assertEquals(summary.totalMs, summary.annual?.months?.sumOf { it.milliseconds })

            val week1Ms = (1..7).sumOf { day -> summary.dailyMs["2026-12-%02d".format(day)] ?: 0L }
            val week2Ms = (8..14).sumOf { day -> summary.dailyMs["2026-12-%02d".format(day)] ?: 0L }
            val week3Ms = (15..21).sumOf { day -> summary.dailyMs["2026-12-%02d".format(day)] ?: 0L }
            val week4Ms = (22..31).sumOf { day -> summary.dailyMs["2026-12-%02d".format(day)] ?: 0L }
            assertEquals(0L, week1Ms)
            assertEquals(480_000L, week2Ms) // Dec 10 + Dec 12
            assertEquals(120_000L, week3Ms) // Dec 15
            assertEquals(0L, week4Ms)
            assertEquals(summary.totalMs, week1Ms + week2Ms + week3Ms + week4Ms)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun midnightCrossingSplitsMillisecondsAcrossBothDays() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-stats-midnight").toFile()
        try {
            var now = epochUtc(2026, 12, 16, 0, 0, 2)
            ListeningStats.initForTest(dir = dir, clock = { now }, zone = { utc })

            // 5s sample ending at 00:00:02 -> 3s on Dec 15 (23:59:57..24:00:00), 2s on Dec 16 (00:00:00..00:00:02)
            ListeningStats.record(song("night"), playedMs = 5_000L, countsAsPlay = true, atMillis = now)

            val summary = ListeningStats.summary(
                period = ReplayPeriod.THIS_MONTH,
                resolveMissingArtistFacts = false,
                month = YearMonth.of(2026, 12),
            )

            assertEquals(5_000L, summary.totalMs)
            assertEquals(3_000L, summary.dailyMs["2026-12-15"])
            assertEquals(2_000L, summary.dailyMs["2026-12-16"])
            assertEquals(summary.totalMs, summary.dailyMs.values.sum())
            assertEquals(3_000L, summary.hourOfDay[23])
            assertEquals(2_000L, summary.hourOfDay[0])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun monthRolloverAndProcessRestartPreserveExactDailyAndMonthlySums() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-stats-rollover-restart").toFile()
        try {
            var now = epochUtc(2026, 12, 31, 23, 50, 0)
            ListeningStats.initForTest(dir = dir, clock = { now }, zone = { utc })

            // Dec 31: 120s
            ListeningStats.record(song("dec_song"), playedMs = 120_000L, countsAsPlay = true, atMillis = now)

            // Cross Dec 31 -> Jan 1 midnight: 6s sample ending 2027-01-01 00:00:04 (2s Dec 31, 4s Jan 1)
            now = epochUtc(2027, 1, 1, 0, 0, 4)
            ListeningStats.record(song("dec_song"), playedMs = 6_000L, countsAsPlay = true, atMillis = now)

            // Flush & simulate full process restart
            ListeningStats.flushAndAwaitForTest()
            ListeningStats.resetForTest()
            ListeningStats.initForTest(dir = dir, clock = { now }, zone = { utc })

            // Record more on Jan 1 after restart
            now = epochUtc(2027, 1, 1, 10, 2, 0)
            ListeningStats.record(song("jan_song"), playedMs = 60_000L, countsAsPlay = true, atMillis = now)

            val dec = ListeningStats.summary(
                period = ReplayPeriod.THIS_MONTH,
                resolveMissingArtistFacts = false,
                month = YearMonth.of(2026, 12),
            )
            val jan = ListeningStats.summary(
                period = ReplayPeriod.THIS_MONTH,
                resolveMissingArtistFacts = false,
                month = YearMonth.of(2027, 1),
            )
            val allTime = ListeningStats.summary(
                period = ReplayPeriod.ALL_TIME,
                resolveMissingArtistFacts = false,
            )

            assertEquals(122_000L, dec.totalMs)
            assertEquals(122_000L, dec.dailyMs["2026-12-31"])
            assertEquals(dec.totalMs, dec.dailyMs.values.sum())

            assertEquals(64_000L, jan.totalMs)
            assertEquals(64_000L, jan.dailyMs["2027-01-01"])
            assertEquals(jan.totalMs, jan.dailyMs.values.sum())

            assertEquals(dec.totalMs + jan.totalMs, allTime.totalMs)
            assertEquals(allTime.totalMs, allTime.dailyMs.values.sum())
            assertEquals(allTime.totalMs, allTime.annual?.months?.sumOf { it.milliseconds })

            // Verify Backup serialization & validation preserves both months
            val exported = ListeningStats.exportAll()
            assertEquals(2, exported.size)
            val backupJson = Json { encodeDefaults = true }.encodeToString(
                Backup.BackupFile.serializer(),
                Backup.BackupFile(listening = exported),
            )
            val parsed = Backup.parse(backupJson)
            assertEquals(2, parsed.listening.size)
            assertEquals(122_000L, parsed.listening.first { it.month == "2026-12" }.days[31])
            assertEquals(64_000L, parsed.listening.first { it.month == "2027-01" }.days[1])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun peakHourMatchesThreeHourBlockAndGenresAreNotLinkedWithoutHourlyEvidence() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-stats-hourly-ai").toFile()
        try {
            val anchorTime = epochUtc(2026, 12, 16, 23, 55, 0)
            ListeningStats.initForTest(dir = dir, clock = { anchorTime }, zone = { utc })

            // Single peak hour = 14 (35m inside 14:15..14:50, block 12h..14h)
            ListeningStats.record(song("h14"), playedMs = 35L * 60_000L, countsAsPlay = true, atMillis = epochUtc(2026, 12, 16, 14, 50, 0))
            // 3h evening block = 21..23 (25m each -> 75m total > 35m single-hour peak)
            ListeningStats.record(song("h21"), playedMs = 25L * 60_000L, countsAsPlay = true, atMillis = epochUtc(2026, 12, 16, 21, 50, 0))
            ListeningStats.record(song("h22"), playedMs = 25L * 60_000L, countsAsPlay = true, atMillis = epochUtc(2026, 12, 16, 22, 50, 0))
            ListeningStats.record(song("h23"), playedMs = 25L * 60_000L, countsAsPlay = true, atMillis = epochUtc(2026, 12, 16, 23, 50, 0))

            val summary = ListeningStats.summary(
                period = ReplayPeriod.TODAY,
                resolveMissingArtistFacts = false,
            )
            assertEquals(35L * 60_000L, summary.hourOfDay[14])
            val blocks = (0 until 24 step 3).map { start ->
                start to (start until start + 3).sumOf { summary.hourOfDay[it] }
            }
            assertEquals(8, blocks.size)
            assertEquals(35L * 60_000L, blocks.single { it.first == 12 }.second)
            assertEquals(75L * 60_000L, blocks.single { it.first == 21 }.second)
            assertEquals(21, blocks.maxBy { it.second }.first)
            assertEquals(14, summary.hourOfDay.indices.maxBy { summary.hourOfDay[it] })

            val emptyMetadata = object : ReplayArtistMetadataProvider {
                override val revision: Int = 1
                override val genresEnabled: Boolean = false
                override fun genresFor(artist: String): List<String> = emptyList()
                override fun imageFor(artist: String): String? = null
                override fun browseIdFor(artist: String): String? = null
            }
            val dataEngine = DefaultReplayDataEngine(
                repository = DefaultReplayFactsRepository(
                    bucketSource = ListeningStatsBucketSource(),
                    artistMetadata = emptyMetadata,
                    localTrackResolver = NoOpLocalTrackResolver,
                ),
            )
            val snapshot = dataEngine.load(
                ReplayQuery(
                    period = ReplayPeriod.TODAY,
                    anchor = LocalDate.of(2026, 12, 16),
                    zone = utc,
                ),
            )
            val readOnlyProbe = object : ReplayAiRuntimeProbe {
                override fun readOnlyIsNeuralReady(): Boolean = false
                override fun is64BitSupported(): Boolean = false
            }
            val insight = ReplayAIIntegration(readOnlyProbe).resolve(
                snapshot = snapshot,
                candidateFactIds = listOf("metric:total_ms", "fake:bpm_128", "fake:peak_genre_link"),
            )
            assertTrue("metric:total_ms" in insight.verifiedFactIds)
            assertFalse("fake:bpm_128" in insight.verifiedFactIds)
            assertFalse("fake:peak_genre_link" in insight.verifiedFactIds)
            assertTrue(insight.isLocalRuleFallback)
            assertFalse(insight.neuralRuntimeActive)
        } finally {
            dir.deleteRecursively()
        }
    }
}
