// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.RankedSong
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val REPLAY_MIN_SONGS: Int = 10

@OptIn(ExperimentalCoroutinesApi::class)
private val ReplayStatsDispatcher = Dispatchers.Default.limitedParallelism(2)

internal fun ReplayPeriod.normalizeForReplay(): ReplayPeriod =
    if (this == ReplayPeriod.THIS_WEEK || this == ReplayPeriod.TODAY) ReplayPeriod.THIS_MONTH else this

internal fun ReplaySummary?.hasEnoughSongsForReplay(): Boolean =
    this != null && distinctSongs >= REPLAY_MIN_SONGS

internal fun replayRemainingSongs(distinctSongs: Int): Int =
    (REPLAY_MIN_SONGS - distinctSongs.coerceAtLeast(0)).coerceAtLeast(0)

internal data class ReplaySummaryKey(
    val period: ReplayPeriod,
    val month: YearMonth?,
    val year: Int?,
)

internal fun summaryKeyFor(
    period: ReplayPeriod,
    selectedMonth: YearMonth,
    selectedYear: Int,
): ReplaySummaryKey {
    val effectivePeriod = period.normalizeForReplay()
    return ReplaySummaryKey(
        period = effectivePeriod,
        month = if (effectivePeriod == ReplayPeriod.THIS_MONTH) selectedMonth else null,
        year = if (effectivePeriod == ReplayPeriod.THIS_YEAR) selectedYear else null,
    )
}

internal fun matchingSummaryForKey(
    cache: Map<ReplaySummaryKey, ReplaySummary>,
    key: ReplaySummaryKey,
): ReplaySummary? = cache[key]?.takeIf {
    it.period == key.period && it.targetMonth == key.month && it.targetYear == key.year
}

internal fun shouldAnimateReplayReveal(motionEnabled: Boolean, alreadySeen: Boolean): Boolean =
    motionEnabled && !alreadySeen

class ReplayState(
    val period: ReplayPeriod,
    val summary: ReplaySummary?,
    val loading: Boolean,
    val memberSince: String?,
    val selectedMonth: YearMonth = YearMonth.now(),
    val selectedYear: Int = LocalDate.now().year,
    val availableMonths: List<YearMonth> = emptyList(),
    val availableYears: List<Int> = emptyList(),
    val onSelectMonth: (YearMonth) -> Unit = {},
    val onSelectYear: (Int) -> Unit = {},
)

@Composable
fun rememberReplayState(active: Boolean): Pair<ReplayState, (ReplayPeriod) -> Unit> {
    var rawPeriod by rememberSaveable { mutableStateOf(ReplayPeriod.THIS_YEAR) }
    val period = rawPeriod.normalizeForReplay()
    LaunchedEffect(rawPeriod) {
        if (rawPeriod == ReplayPeriod.THIS_WEEK || rawPeriod == ReplayPeriod.TODAY) {
            rawPeriod = ReplayPeriod.THIS_MONTH
        }
    }
    var selectedMonthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selectedYear by rememberSaveable { mutableStateOf(LocalDate.now().year) }
    val selectedMonth = remember(selectedMonthKey) {
        runCatching { YearMonth.parse(selectedMonthKey) }.getOrElse { YearMonth.now() }
    }
    val summariesByKey = remember { mutableStateMapOf<ReplaySummaryKey, ReplaySummary>() }
    val currentKey = summaryKeyFor(period, selectedMonth, selectedYear)
    val currentSummary = matchingSummaryForKey(summariesByKey, currentKey)
    var loading by remember { mutableStateOf(true) }
    var memberSince by remember { mutableStateOf<String?>(null) }
    var availableMonths by remember { mutableStateOf<List<YearMonth>>(listOf(YearMonth.now())) }
    var availableYears by remember { mutableStateOf<List<Int>>(listOf(LocalDate.now().year)) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val storedMonths = withContext(ReplayStatsDispatcher) { ListeningStats.months() }
        val nowMonth = YearMonth.now()
        val nowYear = LocalDate.now().year
        availableMonths = (storedMonths + nowMonth).distinct().sortedDescending()
        availableYears = (storedMonths.map { it.year } + nowYear).distinct().sortedDescending()
        memberSince = storedMonths.firstOrNull()?.let {
            "%02d/%02d".format(Locale.ROOT, it.monthValue, it.year % 100)
        }
    }
    LaunchedEffect(currentKey, active) {
        if (!active) return@LaunchedEffect
        loading = matchingSummaryForKey(summariesByKey, currentKey) == null
        summariesByKey[currentKey] = withContext(ReplayStatsDispatcher) {
            ListeningStats.summary(
                period = currentKey.period,
                month = currentKey.month,
                year = currentKey.year,
            )
        }
        loading = false

        ArtistFacts.revision.drop(1).collectLatest {
            delay(SETTLE_MILLIS)
            summariesByKey[currentKey] = withContext(ReplayStatsDispatcher) {
                ListeningStats.summary(
                    period = currentKey.period,
                    month = currentKey.month,
                    year = currentKey.year,
                )
            }
        }
    }
    return ReplayState(
        period = period,
        summary = currentSummary,
        loading = loading || (active && currentSummary == null),
        memberSince = memberSince,
        selectedMonth = selectedMonth,
        selectedYear = selectedYear,
        availableMonths = availableMonths,
        availableYears = availableYears,
        onSelectMonth = { next -> selectedMonthKey = next.toString() },
        onSelectYear = { next -> selectedYear = next },
    ) to { next: ReplayPeriod -> rawPeriod = next.normalizeForReplay() }
}

