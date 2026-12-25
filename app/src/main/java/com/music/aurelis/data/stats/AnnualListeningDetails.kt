// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.stats

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

internal const val COMEBACK_MIN_GAP_DAYS = 60

data class AnnualListeningMonth(val month: YearMonth, val milliseconds: Long, val topArtist: String?)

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
            localMs += entry.ms
            localPlays += entry.plays
            localTracks++
        } else {
            streamingMs += entry.ms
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
): ReplayComebackHighlight? {
    val currentDates = mutableMapOf<String, MutableList<LocalDate>>()
    val currentMeta = mutableMapOf<String, Triple<String, String?, Long>>()

    for (bucket in currentBuckets) {
        for (track in bucket.tracks) {
            if (track.ms <= 0L || track.title.isBlank()) continue
            val activeDates = track.days.entries
                .filter { it.value.ms > 0L }
                .mapNotNull { parseListeningDate(it.key) }
            if (activeDates.isEmpty()) continue
            currentDates.getOrPut(track.id) { mutableListOf() }.addAll(activeDates)
            val prev = currentMeta[track.id]
            val artist = track.artist.takeIf { it.isNotBlank() } ?: prev?.second
            currentMeta[track.id] = Triple(track.title, artist, (prev?.third ?: 0L) + track.ms)
        }
    }
    if (currentDates.isEmpty()) return null

    var best: ReplayComebackHighlight? = null
    var bestMs = -1L

    if (earlierBuckets.isNotEmpty()) {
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
        for ((trackId, dates) in currentDates) {
            val prevDate = earlierLatest[trackId] ?: continue
            val earliestCurrent = dates.minOrNull() ?: continue
            val gap = ChronoUnit.DAYS.between(prevDate, earliestCurrent).toInt()
            if (gap >= minGapDays) {
                val (title, artist, ms) = currentMeta[trackId] ?: continue
                if (best == null || gap > best.gapDays || (gap == best.gapDays && ms > bestMs)) {
                    best = ReplayComebackHighlight(title = title, artist = artist, gapDays = gap)
                    bestMs = ms
                }
            }
        }
    } else {
        for ((trackId, dates) in currentDates) {
            val sorted = dates.distinct().sorted()
            if (sorted.size < 2) continue
            var maxGap = 0
            for (i in 1 until sorted.size) {
                val gap = ChronoUnit.DAYS.between(sorted[i - 1], sorted[i]).toInt()
                if (gap > maxGap) maxGap = gap
            }
            if (maxGap >= minGapDays) {
                val (title, artist, ms) = currentMeta[trackId] ?: continue
                if (best == null || maxGap > best.gapDays || (maxGap == best.gapDays && ms > bestMs)) {
                    best = ReplayComebackHighlight(title = title, artist = artist, gapDays = maxGap)
                    bestMs = ms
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
): AnnualListeningDetails? {
    val listening = buckets.sortedBy { it.month }.filter { bucket -> bucket.tracks.any { it.ms > 0 } }
    if (listening.isEmpty()) return null

    val days = sortedSetOf<LocalDate>()
    val artistDays = mutableMapOf<String, MutableSet<LocalDate>>()
    val artistNames = mutableMapOf<String, String>()
    var repeatSong: String? = null
    var repeatCount = 2
    val activity = listening.map { bucket ->
        val month = YearMonth.parse(bucket.month)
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
        val artists = bucket.artists.filter { it.ms > 0 && it.name.isNotBlank() }
        for (artist in artists) {
            val name = ListeningStats.primaryArtist(artist.name) ?: continue
            val key = name.lowercase(Locale.ROOT)
            artistNames.putIfAbsent(key, name)
            artist.days.filterValues { it.ms > 0 }.keys.mapNotNullTo(
                artistDays.getOrPut(key) { mutableSetOf() }, ::parseListeningDate,
            )
        }
        for (track in bucket.tracks) {
            val plays = track.days.values.maxOfOrNull { it.plays } ?: 0
            if (plays > repeatCount) {
                repeatSong = track.title
                repeatCount = plays
            }
        }
        val monthMs = if (qualifyingTracks.isNotEmpty()) {
            qualifyingTracks.sumOf { it.ms }
        } else {
            bucket.tracks.sumOf { it.ms }
        }
        AnnualListeningMonth(
            month,
            monthMs,
            artists.maxByOrNull { it.ms }?.name,
        )
    }
    var previous: LocalDate? = null
    var streak = 0
    var longestStreak = 0
    for (day in days) {
        streak = if (previous?.plusDays(1) == day) streak + 1 else 1
        longestStreak = maxOf(streak, longestStreak)
        previous = day
    }
    val earliestTracks = listening.first().tracks.filter { it.ms > 0 }
    val trackedFirst = earliestTracks.takeIf { tracks -> tracks.all { it.first != null } }
        ?.minByOrNull { it.first ?: Long.MAX_VALUE }
    // Legacy files can establish a first song only when a single track played on the earliest day.
    val firstDay = days.firstOrNull()?.toString()
    val legacyFirst = earliestTracks.takeIf { tracks -> tracks.all { it.days.isNotEmpty() } }
        ?.singleOrNull { track -> firstDay?.let { track.days[it]?.ms ?: 0L }?.let { it > 0 } == true }
    val loyal = artistDays.entries.maxWithOrNull(
        compareBy<Map.Entry<String, MutableSet<LocalDate>>> { it.value.size }.thenByDescending { it.key },
    )?.takeIf { it.value.size > 1 }
    val comeback = findComebackHighlight(listening, earlierBuckets)
    return AnnualListeningDetails(
        months = activity,
        firstSong = (trackedFirst ?: legacyFirst)?.title?.takeIf(String::isNotBlank),
        mostRepeatedSong = repeatSong?.takeIf(String::isNotBlank),
        mostRepeatedCount = if (repeatSong == null) 0 else repeatCount,
        loyalArtist = loyal?.key?.let(artistNames::get),
        loyalArtistDays = loyal?.value?.size ?: 0,
        discoveredArtists = earlierArtists.takeIf { it.isNotEmpty() }
            ?.let { prior -> artistNames.keys.count { it !in prior } },
        longestStreak = longestStreak,
        comeback = comeback,
    )
}

private fun parseListeningDate(date: String): LocalDate? =
    runCatching { LocalDate.parse(date) }.getOrNull()
