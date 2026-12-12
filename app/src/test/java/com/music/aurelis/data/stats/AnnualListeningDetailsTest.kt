package com.music.aurelis.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnnualListeningDetailsTest {
    @Test
    fun combinesMonthsAndCountsActualDailyRecords() {
        val january = StoredBucket(
            month = "2026-01",
            tracks = listOf(TrackEntry("one", title = "First", ms = 70_000, first = 10L)),
            artists = listOf(
                NameEntry(name = "Returning", ms = 70_000, days = mutableMapOf("2026-01-31" to DayStats(70_000, 1))),
            ),
            days = mapOf(31 to 70_000),
        )
        val february = StoredBucket(
            month = "2026-02",
            tracks = listOf(
                TrackEntry("two", title = "Repeat", ms = 180_000,
                    days = mutableMapOf("2026-02-01" to DayStats(180_000, 4))),
            ),
            artists = listOf(
                NameEntry(name = "Returning", ms = 70_000, days = mutableMapOf("2026-02-01" to DayStats(70_000, 1))),
                NameEntry(name = "New", ms = 110_000, days = mutableMapOf("2026-02-02" to DayStats(110_000, 1))),
            ),
            days = mapOf(1 to 70_000, 2 to 110_000),
        )

        val result = requireNotNull(annualListeningDetails(listOf(february, january), setOf("returning")))

        assertEquals(listOf("Returning", "New"), result.months.map { it.topArtist })
        assertEquals("First", result.firstSong)
        assertEquals("Repeat", result.mostRepeatedSong)
        assertEquals(4, result.mostRepeatedCount)
        assertEquals("Returning", result.loyalArtist)
        assertEquals(2, result.loyalArtistDays)
        assertEquals(1, result.discoveredArtists)
        assertEquals(3, result.longestStreak)
    }

    @Test
    fun leavesUnsupportedHighlightsOutOfLegacyHistory() {
        val result = requireNotNull(annualListeningDetails(
            listOf(StoredBucket(
                month = "2026-01",
                tracks = listOf(TrackEntry("one", title = "Old track", ms = 45_000, plays = 7)),
                days = mapOf(10 to 45_000),
            )),
            earlierArtists = emptySet(),
        ))

        assertNull(result.firstSong)
        assertNull(result.mostRepeatedSong)
        assertNull(result.loyalArtist)
        assertNull(result.discoveredArtists)
        assertEquals(1, result.longestStreak)
    }
}