private const val SETTLE_MILLIS = 1_200L

data class HeadlineRun(val text: String, val bold: Boolean)

private fun runs(vararg parts: Pair<String, Boolean>): List<HeadlineRun> =
    parts.map { HeadlineRun(it.first, it.second) }

fun ReplaySummary.storyHeadline(
    context: Context,
    page: ReplayStoryPage,
    minutes: Long? = null,
): List<HeadlineRun> = when (page) {
    ReplayStoryPage.INTRO -> runs(
        context.getString(R.string.replay_intro_start) to false,
        " " to false,
        "Replay" to true,
        " " to false,
        context.getString(R.string.replay_intro_end) to false,
    )
    ReplayStoryPage.MINUTES -> {
        val shown = minutes ?: this.minutes
        runs(
            context.getString(R.string.replay_minutes_start) to false,
            " " to false,
            context.resources.getQuantityString(
                R.plurals.replay_minutes_unit,
                shown.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                grouped(shown),
            ) to true,
            " " to false,
            context.getString(R.string.replay_minutes_end) to false,
        )
    }
    ReplayStoryPage.SONGS -> {
        val endingRes = when (period.normalizeForReplay()) {
            ReplayPeriod.THIS_MONTH -> R.string.replay_v2_songs_filled_month
            ReplayPeriod.THIS_YEAR -> R.string.replay_v2_songs_filled_year
            else -> R.string.replay_v2_songs_filled_all_time
        }
        runs(
            context.getString(R.string.replay_songs_start) to false,
            " " to false,
            context.replayCount(totalPlays, R.plurals.replay_song_count) to true,
            " " to false,
            context.getString(endingRes) to false,
        )
    }
    ReplayStoryPage.ARTISTS -> runs(
        context.getString(R.string.replay_artist_start) to false,
        " " to false,
        context.getString(R.string.replay_artist_focus) to true,
        " " to false,
        context.getString(R.string.replay_artist_end) to false,
    )
    ReplayStoryPage.ALBUMS -> runs(
        context.getString(R.string.replay_album_start) to false,
        " " to false,
        context.getString(R.string.replay_album_focus) to true,
        " " to false,
        context.getString(R.string.replay_album_end) to false,
    )
    ReplayStoryPage.GENRES -> runs(
        context.getString(R.string.replay_genre_start) to false,
        " " to false,
        context.getString(R.string.replay_genre_focus) to true,
        " " to false,
        context.getString(R.string.replay_genre_end) to false,
    )
    ReplayStoryPage.HABITS -> runs(
        context.getString(R.string.replay_habits_start) to false,
        " " to false,
        context.replayCount(distinctSongs, R.plurals.replay_song_count) to true,
        " " to false,
        context.getString(R.string.replay_habits_middle) to false,
        " " to false,
        context.replayCount(distinctArtists, R.plurals.replay_artist_count) to true,
        "." to false,
    )
    ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND ->
        runs(context.getString(R.string.rewind_monthly_activity) to true)
    ReplayStoryPage.ANNUAL_MOMENTS -> runs(period.highlightsHeading(context) to true)
    ReplayStoryPage.AI_PERSONALITY -> runs(context.getString(R.string.replay_ai_archetype_kicker) to true)
    ReplayStoryPage.DISCOVERIES -> runs(context.getString(R.string.replay_discoveries_kicker) to true)
    ReplayStoryPage.SUMMARY -> {
        val periodLabel = localizedLabel(context)
        val formatted = context.getString(R.string.replay_v2_summary_in_music, periodLabel)
        val labelIdx = formatted.indexOf(periodLabel)
        if (labelIdx >= 0) {
            runs(
                formatted.substring(0, labelIdx) to false,
                periodLabel to true,
                formatted.substring(labelIdx + periodLabel.length) to false,
            ).filter { it.text.isNotEmpty() }
        } else {
            runs(formatted to true)
        }
    }
}

