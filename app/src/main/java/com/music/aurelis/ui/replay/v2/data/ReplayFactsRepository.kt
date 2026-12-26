// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.data

import android.content.Context
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.COMEBACK_MIN_GAP_DAYS
import com.music.aurelis.data.stats.DataCoverage
import com.music.aurelis.data.stats.GenreCoverage
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.NameEntry
import com.music.aurelis.data.stats.PeriodComparison
import com.music.aurelis.data.stats.RankedEntry
import com.music.aurelis.data.stats.RankedSong
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ResolvedReplaySong
import com.music.aurelis.data.stats.StoredBucket
import com.music.aurelis.data.stats.TrackEntry
import com.music.aurelis.data.stats.computeSourceBreakdown
import com.music.aurelis.data.stats.isLocalTrackEntry
import com.music.aurelis.data.stats.prorateArtistGenres
import com.music.aurelis.data.stats.resolveLocalTracks
import com.music.aurelis.data.stats.safeAddLong
import com.music.aurelis.data.stats.safeSumOrNull
import com.music.aurelis.data.stats.validateDayHours
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Lightweight revision stamp for the underlying monthly listening store. */
data class ReplayStoreRevision(
    val generation: Long,
    val version: Long,
    val availableMonths: List<YearMonth>,
    val hasUnpersisted: Boolean,
)

/** Combined revision stamp spanning durable store state and read-only artist metadata. */
data class ReplayRevisionStamp(
    val storeGeneration: Long,
    val storeVersion: Long,
    val artistFactsRevision: Int,
    val hasUnpersisted: Boolean,
    val availableMonths: List<YearMonth>,
) {
    val cacheKeyPart: String
        get() = "g$storeGeneration:v$storeVersion:a$artistFactsRevision:u${if (hasUnpersisted) 1 else 0}"
}

/** Injectable bucket source supporting single-pass streaming and zero-decode revision checks. */
interface ReplayBucketSource {
    suspend fun readRevision(): ReplayStoreRevision
    suspend fun streamBuckets(
        months: Set<YearMonth>?,
        consumer: (YearMonth, StoredBucket) -> Unit,
    ): ReplayStoreRevision
}

class ListeningStatsBucketSource : ReplayBucketSource {
    override suspend fun readRevision(): ReplayStoreRevision {
        val state = ListeningStats.readStoreState(flushFirst = true)
        return ReplayStoreRevision(
            generation = state.generation,
            version = state.version,
            availableMonths = state.availableMonths,
            hasUnpersisted = state.hasUnpersisted,
        )
    }

    override suspend fun streamBuckets(
        months: Set<YearMonth>?,
        consumer: (YearMonth, StoredBucket) -> Unit,
    ): ReplayStoreRevision {
        val state = ListeningStats.forEachBucketConsistent(
            months = months,
            flushFirst = true,
            consumer = consumer,
        )
        return ReplayStoreRevision(
            generation = state.generation,
            version = state.version,
            availableMonths = state.availableMonths,
            hasUnpersisted = state.hasUnpersisted,
        )
    }
}

/** Strictly read-only artist metadata contract (never triggers network fetches or writes). */
interface ReplayArtistMetadataProvider {
    val revision: Int
    val genresEnabled: Boolean
    fun genresFor(artist: String): List<String>
    fun imageFor(artist: String): String?
    fun browseIdFor(artist: String): String?
}

class ArtistFactsMetadataProvider : ReplayArtistMetadataProvider {
    override val revision: Int get() = ArtistFacts.revision.value
    override val genresEnabled: Boolean get() = ArtistFacts.genresAvailable
    override fun genresFor(artist: String): List<String> = ArtistFacts.genresFor(artist)
    override fun imageFor(artist: String): String? = ArtistFacts.imageFor(artist)
    override fun browseIdFor(artist: String): String? = ArtistFacts.browseIdFor(artist)
}

/** Resolves real local/downloaded URIs by identity without ever synthesizing URIs. */
interface ReplayLocalTrackResolver {
    suspend fun resolve(
        songs: List<RankedSong>,
        localTrackIds: Set<String>,
    ): List<ResolvedReplaySong>
}

class AndroidLocalTrackResolver(context: Context) : ReplayLocalTrackResolver {
    private val appContext = context.applicationContext

