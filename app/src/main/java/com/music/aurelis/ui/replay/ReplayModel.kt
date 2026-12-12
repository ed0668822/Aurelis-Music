// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class ReplayState(
    val period: ReplayPeriod,
    val summary: ReplaySummary?,
    val loading: Boolean,
    val memberSince: String?,
)

@Composable
fun rememberReplayState(active: Boolean): Pair<ReplayState, (ReplayPeriod) -> Unit> {
    var period by rememberSaveable { mutableStateOf(ReplayPeriod.THIS_YEAR) }
    var summary by remember { mutableStateOf<ReplaySummary?>(null) }
    var loading by remember { mutableStateOf(true) }
    var memberSince by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        memberSince = withContext(Dispatchers.IO) {
            ListeningStats.months().firstOrNull()?.let {
                "%02d/%02d".format(Locale.ROOT, it.monthValue, it.year % 100)
            }
        }
    }
    LaunchedEffect(period, active) {
        if (!active) return@LaunchedEffect
        loading = summary == null
        summary = ListeningStats.summary(period)
        loading = false

        ArtistFacts.revision.drop(1).collectLatest {
            delay(SETTLE_MILLIS)
            summary = ListeningStats.summary(period)
        }
    }
    return ReplayState(period, summary, loading, memberSince) to
        { next: ReplayPeriod -> period = next }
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
    ReplayStoryPage.SONGS -> runs(
        context.getString(R.string.replay_songs_start) to false,
        " " to false,
        context.replayCount(totalPlays, R.plurals.replay_song_count) to true,
        " " to false,
        (if (period == ReplayPeriod.THIS_WEEK) context.getString(R.string.replay_songs_end_week) else context.getString(R.string.replay_songs_end)) to false,
    )
    ReplayStoryPage.ARTISTS -> runs(
        (if (period == ReplayPeriod.THIS_WEEK) context.getString(R.string.replay_artist_start_week) else context.getString(R.string.replay_artist_start)) to false,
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
    ReplayStoryPage.ANNUAL_MOMENTS -> runs(context.getString(R.string.rewind_year_highlights) to true)
    ReplayStoryPage.AI_PERSONALITY -> runs(context.getString(R.string.replay_ai_archetype_kicker) to true)
    ReplayStoryPage.DISCOVERIES -> runs(context.getString(R.string.replay_discoveries_kicker) to true)
    ReplayStoryPage.SUMMARY -> runs(
        context.getString(R.string.replay_summary_start) to false,
        " " to false,
        if (period == ReplayPeriod.THIS_WEEK) context.getString(R.string.replay_summary_end_week) to true else label to true,
        if (period == ReplayPeriod.THIS_WEEK) " in music." to false else " in music." to false,
    )
}

fun ReplayPeriod.localizedChip(context: Context): String = when (this) {
    ReplayPeriod.THIS_WEEK -> context.getString(R.string.replay_this_week)
    ReplayPeriod.THIS_MONTH -> context.getString(R.string.this_month)
    ReplayPeriod.THIS_YEAR -> context.getString(R.string.this_year)
    ReplayPeriod.ALL_TIME -> context.getString(R.string.all_time)
}

fun ReplayPeriod.localizedTab(context: Context): String = when (this) {
    ReplayPeriod.THIS_WEEK -> context.getString(R.string.replay_period_weekly)
    ReplayPeriod.THIS_MONTH -> context.getString(R.string.replay_period_monthly)
    ReplayPeriod.THIS_YEAR -> context.getString(R.string.replay_period_yearly)
    ReplayPeriod.ALL_TIME -> context.getString(R.string.replay_period_lifetime)
}

fun ReplaySummary.localizedLabel(context: Context): String = when (period) {
    ReplayPeriod.THIS_WEEK -> "This week"
    ReplayPeriod.THIS_MONTH -> DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
        .format(LocalDate.now())
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }
    ReplayPeriod.THIS_YEAR -> LocalDate.now().year.toString()
    ReplayPeriod.ALL_TIME -> context.getString(R.string.all_time)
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

fun formatListening(context: Context, ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 60 -> context.getString(R.string.minutes_short, minutes)
        minutes < 1_440 -> context.getString(R.string.hours_minutes_short, minutes / 60, minutes % 60)
        else -> context.getString(R.string.minutes_grouped_short, grouped(minutes))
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
    add(
        ReplayHeroCard(
            label = context.getString(R.string.minutes_listened),
            value = formatMinutes(totalMs),
            detail = "${context.replayCount(totalPlays, R.plurals.replay_play_count)} · " +
                localizedLabel(context),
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

/** Comfortable interactive reading pace per story card (~7.5–9.5 s), independent of MP4 export. */
internal fun ReplayStoryPage.storyDurationMillis(): Long = when (this) {
    ReplayStoryPage.INTRO -> 7_500L
    ReplayStoryPage.MINUTES -> 8_000L
    ReplayStoryPage.ARTISTS -> 8_500L
    ReplayStoryPage.SONGS -> 9_500L
    ReplayStoryPage.ALBUMS -> 8_000L
    ReplayStoryPage.GENRES -> 8_500L
    ReplayStoryPage.ANNUAL_MOMENTS -> 8_500L
    ReplayStoryPage.AI_PERSONALITY -> 9_000L
    ReplayStoryPage.DISCOVERIES -> 8_000L
    ReplayStoryPage.SUMMARY -> 9_000L
    ReplayStoryPage.HABITS, ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND -> 8_200L
}

internal fun ReplaySummary.replayPages(): List<ReplayStoryPage> = ReplayStoryPage.ordered.filter {
    when (it) {
        ReplayStoryPage.ALBUMS -> albums.isNotEmpty()
        ReplayStoryPage.GENRES -> genres.isNotEmpty()
        ReplayStoryPage.ARTISTS -> artists.isNotEmpty()
        ReplayStoryPage.SONGS -> songs.isNotEmpty()
        ReplayStoryPage.DISCOVERIES -> distinctSongs > 0
        else -> true
    }
}

internal fun ReplaySummary.replayMoments(context: Context): List<Pair<String, String>> = buildList {
    annual?.months?.maxByOrNull { it.milliseconds }?.let {
        add(context.getString(R.string.replay2_top_month) to
            it.month.format(DateTimeFormatter.ofPattern("LLLL", context.resources.configuration.locales[0])))
    }
    peakHour?.let { add(context.getString(R.string.when_you_listen_the_most) to formatHour(context, it)) }
    add(context.getString(R.string.replay2_distinct_songs) to grouped(distinctSongs.toLong()))
    add(context.getString(R.string.replay2_distinct_artists) to grouped(distinctArtists.toLong()))
    addAll(annualStoryRows(context, ReplayStoryPage.ANNUAL_MOMENTS).filter { (label, _) ->
        label == context.getString(R.string.rewind_repeat) || label == context.getString(R.string.rewind_streak)
    })
    if (size < 6) busiestDay?.let {
        add(context.getString(R.string.your_biggest_day, formatListening(context, busiestDayMs)) to formatDay(context, it))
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