fun ReplayPeriod.localizedChip(context: Context): String = when (normalizeForReplay()) {
    ReplayPeriod.THIS_MONTH -> context.getString(R.string.this_month)
    ReplayPeriod.THIS_YEAR -> context.getString(R.string.this_year)
    else -> context.getString(R.string.replay_v2_period_all_time)
}

fun ReplayPeriod.localizedTab(context: Context, compact: Boolean = false): String = when (normalizeForReplay()) {
    ReplayPeriod.THIS_MONTH -> context.getString(R.string.replay_v2_period_month)
    ReplayPeriod.THIS_YEAR -> context.getString(R.string.replay_v2_period_year)
    else -> context.getString(
        if (compact) R.string.replay_v2_period_all_time_compact else R.string.replay_v2_period_all_time,
    )
}

fun ReplaySummary.localizedLabel(context: Context): String {
    val locale = context.resources.configuration.locales[0]
    return when (period.normalizeForReplay()) {
        ReplayPeriod.THIS_MONTH -> {
            val ym = targetMonth ?: YearMonth.now()
            DateTimeFormatter.ofPattern("MMMM yyyy", locale)
                .format(ym)
                .replaceFirstChar { it.titlecase(locale) }
        }
        ReplayPeriod.THIS_YEAR -> (targetYear ?: LocalDate.now().year).toString()
        else -> context.getString(R.string.replay_v2_period_all_time)
    }
}

fun ReplaySummary.shortPeriodTag(context: Context): String {
    val locale = context.resources.configuration.locales[0]
    return when (period.normalizeForReplay()) {
        ReplayPeriod.THIS_YEAR -> (targetYear ?: LocalDate.now().year).toString()
        ReplayPeriod.THIS_MONTH -> {
            val ym = targetMonth ?: YearMonth.now()
            DateTimeFormatter.ofPattern("MMM yyyy", locale).format(ym).uppercase(locale)
        }
        else -> context.getString(R.string.replay_v2_period_all_time).uppercase(locale)
    }
}

internal fun ReplaySummary.heroStoryCta(context: Context): String {
    val locale = context.resources.configuration.locales[0]
    return when (period.normalizeForReplay()) {
        ReplayPeriod.THIS_MONTH -> {
            val ym = targetMonth ?: YearMonth.now()
            val monthName = DateTimeFormatter.ofPattern("MMMM", locale).format(ym)
            context.getString(R.string.replay_v2_cta_month, monthName)
        }
        ReplayPeriod.THIS_YEAR -> context.getString(
            R.string.replay_v2_cta_year,
            targetYear ?: LocalDate.now().year,
        )
        else -> context.getString(R.string.replay_v2_cta_all_time)
    }
}

internal fun ReplayPeriod.highlightsHeading(context: Context): String = when (normalizeForReplay()) {
    ReplayPeriod.THIS_MONTH -> context.getString(R.string.replay_v2_highlights_month)
    ReplayPeriod.THIS_YEAR -> context.getString(R.string.replay_v2_highlights_year)
    else -> context.getString(R.string.replay_v2_highlights_all_time)
}

internal fun ReplayPeriod.emptyTitle(context: Context, year: Int): String = when (normalizeForReplay()) {
    ReplayPeriod.THIS_MONTH -> context.getString(R.string.replay_v2_empty_title_month)
    ReplayPeriod.THIS_YEAR -> context.getString(R.string.replay_v2_empty_title_year, year)
    else -> context.getString(R.string.replay_v2_empty_title_all_time)
}

fun ReplaySummary.storyArtwork(page: ReplayStoryPage): String? {
    val pool = (
        songs.map { it.song.thumbnailUrl } +
            artists.map { it.artworkUrl } +
            albums.map { it.artworkUrl }
        ).filterNotNull().distinct()
    val pinned = when (page) {
        ReplayStoryPage.SONGS -> songs.firstOrNull()?.song?.thumbnailUrl
        ReplayStoryPage.ARTISTS -> artists.firstOrNull()?.artworkUrl
        ReplayStoryPage.ALBUMS -> albums.firstOrNull()?.artworkUrl
        else -> null
    }
    if (pinned != null) return pinned
    if (pool.isEmpty()) return null
    return pool[page.ordinal % pool.size]
}

fun storyHue(page: ReplayStoryPage): Float = when (page) {
    ReplayStoryPage.INTRO -> 0f
    ReplayStoryPage.MINUTES -> 40f
    ReplayStoryPage.SONGS -> 95f
    ReplayStoryPage.ARTISTS -> 145f
    ReplayStoryPage.ALBUMS -> 195f
    ReplayStoryPage.GENRES -> 240f
    ReplayStoryPage.HABITS -> 285f
    ReplayStoryPage.ANNUAL_MONTHS_FIRST -> 210f
    ReplayStoryPage.ANNUAL_MONTHS_SECOND -> 250f
    ReplayStoryPage.ANNUAL_MOMENTS -> 305f
    ReplayStoryPage.AI_PERSONALITY -> 270f
    ReplayStoryPage.DISCOVERIES -> 125f
    ReplayStoryPage.SUMMARY -> 325f
}

