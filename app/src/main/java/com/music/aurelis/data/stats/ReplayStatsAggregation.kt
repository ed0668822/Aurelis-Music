// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import android.content.Context
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.model.Song
import kotlinx.coroutines.CancellationException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Coverage level for a Replay dimension so unknown data is never presented as zero. */
enum class DataCoverage {
    COMPLETE,
    PARTIAL,
    UNAVAILABLE,
}

/** Genre classification coverage over the qualified artists universe. */
data class GenreCoverage(
    val classifiedMs: Long = 0L,
    val totalArtistMs: Long = 0L,
    val classifiedPlays: Int = 0,
    val totalArtistPlays: Int = 0,
    val classifiedArtists: Int = 0,
    val totalArtists: Int = 0,
    val unclassifiedArtists: Int = 0,
    val coverage: DataCoverage = DataCoverage.UNAVAILABLE,
) {
    /** Exact unrounded percentage of classified listening time, or null when unavailable. */
    fun sharePercentOf(genreMs: Long): Double? {
        if (classifiedMs <= 0L || genreMs < 0L) return null
        return (genreMs.toDouble() * 100.0) / classifiedMs.toDouble()
    }

    /** Fraction of qualified artist listening time that had at least one genre tag. */
    val artistCoverageRatio: Double?
        get() = if (totalArtistMs > 0L) classifiedMs.toDouble() / totalArtistMs.toDouble() else null
}

/** Per-dimension coverage and retention/truncation metadata attached to a [ReplaySummary]. */
data class ReplayCoverage(
    val days: DataCoverage = DataCoverage.COMPLETE,
    val hours: DataCoverage = DataCoverage.COMPLETE,
    val tracks: DataCoverage = DataCoverage.COMPLETE,
    val artists: DataCoverage = DataCoverage.COMPLETE,
    val albums: DataCoverage = DataCoverage.COMPLETE,
    val genres: DataCoverage = DataCoverage.UNAVAILABLE,
    val source: DataCoverage = DataCoverage.COMPLETE,
    val mayBeTruncated: Boolean = false,
    val mayHitRetentionLimit: Boolean = false,
    val hasUnknownLegacyDays: Boolean = false,
    val hasUnknownHourlyDetail: Boolean = false,
)

/** Non-negative saturating Long addition. */
internal fun safeAddLong(a: Long, b: Long): Long {
    val safeA = a.coerceAtLeast(0L)
    val safeB = b.coerceAtLeast(0L)
    return if (safeA > Long.MAX_VALUE - safeB) Long.MAX_VALUE else safeA + safeB
}

/** Returns the exact sum of non-negative values, or null if any value is negative or overflows. */
internal fun safeSumOrNull(values: List<Long>): Long? {
    var sum = 0L
    for (value in values) {
        if (value < 0L) return null
        if (sum > Long.MAX_VALUE - value) return null
        sum += value
    }
    return sum
}

