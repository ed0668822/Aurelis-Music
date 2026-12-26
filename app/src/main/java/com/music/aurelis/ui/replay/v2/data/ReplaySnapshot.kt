// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.data

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.DataCoverage
import com.music.aurelis.data.stats.GenreCoverage
import com.music.aurelis.data.stats.PeriodComparison
import com.music.aurelis.data.stats.ReplayPeriod
import java.time.LocalDate
import java.time.YearMonth

/** Coverage contract preventing unavailable or legacy data from masquerading as zero. */
enum class Coverage {
    COMPLETE,
    PARTIAL,
    UNAVAILABLE,
}

internal fun DataCoverage.toReplayCoverage(): Coverage = when (this) {
    DataCoverage.COMPLETE -> Coverage.COMPLETE
    DataCoverage.PARTIAL -> Coverage.PARTIAL
    DataCoverage.UNAVAILABLE -> Coverage.UNAVAILABLE
}

/** Quantified metric paired with its evidence coverage level. */
data class Metric<T>(
    val value: T?,
    val coverage: Coverage,
) {
    init {
        require(coverage != Coverage.UNAVAILABLE || value == null) {
            "Metric with UNAVAILABLE coverage must have a null value"
        }
    }

    companion object {
        fun <T> unavailable(): Metric<T> = Metric(value = null, coverage = Coverage.UNAVAILABLE)
        fun <T> complete(value: T): Metric<T> = Metric(value = value, coverage = Coverage.COMPLETE)
        fun <T> partial(value: T): Metric<T> = Metric(value = value, coverage = Coverage.PARTIAL)
    }
}

/** Ranked immutable entity row (track, artist, album, genre, or discovery artist). */
data class ReplayRow(
    val id: String,
    val title: String,
    val ms: Long,
    val plays: Int,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val browseId: String? = null,
    val isLocal: Boolean = false,
    val playable: Boolean = false,
    val song: Song? = null,
)

enum class ReplayHeroKind {
    TRACK,
    ARTIST,
    TIME,
}

/** Protagonist selected deterministically from verified evidence in the snapshot. */
data class ReplayHero(
    val kind: ReplayHeroKind,
    val id: String,
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    val ms: Long,
    val plays: Int,
    val factId: String,
)

enum class ReplayFactCategory {
    SUMMARY,
    ACTIVITY,
    ARTIST,
    TRACK,
    ALBUM,
    GENRE,
    HOURS,
    EVOLUTION,
    DISCOVERY,
    COMEBACK,
    STREAK,
    SOURCE,
    PERSONALITY,
}

/** Verified fact identifier and numeric payload that stories and read-only consumers may cite. */
data class ReplayFactRef(
    val id: String,
    val category: ReplayFactCategory,
    val label: String,
    val primaryValue: Long? = null,
    val secondaryValue: Long? = null,
)

/** Comparable unit interval (day or month) inside an evolution chart. */
data class ReplayEvolutionPoint(
    val key: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val ms: Long,
    val plays: Int,
    val coverage: Coverage,
)

/** Artists first observed inside the active range relative to confirmed prior history. */
data class ReplayDiscoverySummary(
    val newArtists: List<ReplayRow>,
    val newArtistCount: Int,
    val earlierHistoryMonths: Int,
    val coverage: Coverage,
)

/** Track returning after at least [com.music.aurelis.data.stats.COMEBACK_MIN_GAP_DAYS] observed days. */
data class ReplayComebackFact(
    val trackId: String,
    val title: String,
    val artist: String?,
    val artworkUrl: String?,
    val previousDate: LocalDate,
    val returnDate: LocalDate,
    val gapDays: Int,
)

/** Longest consecutive calendar-day listening streak without interpolating missing days. */
data class ReplayStreakFact(
    val days: Int,
    val startDate: LocalDate,
    val endDate: LocalDate,
)

/** Classified local vs. streaming totals; notes hybrid track identities explicitly. */
data class ReplaySourceSummary(
    val localMs: Long,
    val localPlays: Int,
    val localTracks: Int,
    val streamingMs: Long,
    val streamingPlays: Int,
    val streamingTracks: Int,
    val hasHybridClassification: Boolean,
) {
    val totalMs: Long get() = localMs + streamingMs
    val totalPlays: Int get() = localPlays + streamingPlays
    val hasLocal: Boolean get() = localMs > 0L || localPlays > 0
    val hasStreaming: Boolean get() = streamingMs > 0L || streamingPlays > 0
}