enum class ReplayStoryPage {
    INTRO, MINUTES, ARTISTS, SONGS, ALBUMS, GENRES, HABITS,
    ANNUAL_MONTHS_FIRST, ANNUAL_MONTHS_SECOND, ANNUAL_MOMENTS,
    AI_PERSONALITY, DISCOVERIES, SUMMARY;

    companion object {
        val ordered: List<ReplayStoryPage> = listOf(
            INTRO, MINUTES, ARTISTS, SONGS, ALBUMS, GENRES,
            ANNUAL_MOMENTS, AI_PERSONALITY, DISCOVERIES, SUMMARY,
        )
    }
}

internal fun ReplaySummary.annualStoryRows(context: Context, page: ReplayStoryPage): List<Pair<String, String>> {
    val details = annual ?: return emptyList()
    val locale = context.resources.configuration.locales[0]
    val numbers = java.text.NumberFormat.getIntegerInstance(locale)
    return when (page) {
        ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND -> {
            val months = if (page == ReplayStoryPage.ANNUAL_MONTHS_FIRST) 1..6 else 7..12
            details.months.filter { it.month.monthValue in months }.map { entry ->
                val month = entry.month.format(DateTimeFormatter.ofPattern("LLLL", locale))
                val duration = formatListening(context, entry.milliseconds)
                val value = listOfNotNull(duration, entry.topArtist).joinToString(" · ")
                month to value
            }
        }
        ReplayStoryPage.ANNUAL_MOMENTS -> buildList {
            details.firstSong?.let { add(context.getString(R.string.rewind_first_song) to it) }
            details.mostRepeatedSong?.let {
                val plays = context.getString(R.string.card_plays_format, numbers.format(details.mostRepeatedCount))
                add(context.getString(R.string.rewind_repeat) to "$it · $plays")
            }
            details.loyalArtist?.let {
                val days = context.getString(R.string.rewind_days, numbers.format(details.loyalArtistDays))
                add(context.getString(R.string.rewind_loyal_artist) to "$it · $days")
            }
            details.discoveredArtists?.takeIf { it > 0 }?.let {
                add(context.getString(R.string.rewind_discoveries) to numbers.format(it))
            }
            if (details.longestStreak > 1) {
                add(context.getString(R.string.rewind_streak) to
                    context.getString(R.string.rewind_days, numbers.format(details.longestStreak)))
            }
        }
        else -> emptyList()
    }
}

/** Structured duration equivalence for listening totals of 60 minutes or more. */
sealed class DurationEquivalent {
    data class HoursMinutes(val hours: Long, val minutes: Long) : DurationEquivalent()
    data class DaysHours(val days: Long, val hours: Long) : DurationEquivalent()
    data class MonthsDays(val months: Long, val days: Long) : DurationEquivalent()
}

private const val MINUTES_PER_HOUR = 60L
private const val MINUTES_PER_DAY = 1_440L
private const val MINUTES_PER_MONTH = 43_200L // 30-day month

/**
 * Computes a human-readable duration equivalence for [totalMinutes]:
 * - `< 60 min` -> `null` (avoid repeating plain minutes)
 * - `60 min .. < 24 h` -> hours + minutes
 * - `>= 24 h .. < 30 days` -> days + hours
 * - `>= 30 days` -> 30-day months + remaining days
 */
fun computeDurationEquivalentFromMinutes(totalMinutes: Long): DurationEquivalent? {
    val safeMinutes = totalMinutes.coerceAtLeast(0L)
    return when {
        safeMinutes < MINUTES_PER_HOUR -> null
        safeMinutes < MINUTES_PER_DAY -> DurationEquivalent.HoursMinutes(
            hours = safeMinutes / MINUTES_PER_HOUR,
            minutes = safeMinutes % MINUTES_PER_HOUR,
        )
        safeMinutes < MINUTES_PER_MONTH -> DurationEquivalent.DaysHours(
            days = safeMinutes / MINUTES_PER_DAY,
            hours = (safeMinutes % MINUTES_PER_DAY) / MINUTES_PER_HOUR,
        )
        else -> DurationEquivalent.MonthsDays(
            months = safeMinutes / MINUTES_PER_MONTH,
            days = (safeMinutes % MINUTES_PER_MONTH) / MINUTES_PER_DAY,
        )
    }
}

