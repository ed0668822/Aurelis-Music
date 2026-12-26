// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.stats

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

internal const val COMEBACK_MIN_GAP_DAYS = 60

data class AnnualListeningMonth(
    val month: YearMonth,
    val milliseconds: Long,
    val topArtist: String?,
    val recordedMilliseconds: Long = milliseconds,
)

data class ReplayComebackHighlight(
    val title: String,
    val artist: String?,
    val gapDays: Int,
)

data class ReplaySourceBreakdown(
    val localMs: Long = 0L,
    val localPlays: Int = 0,
    val localTracks: Int = 0,
    val streamingMs: Long = 0L,
    val streamingPlays: Int = 0,
    val streamingTracks: Int = 0,
) {
    val totalMs: Long get() = localMs + streamingMs
    val totalPlays: Int get() = localPlays + streamingPlays
    val hasLocal: Boolean get() = localMs > 0L || localPlays > 0
    val hasStreaming: Boolean get() = streamingMs > 0L || streamingPlays > 0
}

data class AnnualListeningDetails(
    val months: List<AnnualListeningMonth>,
    val firstSong: String?,
    val mostRepeatedSong: String?,
    val mostRepeatedCount: Int,
    val loyalArtist: String?,
    val loyalArtistDays: Int,
    val discoveredArtists: Int?,
    val longestStreak: Int,
    val comeback: ReplayComebackHighlight? = null,
)

internal fun isLocalTrackEntry(entry: TrackEntry): Boolean =
    entry.local ||
        entry.id.startsWith("local:") ||
        entry.id.startsWith("content://") ||
        entry.id.startsWith("file://")

internal fun computeSourceBreakdown(tracks: Collection<TrackEntry>): ReplaySourceBreakdown {
    var localMs = 0L
    var localPlays = 0
    var localTracks = 0
    var streamingMs = 0L
    var streamingPlays = 0
    var streamingTracks = 0
    for (entry in tracks) {
        if (entry.ms <= 0L || entry.plays <= 0) continue
        if (isLocalTrackEntry(entry)) {
            localMs = safeAddLong(localMs, entry.ms)
            localPlays += entry.plays
            localTracks++
        } else {
            streamingMs = safeAddLong(streamingMs, entry.ms)
            streamingPlays += entry.plays
            streamingTracks++
        }
    }
    return ReplaySourceBreakdown(
        localMs = localMs,
        localPlays = localPlays,
        localTracks = localTracks,
        streamingMs = streamingMs,
        streamingPlays = streamingPlays,
        streamingTracks = streamingTracks,
    )
}

