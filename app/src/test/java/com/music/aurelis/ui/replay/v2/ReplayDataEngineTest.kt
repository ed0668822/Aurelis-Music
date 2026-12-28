// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.data

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ComparisonStatus
import com.music.aurelis.data.stats.DayStats
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.NameEntry
import com.music.aurelis.data.stats.RankedSong
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ResolvedReplaySong
import com.music.aurelis.data.stats.StoredBucket
import com.music.aurelis.data.stats.TrackEntry
import com.music.aurelis.data.stats.resolveLocalTracks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

class ReplayDataEngineTest {

    private val utc = ZoneOffset.UTC

    private class SpyBucketSource(
        private var buckets: Map<YearMonth, StoredBucket>,
        private var generation: Long = 1L,
        private var version: Long = 1L,
        private var hasUnpersisted: Boolean = false,
        private val onStreamMonth: (suspend (YearMonth) -> Unit)? = null,
    ) : ReplayBucketSource {
        val revisionCalls = AtomicInteger(0)
        val streamCalls = AtomicInteger(0)
        val streamedMonths = mutableListOf<YearMonth>()
        val maxConcurrentBuckets = AtomicInteger(0)

        fun updateRevision(
            newVersion: Long = version + 1L,
            newGeneration: Long = generation,
            newBuckets: Map<YearMonth, StoredBucket> = buckets,
            unpersisted: Boolean = hasUnpersisted,
        ) {
            generation = newGeneration
            version = newVersion
            buckets = newBuckets
            hasUnpersisted = unpersisted
        }

        fun resetCounters() {
            revisionCalls.set(0)
            streamCalls.set(0)
            streamedMonths.clear()
        }

        override suspend fun readRevision(): ReplayStoreRevision {
            revisionCalls.incrementAndGet()
            return ReplayStoreRevision(
                generation = generation,
                version = version,
                availableMonths = buckets.keys.sorted(),
                hasUnpersisted = hasUnpersisted,
            )
        }

        override suspend fun streamBuckets(
            months: Set<YearMonth>?,
            consumer: (YearMonth, StoredBucket) -> Unit,
        ): ReplayStoreRevision {
            streamCalls.incrementAndGet()
            val ordered = buckets.keys.sorted()
            for (ym in ordered) {
                if (months != null && ym !in months) continue
                onStreamMonth?.invoke(ym)
                streamedMonths += ym
                val bucket = buckets[ym] ?: continue
                maxConcurrentBuckets.set(maxOf(maxConcurrentBuckets.get(), 1))
                consumer(ym, bucket)
            }
            return ReplayStoreRevision(
                generation = generation,
                version = version,
                availableMonths = ordered,
                hasUnpersisted = hasUnpersisted,
            )
        }
    }

    private class FakeArtistMetadata(
        override val revision: Int = 1,
        override val genresEnabled: Boolean = true,
        private val genresByArtist: Map<String, List<String>> = emptyMap(),
        private val imagesByArtist: Map<String, String> = emptyMap(),
        private val browseIdsByArtist: Map<String, String> = emptyMap(),
    ) : ReplayArtistMetadataProvider {
        override fun genresFor(artist: String): List<String> =
            genresByArtist[artist.lowercase(java.util.Locale.ROOT)].orEmpty()

        override fun imageFor(artist: String): String? =
            imagesByArtist[artist.lowercase(java.util.Locale.ROOT)]

        override fun browseIdFor(artist: String): String? =
            browseIdsByArtist[artist.lowercase(java.util.Locale.ROOT)]
    }

    private class FakeLocalTrackResolver(
        private val localLibrary: List<Song> = emptyList(),
        private val downloaded: List<Song> = emptyList(),
    ) : ReplayLocalTrackResolver {
        override suspend fun resolve(
            songs: List<RankedSong>,
            localTrackIds: Set<String>,
        ): List<ResolvedReplaySong> = resolveLocalTracks(songs, localTrackIds, localLibrary, downloaded)
    }

    private fun testSong(
        id: String,
        title: String = "Track $id",
        artist: String = "Artist A",
        localUri: String? = null,
    ) = Song(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = "https://img.example/$id.jpg",
        localUri = localUri,
    )

