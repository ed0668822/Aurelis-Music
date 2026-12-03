package com.music.aurelis.data.stats

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

data class AnnualListeningMonth(val month: YearMonth, val milliseconds: Long, val topArtist: String?)

data class AnnualListeningDetails(
    val months: List<AnnualListeningMonth>,
    val firstSong: String?,
    val mostRepeatedSong: String?,
    val mostRepeatedCount: Int,
    val loyalArtist: String?,
    val loyalArtistDays: Int,
    val discoveredArtists: Int?,
    val longestStreak: Int,
)

internal fun annualListeningDetails(
    buckets: List<StoredBucket>,
    earlierArtists: Set<String>,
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
        bucket.days.forEach { (day, ms) ->
            if (ms > 0 && day in 1..month.lengthOfMonth()) days += month.atDay(day)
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
        AnnualListeningMonth(
            month,
            bucket.tracks.sumOf { it.ms },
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
    )
}

private fun parseListeningDate(date: String): LocalDate? =
    runCatching { LocalDate.parse(date) }.getOrNull()