internal fun findComebackHighlight(
    currentBuckets: List<StoredBucket>,
    earlierBuckets: List<StoredBucket> = emptyList(),
    minGapDays: Int = COMEBACK_MIN_GAP_DAYS,
    dateRange: Pair<LocalDate, LocalDate>? = null,
): ReplayComebackHighlight? {
    val currentDates = mutableMapOf<String, MutableList<LocalDate>>()
    val currentMeta = mutableMapOf<String, Triple<String, String?, Long>>()
    val earlierLatest = mutableMapOf<String, LocalDate>()

    for (bucket in earlierBuckets) {
        for (track in bucket.tracks) {
            if (track.ms <= 0L) continue
            val latest = track.days.entries
                .filter { it.value.ms > 0L }
                .mapNotNull { parseListeningDate(it.key) }
                .maxOrNull() ?: continue
            val existing = earlierLatest[track.id]
            if (existing == null || latest > existing) {
                earlierLatest[track.id] = latest
            }
        }
    }

    for (bucket in currentBuckets) {
        for (track in bucket.tracks) {
            if (track.ms <= 0L) continue
            val activeEntries = track.days.entries.mapNotNull { (dateStr, stats) ->
                if (stats.ms <= 0L) return@mapNotNull null
                val date = parseListeningDate(dateStr) ?: return@mapNotNull null
                date to stats.ms
            }
            if (activeEntries.isEmpty()) continue
            if (dateRange != null) {
                activeEntries
                    .filter { (date, _) -> date.isBefore(dateRange.first) }
                    .maxOfOrNull { (date, _) -> date }
                    ?.let { prevInSameMonth ->
                        val existing = earlierLatest[track.id]
                        if (existing == null || prevInSameMonth > existing) {
                            earlierLatest[track.id] = prevInSameMonth
                        }
                    }
            }
            if (track.title.isBlank()) continue
            val inRangeEntries = if (dateRange != null) {
                activeEntries.filter { (date, _) -> date >= dateRange.first && date <= dateRange.second }
            } else {
                activeEntries
            }
            if (inRangeEntries.isEmpty()) continue
            currentDates.getOrPut(track.id) { mutableListOf() }.addAll(inRangeEntries.map { it.first })
            val inRangeMs = if (dateRange != null) {
                inRangeEntries.fold(0L) { acc, (_, ms) -> safeAddLong(acc, ms) }
            } else {
                track.ms
            }
            val prev = currentMeta[track.id]
            val artist = track.artist.takeIf { it.isNotBlank() } ?: prev?.second
            currentMeta[track.id] = Triple(track.title, artist, safeAddLong(prev?.third ?: 0L, inRangeMs))
        }
    }
    if (currentDates.isEmpty()) return null

    val bucketsByMonth = (earlierBuckets + currentBuckets)
        .groupBy { runCatching { YearMonth.parse(it.month) }.getOrNull() }

    fun hasUnknownGap(trackId: String, fromDate: LocalDate, toDate: LocalDate): Boolean {
        var ym = YearMonth.from(fromDate)
        val endYm = YearMonth.from(toDate)
        while (!ym.isAfter(endYm)) {
            val monthBuckets = bucketsByMonth[ym].orEmpty()
            for (bucket in monthBuckets) {
                val hasTrackWithoutDays = bucket.tracks.any {
                    it.id == trackId && it.ms > 0L && it.days.isEmpty()
                }
                val hasTruncatedLegacyBucket = bucket.tracks.size >= ListeningStats.MAX_TRACKS &&
                    bucket.tracks.any { it.ms > 0L && it.days.isEmpty() }
                if (hasTrackWithoutDays || hasTruncatedLegacyBucket) return true
            }
            ym = ym.plusMonths(1)
        }
        return false
    }

    var best: ReplayComebackHighlight? = null
    var bestMs = -1L
    var bestTrackId = ""

    if (earlierBuckets.isNotEmpty() || earlierLatest.isNotEmpty()) {
        for ((trackId, dates) in currentDates) {
            val prevDate = earlierLatest[trackId] ?: continue
            val earliestCurrent = dates.minOrNull() ?: continue
            val gap = ChronoUnit.DAYS.between(prevDate, earliestCurrent).toInt()
            if (gap >= minGapDays && !hasUnknownGap(trackId, prevDate, earliestCurrent)) {
                val (title, artist, ms) = currentMeta[trackId] ?: continue
                if (best == null ||
                    gap > best.gapDays ||
                    (gap == best.gapDays && ms > bestMs) ||
                    (gap == best.gapDays && ms == bestMs && trackId < bestTrackId)
                ) {
                    best = ReplayComebackHighlight(title = title, artist = artist, gapDays = gap)
                    bestMs = ms
                    bestTrackId = trackId
                }
            }
        }
    } else {
        for ((trackId, dates) in currentDates) {
            val sorted = dates.distinct().sorted()
            if (sorted.size < 2) continue
            var maxGap = 0
            var bestPair: Pair<LocalDate, LocalDate>? = null
            for (i in 1 until sorted.size) {
                val prev = sorted[i - 1]
                val curr = sorted[i]
                val gap = ChronoUnit.DAYS.between(prev, curr).toInt()
                if (gap >= minGapDays && gap > maxGap && !hasUnknownGap(trackId, prev, curr)) {
                    maxGap = gap
                    bestPair = prev to curr
                }
            }
            if (bestPair != null && maxGap >= minGapDays) {
                val (title, artist, ms) = currentMeta[trackId] ?: continue
                if (best == null ||
                    maxGap > best.gapDays ||
                    (maxGap == best.gapDays && ms > bestMs) ||
                    (maxGap == best.gapDays && ms == bestMs && trackId < bestTrackId)
                ) {
                    best = ReplayComebackHighlight(title = title, artist = artist, gapDays = maxGap)
                    bestMs = ms
                    bestTrackId = trackId
                }
            }
        }
    }
    return best
}