/** Computes a human-readable duration equivalence for [totalMs] using whole minutes. */
fun computeDurationEquivalent(totalMs: Long): DurationEquivalent? =
    computeDurationEquivalentFromMinutes(totalMs.coerceAtLeast(0L) / 60_000L)

/** Localized secondary duration line (e.g., "Equivalent to 5 h 22 min"), or null under 60 min. */
fun formatDurationEquivalentFromMinutes(context: Context, totalMinutes: Long): String? =
    when (val eq = computeDurationEquivalentFromMinutes(totalMinutes)) {
        null -> null
        is DurationEquivalent.HoursMinutes -> if (eq.minutes > 0L) {
            context.getString(R.string.replay_equiv_hours_minutes, eq.hours, eq.minutes)
        } else {
            context.getString(R.string.replay_equiv_hours, eq.hours)
        }
        is DurationEquivalent.DaysHours -> when {
            eq.days == 1L && eq.hours > 0L -> context.getString(R.string.replay_equiv_one_day_hours, eq.hours)
            eq.days == 1L -> context.getString(R.string.replay_equiv_one_day)
            eq.hours > 0L -> context.getString(R.string.replay_equiv_days_hours, eq.days, eq.hours)
            else -> context.getString(R.string.replay_equiv_days, eq.days)
        }
        is DurationEquivalent.MonthsDays -> when {
            eq.months == 1L && eq.days > 0L -> context.getString(R.string.replay_equiv_one_month_days, eq.days)
            eq.months == 1L -> context.getString(R.string.replay_equiv_one_month)
            eq.days > 0L -> context.getString(R.string.replay_equiv_months_days, eq.months, eq.days)
            else -> context.getString(R.string.replay_equiv_months, eq.months)
        }
    }

/** Localized secondary duration line (e.g., "Equivalent to 5 h 22 min"), or null under 60 min. */
fun formatDurationEquivalent(context: Context, ms: Long): String? =
    formatDurationEquivalentFromMinutes(context, ms.coerceAtLeast(0L) / 60_000L)

internal fun formatMinutesMilestoneBadge(minutes: Long, templateWithZero: String): String =
    templateWithZero.replaceFirst("0", grouped(minutes.coerceAtLeast(0L)))

/** Localized milestone badge for listening minutes (e.g., "786 min"), avoiding ambiguous "M". */
fun formatMinutesMilestoneBadge(context: Context, minutes: Long): String =
    formatMinutesMilestoneBadge(minutes, context.getString(R.string.minutes_short, 0))

fun formatListening(context: Context, ms: Long): String {
    val minutes = ms.coerceAtLeast(0L) / 60_000L
    return when {
        minutes < MINUTES_PER_HOUR -> context.getString(R.string.minutes_short, minutes)
        minutes < MINUTES_PER_DAY -> context.getString(R.string.hours_minutes_short, minutes / 60L, minutes % 60L)
        else -> {
            val days = minutes / MINUTES_PER_DAY
            val hours = (minutes % MINUTES_PER_DAY) / MINUTES_PER_HOUR
            if (hours > 0L) {
                context.getString(R.string.days_hours_short, days, hours)
            } else {
                context.getString(R.string.days_short, days)
            }
        }
    }
}

fun formatMinutes(ms: Long): String = grouped(ms / 60_000)

fun grouped(value: Long): String = String.format(Locale.US, "%,d", value)

fun formatHour(context: Context, hour: Int): String = when (hour) {
    0 -> context.getString(R.string.midnight)
    12 -> context.getString(R.string.midday)
    in 1..11 -> context.getString(R.string.hour_am, hour)
    else -> context.getString(R.string.hour_pm, hour - 12)
}

fun formatDay(context: Context, iso: String): String = runCatching {
    LocalDate.parse(iso).format(
        DateTimeFormatter.ofPattern("d MMMM", context.resources.configuration.locales[0]),
    )
}.getOrDefault(iso)

fun Context.replayCount(count: Int, plural: Int): String =
    resources.getQuantityString(plural, count, grouped(count.toLong()))

data class ReplayRow(
    val key: String,
    val rank: Int,
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    val ms: Long,
    val plays: Int,
)

fun ReplaySummary.songRows(limit: Int): List<ReplayRow> =
    songs.take(limit).mapIndexed { index, entry ->
        ReplayRow(
            key = entry.song.videoId,
            rank = index + 1,
            title = entry.song.title,
            subtitle = entry.song.artist.takeIf { it.isNotBlank() },
            artworkUrl = entry.song.thumbnailUrl,
            ms = entry.ms,
            plays = entry.plays,
        )
    }

fun ReplaySummary.artistRows(limit: Int): List<ReplayRow> =
    artists.take(limit).mapIndexed { index, entry ->
        ReplayRow(
            key = entry.title,
            rank = index + 1,
            title = entry.title,
            subtitle = null,
            artworkUrl = entry.artworkUrl,
            ms = entry.ms,
            plays = entry.plays,
        )
    }