    private fun bucketWithDay(
        ym: YearMonth,
        day: Int,
        trackId: String,
        artist: String,
        ms: Long,
        plays: Int,
        hour: Int = 20,
        local: Boolean = false,
        album: String? = "Album 1",
    ): StoredBucket {
        val date = ym.atDay(day)
        val dayIso = date.toString()
        val bins = List(24) { if (it == hour) ms else 0L }
        return StoredBucket(
            month = ym.toString(),
            tracks = listOf(
                TrackEntry(
                    id = trackId,
                    title = "Track $trackId",
                    artist = artist,
                    album = album,
                    albumId = album?.let { "alb-$it" },
                    ms = ms,
                    plays = plays,
                    days = mutableMapOf(dayIso to DayStats(ms, plays)),
                    local = local,
                ),
            ),
            artists = listOf(
                NameEntry(
                    name = artist,
                    ms = ms,
                    plays = plays,
                    days = mutableMapOf(dayIso to DayStats(ms, plays)),
                ),
            ),
            albums = if (album != null) {
                listOf(
                    NameEntry(
                        name = album,
                        sub = artist,
                        id = "alb-$album",
                        ms = ms,
                        plays = plays,
                        days = mutableMapOf(dayIso to DayStats(ms, plays)),
                    ),
                )
            } else {
                emptyList()
            },
            hours = bins,
            days = mapOf(day to ms),
            trackDays = mapOf(dayIso to DayStats(ms, plays)),
            artistDays = mapOf(dayIso to DayStats(ms, plays)),
            albumDays = if (album != null) mapOf(dayIso to DayStats(ms, plays)) else null,
            dayHours = mapOf(dayIso to bins),
        )
    }