private fun safeAddInt(a: Int, b: Int): Int {
    val safeA = a.coerceAtLeast(0)
    val safeB = b.coerceAtLeast(0)
    return (safeA.toLong() + safeB.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

internal data class ValidatedDayHours(
    val validByDate: Map<LocalDate, LongArray>,
    val invalidEntries: Int,
)

/**
 * Validates per-day 24-hour listening bins for [monthKey]. Invalid entries are counted and
 * excluded rather than surfacing malformed or cross-month data.
 */
internal fun validateDayHours(
    monthKey: String,
    raw: Map<String, List<Long>>?,
): ValidatedDayHours {
    if (raw.isNullOrEmpty()) return ValidatedDayHours(emptyMap(), 0)
    val expectedMonth = runCatching { YearMonth.parse(monthKey) }.getOrNull()
        ?.takeIf { it.toString() == monthKey }
        ?: return ValidatedDayHours(emptyMap(), raw.size)

    val valid = LinkedHashMap<LocalDate, LongArray>(raw.size)
    var invalidEntries = 0
    for ((dateStr, bins) in raw) {
        val date = runCatching { LocalDate.parse(dateStr) }.getOrNull()
        if (date == null ||
            date.toString() != dateStr ||
            YearMonth.from(date) != expectedMonth ||
            bins.size != 24 ||
            safeSumOrNull(bins) == null
        ) {
            invalidEntries++
            continue
        }
        valid[date] = LongArray(24) { bins[it] }
    }
    return ValidatedDayHours(validByDate = valid, invalidEntries = invalidEntries)
}

internal data class GenreProrationResult(
    val rankedGenres: List<RankedEntry>,
    val coverage: GenreCoverage,
)

/**
 * Conservatively distributes each qualified artist's ms and plays across its unique genre tags
 * using deterministic quotient/remainder allocation ordered by normalized lowercase tag key.
 * Guarantees each artist's allocated sum equals its input and never inflates total ms/plays.
 */
internal fun prorateArtistGenres(
    artists: List<RankedEntry>,
    genresOf: (String) -> List<String>,
): GenreProrationResult {
    val genreMs = LinkedHashMap<String, Long>()
    val genrePlays = LinkedHashMap<String, Int>()
    val genreDisplayName = LinkedHashMap<String, String>()
    val genreArt = LinkedHashMap<String, String?>()

    var totalArtistMs = 0L
    var totalArtistPlays = 0
    var totalArtists = 0
    var classifiedMs = 0L
    var classifiedPlays = 0
    var classifiedArtists = 0
    var unclassifiedArtists = 0

    for (artist in artists) {
        if (artist.ms <= 0L || artist.plays <= 0) continue
        totalArtists++
        totalArtistMs = safeAddLong(totalArtistMs, artist.ms)
        totalArtistPlays = safeAddInt(totalArtistPlays, artist.plays)

        val uniqueByKey = LinkedHashMap<String, String>()
        for (rawTag in genresOf(artist.title)) {
            val trimmed = rawTag.trim()
            if (trimmed.isEmpty()) continue
            val key = trimmed.lowercase(Locale.ROOT)
            uniqueByKey.putIfAbsent(key, trimmed)
        }
        if (uniqueByKey.isEmpty()) {
            unclassifiedArtists++
            continue
        }

        val sortedTags = uniqueByKey.entries.sortedBy { it.key }
        val count = sortedTags.size
        val qMs = artist.ms / count
        val rMs = (artist.ms % count).toInt()
        val qPlays = artist.plays / count
        val rPlays = artist.plays % count

        classifiedArtists++
        classifiedMs = safeAddLong(classifiedMs, artist.ms)
        classifiedPlays = safeAddInt(classifiedPlays, artist.plays)

        for (index in sortedTags.indices) {
            val (key, display) = sortedTags[index]
            val shareMs = qMs + if (index < rMs) 1L else 0L
            val sharePlays = qPlays + if (index < rPlays) 1 else 0
            genreMs[key] = safeAddLong(genreMs[key] ?: 0L, shareMs)
            genrePlays[key] = safeAddInt(genrePlays[key] ?: 0, sharePlays)
            genreDisplayName.putIfAbsent(key, display)
            if (genreArt[key] == null && artist.artworkUrl != null) {
                genreArt[key] = artist.artworkUrl
            }
        }
    }

    val rankedGenres = genreMs.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Long>> { it.value }
                .thenByDescending { genrePlays[it.key] ?: 0 }
                .thenBy { it.key },
        )
        .map { (key, ms) ->
            RankedEntry(
                title = genreDisplayName.getValue(key),
                subtitle = null,
                artworkUrl = genreArt[key],
                browseId = null,
                ms = ms,
                plays = genrePlays[key] ?: 0,
            )
        }

    val coverageLevel = when {
        totalArtists == 0 || classifiedArtists == 0 -> DataCoverage.UNAVAILABLE
        classifiedArtists == totalArtists -> DataCoverage.COMPLETE
        else -> DataCoverage.PARTIAL
    }

    return GenreProrationResult(
        rankedGenres = rankedGenres,
        coverage = GenreCoverage(
            classifiedMs = classifiedMs,
            totalArtistMs = totalArtistMs,
            classifiedPlays = classifiedPlays,
            totalArtistPlays = totalArtistPlays,
            classifiedArtists = classifiedArtists,
            totalArtists = totalArtists,
            unclassifiedArtists = unclassifiedArtists,
            coverage = coverageLevel,
        ),
    )
}

/** Inclusive date window for a period or its comparison baseline. */
data class DateWindow(
    val start: LocalDate?,
    val endInclusive: LocalDate,
)

enum class ComparisonStatus {
    AVAILABLE,
    NO_PRECEDENT,
    ZERO_BASELINE,
    UNKNOWN_BASELINE,
    UNKNOWN_CURRENT,
}

/** Comparison between a period and its calendar-equivalent preceding window. */
data class PeriodComparison(
    val currentWindow: DateWindow,
    val previousWindow: DateWindow?,
    val currentMs: Long?,
    val previousMs: Long?,
    val deltaMs: Long?,
    val percentDelta: Double?,
    val status: ComparisonStatus,
)

internal fun computeEffectiveWindow(
    period: ReplayPeriod,
    today: LocalDate,
    targetMonth: YearMonth? = null,
    targetYear: Int? = null,
    earliestDate: LocalDate? = null,
): DateWindow = when (period) {
    ReplayPeriod.TODAY -> DateWindow(start = today, endInclusive = today)
    ReplayPeriod.THIS_WEEK -> DateWindow(
        start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
        endInclusive = today,
    )
    ReplayPeriod.THIS_MONTH -> {
        val ym = targetMonth ?: YearMonth.from(today)
        val end = if (ym == YearMonth.from(today)) today else ym.atEndOfMonth()
        DateWindow(start = ym.atDay(1), endInclusive = end)
    }
    ReplayPeriod.THIS_YEAR -> {
        val yr = targetYear ?: today.year
        val end = if (yr == today.year) today else LocalDate.of(yr, 12, 31)
        DateWindow(start = LocalDate.of(yr, 1, 1), endInclusive = end)
    }
    ReplayPeriod.ALL_TIME -> DateWindow(start = earliestDate, endInclusive = today)
}

internal fun computePreviousEquivalentWindow(
    period: ReplayPeriod,
    today: LocalDate,
    targetMonth: YearMonth? = null,
    targetYear: Int? = null,
): DateWindow? = when (period) {
    ReplayPeriod.TODAY -> {
        val yesterday = today.minusDays(1)
        DateWindow(start = yesterday, endInclusive = yesterday)
    }
    ReplayPeriod.THIS_WEEK -> {
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        DateWindow(start = weekStart.minusWeeks(1), endInclusive = today.minusWeeks(1))
    }
    ReplayPeriod.THIS_MONTH -> {
        val ym = targetMonth ?: YearMonth.from(today)
        val prevYm = ym.minusMonths(1)
        val end = if (ym == YearMonth.from(today)) {
            prevYm.atDay(minOf(today.dayOfMonth, prevYm.lengthOfMonth()))
        } else {
            prevYm.atEndOfMonth()
        }
        DateWindow(start = prevYm.atDay(1), endInclusive = end)
    }
    ReplayPeriod.THIS_YEAR -> {
        val yr = targetYear ?: today.year
        val prevYr = yr - 1
        val end = if (yr == today.year) {
            val clampedDay = minOf(today.dayOfMonth, YearMonth.of(prevYr, today.monthValue).lengthOfMonth())
            LocalDate.of(prevYr, today.monthValue, clampedDay)
        } else {
            LocalDate.of(prevYr, 12, 31)
        }
        DateWindow(start = LocalDate.of(prevYr, 1, 1), endInclusive = end)
    }
    ReplayPeriod.ALL_TIME -> null
}

/**
 * Compares period totals without fabricating percentages when baseline is zero, absent,
 * unknown, or outside the retention limit.
 */
internal fun comparePeriodTotals(
    period: ReplayPeriod,
    today: LocalDate,
    currentMs: Long?,
    currentCoverage: DataCoverage,
    previousMs: Long?,
    previousCoverage: DataCoverage,
    targetMonth: YearMonth? = null,
    targetYear: Int? = null,
    earliestDate: LocalDate? = null,
    earliestRetainedMonth: YearMonth? = null,
    reachedRetentionLimit: Boolean = false,
): PeriodComparison {
    val currentWindow = computeEffectiveWindow(period, today, targetMonth, targetYear, earliestDate)
    val previousWindow = computePreviousEquivalentWindow(period, today, targetMonth, targetYear)
    if (previousWindow == null) {
        return PeriodComparison(
            currentWindow = currentWindow,
            previousWindow = null,
            currentMs = currentMs,
            previousMs = null,
            deltaMs = null,
            percentDelta = null,
            status = ComparisonStatus.NO_PRECEDENT,
        )
    }
    if (currentCoverage == DataCoverage.UNAVAILABLE || currentMs == null) {
        return PeriodComparison(
            currentWindow = currentWindow,
            previousWindow = previousWindow,
            currentMs = null,
            previousMs = previousMs,
            deltaMs = null,
            percentDelta = null,
            status = ComparisonStatus.UNKNOWN_CURRENT,
        )
    }
    val baselinePruned = reachedRetentionLimit &&
        earliestRetainedMonth != null &&
        previousWindow.start != null &&
        YearMonth.from(previousWindow.start) < earliestRetainedMonth
    if (baselinePruned || previousCoverage == DataCoverage.UNAVAILABLE || previousMs == null) {
        return PeriodComparison(
            currentWindow = currentWindow,
            previousWindow = previousWindow,
            currentMs = currentMs,
            previousMs = null,
            deltaMs = null,
            percentDelta = null,
            status = ComparisonStatus.UNKNOWN_BASELINE,
        )
    }
    if (previousMs == 0L) {
        return PeriodComparison(
            currentWindow = currentWindow,
            previousWindow = previousWindow,
            currentMs = currentMs,
            previousMs = 0L,
            deltaMs = currentMs,
            percentDelta = null,
            status = ComparisonStatus.ZERO_BASELINE,
        )
    }
    val deltaMs = currentMs - previousMs
    val percentDelta = (deltaMs.toDouble() * 100.0) / previousMs.toDouble()
    return PeriodComparison(
        currentWindow = currentWindow,
        previousWindow = previousWindow,
        currentMs = currentMs,
        previousMs = previousMs,
        deltaMs = deltaMs,
        percentDelta = percentDelta,
        status = ComparisonStatus.AVAILABLE,
    )
}

/** Result of matching Replay ranked tracks against real local/downloaded repository URIs. */
data class ResolvedReplaySong(
    val rankedSong: RankedSong,
    val isLocalClassified: Boolean,
    val resolvedLocalUri: String?,
    val playable: Boolean,
)

/**
 * Resolves real local URIs by identity from [localLibrarySongs] and [downloadedSongs].
 * Unresolved local tracks retain [isLocalClassified] = true with [playable] = false;
 * synthetic URIs are never generated.
 */
internal fun resolveLocalTracks(
    songs: List<RankedSong>,
    localTrackIds: Set<String>,
    localLibrarySongs: List<Song>,
    downloadedSongs: List<Song>,
): List<ResolvedReplaySong> {
    val byVideoId = LinkedHashMap<String, Song>()
    val byLocalUri = LinkedHashMap<String, Song>()
    for (candidate in localLibrarySongs) {
        val uri = candidate.localUri?.takeIf { it.isNotBlank() } ?: continue
        if (candidate.videoId.isNotBlank()) byVideoId.putIfAbsent(candidate.videoId, candidate)
        byLocalUri.putIfAbsent(uri, candidate)
    }
    for (candidate in downloadedSongs) {
        val uri = candidate.localUri?.takeIf { it.isNotBlank() } ?: continue
        if (candidate.videoId.isNotBlank()) byVideoId.putIfAbsent(candidate.videoId, candidate)
        byLocalUri.putIfAbsent(uri, candidate)
    }

    return songs.map { rankedSong ->
        val id = rankedSong.song.videoId
        val isLocal = id in localTrackIds ||
            id.startsWith("local:") ||
            id.startsWith("content://") ||
            id.startsWith("file://") ||
            !rankedSong.song.localUri.isNullOrBlank()
        val matched = byVideoId[id] ?: byLocalUri[id]
        if (isLocal) {
            val realUri = matched?.localUri?.takeIf { it.isNotBlank() }
                ?: rankedSong.song.localUri?.takeIf { it.isNotBlank() }
            if (realUri != null) {
                val enrichedSong = rankedSong.song.copy(
                    localUri = realUri,
                    localPath = rankedSong.song.localPath ?: matched?.localPath,
                    thumbnailUrl = rankedSong.song.thumbnailUrl ?: matched?.thumbnailUrl,
                )
                ResolvedReplaySong(
                    rankedSong = rankedSong.copy(song = enrichedSong),
                    isLocalClassified = true,
                    resolvedLocalUri = realUri,
                    playable = true,
                )
            } else {
                ResolvedReplaySong(
                    rankedSong = rankedSong,
                    isLocalClassified = true,
                    resolvedLocalUri = null,
                    playable = false,
                )
            }
        } else {
            ResolvedReplaySong(
                rankedSong = rankedSong,
                isLocalClassified = false,
                resolvedLocalUri = null,
                playable = id.isNotBlank(),
            )
        }
    }
}

internal suspend fun resolveLocalTracks(
    context: Context,
    summary: ReplaySummary,
): List<ResolvedReplaySong> {
    val localLibrary = try {
        LocalMediaRepository.getLocalMusic(context)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    val downloaded = try {
        LocalMediaRepository.getDownloadedSongs(context)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    return resolveLocalTracks(
        songs = summary.songs,
        localTrackIds = summary.localTrackIds,
        localLibrarySongs = localLibrary,
        downloadedSongs = downloaded,
    )
}