fun ReplaySummary.albumRows(limit: Int): List<ReplayRow> =
    albums.take(limit).mapIndexed { index, entry ->
        ReplayRow(
            key = entry.title + "|" + entry.subtitle.orEmpty(),
            rank = index + 1,
            title = entry.title,
            subtitle = entry.subtitle,
            artworkUrl = entry.artworkUrl,
            ms = entry.ms,
            plays = entry.plays,
        )
    }

fun ReplaySummary.genreRows(limit: Int): List<ReplayRow> =
    genres.take(limit).mapIndexed { index, entry ->
        ReplayRow(
            key = entry.title,
            rank = index + 1,
            title = entry.title,
            subtitle = null,
            artworkUrl = null,
            ms = entry.ms,
            plays = entry.plays,
        )
    }

data class ReplayHeroCard(
    val label: String,
    val value: String,
    val detail: String?,
    val artworkUrl: String?,
    val page: ReplayStoryPage,
)

fun ReplaySummary.cards(context: Context): List<ReplayHeroCard> = buildList {
    val equiv = formatDurationEquivalent(context, totalMs)
    add(
        ReplayHeroCard(
            label = context.getString(R.string.minutes_listened),
            value = formatMinutes(totalMs),
            detail = listOfNotNull(
                equiv,
                context.replayCount(totalPlays, R.plurals.replay_play_count),
                localizedLabel(context),
            ).joinToString(" · "),
            artworkUrl = songs.firstOrNull()?.song?.thumbnailUrl,
            page = ReplayStoryPage.MINUTES,
        ),
    )
    songs.firstOrNull()?.let {
        add(
            ReplayHeroCard(
                label = context.getString(R.string.top_song),
                value = it.song.title,
                detail = "${it.song.artist} · ${context.replayCount(it.plays, R.plurals.replay_play_count)}",
                artworkUrl = it.song.thumbnailUrl,
                page = ReplayStoryPage.SONGS,
            ),
        )
    }
    artists.firstOrNull()?.let {
        add(
            ReplayHeroCard(
                label = context.getString(R.string.top_artist),
                value = it.title,
                detail = "${formatListening(context, it.ms)} · " +
                    context.replayCount(it.plays, R.plurals.replay_play_count),
                artworkUrl = it.artworkUrl,
                page = ReplayStoryPage.ARTISTS,
            ),
        )
    }
    albums.firstOrNull()?.let {
        add(
            ReplayHeroCard(
                label = context.getString(R.string.top_album),
                value = it.title,
                detail = listOfNotNull(it.subtitle, formatListening(context, it.ms)).joinToString(" · "),
                artworkUrl = it.artworkUrl,
                page = ReplayStoryPage.ALBUMS,
            ),
        )
    }
}

/** Unified 10-chapter Aurelis Replay MP4 export timeline: ~43.5 seconds for readable pacing. */
internal fun ReplayStoryPage.durationMillis(): Long = when (this) {
    ReplayStoryPage.INTRO -> 3_800L
    ReplayStoryPage.MINUTES -> 4_200L
    ReplayStoryPage.ARTISTS -> 4_500L
    ReplayStoryPage.SONGS -> 4_800L
    ReplayStoryPage.ALBUMS -> 4_200L
    ReplayStoryPage.GENRES -> 4_200L
    ReplayStoryPage.ANNUAL_MOMENTS -> 4_400L
    ReplayStoryPage.AI_PERSONALITY -> 4_800L
    ReplayStoryPage.DISCOVERIES -> 4_000L
    ReplayStoryPage.SUMMARY -> 4_600L
    ReplayStoryPage.HABITS, ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND -> 4_200L
}

/** Maps a legacy [ReplayStoryPage] to its canonical [ReplayChapterId]. */
internal fun ReplayStoryPage.toChapterId(): ReplayChapterId = when (this) {
    ReplayStoryPage.INTRO -> ReplayChapterId.INTRO
    ReplayStoryPage.MINUTES -> ReplayChapterId.MINUTES
    ReplayStoryPage.ARTISTS -> ReplayChapterId.ARTISTS
    ReplayStoryPage.SONGS -> ReplayChapterId.SONGS
    ReplayStoryPage.ALBUMS -> ReplayChapterId.ALBUMS
    ReplayStoryPage.GENRES -> ReplayChapterId.GENRES
    ReplayStoryPage.ANNUAL_MOMENTS,
    ReplayStoryPage.HABITS,
    ReplayStoryPage.ANNUAL_MONTHS_FIRST,
    ReplayStoryPage.ANNUAL_MONTHS_SECOND,
    -> ReplayChapterId.MOMENTS
    ReplayStoryPage.AI_PERSONALITY -> ReplayChapterId.PERSONALITY
    ReplayStoryPage.DISCOVERIES -> ReplayChapterId.DISCOVERIES
    ReplayStoryPage.SUMMARY -> ReplayChapterId.SUMMARY
}