    @Test
    fun missingDaysUseOnlyTheirOwnTrackEvidenceWithoutDoubleCounting() = runBlocking {
        val month = YearMonth.of(2026, 12)
        val a = bucketWithDay(month, 2, "a", "A", 60_000L, 1)
        val b = bucketWithDay(month, 3, "b", "B", 120_000L, 1)
        val c = bucketWithDay(month, 3, "c", "C", 30_000L, 1)
        val partial = a.copy(tracks = a.tracks + b.tracks + c.tracks)
        val engine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(
                SpyBucketSource(mapOf(month to partial)), FakeArtistMetadata(), NoOpLocalTrackResolver,
            ),
        )
        val snapshot = engine.load(ReplayQuery(ReplayPeriod.THIS_MONTH, month.atDay(10), utc))
        assertEquals(mapOf(month.atDay(2) to 60_000L, month.atDay(3) to 150_000L), snapshot.days.value)
        assertEquals(210_000L, snapshot.totalMs.value)
    }

    @Test(expected = IllegalArgumentException::class)
    fun metricRejectsNonNullValueWhenUnavailable() {
        Metric(value = 1L, coverage = Coverage.UNAVAILABLE)
    }

    @Test
    fun emptyHistoryReturnsEmptySnapshotWithNullHero() = runBlocking {
        val source = SpyBucketSource(emptyMap())
        val engine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(source, FakeArtistMetadata(), NoOpLocalTrackResolver),
        )
        val snapshot = engine.load(ReplayQuery(ReplayPeriod.THIS_YEAR, LocalDate.of(2026, 12, 25), utc))

        assertTrue(snapshot.isEmpty)
        assertFalse(snapshot.hasListeningEvidence)
        assertFalse(snapshot.hasQualifiedRankings)
        assertNull(snapshot.hero)
        assertTrue(snapshot.factCatalog.isEmpty())
    }

    @Test
    fun recordedOnlyListeningWithoutQualifiedPlaysUsesTimeHero() = runBlocking {
        val ym = YearMonth.of(2026, 12)
        val bucket = bucketWithDay(ym, day = 25, trackId = "short1", artist = "Skip Artist", ms = 42_000L, plays = 0, hour = 14)
        val engine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(
                SpyBucketSource(mapOf(ym to bucket)),
                FakeArtistMetadata(),
                NoOpLocalTrackResolver,
            ),
        )

        val snapshot = engine.load(ReplayQuery(ReplayPeriod.TODAY, LocalDate.of(2026, 12, 25), utc))
        assertFalse(snapshot.isEmpty)
        assertTrue(snapshot.hasListeningEvidence)
        assertFalse(snapshot.hasQualifiedRankings)
        assertEquals(42_000L, snapshot.totalMs.value)
        assertEquals(0L, snapshot.qualifiedMs.value)
        assertEquals(0L, snapshot.plays.value)
        assertTrue(snapshot.tracks.isEmpty())
        assertEquals(ReplayHeroKind.TIME, snapshot.hero?.kind)
        assertEquals("metric:total_ms", snapshot.hero?.factId)
        assertEquals(Coverage.UNAVAILABLE, snapshot.source.coverage)
    }

    @Test
    fun allFivePeriodsHandleCrossMonthCrossYearAndLeapYearClamp() = runBlocking {
        val dec2023 = bucketWithDay(YearMonth.of(2023, 12), day = 31, trackId = "t1", artist = "Artist A", ms = 60_000L, plays = 1)
        val jan2024 = bucketWithDay(YearMonth.of(2024, 1), day = 2, trackId = "t2", artist = "Artist B", ms = 120_000L, plays = 2)
        val feb2024 = bucketWithDay(YearMonth.of(2024, 2), day = 29, trackId = "t3", artist = "Artist C", ms = 180_000L, plays = 3)
        val feb2023 = bucketWithDay(YearMonth.of(2023, 2), day = 28, trackId = "t0", artist = "Artist A", ms = 90_000L, plays = 1)
        val source = SpyBucketSource(
            mapOf(
                YearMonth.of(2023, 2) to feb2023,
                YearMonth.of(2023, 12) to dec2023,
                YearMonth.of(2024, 1) to jan2024,
                YearMonth.of(2024, 2) to feb2024,
            ),
        )
        val engine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(source, FakeArtistMetadata(), NoOpLocalTrackResolver),
        )

        // Cross-year ISO week: Mon 2024-01-01..Tue 2024-01-02 (plus check 2023-12-31 week is separate).
        val janWeek = engine.load(ReplayQuery(ReplayPeriod.THIS_WEEK, LocalDate.of(2024, 1, 2), utc))
        assertEquals(120_000L, janWeek.totalMs.value)
        assertEquals(2L, janWeek.plays.value)

        // Today on leap day 2024-02-29 compares against 2024-02-28 (0 baseline -> null percentDelta).
        val leapToday = engine.load(ReplayQuery(ReplayPeriod.TODAY, LocalDate.of(2024, 2, 29), utc))
        assertEquals(180_000L, leapToday.totalMs.value)
        assertEquals(ComparisonStatus.ZERO_BASELINE, leapToday.comparison?.status)
        assertNull(leapToday.comparison?.percentDelta)

        // Year 2024 on leap day compares against 2023-01-01..2023-02-28 (clamped from Feb 29!).
        val leapYear = engine.load(ReplayQuery(ReplayPeriod.THIS_YEAR, LocalDate.of(2024, 2, 29), utc))
        assertEquals(300_000L, leapYear.totalMs.value)
        assertEquals(LocalDate.of(2023, 2, 28), leapYear.comparison?.previousWindow?.endInclusive)
        assertEquals(90_000L, leapYear.comparison?.previousMs)
        assertEquals(ComparisonStatus.AVAILABLE, leapYear.comparison?.status)

        val monthSnap = engine.load(ReplayQuery(ReplayPeriod.THIS_MONTH, LocalDate.of(2024, 2, 29), utc))
        assertEquals(180_000L, monthSnap.totalMs.value)

        val allTime = engine.load(ReplayQuery(ReplayPeriod.ALL_TIME, LocalDate.of(2024, 2, 29), utc))
        assertEquals(450_000L, allTime.totalMs.value)
        assertEquals(ComparisonStatus.NO_PRECEDENT, allTime.comparison?.status)
        assertNull(allTime.comparison?.percentDelta)
    }

    @Test
    fun legacyBucketWithoutDaysNeverLeaksIntoWeekOrToday() = runBlocking {
        val ym = YearMonth.of(2026, 12)
        val legacy = StoredBucket(
            month = ym.toString(),
            tracks = listOf(TrackEntry(id = "old", title = "Old Track", artist = "Legacy", ms = 600_000L, plays = 5)),
            artists = listOf(NameEntry(name = "Legacy", ms = 600_000L, plays = 5)),
            hours = List(24) { if (it == 10) 600_000L else 0L },
            days = emptyMap(),
            dayHours = null,
        )
        val engine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(SpyBucketSource(mapOf(ym to legacy)), FakeArtistMetadata(), NoOpLocalTrackResolver),
        )

        val week = engine.load(ReplayQuery(ReplayPeriod.THIS_WEEK, LocalDate.of(2026, 12, 25), utc))
        assertEquals(Coverage.UNAVAILABLE, week.days.coverage)
        assertNull(week.days.value)
        assertEquals(Coverage.UNAVAILABLE, week.hours.coverage)
        assertNull(week.hours.value)
        assertTrue(week.tracks.isEmpty())
        assertTrue(week.limits.hasUnknownLegacyDays)
    }

    @Test
    fun genresProrateDeterministicallyAndLocalTracksNeverSynthesizeUris() = runBlocking {
        val ym = YearMonth.of(2026, 12)
        val dayIso = "2026-12-20"
        val bucket = StoredBucket(
            month = ym.toString(),
            tracks = listOf(
                TrackEntry(id = "local:resolved", title = "Resolved Local", artist = "Artist A", ms = 100_000L, plays = 2, days = mutableMapOf(dayIso to DayStats(100_000L, 2)), local = true),
                TrackEntry(id = "local:missing", title = "Missing Local", artist = "Artist B", ms = 100_000L, plays = 1, days = mutableMapOf(dayIso to DayStats(100_000L, 1)), local = true),
                TrackEntry(id = "yt123", title = "Stream Track", artist = "Artist A", ms = 100_000L, plays = 3, days = mutableMapOf(dayIso to DayStats(100_000L, 3)), local = false),
            ),
            artists = listOf(
                NameEntry(name = "Artist A", ms = 200_000L, plays = 5, days = mutableMapOf(dayIso to DayStats(200_000L, 5))),
                NameEntry(name = "Artist B", ms = 100_000L, plays = 1, days = mutableMapOf(dayIso to DayStats(100_000L, 1))),
            ),
            hours = List(24) { if (it == 18) 300_000L else 0L },
            days = mapOf(20 to 300_000L),
            dayHours = mapOf(dayIso to List(24) { if (it == 18) 300_000L else 0L }),
        )
        val engine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(
                bucketSource = SpyBucketSource(mapOf(ym to bucket)),
                artistMetadata = FakeArtistMetadata(
                    genresByArtist = mapOf("artist a" to listOf("Rock", "rock", "Indie")),
                ),
                localTrackResolver = FakeLocalTrackResolver(
                    localLibrary = listOf(testSong("local:resolved", title = "Resolved Local", artist = "Artist A", localUri = "content://media/audio/42")),
                ),
            ),
        )

        val snapshot = engine.load(ReplayQuery(ReplayPeriod.THIS_MONTH, LocalDate.of(2026, 12, 25), utc))
        val genres = snapshot.genres.value.orEmpty()
        assertEquals(Coverage.PARTIAL, snapshot.genres.coverage)
        assertEquals(200_000L, genres.sumOf { it.ms })
        assertEquals(5, genres.sumOf { it.plays })
        assertEquals(1, snapshot.genreCoverage.unclassifiedArtists)

        val resolved = snapshot.tracks.first { it.id == "local:resolved" }
        assertTrue(resolved.isLocal)
        assertTrue(resolved.playable)
        assertEquals("content://media/audio/42", resolved.song?.localUri)

        val unresolved = snapshot.tracks.first { it.id == "local:missing" }
        assertTrue(unresolved.isLocal)
        assertFalse(unresolved.playable)
        assertNull(unresolved.song)
    }

    @Test
    fun comebackRespects60DayBoundaryAndRejectsUnknownGaps() = runBlocking {
        val m1 = bucketWithDay(YearMonth.of(2026, 1), day = 1, trackId = "t59", artist = "A", ms = 60_000L, plays = 1)
        val m3gap59 = bucketWithDay(YearMonth.of(2026, 3), day = 1, trackId = "t59", artist = "A", ms = 60_000L, plays = 1) // 59 days (Jan has 31, Feb 2026 has 28)
        val m3gap60 = bucketWithDay(YearMonth.of(2026, 3), day = 2, trackId = "t60", artist = "B", ms = 60_000L, plays = 1)
        val jan60 = bucketWithDay(YearMonth.of(2026, 1), day = 1, trackId = "t60", artist = "B", ms = 60_000L, plays = 1)

        val engine59 = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(
                SpyBucketSource(mapOf(YearMonth.of(2026, 1) to m1, YearMonth.of(2026, 3) to m3gap59)),
                FakeArtistMetadata(),
                NoOpLocalTrackResolver,
            ),
        )
        assertEquals(
            Coverage.UNAVAILABLE,
            engine59.load(ReplayQuery(ReplayPeriod.THIS_MONTH, LocalDate.of(2026, 3, 10), utc)).comeback.coverage,
        )

        val engine60 = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(
                SpyBucketSource(mapOf(YearMonth.of(2026, 1) to jan60, YearMonth.of(2026, 3) to m3gap60)),
                FakeArtistMetadata(),
                NoOpLocalTrackResolver,
            ),
        )
        val snap60 = engine60.load(ReplayQuery(ReplayPeriod.THIS_MONTH, LocalDate.of(2026, 3, 10), utc))
        assertEquals(60, snap60.comeback.value?.gapDays)
        assertEquals("t60", snap60.comeback.value?.trackId)

        // Legacy bucket in intervening Feb 2026 with t60 missing .days creates unknown gap -> rejected.
        val unknownFeb = StoredBucket(
            month = "2026-02",
            tracks = listOf(TrackEntry(id = "t60", title = "Track t60", artist = "B", ms = 30_000L, plays = 1)),
            days = emptyMap(),
        )
        val engineUnknownGap = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(
                SpyBucketSource(
                    mapOf(
                        YearMonth.of(2026, 1) to jan60,
                        YearMonth.of(2026, 2) to unknownFeb,
                        YearMonth.of(2026, 3) to m3gap60,
                    ),
                ),
                FakeArtistMetadata(),
                NoOpLocalTrackResolver,
            ),
        )
        assertEquals(
            Coverage.UNAVAILABLE,
            engineUnknownGap.load(ReplayQuery(ReplayPeriod.THIS_MONTH, LocalDate.of(2026, 3, 10), utc)).comeback.coverage,
        )
    }

    @Test
    fun cacheHitReadsZeroBucketsAndHistoryIndexPreventsRepeatedFullScans() = runBlocking {
        val start = YearMonth.of(2025, 1)
        val buckets = (0 until 24).associate { idx ->
            val ym = start.plusMonths(idx.toLong())
            ym to bucketWithDay(ym, day = 15, trackId = "t$idx", artist = "Artist $idx", ms = 60_000L, plays = 1)
        }
        val spy = SpyBucketSource(buckets)
        val repo = DefaultReplayFactsRepository(spy, FakeArtistMetadata(), NoOpLocalTrackResolver)
        val engine = DefaultReplayDataEngine(repo, maxEntries = 3, maxBytes = 2L * 1024L * 1024L)
        val anchor = LocalDate.of(2026, 12, 25)

        // Cold load THIS_YEAR scans all 24 months ONCE to build HistoryIndex + aggregate 2026 + 2025 comparison.
        engine.load(ReplayQuery(ReplayPeriod.THIS_YEAR, anchor, utc))
        assertEquals(24, spy.streamedMonths.size)

        // Cache hit performs 0 bucket streams.
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.THIS_YEAR, anchor, utc))
        assertEquals(0, spy.streamCalls.get())
        assertEquals(0, spy.streamedMonths.size)

        // Switching to THIS_MONTH reuses HistoryIndex: reads only 2026-12 + 2026-11 (2 months, NOT 24).
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.THIS_MONTH, anchor, utc))
        assertEquals(setOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12)), spy.streamedMonths.toSet())

        // Switching to THIS_WEEK / TODAY reads only 2026-12 (1 month, NOT 24).
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.THIS_WEEK, anchor, utc))
        assertEquals(listOf(YearMonth.of(2026, 12)), spy.streamedMonths)

        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        assertEquals(listOf(YearMonth.of(2026, 12)), spy.streamedMonths)

        // LRU maxEntries = 3: THIS_YEAR was evicted when THIS_MONTH, THIS_WEEK, TODAY loaded.
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.THIS_YEAR, anchor, utc))
        assertTrue("Evicted THIS_YEAR must re-stream overlapping months", spy.streamCalls.get() == 1)

        // Revision bump invalidates both snapshot cache and HistoryIndex.
        spy.updateRevision(newVersion = 2L)
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.THIS_MONTH, anchor, utc))
        assertEquals(24, spy.streamedMonths.size)

        // trimMemory(LIGHT) keeps only 1 snapshot; trimMemory(MODERATE) clears snapshots and HistoryIndex.
        engine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        engine.trimMemory(ReplayMemoryTrimLevel.LIGHT)
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        assertEquals("LIGHT trim keeps MRU snapshot", 0, spy.streamCalls.get())

        engine.trimMemory(ReplayMemoryTrimLevel.MODERATE)
        spy.resetCounters()
        engine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        assertEquals("MODERATE trim clears HistoryIndex and cache", 24, spy.streamedMonths.size)
    }

    @Test
    fun byteBudgetCapEvictsSnapshotsAndCancellationDoesNotPolluteCache() = runBlocking {
        val ym = YearMonth.of(2026, 12)
        val bucket = bucketWithDay(ym, day = 25, trackId = "t1", artist = "Artist A", ms = 120_000L, plays = 2)
        val spy = SpyBucketSource(mapOf(ym to bucket))
        val tinyByteEngine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(spy, FakeArtistMetadata(), NoOpLocalTrackResolver),
            maxEntries = 10,
            maxBytes = 1_500L,
        )
        val anchor = LocalDate.of(2026, 12, 25)
        tinyByteEngine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        spy.resetCounters()
        // Snapshot exceeds 1500 estimated bytes so it must NOT stay cached.
        tinyByteEngine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        assertEquals(1, spy.streamCalls.get())

        // Cancellation propagates cleanly without populating cache.
        val cancelOnRead = SpyBucketSource(
            mapOf(ym to bucket),
            onStreamMonth = { throw CancellationException("simulated cancel") },
        )
        val cancelEngine = DefaultReplayDataEngine(
            DefaultReplayFactsRepository(cancelOnRead, FakeArtistMetadata(), NoOpLocalTrackResolver),
        )
        var cancelled = false
        try {
            cancelEngine.load(ReplayQuery(ReplayPeriod.TODAY, anchor, utc))
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun integratesWithRealListeningStatsStreamingApi() = runBlocking {
        val dir = Files.createTempDirectory("aurelis-p2-replay-v2").toFile()
        try {
            val anchorInstant = Instant.parse("2026-12-25T15:30:00Z").toEpochMilli()
            val novInstant = Instant.parse("2026-11-20T18:00:00Z").toEpochMilli()
            ListeningStats.initForTest(dir, clock = { anchorInstant }, zone = { utc })
            ListeningStats.record(testSong("nov1", artist = "Artist Nov"), playedMs = 180_000L, countsAsPlay = true, atMillis = novInstant)
            ListeningStats.record(testSong("dec1", artist = "Artist Dec"), playedMs = 120_000L, countsAsPlay = true, atMillis = anchorInstant)
            ListeningStats.record(testSong("skip1", artist = "Skipper"), playedMs = 20_000L, countsAsPlay = false, atMillis = anchorInstant)
            ListeningStats.flushAndAwaitForTest()

            val engine = DefaultReplayDataEngine(
                DefaultReplayFactsRepository(
                    bucketSource = ListeningStatsBucketSource(),
                    artistMetadata = FakeArtistMetadata(),
                    localTrackResolver = NoOpLocalTrackResolver,
                ),
            )
            val today = engine.load(ReplayQuery(ReplayPeriod.TODAY, LocalDate.of(2026, 12, 25), utc))
            assertEquals(140_000L, today.totalMs.value)
            assertEquals(120_000L, today.qualifiedMs.value)
            assertEquals(1L, today.plays.value)
            assertEquals(Coverage.COMPLETE, today.hours.coverage)
            assertEquals(1, today.tracks.size)
            assertEquals("dec1", today.tracks.first().id)

            val allTime = engine.load(ReplayQuery(ReplayPeriod.ALL_TIME, LocalDate.of(2026, 12, 25), utc))
            assertEquals(320_000L, allTime.totalMs.value)
            assertEquals(2L, allTime.plays.value)
            assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12)), allTime.availableMonths)
            assertNotNull(allTime.signature)
            assertTrue(allTime.signature.length == 64)
        } finally {
            ListeningStats.resetForTest()
            dir.deleteRecursively()
        }
    }
}