internal fun annualListeningDetails(
    buckets: List<StoredBucket>,
    earlierArtists: Set<String>,
    earlierBuckets: List<StoredBucket> = emptyList(),
    dateRange: Pair<LocalDate, LocalDate>? = null,
    sameMonthEarlierUnknown: Boolean = false,
): AnnualListeningDetails? {
    val listening = buckets.sortedBy { it.month }.filter { bucket ->
        bucket.tracks.any { it.ms > 0 } || bucket.days.values.any { it > 0 }
    }
    if (listening.isEmpty()) return null

    val days = sortedSetOf<LocalDate>()
    val artistDays = mutableMapOf<String, MutableSet<LocalDate>>()
    val artistNames = mutableMapOf<String, String>()
    val repeatPlaysByTrackId = mutableMapOf<String, Int>()
    val repeatMsByTrackId = mutableMapOf<String, Long>()
    val repeatTitleByTrackId = mutableMapOf<String, String>()

    val activity = listening.mapNotNull { bucket ->
        val month = runCatching { YearMonth.parse(bucket.month) }.getOrNull() ?: return@mapNotNull null
        val qualifiedMonthMs: Long
        val recordedMonthMs: Long
        val topArtistName: String?

        if (dateRange != null) {
            val inRangeQualifyingTracks = bucket.tracks.mapNotNull { track ->
                val (ms, plays) = track.weekRange(dateRange)
                if (ms > 0L && plays > 0) ms else null
            }
            val inRangeAllTracksMs = bucket.tracks.fold(0L) { acc, track ->
                safeAddLong(acc, track.weekRange(dateRange).first)
            }
            val inRangeBucketDays = bucket.days.entries.filter { (day, ms) ->
                if (ms <= 0L || day !in 1..month.lengthOfMonth()) return@filter false
                val date = month.atDay(day)
                date >= dateRange.first && date <= dateRange.second
            }
            val inRangeDaysMs = inRangeBucketDays.fold(0L) { acc, (_, ms) -> safeAddLong(acc, ms) }
            qualifiedMonthMs = inRangeQualifyingTracks.fold(0L, ::safeAddLong)
            recordedMonthMs = maxOf(inRangeDaysMs, inRangeAllTracksMs, qualifiedMonthMs)

            val qualifyingWithDays = bucket.tracks.filter { track ->
                val (ms, plays) = track.weekRange(dateRange)
                ms > 0L && plays > 0 && track.days.isNotEmpty()
            }
            if (qualifyingWithDays.isNotEmpty()) {
                qualifyingWithDays.forEach { track ->
                    track.days.forEach { (dateStr, stats) ->
                        if (stats.ms <= 0L) return@forEach
                        val date = parseListeningDate(dateStr) ?: return@forEach
                        if (date >= dateRange.first && date <= dateRange.second) days += date
                    }
                }
            } else {
                inRangeBucketDays.forEach { (day, _) -> days += month.atDay(day) }
            }

            topArtistName = bucket.artists
                .mapNotNull { artist ->
                    val name = artist.name.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val ms = artist.weekRange(dateRange).first
                    if (ms > 0L) name to ms else null
                }
                .maxByOrNull { it.second }
                ?.first
        } else {
            val qualifyingTracks = bucket.tracks.filter { it.ms > 0L && it.plays > 0 }
            if (qualifyingTracks.isNotEmpty() && qualifyingTracks.all { it.days.isNotEmpty() }) {
                qualifyingTracks.forEach { track ->
                    track.days.forEach { (dateStr, stats) ->
                        if (stats.ms > 0L) parseListeningDate(dateStr)?.let { days += it }
                    }
                }
            } else {
                bucket.days.forEach { (day, ms) ->
                    if (ms > 0 && day in 1..month.lengthOfMonth()) days += month.atDay(day)
                }
            }
            qualifiedMonthMs = qualifyingTracks.fold(0L) { acc, t -> safeAddLong(acc, t.ms) }
            val bucketDaysSum = bucket.days.entries
                .filter { (day, ms) -> ms > 0L && day in 1..month.lengthOfMonth() }
                .fold(0L) { acc, (_, ms) -> safeAddLong(acc, ms) }
            val allTracksMs = bucket.tracks.fold(0L) { acc, t -> safeAddLong(acc, t.ms) }
            recordedMonthMs = maxOf(bucketDaysSum, allTracksMs, qualifiedMonthMs)
            topArtistName = bucket.artists.filter { it.ms > 0 && it.name.isNotBlank() }
                .maxByOrNull { it.ms }?.name
        }

        for (artist in bucket.artists) {
            if (artist.ms <= 0L || artist.name.isBlank()) continue
            val name = ListeningStats.primaryArtist(artist.name) ?: continue
            val key = name.lowercase(Locale.ROOT)
            val activeArtistDates = artist.days.entries.mapNotNull { (dateStr, stats) ->
                if (stats.ms <= 0L) return@mapNotNull null
                val date = parseListeningDate(dateStr) ?: return@mapNotNull null
                if (dateRange != null && (date < dateRange.first || date > dateRange.second)) {
                    return@mapNotNull null
                }
                date
            }
            if (dateRange != null && activeArtistDates.isEmpty()) continue
            artistNames.putIfAbsent(key, name)
            artistDays.getOrPut(key) { mutableSetOf() }.addAll(activeArtistDates)
        }

        for (track in bucket.tracks) {
            if (track.days.isEmpty()) continue
            var trackRangePlays = 0
            var trackRangeMs = 0L
            for ((dateStr, stats) in track.days) {
                val date = parseListeningDate(dateStr) ?: continue
                if (dateRange != null && (date < dateRange.first || date > dateRange.second)) continue
                trackRangePlays += stats.plays.coerceAtLeast(0)
                trackRangeMs = safeAddLong(trackRangeMs, stats.ms)
            }
            if (trackRangePlays > 0 || trackRangeMs > 0L) {
                repeatPlaysByTrackId[track.id] = (repeatPlaysByTrackId[track.id] ?: 0) + trackRangePlays
                repeatMsByTrackId[track.id] = safeAddLong(repeatMsByTrackId[track.id] ?: 0L, trackRangeMs)
                if (track.title.isNotBlank()) repeatTitleByTrackId.putIfAbsent(track.id, track.title)
            }
        }

        if (dateRange != null && recordedMonthMs <= 0L) return@mapNotNull null
        AnnualListeningMonth(
            month = month,
            milliseconds = qualifiedMonthMs,
            topArtist = topArtistName,
            recordedMilliseconds = recordedMonthMs,
        )
    }

    if (dateRange != null && activity.isEmpty() && days.isEmpty()) return null

    var previous: LocalDate? = null
    var streak = 0
    var longestStreak = 0
    for (day in days) {
        streak = if (previous?.plusDays(1) == day) streak + 1 else 1
        longestStreak = maxOf(streak, longestStreak)
        previous = day
    }

    val repeatedWinner = repeatPlaysByTrackId.entries
        .filter { it.value > 2 && !repeatTitleByTrackId[it.key].isNullOrBlank() }
        .maxWithOrNull(
            compareBy<Map.Entry<String, Int>> { it.value }
                .thenBy { repeatMsByTrackId[it.key] ?: 0L }
                .thenByDescending { it.key },
        )
    val repeatSong = repeatedWinner?.key?.let(repeatTitleByTrackId::get)
    val repeatCount = repeatedWinner?.value ?: 0

    val firstSongTitle: String? = if (dateRange == null) {
        val earliestTracks = listening.first().tracks.filter { it.ms > 0 }
        val trackedFirst = earliestTracks.takeIf { tracks -> tracks.all { it.first != null } }
            ?.minByOrNull { it.first ?: Long.MAX_VALUE }
        // Legacy files can establish a first song only when a single track played on the earliest day.
        val firstDay = days.firstOrNull()?.toString()
        val legacyFirst = earliestTracks.takeIf { tracks -> tracks.all { it.days.isNotEmpty() } }
            ?.singleOrNull { track -> firstDay?.let { track.days[it]?.ms ?: 0L }?.let { it > 0 } == true }
        (trackedFirst ?: legacyFirst)?.title?.takeIf(String::isNotBlank)
    } else {
        val earlierTrackIds = earlierBuckets.asSequence()
            .flatMap { it.tracks.asSequence() }
            .filter { it.ms > 0L }
            .mapTo(HashSet()) { it.id }
        val rangeTracks = listening.flatMap { it.tracks }.filter { it.weekRange(dateRange).first > 0L }
        val allFreshInRange = rangeTracks.isNotEmpty() && rangeTracks.all { track ->
            track.id !in earlierTrackIds &&
                track.days.isNotEmpty() &&
                track.first != null &&
                track.days.keys.all { parseListeningDate(it)?.let { d -> !d.isBefore(dateRange.first) } == true }
        }
        val trackedFirst = if (allFreshInRange) rangeTracks.minByOrNull { it.first ?: Long.MAX_VALUE } else null
        val firstDay = days.firstOrNull()?.toString()
        val singleOnFirstDay = rangeTracks.singleOrNull { track ->
            firstDay != null && (track.days[firstDay]?.ms ?: 0L) > 0L
        }
        (trackedFirst ?: singleOnFirstDay)?.title?.takeIf(String::isNotBlank)
    }

    val loyal = artistDays.entries.maxWithOrNull(
        compareBy<Map.Entry<String, MutableSet<LocalDate>>> { it.value.size }.thenByDescending { it.key },
    )?.takeIf { it.value.size > 1 }
    val comeback = findComebackHighlight(listening, earlierBuckets, dateRange = dateRange)
    val discoveredArtists = if (sameMonthEarlierUnknown) {
        null
    } else {
        earlierArtists.takeIf { it.isNotEmpty() }
            ?.let { prior -> artistNames.keys.count { it !in prior } }
    }
    return AnnualListeningDetails(
        months = activity,
        firstSong = firstSongTitle,
        mostRepeatedSong = repeatSong?.takeIf(String::isNotBlank),
        mostRepeatedCount = if (repeatSong == null) 0 else repeatCount,
        loyalArtist = loyal?.key?.let(artistNames::get),
        loyalArtistDays = loyal?.value?.size ?: 0,
        discoveredArtists = discoveredArtists,
        longestStreak = longestStreak,
        comeback = comeback,
    )
}

private fun parseListeningDate(date: String): LocalDate? =
    runCatching { LocalDate.parse(date) }.getOrNull()