    override suspend fun resolve(
        songs: List<RankedSong>,
        localTrackIds: Set<String>,
    ): List<ResolvedReplaySong> {
        if (songs.isEmpty()) return emptyList()
        val localLibrary = try {
            LocalMediaRepository.getLocalMusic(appContext)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        val downloaded = try {
            LocalMediaRepository.getDownloadedSongs(appContext)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        return resolveLocalTracks(
            songs = songs,
            localTrackIds = localTrackIds,
            localLibrarySongs = localLibrary,
            downloadedSongs = downloaded,
        )
    }
}

object NoOpLocalTrackResolver : ReplayLocalTrackResolver {
    override suspend fun resolve(
        songs: List<RankedSong>,
        localTrackIds: Set<String>,
    ): List<ResolvedReplaySong> = resolveLocalTracks(
        songs = songs,
        localTrackIds = localTrackIds,
        localLibrarySongs = emptyList(),
        downloadedSongs = emptyList(),
    )
}

/** Quantified, defensively copied domain facts derived for one [ReplayQuery]. */
data class ReplayFacts(
    val query: ReplayQuery,
    val periodKey: String,
    val range: ReplayRange,
    val revision: ReplayRevisionStamp,
    val totalMs: Metric<Long>,
    val qualifiedMs: Metric<Long>,
    val plays: Metric<Long>,
    val tracks: List<ReplayRow>,
    val artists: List<ReplayRow>,
    val albums: List<ReplayRow>,
    val genres: Metric<List<ReplayRow>>,
    val genreCoverage: GenreCoverage,
    val days: Metric<Map<LocalDate, Long>>,
    val hours: Metric<List<Long>>,
    val comparison: PeriodComparison?,
    val evolution: Metric<List<ReplayEvolutionPoint>>,
    val discovery: Metric<ReplayDiscoverySummary>,
    val comeback: Metric<ReplayComebackFact>,
    val streak: Metric<ReplayStreakFact>,
    val source: Metric<ReplaySourceSummary>,
    val busiestDay: LocalDate?,
    val busiestDayMs: Long,
    val distinctSongs: Int,
    val distinctArtists: Int,
    val distinctAlbums: Int,
    val earliestMonth: YearMonth?,
    val availableMonths: List<YearMonth>,
    val limits: ReplayLimits,
)

interface ReplayFactsRepository {
    suspend fun readRevision(): ReplayRevisionStamp
    suspend fun load(query: ReplayQuery): ReplayFacts
    fun clearCache()
}

/**
 * Streaming repository that avoids loading the full listening history into RAM at once.
 *
 * Uses a single chronological pass on cold load to build a compact revision-keyed [HistoryIndex]
 * (for discovery and comeback queries), then reads only overlapping months on subsequent period
 * switches until the store revision changes or [clearCache] is called.
 */
class DefaultReplayFactsRepository(
    private val bucketSource: ReplayBucketSource,
    private val artistMetadata: ReplayArtistMetadataProvider,
    private val localTrackResolver: ReplayLocalTrackResolver,
    private val maxIndexBytes: Long = DEFAULT_MAX_INDEX_BYTES,
) : ReplayFactsRepository {

    private val indexLock = Any()
    private var cachedIndex: HistoryIndex? = null

    private data class HistoryIndex(
        val generation: Long,
        val version: Long,
        val availableMonths: List<YearMonth>,
        val firstMonthByArtistKey: Map<String, YearMonth>,
        val trackLatestEpochDayByMonth: Map<YearMonth, Map<String, Long>>,
        val legacyNoDayTrackIdsByMonth: Map<YearMonth, Set<String>>,
        val truncatedLegacyTrackMonths: Set<YearMonth>,
        val unknownDayArtistMonths: Set<YearMonth>,
        val estimatedBytes: Long,
    )

    override suspend fun readRevision(): ReplayRevisionStamp {
        val storeRev = bucketSource.readRevision()
        return ReplayRevisionStamp(
            storeGeneration = storeRev.generation,
            storeVersion = storeRev.version,
            artistFactsRevision = artistMetadata.revision,
            hasUnpersisted = storeRev.hasUnpersisted,
            availableMonths = storeRev.availableMonths.toList(),
        )
    }

    override fun clearCache() {
        synchronized(indexLock) {
            cachedIndex = null
        }
    }

    override suspend fun load(query: ReplayQuery): ReplayFacts {
        val initialRev = bucketSource.readRevision()
        val artistRev = artistMetadata.revision
        val availableMonths = initialRev.availableMonths.sorted()
        val earliestRetainedMonth = availableMonths.firstOrNull()
        val initialRange = ReplayPeriodSpec.effectiveRange(
            query = query,
            earliestDate = earliestRetainedMonth?.atDay(1),
        )
        val previousRange = ReplayPeriodSpec.previousRange(query)
        val usesDayFilter = ReplayPeriodSpec.usesDayFiltering(query)

        val currentMonths = ReplayPeriodSpec.monthsOverlapping(initialRange, availableMonths)
        val previousMonths = previousRange?.let { ReplayPeriodSpec.monthsOverlapping(it, availableMonths) }.orEmpty()
        val firstCurrentMonth = initialRange.start?.let { YearMonth.from(it) } ?: earliestRetainedMonth
        val earlierMonths = if (firstCurrentMonth != null) {
            availableMonths.filter { it < firstCurrentMonth }
        } else {
            emptyList()
        }

        val reusableIndex = if (earlierMonths.isNotEmpty() && !initialRev.hasUnpersisted) {
            synchronized(indexLock) {
                cachedIndex?.takeIf {
                    it.generation == initialRev.generation &&
                        it.version == initialRev.version &&
                        it.availableMonths == availableMonths
                }
            }
        } else {
            null
        }

        val shouldBuildIndex = earlierMonths.isNotEmpty() && reusableIndex == null
        val monthsToStream: Set<YearMonth> = when {
            availableMonths.isEmpty() -> emptySet()
            shouldBuildIndex -> availableMonths.toSet()
            else -> LinkedHashSet<YearMonth>(currentMonths.size + previousMonths.size).apply {
                addAll(currentMonths)
                addAll(previousMonths)
            }
        }

        val indexBuilder = if (shouldBuildIndex) HistoryIndexBuilder() else null
        val currentAcc = CurrentAccumulator(initialRange, usesDayFilter)
        val previousAcc = previousRange?.let { PreviousAccumulator(it) }

        val streamRev = if (monthsToStream.isEmpty()) {
            initialRev
        } else {
            bucketSource.streamBuckets(monthsToStream) { ym, bucket ->
                indexBuilder?.add(ym, bucket)
                if (ym in currentMonths) {
                    currentAcc.add(ym, bucket)
                }
                if (previousRange != null && ym in previousMonths) {
                    previousAcc?.add(ym, bucket)
                }
            }
        }

        val finalAvailableMonths = streamRev.availableMonths.sorted()
        val activeIndex = when {
            reusableIndex != null -> reusableIndex
            indexBuilder != null -> {
                val built = indexBuilder.build(streamRev.generation, streamRev.version, finalAvailableMonths)
                if (!streamRev.hasUnpersisted && built.estimatedBytes <= maxIndexBytes) {
                    synchronized(indexLock) {
                        cachedIndex = built
                    }
                }
                built
            }
            else -> null
        }

        val revisionStamp = ReplayRevisionStamp(
            storeGeneration = streamRev.generation,
            storeVersion = streamRev.version,
            artistFactsRevision = artistRev,
            hasUnpersisted = streamRev.hasUnpersisted,
            availableMonths = finalAvailableMonths,
        )

        val rankedSongs = currentAcc.buildRankedSongs()
        val localTrackIds = currentAcc.localTrackIds()
        val resolvedSongs = localTrackResolver.resolve(rankedSongs, localTrackIds)
        val trackRows = resolvedSongs.map { resolved ->
            val song = resolved.rankedSong.song
            ReplayRow(
                id = song.videoId,
                title = song.title,
                ms = resolved.rankedSong.ms,
                plays = resolved.rankedSong.plays,
                subtitle = song.artist.takeIf { it.isNotBlank() },
                artworkUrl = song.thumbnailUrl,
                browseId = song.videoId.takeIf { !resolved.isLocalClassified && it.isNotBlank() },
                isLocal = resolved.isLocalClassified,
                playable = resolved.playable,
                song = if (resolved.playable) song else null,
            )
        }

        val rankedArtists = currentAcc.buildRankedArtists(artistMetadata)
        val artistRows = rankedArtists.map { entry ->
            val key = entry.title.lowercase(Locale.ROOT)
            ReplayRow(
                id = key,
                title = entry.title,
                ms = entry.ms,
                plays = entry.plays,
                subtitle = entry.subtitle,
                artworkUrl = entry.artworkUrl,
                browseId = entry.browseId,
            )
        }

        val rankedAlbums = currentAcc.buildRankedAlbums()
        val albumRows = rankedAlbums.map { entry ->
            val id = ListeningStats.albumKey(entry.browseId, entry.title, entry.subtitle.orEmpty())
            ReplayRow(
                id = id,
                title = entry.title,
                ms = entry.ms,
                plays = entry.plays,
                subtitle = entry.subtitle,
                artworkUrl = entry.artworkUrl,
                browseId = entry.browseId,
            )
        }

        val genreResult = prorateArtistGenres(rankedArtists, artistMetadata::genresFor)
        val genresMetric = if (genreResult.coverage.coverage == DataCoverage.UNAVAILABLE) {
            Metric.unavailable()
        } else {
            val rows = genreResult.rankedGenres.map { entry ->
                ReplayRow(
                    id = entry.title.lowercase(Locale.ROOT),
                    title = entry.title,
                    ms = entry.ms,
                    plays = entry.plays,
                    artworkUrl = entry.artworkUrl,
                )
            }
            Metric(value = rows.toList(), coverage = genreResult.coverage.coverage.toReplayCoverage())
        }

        val totalMsMetric = currentAcc.totalRecordedMsMetric()
        val qualifiedMsMetric = currentAcc.qualifiedMsMetric(rankedSongs)
        val playsCount = rankedSongs.fold(0L) { acc, item -> safeAddLong(acc, item.plays.toLong()) }
        val playsMetric = if (currentAcc.tracksCoverage == Coverage.UNAVAILABLE) {
            Metric.unavailable()
        } else {
            Metric(value = playsCount, coverage = currentAcc.tracksCoverage)
        }

        val daysMetric = currentAcc.daysMetric()
        val hoursMetric = currentAcc.hoursMetric()
        val busiestEntry = daysMetric.value?.entries
            ?.filter { it.value > 0L }
            ?.maxWithOrNull(compareBy<Map.Entry<LocalDate, Long>> { it.value }.thenByDescending { it.key })

        val earliestMonth = currentAcc.earliestActiveMonth
        val effectiveRange = if (query.period == ReplayPeriod.ALL_TIME) {
            ReplayPeriodSpec.effectiveRange(query, earliestDate = earliestMonth?.atDay(1))
        } else {
            initialRange
        }

        val reachedRetentionLimit = finalAvailableMonths.size >= ListeningStats.KEEP_MONTHS
        val comparison = ReplayPeriodSpec.compare(
            query = query,
            currentMs = totalMsMetric.value,
            currentCoverage = totalMsMetric.coverage,
            previousMs = previousAcc?.totalMs(),
            previousCoverage = previousAcc?.coverage() ?: Coverage.UNAVAILABLE,
            earliestDate = earliestMonth?.atDay(1),
            earliestRetainedMonth = finalAvailableMonths.firstOrNull(),
            reachedRetentionLimit = reachedRetentionLimit,
        )

        val evolutionMetric = currentAcc.evolutionMetric(query, effectiveRange, daysMetric)
        val discoveryMetric = buildDiscoveryMetric(
            range = effectiveRange,
            artistRows = artistRows,
            earlierMonths = earlierMonths,
            index = activeIndex,
            sameMonthEarlierArtists = currentAcc.sameMonthEarlierArtists,
            sameMonthEarlierUnknown = currentAcc.sameMonthEarlierUnknown,
        )
        val comebackMetric = buildComebackMetric(
            range = effectiveRange,
            currentAcc = currentAcc,
            index = activeIndex,
            earlierMonths = earlierMonths,
        )
        val streakMetric = buildStreakMetric(daysMetric)
        val sourceMetric = currentAcc.sourceMetric(rankedSongs, localTrackIds)

        val limits = ReplayLimits(
            mayBeTruncated = currentAcc.tracksTruncated || currentAcc.artistsTruncated || currentAcc.albumsTruncated,
            mayHitRetentionLimit = reachedRetentionLimit,
            hasUnknownLegacyDays = currentAcc.hasUnknownLegacyDays(),
            hasUnknownHourlyDetail = hoursMetric.coverage != Coverage.COMPLETE,
        )

        return ReplayFacts(
            query = query,
            periodKey = ReplayPeriodSpec.periodKey(query),
            range = effectiveRange,
            revision = revisionStamp,
            totalMs = totalMsMetric,
            qualifiedMs = qualifiedMsMetric,
            plays = playsMetric,
            tracks = trackRows.toList(),
            artists = artistRows.toList(),
            albums = albumRows.toList(),
            genres = genresMetric,
            genreCoverage = genreResult.coverage,
            days = daysMetric,
            hours = hoursMetric,
            comparison = comparison,
            evolution = evolutionMetric,
            discovery = discoveryMetric,
            comeback = comebackMetric,
            streak = streakMetric,
            source = sourceMetric,
            busiestDay = busiestEntry?.key,
            busiestDayMs = busiestEntry?.value ?: 0L,
            distinctSongs = trackRows.size,
            distinctArtists = artistRows.size,
            distinctAlbums = albumRows.size,
            earliestMonth = earliestMonth,
            availableMonths = finalAvailableMonths,
            limits = limits,
        )
    }

    private fun buildDiscoveryMetric(
        range: ReplayRange,
        artistRows: List<ReplayRow>,
        earlierMonths: List<YearMonth>,
        index: HistoryIndex?,
        sameMonthEarlierArtists: Set<String>,
        sameMonthEarlierUnknown: Boolean,
    ): Metric<ReplayDiscoverySummary> {
        val start = range.start ?: return Metric.unavailable()
        if (earlierMonths.isEmpty() || index == null || sameMonthEarlierUnknown) {
            return Metric.unavailable()
        }
        val startMonth = YearMonth.from(start)
        val newArtists = artistRows.filter { row ->
            val firstSeenMonth = index.firstMonthByArtistKey[row.id]
            val seenInEarlierMonth = firstSeenMonth != null && firstSeenMonth < startMonth
            !seenInEarlierMonth && row.id !in sameMonthEarlierArtists
        }
        val coverage = if (index.unknownDayArtistMonths.any { it in earlierMonths }) {
            Coverage.PARTIAL
        } else {
            Coverage.COMPLETE
        }
        return Metric(
            value = ReplayDiscoverySummary(
                newArtists = newArtists.toList(),
                newArtistCount = newArtists.size,
                earlierHistoryMonths = earlierMonths.size,
                coverage = coverage,
            ),
            coverage = coverage,
        )
    }

    private fun buildComebackMetric(
        range: ReplayRange,
        currentAcc: CurrentAccumulator,
        index: HistoryIndex?,
        earlierMonths: List<YearMonth>,
    ): Metric<ReplayComebackFact> {
        val currentDatesByTrack = currentAcc.trackDatesInRange
        if (currentDatesByTrack.isEmpty()) return Metric.unavailable()

        val startMonth = range.start?.let { YearMonth.from(it) }
        val earlierLatestByTrack = HashMap<String, LocalDate>()
        if (index != null && startMonth != null) {
            for (ym in earlierMonths) {
                val monthMap = index.trackLatestEpochDayByMonth[ym] ?: continue
                monthMap.forEach { (trackId, epochDay) ->
                    val date = LocalDate.ofEpochDay(epochDay)
                    val prev = earlierLatestByTrack[trackId]
                    if (prev == null || date.isAfter(prev)) {
                        earlierLatestByTrack[trackId] = date
                    }
                }
            }
        }
        currentAcc.sameMonthEarlierTrackDates.forEach { (trackId, date) ->
            val prev = earlierLatestByTrack[trackId]
            if (prev == null || date.isAfter(prev)) {
                earlierLatestByTrack[trackId] = date
            }
        }

        fun hasUnknownGap(trackId: String, fromDate: LocalDate, toDate: LocalDate): Boolean {
            var ym = YearMonth.from(fromDate)
            val endYm = YearMonth.from(toDate)
            while (!ym.isAfter(endYm)) {
                val idxLegacy = index?.legacyNoDayTrackIdsByMonth?.get(ym)
                val curLegacy = currentAcc.legacyNoDayTrackIdsByMonth[ym]
                val hasTrackWithoutDays = (idxLegacy != null && trackId in idxLegacy) ||
                    (curLegacy != null && trackId in curLegacy)
                val hasTruncatedLegacy = (index != null && ym in index.truncatedLegacyTrackMonths) ||
                    (ym in currentAcc.truncatedLegacyTrackMonths)
                if (hasTrackWithoutDays || hasTruncatedLegacy) return true
                ym = ym.plusMonths(1)
            }
            return false
        }

        var best: ReplayComebackFact? = null
        var bestMs = -1L

        fun consider(
            trackId: String,
            previousDate: LocalDate,
            returnDate: LocalDate,
            gapDays: Int,
        ) {
            if (gapDays < COMEBACK_MIN_GAP_DAYS) return
            if (hasUnknownGap(trackId, previousDate, returnDate)) return
            val meta = currentAcc.trackMetaById[trackId] ?: return
            if (meta.title.isBlank()) return
            val isBetter = best == null ||
                gapDays > best!!.gapDays ||
                (gapDays == best!!.gapDays && meta.ms > bestMs) ||
                (gapDays == best!!.gapDays && meta.ms == bestMs && trackId < best!!.trackId)
            if (isBetter) {
                best = ReplayComebackFact(
                    trackId = trackId,
                    title = meta.title,
                    artist = meta.artist,
                    artworkUrl = meta.artworkUrl,
                    previousDate = previousDate,
                    returnDate = returnDate,
                    gapDays = gapDays,
                )
                bestMs = meta.ms
            }
        }

        if (earlierLatestByTrack.isNotEmpty()) {
            currentDatesByTrack.forEach { (trackId, dates) ->
                val prevDate = earlierLatestByTrack[trackId] ?: return@forEach
                val earliestCurrent = dates.minOrNull() ?: return@forEach
                val gap = ChronoUnit.DAYS.between(prevDate, earliestCurrent)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                consider(trackId, prevDate, earliestCurrent, gap)
            }
        } else {
            currentDatesByTrack.forEach { (trackId, dates) ->
                val sorted = dates.distinct().sorted()
                if (sorted.size < 2) return@forEach
                var maxGap = 0
                var bestPrev: LocalDate? = null
                var bestCurr: LocalDate? = null
                for (i in 1 until sorted.size) {
                    val prev = sorted[i - 1]
                    val curr = sorted[i]
                    val gap = ChronoUnit.DAYS.between(prev, curr)
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    if (gap >= COMEBACK_MIN_GAP_DAYS && gap > maxGap && !hasUnknownGap(trackId, prev, curr)) {
                        maxGap = gap
                        bestPrev = prev
                        bestCurr = curr
                    }
                }
                if (bestPrev != null && bestCurr != null) {
                    consider(trackId, bestPrev, bestCurr, maxGap)
                }
            }
        }

        val winner = best ?: return Metric.unavailable()
        val coverage = if (currentAcc.tracksTruncated || currentAcc.legacyTracksWithoutDays > 0) {
            Coverage.PARTIAL
        } else {
            Coverage.COMPLETE
        }
        return Metric(value = winner, coverage = coverage)
    }

    private fun buildStreakMetric(daysMetric: Metric<Map<LocalDate, Long>>): Metric<ReplayStreakFact> {
        if (daysMetric.coverage == Coverage.UNAVAILABLE) return Metric.unavailable()
        val activeDays = daysMetric.value?.entries
            ?.filter { it.value > 0L }
            ?.map { it.key }
            ?.sorted()
            .orEmpty()
        if (activeDays.isEmpty()) return Metric.unavailable()

        var runStart = activeDays.first()
        var runEnd = runStart
        var runLength = 1
        var bestStart = runStart
        var bestEnd = runStart
        var bestLength = 1

        for (i in 1 until activeDays.size) {
            val day = activeDays[i]
            if (runEnd.plusDays(1) == day) {
                runEnd = day
                runLength++
            } else {
                runStart = day
                runEnd = day
                runLength = 1
            }
            if (runLength > bestLength) {
                bestLength = runLength
                bestStart = runStart
                bestEnd = runEnd
            }
        }

        return Metric(
            value = ReplayStreakFact(
                days = bestLength,
                startDate = bestStart,
                endDate = bestEnd,
            ),
            coverage = daysMetric.coverage,
        )
    }

    private class HistoryIndexBuilder {
        private val firstMonthByArtistKey = HashMap<String, YearMonth>()
        private val trackLatestEpochDayByMonth = HashMap<YearMonth, HashMap<String, Long>>()
        private val legacyNoDayTrackIdsByMonth = HashMap<YearMonth, HashSet<String>>()
        private val truncatedLegacyTrackMonths = HashSet<YearMonth>()
        private val unknownDayArtistMonths = HashSet<YearMonth>()

        fun add(ym: YearMonth, bucket: StoredBucket) {
            var hasLegacyTrack = false
            for (track in bucket.tracks) {
                if (track.ms <= 0L) continue
                if (track.days.isEmpty()) {
                    hasLegacyTrack = true
                    legacyNoDayTrackIdsByMonth.getOrPut(ym) { HashSet() }.add(track.id)
                } else {
                    var latestDay: Long? = null
                    for ((dateStr, stats) in track.days) {
                        if (stats.ms <= 0L) continue
                        val epoch = parseDate(dateStr)?.toEpochDay() ?: continue
                        if (latestDay == null || epoch > latestDay) {
                            latestDay = epoch
                        }
                    }
                    if (latestDay != null) {
                        val monthMap = trackLatestEpochDayByMonth.getOrPut(ym) { HashMap() }
                        val existing = monthMap[track.id]
                        if (existing == null || latestDay > existing) {
                            monthMap[track.id] = latestDay
                        }
                    }
                }
            }
            if (hasLegacyTrack && bucket.tracks.size >= ListeningStats.MAX_TRACKS) {
                truncatedLegacyTrackMonths += ym
            }

            for (artist in bucket.artists) {
                if (artist.ms <= 0L || artist.name.isBlank()) continue
                val lead = ListeningStats.primaryArtist(artist.name) ?: artist.name
                val key = lead.lowercase(Locale.ROOT)
                val existing = firstMonthByArtistKey[key]
                if (existing == null || ym < existing) {
                    firstMonthByArtistKey[key] = ym
                }
                if (artist.days.isEmpty()) {
                    unknownDayArtistMonths += ym
                }
            }
        }

        fun build(
            generation: Long,
            version: Long,
            availableMonths: List<YearMonth>,
        ): HistoryIndex {
            val artistBytes = firstMonthByArtistKey.size.toLong() * 64L
            val trackDayEntries = trackLatestEpochDayByMonth.values.sumOf { it.size.toLong() }
            val legacyEntries = legacyNoDayTrackIdsByMonth.values.sumOf { it.size.toLong() }
            val estimatedBytes = artistBytes + trackDayEntries * 48L + legacyEntries * 40L +
                availableMonths.size.toLong() * 32L
            return HistoryIndex(
                generation = generation,
                version = version,
                availableMonths = availableMonths,
                firstMonthByArtistKey = firstMonthByArtistKey.toMap(),
                trackLatestEpochDayByMonth = trackLatestEpochDayByMonth.mapValues { it.value.toMap() },
                legacyNoDayTrackIdsByMonth = legacyNoDayTrackIdsByMonth.mapValues { it.value.toSet() },
                truncatedLegacyTrackMonths = truncatedLegacyTrackMonths.toSet(),
                unknownDayArtistMonths = unknownDayArtistMonths.toSet(),
                estimatedBytes = estimatedBytes,
            )
        }
    }

    private data class TrackComebackMeta(
        val title: String,
        val artist: String?,
        val artworkUrl: String?,
        val ms: Long,
    )

    private class MonthSummary(
        val ms: Long,
        val plays: Int,
        val coverage: Coverage,
    )

    private class CurrentAccumulator(
        private val range: ReplayRange,
        private val usesDayFilter: Boolean,
    ) {
        private val tracks = HashMap<String, TrackEntry>()
        private val artists = HashMap<String, NameEntry>()
        private val albums = HashMap<String, NameEntry>()
        private val recordedDailyMs = LinkedHashMap<LocalDate, Long>()
        private val trackDaysMsByDate = HashMap<LocalDate, Long>()
        private val monthlyHours = LongArray(24)
        private val dayHoursByDate = HashMap<LocalDate, LongArray>()
        private val monthSummaries = HashMap<YearMonth, MonthSummary>()

        val trackDatesInRange = HashMap<String, MutableList<LocalDate>>()
        val trackMetaById = HashMap<String, TrackComebackMeta>()
        val sameMonthEarlierTrackDates = HashMap<String, LocalDate>()
        val sameMonthEarlierArtists = HashSet<String>()
        var sameMonthEarlierUnknown: Boolean = false
        val legacyNoDayTrackIdsByMonth = HashMap<YearMonth, HashSet<String>>()
        val truncatedLegacyTrackMonths = HashSet<YearMonth>()

        var earliestActiveMonth: YearMonth? = null
        var recordedTracksTotalMs: Long = 0L
        var recordedDaysTotalMs: Long = 0L
        var tracksTruncated: Boolean = false
        var artistsTruncated: Boolean = false
        var albumsTruncated: Boolean = false
        var legacyTracksWithoutDays: Int = 0
        private var tracksWithDays: Int = 0
        private var legacyArtistsWithoutDays: Int = 0
        private var artistsWithDays: Int = 0
        private var legacyAlbumsWithoutDays: Int = 0
        private var albumsWithDays: Int = 0
        private var legacyBucketsWithoutDays: Int = 0
        private var bucketsWithDays: Int = 0
        private var invalidDayHoursEntries: Int = 0
        private var monthlyHoursAvailableCount: Int = 0
        private var monthlyHoursMissingCount: Int = 0
        private var monthlyHoursPartialCount: Int = 0
        private var monthlyHoursInvalid: Boolean = false

        fun add(ym: YearMonth, bucket: StoredBucket) {
            if (bucket.tracks.size >= ListeningStats.MAX_TRACKS) tracksTruncated = true
            if (bucket.artists.size >= ListeningStats.MAX_NAMES) artistsTruncated = true
            if (bucket.albums.size >= ListeningStats.MAX_NAMES) albumsTruncated = true

            val start = range.start
            val end = range.endInclusive

            var hasLegacyTrackInBucket = false
            var bucketHasTrackWithMs = false
            var bucketHasDayTrack = false
            var bucketTracksRecordedMs = 0L
            var bucketTracksPlays = 0
            for (entry in bucket.tracks) {
                if (entry.ms > 0L) bucketHasTrackWithMs = true
                if (entry.ms > 0L && entry.days.isEmpty()) {
                    hasLegacyTrackInBucket = true
                    legacyTracksWithoutDays++
                    legacyNoDayTrackIdsByMonth.getOrPut(ym) { HashSet() }.add(entry.id)
                }
                if (entry.ms > 0L && entry.days.isNotEmpty()) {
                    bucketHasDayTrack = true
                }
                tracks.merge(entry.id, entry.deepCopy()) { a, b -> a.also { it.absorb(b) } }
                if (!usesDayFilter) {
                    bucketTracksRecordedMs = safeAddLong(bucketTracksRecordedMs, entry.ms)
                    bucketTracksPlays = (bucketTracksPlays.toLong() + entry.plays.coerceAtLeast(0).toLong())
                        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                }
                var inRangeMsForTrack = 0L
                for ((dateStr, stats) in entry.days) {
                    if (stats.ms <= 0L) continue
                    val date = parseDate(dateStr) ?: continue
                    if (start != null && date.isBefore(start)) {
                        val prev = sameMonthEarlierTrackDates[entry.id]
                        if (prev == null || date.isAfter(prev)) {
                            sameMonthEarlierTrackDates[entry.id] = date
                        }
                        continue
                    }
                    if (!date.isAfter(end)) {
                        trackDatesInRange.getOrPut(entry.id) { mutableListOf() }.add(date)
                        inRangeMsForTrack = safeAddLong(inRangeMsForTrack, stats.ms)
                    }
                }
                if (inRangeMsForTrack > 0L && entry.title.isNotBlank()) {
                    val prev = trackMetaById[entry.id]
                    val artist = entry.artist.takeIf { it.isNotBlank() } ?: prev?.artist
                    val art = entry.art ?: prev?.artworkUrl
                    trackMetaById[entry.id] = TrackComebackMeta(
                        title = entry.title,
                        artist = artist,
                        artworkUrl = art,
                        ms = safeAddLong(prev?.ms ?: 0L, inRangeMsForTrack),
                    )
                }
            }
            if (bucketHasDayTrack) tracksWithDays++
            if (hasLegacyTrackInBucket && bucket.tracks.size >= ListeningStats.MAX_TRACKS) {
                truncatedLegacyTrackMonths += ym
            }

            var hasArtistWithoutDays = false
            var hasArtistWithDays = false
            for (entry in bucket.artists) {
                val leadName = ListeningStats.primaryArtist(entry.name) ?: entry.name
                val leadKey = leadName.lowercase(Locale.ROOT)
                val copy = entry.deepCopy(name = leadName)
                artists.merge(leadKey, copy) { a, b -> a.also { it.absorb(b) } }
                if (entry.ms > 0L) {
                    if (entry.days.isEmpty()) {
                        hasArtistWithoutDays = true
                        if (start != null && YearMonth.from(start) == ym && start.dayOfMonth > 1) {
                            sameMonthEarlierUnknown = true
                        }
                    } else {
                        hasArtistWithDays = true
                        if (start != null && YearMonth.from(start) == ym && start.dayOfMonth > 1) {
                            val seenEarlier = entry.days.entries.any { (dateStr, stats) ->
                                stats.ms > 0L && parseDate(dateStr)?.isBefore(start) == true
                            }
                            if (seenEarlier) sameMonthEarlierArtists += leadKey
                        }
                    }
                }
            }
            if (hasArtistWithoutDays) legacyArtistsWithoutDays++
            if (hasArtistWithDays) artistsWithDays++

            if (bucket.albums.any { it.ms > 0L && it.days.isEmpty() }) legacyAlbumsWithoutDays++
            if (bucket.albums.any { it.ms > 0L && it.days.isNotEmpty() }) albumsWithDays++
            for (entry in bucket.albums) {
                val key = ListeningStats.albumKey(entry.id, entry.name, entry.sub.orEmpty())
                albums.merge(key, entry.deepCopy()) { a, b -> a.also { it.absorb(b) } }
            }

            var bucketDaysRecordedMs = 0L
            for ((day, ms) in bucket.days) {
                if (ms < 0L || day !in 1..ym.lengthOfMonth()) continue
                val date = ym.atDay(day)
                val inRange = (start == null || !date.isBefore(start)) && !date.isAfter(end)
                if (!inRange) continue
                bucketDaysRecordedMs = safeAddLong(bucketDaysRecordedMs, ms)
                if (ms > 0L) {
                    recordedDailyMs[date] = safeAddLong(recordedDailyMs[date] ?: 0L, ms)
                }
            }
            if (usesDayFilter) {
                bucket.trackDays?.forEach { (dateStr, stats) ->
                    if (stats.ms <= 0L) return@forEach
                    val date = parseDate(dateStr) ?: return@forEach
                    if ((start == null || !date.isBefore(start)) && !date.isAfter(end)) {
                        trackDaysMsByDate[date] = safeAddLong(trackDaysMsByDate[date] ?: 0L, stats.ms)
                    }
                }
            }

            val hasDayEvidence = bucket.days.isNotEmpty() || bucketHasDayTrack
            if (bucketHasTrackWithMs && !hasDayEvidence) {
                legacyBucketsWithoutDays++
            } else if (hasDayEvidence) {
                bucketsWithDays++
            }

            if (usesDayFilter) {
                val validated = validateDayHours(bucket.month, bucket.dayHours)
                invalidDayHoursEntries += validated.invalidEntries
                var anyPositiveDayHour = false
                for ((date, bins) in validated.validByDate) {
                    if ((start != null && date.isBefore(start)) || date.isAfter(end)) continue
                    val target = dayHoursByDate.getOrPut(date) { LongArray(24) }
                    for (h in 0 until 24) {
                        if (bins[h] > 0L) anyPositiveDayHour = true
                        target[h] = safeAddLong(target[h], bins[h])
                    }
                }
                if (anyPositiveDayHour || bucketDaysRecordedMs > 0L || bucketHasDayTrack) {
                    if (earliestActiveMonth == null || ym < earliestActiveMonth!!) {
                        earliestActiveMonth = ym
                    }
                }
            } else {
                recordedTracksTotalMs = safeAddLong(recordedTracksTotalMs, bucketTracksRecordedMs)
                recordedDaysTotalMs = safeAddLong(recordedDaysTotalMs, bucketDaysRecordedMs)
                val bucketRecorded = maxOf(bucketDaysRecordedMs, bucketTracksRecordedMs)
                if (bucketRecorded > 0L) {
                    val monthCov = if (bucket.tracks.size >= ListeningStats.MAX_TRACKS) {
                        Coverage.PARTIAL
                    } else {
                        Coverage.COMPLETE
                    }
                    monthSummaries[ym] = MonthSummary(
                        ms = bucketRecorded,
                        plays = bucketTracksPlays,
                        coverage = monthCov,
                    )
                    if (earliestActiveMonth == null || ym < earliestActiveMonth!!) {
                        earliestActiveMonth = ym
                    }
                }
                val validHoursSum = if (bucket.hours.size == 24) safeSumOrNull(bucket.hours) else null
                when {
                    validHoursSum == null -> monthlyHoursInvalid = true
                    bucketRecorded == 0L -> if (validHoursSum > 0L) {
                        for (h in 0 until 24) monthlyHours[h] = safeAddLong(monthlyHours[h], bucket.hours[h])
                        monthlyHoursPartialCount++
                    }
                    validHoursSum == bucketRecorded ||
                        (bucket.tracks.size >= ListeningStats.MAX_TRACKS && validHoursSum >= bucketRecorded) -> {
                        for (h in 0 until 24) monthlyHours[h] = safeAddLong(monthlyHours[h], bucket.hours[h])
                        monthlyHoursAvailableCount++
                    }
                    validHoursSum == 0L -> monthlyHoursMissingCount++
                    else -> {
                        for (h in 0 until 24) monthlyHours[h] = safeAddLong(monthlyHours[h], bucket.hours[h])
                        monthlyHoursPartialCount++
                    }
                }
            }
        }

        val tracksCoverage: Coverage
            get() = if (usesDayFilter) {
                when {
                    legacyTracksWithoutDays > 0 && tracksWithDays == 0 -> Coverage.UNAVAILABLE
                    legacyTracksWithoutDays > 0 || tracksTruncated -> Coverage.PARTIAL
                    else -> Coverage.COMPLETE
                }
            } else {
                if (tracksTruncated) Coverage.PARTIAL else Coverage.COMPLETE
            }

        private val artistsCoverage: Coverage
            get() = if (usesDayFilter) {
                when {
                    legacyArtistsWithoutDays > 0 && artistsWithDays == 0 -> Coverage.UNAVAILABLE
                    legacyArtistsWithoutDays > 0 || artistsTruncated -> Coverage.PARTIAL
                    else -> Coverage.COMPLETE
                }
            } else {
                if (artistsTruncated) Coverage.PARTIAL else Coverage.COMPLETE
            }

        private val albumsCoverage: Coverage
            get() = if (usesDayFilter) {
                when {
                    legacyAlbumsWithoutDays > 0 && albumsWithDays == 0 -> Coverage.UNAVAILABLE
                    legacyAlbumsWithoutDays > 0 || albumsTruncated -> Coverage.PARTIAL
                    else -> Coverage.COMPLETE
                }
            } else {
                if (albumsTruncated) Coverage.PARTIAL else Coverage.COMPLETE
            }

        fun hasUnknownLegacyDays(): Boolean = if (usesDayFilter) {
            legacyBucketsWithoutDays > 0 ||
                legacyTracksWithoutDays > 0 ||
                legacyArtistsWithoutDays > 0 ||
                legacyAlbumsWithoutDays > 0
        } else {
            legacyBucketsWithoutDays > 0
        }

        fun buildRankedSongs(): List<RankedSong> {
            val pair = if (usesDayFilter) range.start!! to range.endInclusive else null
            return if (pair != null) {
                tracks.values
                    .mapNotNull { entry ->
                        val (ms, plays) = entry.weekRange(pair)
                        if (ms > 0L && plays > 0) Triple(entry, ms, plays) else null
                    }
                    .sortedWith(
                        compareByDescending<Triple<TrackEntry, Long, Int>> { it.third }
                            .thenByDescending { it.second }
                            .thenBy { it.first.id },
                    )
                    .map { (entry, ms, plays) -> RankedSong(entry.toSong(), ms, plays) }
            } else {
                tracks.values
                    .filter { it.ms > 0L && it.plays > 0 }
                    .sortedWith(
                        compareByDescending<TrackEntry> { it.plays }
                            .thenByDescending { it.ms }
                            .thenBy { it.id },
                    )
                    .map { entry -> RankedSong(entry.toSong(), entry.ms, entry.plays) }
            }
        }

        fun buildRankedArtists(metadata: ReplayArtistMetadataProvider): List<RankedEntry> {
            val pair = if (usesDayFilter) range.start!! to range.endInclusive else null
            return if (pair != null) {
                artists.values
                    .mapNotNull { entry ->
                        val (ms, plays) = entry.weekRange(pair)
                        if (ms > 0L && plays > 0) Triple(entry, ms, plays) else null
                    }
                    .sortedWith(
                        compareByDescending<Triple<NameEntry, Long, Int>> { it.third }
                            .thenByDescending { it.second }
                            .thenBy { it.first.name.lowercase(Locale.ROOT) },
                    )
                    .map { (entry, ms, plays) ->
                        RankedEntry(
                            title = entry.name,
                            subtitle = entry.sub,
                            artworkUrl = metadata.imageFor(entry.name) ?: entry.art,
                            browseId = entry.id ?: metadata.browseIdFor(entry.name),
                            ms = ms,
                            plays = plays,
                        )
                    }
            } else {
                artists.values
                    .filter { it.ms > 0L && it.plays > 0 }
                    .sortedWith(
                        compareByDescending<NameEntry> { it.plays }
                            .thenByDescending { it.ms }
                            .thenBy { it.name.lowercase(Locale.ROOT) },
                    )
                    .map { entry ->
                        RankedEntry(
                            title = entry.name,
                            subtitle = entry.sub,
                            artworkUrl = metadata.imageFor(entry.name) ?: entry.art,
                            browseId = entry.id ?: metadata.browseIdFor(entry.name),
                            ms = entry.ms,
                            plays = entry.plays,
                        )
                    }
            }
        }

        fun buildRankedAlbums(): List<RankedEntry> {
            val pair = if (usesDayFilter) range.start!! to range.endInclusive else null
            return if (pair != null) {
                albums.values
                    .mapNotNull { entry ->
                        val (ms, plays) = entry.weekRange(pair)
                        if (ms > 0L && plays > 0) Triple(entry, ms, plays) else null
                    }
                    .sortedWith(
                        compareByDescending<Triple<NameEntry, Long, Int>> { it.third }
                            .thenByDescending { it.second }
                            .thenBy { ListeningStats.albumKey(it.first.id, it.first.name, it.first.sub.orEmpty()) },
                    )
                    .map { (entry, ms, plays) ->
                        RankedEntry(entry.name, entry.sub, entry.art, entry.id, ms, plays)
                    }
            } else {
                albums.values
                    .filter { it.ms > 0L && it.plays > 0 }
                    .sortedWith(
                        compareByDescending<NameEntry> { it.plays }
                            .thenByDescending { it.ms }
                            .thenBy { ListeningStats.albumKey(it.id, it.name, it.sub.orEmpty()) },
                    )
                    .map { entry ->
                        RankedEntry(entry.name, entry.sub, entry.art, entry.id, entry.ms, entry.plays)
                    }
            }
        }

        fun localTrackIds(): Set<String> {
            val pair = if (usesDayFilter) range.start!! to range.endInclusive else null
            return tracks.values
                .filter { entry ->
                    isLocalTrackEntry(entry) && (pair == null || entry.weekRange(pair).first > 0L)
                }
                .mapTo(LinkedHashSet()) { it.id }
        }

        fun totalRecordedMsMetric(): Metric<Long> {
            val pair = if (usesDayFilter) range.start!! to range.endInclusive else null
            if (pair != null) {
                val trackRangeMs = tracks.values.fold(0L) { acc, entry ->
                    safeAddLong(acc, entry.weekRange(pair).first)
                }
                val daysRangeMs = recordedDailyMs.values.fold(0L, ::safeAddLong)
                val trackDaysMs = trackDaysMsByDate.values.fold(0L, ::safeAddLong)
                val dayHoursMs = dayHoursByDate.values.fold(0L) { acc, bins ->
                    safeAddLong(acc, bins.fold(0L, ::safeAddLong))
                }
                val best = maxOf(trackRangeMs, daysRangeMs, trackDaysMs, dayHoursMs)
                val cov = daysMetric().coverage
                return if (best == 0L && cov == Coverage.UNAVAILABLE) {
                    Metric.unavailable()
                } else {
                    Metric(value = best, coverage = if (cov == Coverage.UNAVAILABLE) Coverage.PARTIAL else cov)
                }
            }
            val best = maxOf(recordedTracksTotalMs, recordedDaysTotalMs)
            val cov = if (tracksTruncated) Coverage.PARTIAL else Coverage.COMPLETE
            return Metric(value = best, coverage = cov)
        }

        fun qualifiedMsMetric(rankedSongs: List<RankedSong>): Metric<Long> {
            if (tracksCoverage == Coverage.UNAVAILABLE) return Metric.unavailable()
            val qualified = rankedSongs.fold(0L) { acc, item -> safeAddLong(acc, item.ms) }
            return Metric(value = qualified, coverage = tracksCoverage)
        }

        fun daysMetric(): Metric<Map<LocalDate, Long>> {
            val coverage = if (usesDayFilter) {
                when {
                    legacyBucketsWithoutDays > 0 && bucketsWithDays == 0 && recordedDailyMs.isEmpty() ->
                        Coverage.UNAVAILABLE
                    legacyBucketsWithoutDays > 0 || legacyTracksWithoutDays > 0 || tracksTruncated ->
                        Coverage.PARTIAL
                    else -> Coverage.COMPLETE
                }
            } else {
                when {
                    legacyBucketsWithoutDays > 0 && bucketsWithDays == 0 && recordedDailyMs.isEmpty() ->
                        Coverage.UNAVAILABLE
                    legacyBucketsWithoutDays > 0 || tracksTruncated ->
                        Coverage.PARTIAL
                    else -> Coverage.COMPLETE
                }
            }
            if (coverage == Coverage.UNAVAILABLE) return Metric.unavailable()

            // Prefer recordedDailyMs (includes non-qualified listens), falling back to track-day sums.
            val merged = sortedMapOf<LocalDate, Long>()
            recordedDailyMs.forEach { (date, ms) ->
                if (ms > 0L) merged[date] = ms
            }
            if (merged.isEmpty()) {
                val pair = range.start to range.endInclusive
                tracks.values.forEach { entry ->
                    entry.days.forEach { (dateStr, stats) ->
                        if (stats.ms <= 0L) return@forEach
                        val date = parseDate(dateStr) ?: return@forEach
                        if ((pair.first == null || !date.isBefore(pair.first)) && !date.isAfter(pair.second)) {
                            merged[date] = safeAddLong(merged[date] ?: 0L, stats.ms)
                        }
                    }
                }
            }
            return Metric(value = merged.toMap(), coverage = coverage)
        }

        fun hoursMetric(): Metric<List<Long>> {
            if (usesDayFilter) {
                val rangeHours = LongArray(24)
                val activeDates = sortedSetOf<LocalDate>()
                val expectedByDate = HashMap<LocalDate, Long>()
                val start = range.start!!
                val end = range.endInclusive

                recordedDailyMs.forEach { (d, ms) ->
                    if (ms > 0L && !d.isBefore(start) && !d.isAfter(end)) {
                        activeDates += d
                        expectedByDate[d] = maxOf(expectedByDate[d] ?: 0L, ms)
                    }
                }
                trackDaysMsByDate.forEach { (d, ms) ->
                    if (ms > 0L && !d.isBefore(start) && !d.isAfter(end)) {
                        activeDates += d
                        expectedByDate[d] = maxOf(expectedByDate[d] ?: 0L, ms)
                    }
                }
                trackDatesInRange.values.forEach { dates ->
                    dates.forEach { d ->
                        if (!d.isBefore(start) && !d.isAfter(end)) activeDates += d
                    }
                }
                dayHoursByDate.forEach { (d, bins) ->
                    if (!d.isBefore(start) && !d.isAfter(end) && (safeSumOrNull(bins.toList()) ?: 0L) > 0L) {
                        activeDates += d
                    }
                }

                var missingDays = 0
                var partialDays = 0
                var completeDays = 0
                for (d in activeDates) {
                    val expectedMs = expectedByDate[d] ?: 0L
                    val bins = dayHoursByDate[d]
                    if (bins == null) {
                        missingDays++
                        continue
                    }
                    val binSum = safeSumOrNull(bins.toList())
                    if (binSum == null) {
                        missingDays++
                        continue
                    }
                    for (h in 0 until 24) rangeHours[h] = safeAddLong(rangeHours[h], bins[h])
                    if (expectedMs > 0L && binSum != expectedMs) {
                        partialDays++
                    } else {
                        completeDays++
                    }
                }
                val daysCov = daysMetric().coverage
                val coverage = when {
                    activeDates.isEmpty() ->
                        if (daysCov == Coverage.COMPLETE && invalidDayHoursEntries == 0) {
                            Coverage.COMPLETE
                        } else {
                            Coverage.UNAVAILABLE
                        }
                    completeDays == 0 && partialDays == 0 -> Coverage.UNAVAILABLE
                    missingDays == 0 && partialDays == 0 && invalidDayHoursEntries == 0 -> Coverage.COMPLETE
                    else -> Coverage.PARTIAL
                }
                return if (coverage == Coverage.UNAVAILABLE) {
                    Metric.unavailable()
                } else {
                    Metric(value = rangeHours.toList(), coverage = coverage)
                }
            }

            val coverage = when {
                monthlyHoursAvailableCount == 0 &&
                    monthlyHoursPartialCount == 0 &&
                    (monthlyHoursMissingCount > 0 || monthlyHoursInvalid) -> Coverage.UNAVAILABLE
                monthlyHoursMissingCount > 0 || monthlyHoursPartialCount > 0 || monthlyHoursInvalid ->
                    Coverage.PARTIAL
                else -> Coverage.COMPLETE
            }
            return if (coverage == Coverage.UNAVAILABLE) {
                Metric.unavailable()
            } else {
                Metric(value = monthlyHours.toList(), coverage = coverage)
            }
        }

        fun evolutionMetric(
            query: ReplayQuery,
            effectiveRange: ReplayRange,
            daysMetric: Metric<Map<LocalDate, Long>>,
        ): Metric<List<ReplayEvolutionPoint>> = when (query.period) {
            ReplayPeriod.TODAY -> Metric.unavailable()
            ReplayPeriod.THIS_WEEK, ReplayPeriod.THIS_MONTH -> {
                if (daysMetric.coverage == Coverage.UNAVAILABLE) {
                    Metric.unavailable()
                } else {
                    val start = effectiveRange.start ?: return Metric.unavailable()
                    val end = effectiveRange.endInclusive
                    val dailyValues = daysMetric.value.orEmpty()
                    val points = mutableListOf<ReplayEvolutionPoint>()
                    var cursor = start
                    while (!cursor.isAfter(end)) {
                        val ms = dailyValues[cursor] ?: 0L
                        points += ReplayEvolutionPoint(
                            key = cursor.toString(),
                            startDate = cursor,
                            endDate = cursor,
                            ms = ms,
                            plays = 0,
                            coverage = daysMetric.coverage,
                        )
                        cursor = cursor.plusDays(1)
                    }
                    Metric(value = points.toList(), coverage = daysMetric.coverage)
                }
            }
            ReplayPeriod.THIS_YEAR, ReplayPeriod.ALL_TIME -> {
                val startMonth = if (query.period == ReplayPeriod.THIS_YEAR) {
                    YearMonth.of(query.targetYear ?: query.anchor.year, 1)
                } else {
                    earliestActiveMonth ?: return Metric.unavailable()
                }
                val endMonth = YearMonth.from(effectiveRange.endInclusive)
                val points = mutableListOf<ReplayEvolutionPoint>()
                var cursor = startMonth
                var anyPartial = false
                while (!cursor.isAfter(endMonth)) {
                    val summary = monthSummaries[cursor]
                    if (summary != null && summary.coverage == Coverage.PARTIAL) anyPartial = true
                    points += ReplayEvolutionPoint(
                        key = cursor.toString(),
                        startDate = cursor.atDay(1),
                        endDate = if (cursor == endMonth && effectiveRange.endInclusive < cursor.atEndOfMonth()) {
                            effectiveRange.endInclusive
                        } else {
                            cursor.atEndOfMonth()
                        },
                        ms = summary?.ms ?: 0L,
                        plays = summary?.plays ?: 0,
                        coverage = summary?.coverage ?: Coverage.COMPLETE,
                    )
                    cursor = cursor.plusMonths(1)
                }
                val coverage = if (anyPartial || tracksTruncated) Coverage.PARTIAL else Coverage.COMPLETE
                Metric(value = points.toList(), coverage = coverage)
            }
        }

        fun sourceMetric(
            rankedSongs: List<RankedSong>,
            localTrackIds: Set<String>,
        ): Metric<ReplaySourceSummary> {
            val breakdown = if (usesDayFilter) {
                val pair = range.start!! to range.endInclusive
                var localMs = 0L
                var localPlays = 0
                var localTracks = 0
                var streamingMs = 0L
                var streamingPlays = 0
                var streamingTracks = 0
                for (entry in tracks.values) {
                    val (ms, plays) = entry.weekRange(pair)
                    if (ms <= 0L || plays <= 0) continue
                    if (isLocalTrackEntry(entry)) {
                        localMs = safeAddLong(localMs, ms)
                        localPlays += plays
                        localTracks++
                    } else {
                        streamingMs = safeAddLong(streamingMs, ms)
                        streamingPlays += plays
                        streamingTracks++
                    }
                }
                com.music.aurelis.data.stats.ReplaySourceBreakdown(
                    localMs = localMs,
                    localPlays = localPlays,
                    localTracks = localTracks,
                    streamingMs = streamingMs,
                    streamingPlays = streamingPlays,
                    streamingTracks = streamingTracks,
                )
            } else {
                computeSourceBreakdown(tracks.values)
            }
            if (breakdown.totalMs <= 0L) return Metric.unavailable()

            val hasHybrid = rankedSongs.any {
                val id = it.song.videoId
                id in localTrackIds &&
                    !id.startsWith("local:") &&
                    !id.startsWith("content://") &&
                    !id.startsWith("file://")
            }
            val coverage = if (hasHybrid || tracksCoverage == Coverage.PARTIAL || artistsCoverage == Coverage.PARTIAL || albumsCoverage == Coverage.PARTIAL) {
                Coverage.PARTIAL
            } else {
                Coverage.COMPLETE
            }
            return Metric(
                value = ReplaySourceSummary(
                    localMs = breakdown.localMs,
                    localPlays = breakdown.localPlays,
                    localTracks = breakdown.localTracks,
                    streamingMs = breakdown.streamingMs,
                    streamingPlays = breakdown.streamingPlays,
                    streamingTracks = breakdown.streamingTracks,
                    hasHybridClassification = hasHybrid,
                ),
                coverage = coverage,
            )
        }

        private fun TrackEntry.toSong(): Song = Song(
            videoId = id,
            title = title,
            artist = artist,
            thumbnailUrl = art,
            artistId = artistId,
            albumId = albumId,
            albumName = album,
        )
    }

    private class PreviousAccumulator(private val range: ReplayRange) {
        private var totalMs: Long = 0L
        private var sawUnknownPartial: Boolean = false
        private var sawAnyPartial: Boolean = false
        private var sawTruncated: Boolean = false

        fun add(ym: YearMonth, bucket: StoredBucket) {
            if (bucket.tracks.size >= ListeningStats.MAX_TRACKS) sawTruncated = true
            val start = range.start ?: ym.atDay(1)
            val end = range.endInclusive
            val isPartialMonth = start.isAfter(ym.atDay(1)) || end.isBefore(ym.atEndOfMonth())

            if (isPartialMonth) {
                val hasTrackDays = bucket.tracks.any { it.ms > 0L && it.days.isNotEmpty() }
                val hasBucketDays = bucket.days.isNotEmpty()
                val hasTrackWithoutDays = bucket.tracks.any { it.ms > 0L && it.days.isEmpty() }
                if (!hasBucketDays && !hasTrackDays && bucket.tracks.any { it.ms > 0L }) {
                    sawUnknownPartial = true
                    return
                }
                if (hasTrackWithoutDays) {
                    sawAnyPartial = true
                }
                var daysMs = 0L
                for ((day, ms) in bucket.days) {
                    if (ms < 0L || day !in 1..ym.lengthOfMonth()) continue
                    val date = ym.atDay(day)
                    if (!date.isBefore(start) && !date.isAfter(end)) {
                        daysMs = safeAddLong(daysMs, ms)
                    }
                }
                var trackDaysMs = 0L
                for (entry in bucket.tracks) {
                    trackDaysMs = safeAddLong(trackDaysMs, entry.weekRange(start to end).first)
                }
                totalMs = safeAddLong(totalMs, maxOf(daysMs, trackDaysMs))
            } else {
                val daysMs = bucket.days.entries
                    .filter { (day, ms) -> ms >= 0L && day in 1..ym.lengthOfMonth() }
                    .fold(0L) { acc, (_, ms) -> safeAddLong(acc, ms) }
                val tracksMs = bucket.tracks.fold(0L) { acc, entry -> safeAddLong(acc, entry.ms) }
                totalMs = safeAddLong(totalMs, maxOf(daysMs, tracksMs))
            }
        }

        fun totalMs(): Long? = if (sawUnknownPartial) null else totalMs

        fun coverage(): Coverage = when {
            sawUnknownPartial -> Coverage.UNAVAILABLE
            sawAnyPartial || sawTruncated -> Coverage.PARTIAL
            else -> Coverage.COMPLETE
        }
    }

    companion object {
        const val DEFAULT_MAX_INDEX_BYTES: Long = 4L * 1024L * 1024L

        private fun parseDate(raw: String): LocalDate? =
            runCatching { LocalDate.parse(raw) }.getOrNull()
    }
}