/** Deterministic settled hero timestamp for static poster export and preview thumbnails. */
internal fun ReplayStoryPage.heroHoldMillis(): Long = toChapterId().heroHoldMillis()

/** Interactive chapter duration per story card; Summary stays open until user dismisses it. */
internal fun ReplayStoryPage.storyDurationMillis(): Long = when (this) {
    ReplayStoryPage.SUMMARY -> 60_000L
    else -> toChapterId().durationMs
}

internal fun ReplaySummary.replayPages(): List<ReplayStoryPage> = ReplayStoryPage.ordered.filter {
    when (it) {
        ReplayStoryPage.ALBUMS -> albums.isNotEmpty()
        ReplayStoryPage.GENRES -> genres.isNotEmpty() || hourOfDay.any { it > 0L }
        ReplayStoryPage.ARTISTS -> artists.isNotEmpty()
        ReplayStoryPage.SONGS -> songs.isNotEmpty()
        ReplayStoryPage.DISCOVERIES -> distinctSongs > 0
        else -> true
    }
}

internal fun ReplaySummary.replayMoments(context: Context): List<Pair<String, String>> = buildList {
    val effectivePeriod = period.normalizeForReplay()
    val locale = context.resources.configuration.locales[0]
    annual?.months?.maxByOrNull { it.milliseconds }?.let {
        add(
            context.getString(R.string.replay_v2_moment_peak_month) to
                it.month.format(DateTimeFormatter.ofPattern("LLLL", locale)),
        )
    }
    peakHour?.let {
        add(context.getString(R.string.replay_v2_moment_peak_hour) to formatHour(context, it))
    }
    add(context.getString(R.string.replay_v2_moment_songs) to grouped(distinctSongs.toLong()))
    add(context.getString(R.string.replay_v2_moment_artists) to grouped(distinctArtists.toLong()))
    busiestDay?.takeIf { it.isNotBlank() }?.let {
        add(context.getString(R.string.replay_v2_moment_top_day) to formatDay(context, it))
    }
    annual?.takeIf { it.longestStreak > 1 }?.let { details ->
        val streakLabel = if (effectivePeriod == ReplayPeriod.ALL_TIME) {
            R.string.replay_v2_moment_record_streak
        } else {
            R.string.replay_v2_moment_best_streak
        }
        add(
            context.getString(streakLabel) to
                context.replayCount(details.longestStreak, R.plurals.replay_v2_days_count),
        )
    }
}.take(6)

internal fun ReplayStoryPage.replayColors(): Pair<Long, Long> = when (this) {
    ReplayStoryPage.INTRO -> 0xFF0C0E16L to 0xFF161B33L
    ReplayStoryPage.MINUTES -> 0xFF0E1630L to 0xFF0C0E16L
    ReplayStoryPage.ARTISTS -> 0xFF260F1CL to 0xFF0C0E16L
    ReplayStoryPage.SONGS -> 0xFF1D1234L to 0xFF0C0E16L
    ReplayStoryPage.ALBUMS -> 0xFF29190CL to 0xFF0C0E16L
    ReplayStoryPage.GENRES -> 0xFF0E211AL to 0xFF0C0E16L
    ReplayStoryPage.ANNUAL_MOMENTS -> 0xFF101931L to 0xFF0C0E16L
    ReplayStoryPage.AI_PERSONALITY -> 0xFF1A1133L to 0xFF0C0E16L
    ReplayStoryPage.DISCOVERIES -> 0xFF0D2018L to 0xFF0C0E16L
    ReplayStoryPage.SUMMARY -> 0xFF131A36L to 0xFF0C0E16L
    else -> 0xFF161B33L to 0xFF0C0E16L
}

internal fun ReplayStoryPage.replayAccentColor(): Long = when (this) {
    ReplayStoryPage.INTRO -> 0xFF3B66FFL
    ReplayStoryPage.MINUTES -> 0xFFB8C4FFL
    ReplayStoryPage.ARTISTS -> 0xFFFF4D6DL
    ReplayStoryPage.SONGS -> 0xFF9B6BFFL
    ReplayStoryPage.ALBUMS -> 0xFFFF9F43L
    ReplayStoryPage.GENRES -> 0xFFC8FF3DL
    ReplayStoryPage.ANNUAL_MOMENTS -> 0xFF3B66FFL
    ReplayStoryPage.AI_PERSONALITY -> 0xFF9B6BFFL
    ReplayStoryPage.DISCOVERIES -> 0xFFC8FF3DL
    ReplayStoryPage.SUMMARY -> 0xFF3B66FFL
    else -> 0xFFB8C4FFL
}