/** Deterministic non-AI descriptive signals derived strictly from verified listening evidence. */
enum class PersonalityTraitKind {
    NIGHT_OWL,
    EARLY_LISTENER,
    PEAK_CONCENTRATED,
    DEEP_REPEATER,
    WIDE_EXPLORER,
    LOYAL_FOLLOWER,
    CONSISTENT_STREAKER,
    DISCOVERY_DRIVEN,
    LOCAL_CURATOR,
    STREAMING_NATIVE,
    HYBRID_COLLECTOR,
    ALBUM_LISTENER,
}

data class ReplayPersonalitySignal(
    val id: String,
    val kind: PersonalityTraitKind,
    val factIds: List<String>,
    val strength: Double,
)

/** Retention, truncation, and legacy-detail indicators surfaced honestly alongside metrics. */
data class ReplayLimits(
    val mayBeTruncated: Boolean = false,
    val mayHitRetentionLimit: Boolean = false,
    val hasUnknownLegacyDays: Boolean = false,
    val hasUnknownHourlyDetail: Boolean = false,
)

/** Immutable, defensively copied Replay snapshot shared by Stories, Dashboard, and continuity. */
data class ReplaySnapshot(
    val key: String,
    val range: ReplayRange,
    val totalMs: Metric<Long>,
    val plays: Metric<Long>,
    val tracks: List<ReplayRow>,
    val artists: List<ReplayRow>,
    val albums: List<ReplayRow>,
    val genres: Metric<List<ReplayRow>>,
    val days: Metric<Map<LocalDate, Long>>,
    val hours: Metric<List<Long>>,
    val period: ReplayPeriod,
    val qualifiedMs: Metric<Long>,
    val genreCoverage: GenreCoverage = GenreCoverage(),
    val comparison: PeriodComparison? = null,
    val evolution: Metric<List<ReplayEvolutionPoint>> = Metric.unavailable(),
    val discovery: Metric<ReplayDiscoverySummary> = Metric.unavailable(),
    val comeback: Metric<ReplayComebackFact> = Metric.unavailable(),
    val streak: Metric<ReplayStreakFact> = Metric.unavailable(),
    val source: Metric<ReplaySourceSummary> = Metric.unavailable(),
    val personalitySignals: List<ReplayPersonalitySignal> = emptyList(),
    val hero: ReplayHero? = null,
    val busiestDay: LocalDate? = null,
    val busiestDayMs: Long = 0L,
    val distinctSongs: Int = tracks.size,
    val distinctArtists: Int = artists.size,
    val distinctAlbums: Int = albums.size,
    val earliestMonth: YearMonth? = null,
    val availableMonths: List<YearMonth> = emptyList(),
    val limits: ReplayLimits = ReplayLimits(),
    val factCatalog: Map<String, ReplayFactRef> = emptyMap(),
    val signature: String = "",
    val revisionKey: String = "",
    val estimatedBytes: Long = 0L,
) {
    init {
        require(hours.value == null || hours.value.size == 24) {
            "Hours distribution must contain exactly 24 bins"
        }
    }

    /** True when any positive listening time or qualified play exists inside the range. */
    val hasListeningEvidence: Boolean
        get() = (totalMs.value ?: 0L) > 0L || (plays.value ?: 0L) > 0L

    /** True only when there is no observed listening evidence at all in this range. */
    val isEmpty: Boolean
        get() = !hasListeningEvidence

    /** True when at least one track cleared the qualified play threshold. */
    val hasQualifiedRankings: Boolean
        get() = tracks.isNotEmpty()

    /** Ordered tracks that can safely be handed to playback or playlist actions. */
    val playableTracks: List<ReplayRow>
        get() = tracks.filter { it.playable && it.song != null }

    /** Peak hour index (0..23), exposed only when hourly coverage is complete. */
    val peakHour: Int?
        get() {
            if (hours.coverage != Coverage.COMPLETE) return null
            val bins = hours.value ?: return null
            var bestHour: Int? = null
            var bestValue = 0L
            for (h in bins.indices) {
                val value = bins[h]
                if (value > bestValue) {
                    bestValue = value
                    bestHour = h
                }
            }
            return bestHour
        }
}