internal enum class ReplayLensKind { DISCOVERY, LOYALTY, COMEBACK }

@Immutable
internal data class ReplayLensItem(
    val kind: ReplayLensKind,
    val badge: String,
    val headline: String,
    val detail: String,
)

internal fun isCompactAllTimeTab(widthDp: Float, fontScale: Float): Boolean =
    widthDp < 360f || fontScale >= 1.35f

internal fun shouldStackMilestones(fontScale: Float): Boolean =
    fontScale >= 1.35f

internal fun resolvePeriodAnchor(
    period: ReplayPeriod,
    selectedMonth: YearMonth,
    selectedYear: Int,
    availableMonths: List<YearMonth>,
    availableYears: List<Int>,
): ReplaySummaryKey {
    val effective = period.normalizeForReplay()
    return when (effective) {
        ReplayPeriod.THIS_MONTH -> {
            val anchorMonth = when {
                availableMonths.isEmpty() -> selectedMonth
                selectedMonth in availableMonths -> selectedMonth
                else -> availableMonths.last()
            }
            ReplaySummaryKey(effective, month = anchorMonth, year = null)
        }
        ReplayPeriod.THIS_YEAR -> {
            val anchorYear = when {
                availableYears.isEmpty() -> selectedYear
                selectedYear in availableYears -> selectedYear
                else -> availableYears.last()
            }
            ReplaySummaryKey(effective, month = null, year = anchorYear)
        }
        else -> ReplaySummaryKey(ReplayPeriod.ALL_TIME, month = null, year = null)
    }
}

internal fun RankedSong.toPlaylistSong(): Song = Song(
    videoId = song.videoId,
    title = song.title,
    artist = song.artist,
    thumbnailUrl = song.thumbnailUrl,
    durationText = song.durationText,
    artistId = song.artistId,
    albumId = song.albumId,
    albumName = song.albumName,
    isVideo = song.isVideo,
)

internal fun ReplaySummary.toPlaylistSongs(limit: Int = 20): List<Song> =
    songs
        .asSequence()
        .filter { it.song.videoId.isNotBlank() }
        .take(limit)
        .map { it.toPlaylistSong() }
        .toList()

internal fun ReplaySummary.playlistTitle(context: Context): String =
    context.getString(R.string.replay_v2_playlist_title, localizedLabel(context))

internal fun ReplaySummary.availableLensKinds(): List<ReplayLensKind> = buildList {
    val details = annual ?: return@buildList
    if ((details.discoveredArtists ?: 0) > 0) {
        add(ReplayLensKind.DISCOVERY)
    }
    if (!details.loyalArtist.isNullOrBlank() && details.loyalArtistDays > 1) {
        add(ReplayLensKind.LOYALTY)
    }
    if (details.comeback != null) {
        add(ReplayLensKind.COMEBACK)
    }
}

internal fun ReplaySummary.buildLenses(context: Context): List<ReplayLensItem> {
    val details = annual ?: return emptyList()
    return buildList {
        val discovered = details.discoveredArtists ?: 0
        if (discovered > 0) {
            val countText = grouped(discovered.toLong())
            add(
                ReplayLensItem(
                    kind = ReplayLensKind.DISCOVERY,
                    badge = context.getString(R.string.replay_v2_lens_discovery),
                    headline = context.replayCount(discovered, R.plurals.replay_v2_artists_count),
                    detail = context.getString(R.string.replay_v2_lens_discovery_detail, countText),
                ),
            )
        }
        val loyalArtist = details.loyalArtist?.takeIf { it.isNotBlank() }
        if (loyalArtist != null && details.loyalArtistDays > 1) {
            val daysLabel = context.replayCount(details.loyalArtistDays, R.plurals.replay_v2_days_count)
            add(
                ReplayLensItem(
                    kind = ReplayLensKind.LOYALTY,
                    badge = context.getString(R.string.replay_v2_lens_loyalty),
                    headline = loyalArtist,
                    detail = context.getString(R.string.replay_v2_lens_loyalty_detail, daysLabel),
                ),
            )
        }
        val comeback = details.comeback
        if (comeback != null) {
            val daysLabel = context.replayCount(comeback.gapDays, R.plurals.replay_v2_days_count)
            add(
                ReplayLensItem(
                    kind = ReplayLensKind.COMEBACK,
                    badge = context.getString(R.string.replay_v2_lens_comeback),
                    headline = comeback.title,
                    detail = context.getString(R.string.replay_v2_lens_comeback_detail, daysLabel),
                ),
            )
        }
    }
}
