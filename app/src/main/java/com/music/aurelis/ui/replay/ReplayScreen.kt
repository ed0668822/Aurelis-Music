// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.icons.AurelisIcons
import com.music.aurelis.ui.player.MeshGradientBackground
import com.music.aurelis.ui.player.rememberArtworkColors
import com.music.aurelis.ui.theme.AccentRed
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** Whether the Replay page is being shown in dark mode (vs light). */
@Composable
private fun isDarkMode(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.5f

/**
 * The Replay page: four headline cards, four charts and a way to share the lot.
 */
@Composable
fun ReplayScreen(
    state: ReplayState,
    /** The signed-in account name embossed on the Replay cards. */
    holder: String,
    onPeriodChange: (ReplayPeriod) -> Unit,
    onOpenStory: (ReplayStoryPage) -> Unit,
    onPlaySong: (Song) -> Unit,
    onOpenArtist: (String?, String) -> Unit,
    onOpenAlbum: (String?, String, String?, String?) -> Unit,
    onSearchGenre: (String) -> Unit = {},
    onShare: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    landingPage: ReplayStoryPage = ReplayStoryPage.INTRO,
) {
    val context = LocalContext.current
    val summary = state.summary
    val showAnnualOverview = state.period == ReplayPeriod.THIS_MONTH ||
        state.period == ReplayPeriod.THIS_YEAR ||
        state.period == ReplayPeriod.ALL_TIME
    val scope = rememberCoroutineScope()
    val leadArtwork = summary?.songs?.firstOrNull()?.song?.thumbnailUrl
    var activeArtworkUrl by remember(state.period, leadArtwork) { mutableStateOf(leadArtwork) }
    val palette = rememberArtworkColors(activeArtworkUrl ?: leadArtwork)
    val topSongs = stringResource(R.string.top_songs)
    val topArtists = stringResource(R.string.top_artists)
    val topAlbums = stringResource(R.string.top_albums)
    val topGenres = stringResource(R.string.top_genres)

    var landed by rememberSaveable(landingPage, state.period) { mutableStateOf(false) }
    LaunchedEffect(landingPage, state.period, summary == null) {
        if (landed) return@LaunchedEffect
        val target = when {
            landingPage == ReplayStoryPage.INTRO || landingPage == ReplayStoryPage.MINUTES -> 0
            summary == null || summary.isEmpty -> 0
            else -> replayChartIndex(summary, landingPage, showAnnualOverview)
        }
        listState.scrollToItem(target)
        if (summary != null) landed = true
    }

    Box(modifier.fillMaxSize()) {
        MeshGradientBackground(palette = palette, trackKey = activeArtworkUrl ?: leadArtwork, animated = true)
        val dark = isDarkMode()
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        if (dark) listOf(
                            Color.Black.copy(alpha = 0.30f),
                            Color.Black.copy(alpha = 0.72f),
                            Color.Black.copy(alpha = 0.88f),
                        ) else listOf(
                            Color.White.copy(alpha = 0.25f),
                            Color.White.copy(alpha = 0.65f),
                            Color.White.copy(alpha = 0.82f),
                        ),
                    ),
                ),
        )

        val textColor = if (dark) Color.White else Color.Black

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
        ) {
            item("heading") { Heading(state, onPeriodChange, dark) }

            when {
                state.loading && summary == null -> item("loading") {
                    Box(Modifier.fillMaxWidth().padding(64.dp), Alignment.Center) {
                        CircularProgressIndicator(color = textColor.copy(alpha = 0.6f))
                    }
                }
                summary == null || summary.isEmpty -> item("empty") { EmptyReplay(state.period, dark) }
                else -> {
                    item("cards") {
                        ReplayCardRow(
                            cards = summary.cards(context),
                            holder = holder,
                            memberSince = state.memberSince,
                            onCardClick = { page ->
                                if (showAnnualOverview) {
                                    scope.launch { listState.scrollToItem(replayChartIndex(summary, page, true)) }
                                } else {
                                    onOpenStory(page)
                                }
                            },
                        )
                    }
                    if (showAnnualOverview) {
                        item("annual-highlights") {
                            val periodHeader = summary.localizedLabel(context)
                            val annual = summary.periodHighlights(periodLabel = periodHeader)
                            val durationEquivalent = formatDurationEquivalent(context, summary.totalMs)
                            AnnualReplayBento(
                                period = state.period,
                                headerLabel = periodHeader,
                                durationEquivalent = durationEquivalent,
                                annual = annual,
                                distinctArtists = summary.distinctArtists,
                                leadArtworkUrl = leadArtwork,
                                dark = dark,
                                onOpenStory = { onOpenStory(ReplayStoryPage.INTRO) },
                                onPlayLocal = onPlaySong,
                            )
                        }
                    }
                    chart(
                        key = "songs",
                        title = topSongs,
                        rows = summary.songRows(CHART_LENGTH),
                        dark = dark,
                        onClick = { index ->
                            summary.songs.getOrNull(index)?.let { entry ->
                                activeArtworkUrl = entry.song.thumbnailUrl ?: activeArtworkUrl
                                onPlaySong(entry.song)
                            }
                        },
                    )
                    chart(
                        key = "artists",
                        title = topArtists,
                        rows = summary.artistRows(CHART_LENGTH),
                        dark = dark,
                        circular = true,
                        onClick = { index ->
                            val artist = summary.artists.getOrNull(index) ?: return@chart
                            activeArtworkUrl = artist.artworkUrl ?: activeArtworkUrl
                            onOpenArtist(artist.browseId, artist.title)
                        },
                    )
                    chart(
                        key = "albums",
                        title = topAlbums,
                        rows = summary.albumRows(CHART_LENGTH),
                        dark = dark,
                        onClick = { index ->
                            val album = summary.albums.getOrNull(index) ?: return@chart
                            activeArtworkUrl = album.artworkUrl ?: activeArtworkUrl
                            onOpenAlbum(album.browseId, album.title, album.subtitle, album.artworkUrl)
                        },
                    )
                    if (summary.genres.isNotEmpty()) {
                        chart(
                            key = "genres",
                            title = topGenres,
                            rows = summary.genreRows(CHART_LENGTH),
                            dark = dark,
                            onClick = { index ->
                                val genre = summary.genres.getOrNull(index) ?: return@chart
                                onSearchGenre(genre.title)
                            },
                        )
                    } else if (ArtistFacts.genresAvailable) {
                        item("genres-pending") {
                            Note(
                                text = stringResource(R.string.genres_pending),
                                dark = dark,
                                modifier = Modifier.padding(horizontal = PAGE_GUTTER + 4.dp),
                            )
                        }
                    }

                    item("habits") { Habits(summary, dark) }
                    item("share") {
                        ReplayActionRow(
                            Icons.Rounded.IosShare,
                            stringResource(R.string.share_my_replay),
                            dark,
                            onShare,
                        )
                    }
                }
            }
        }

    }
}

// ── Heading ─────────────────────────────────────────────────────────────────

@Composable
private fun Heading(state: ReplayState, onPeriodChange: (ReplayPeriod) -> Unit, dark: Boolean) {
    val context = LocalContext.current
    val textColor = if (dark) Color.White else Color.Black
    Column(Modifier.padding(horizontal = PAGE_GUTTER + 4.dp)) {
        Spacer(Modifier.height(48.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.Image(
                    painter = painterResource(R.drawable.ic_launcher_background),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                androidx.compose.foundation.Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                text = stringResource(R.string.replay_brand_title),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.W900,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = state.summary?.localizedLabel(context) ?: state.period.localizedChip(context),
            style = MaterialTheme.typography.titleMedium,
            color = textColor.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(14.dp))
        PeriodPicker(state.period, onPeriodChange, dark)
        if (state.period == ReplayPeriod.THIS_MONTH && state.availableMonths.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            MonthSelectorRow(
                months = state.availableMonths,
                selected = state.selectedMonth,
                onSelect = state.onSelectMonth,
                dark = dark,
            )
        } else if (state.period == ReplayPeriod.THIS_YEAR && state.availableYears.size > 1) {
            Spacer(Modifier.height(10.dp))
            YearSelectorRow(
                years = state.availableYears,
                selected = state.selectedYear,
                onSelect = state.onSelectYear,
                dark = dark,
            )
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun MonthSelectorRow(
    months: List<java.time.YearMonth>,
    selected: java.time.YearMonth,
    onSelect: (java.time.YearMonth) -> Unit,
    dark: Boolean,
) {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", locale) }
    val haptics = rememberHaptics()
    val textColor = if (dark) Color.White else Color.Black
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(months, key = { it.toString() }) { month ->
            val active = month == selected
            val label = formatter.format(month).replaceFirstChar { it.titlecase(locale) }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.W800 else FontWeight.W600,
                color = if (active) Color(0xFF0A0A0C) else textColor.copy(alpha = 0.78f),
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) Color(0xFFC8FF3D) else textColor.copy(alpha = 0.10f))
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(month)
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun YearSelectorRow(
    years: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    dark: Boolean,
) {
    val haptics = rememberHaptics()
    val textColor = if (dark) Color.White else Color.Black
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(years, key = { it }) { year ->
            val active = year == selected
            Text(
                text = year.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (active) FontWeight.W800 else FontWeight.W600,
                color = if (active) Color(0xFF0A0A0C) else textColor.copy(alpha = 0.78f),
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) Color(0xFFC8FF3D) else textColor.copy(alpha = 0.10f))
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(year)
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

private val CORE_REPLAY_PERIODS = listOf(
    ReplayPeriod.THIS_MONTH,
    ReplayPeriod.THIS_YEAR,
    ReplayPeriod.ALL_TIME,
)

@Composable
private fun PeriodPicker(selected: ReplayPeriod, onSelect: (ReplayPeriod) -> Unit, dark: Boolean) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val textColor = if (dark) Color.White else Color.Black
    val pickerShape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(pickerShape)
            .background(textColor.copy(alpha = if (dark) 0.11f else 0.08f))
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(textColor.copy(alpha = 0.24f), textColor.copy(alpha = 0.06f)),
                ),
                shape = pickerShape,
            )
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CORE_REPLAY_PERIODS.forEach { period ->
            val active = period == selected
            val background by animateColorAsState(
                if (active) textColor.copy(alpha = 0.92f) else Color.Transparent,
                tween(160),
                label = "periodChip",
            )
            Text(
                text = period.localizedTab(context),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.W700,
                color = if (active) if (dark) Color.Black else Color.White else textColor.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(background)
                    .clickable {
                        if (!active) haptics.play(Haptic.SnapDetent)
                        onSelect(period)
                    }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
    }
}

// ── The cards ───────────────────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReplayCardRow(
    cards: List<ReplayHeroCard>,
    holder: String,
    memberSince: String?,
    onCardClick: (ReplayStoryPage) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
) {
    val rowState = rememberLazyListState()
    val haptics = rememberHaptics()
    LaunchedEffect(rowState) {
        snapshotFlow { rowState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .drop(1)
            .collect { haptics.play(Haptic.SnapDetent) }
    }
    LazyRow(
        modifier = modifier,
        state = rowState,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
    ) {
        items(cards, key = { it.label }) { card ->
            val cardOffset by remember(rowState, card.label) {
                derivedStateOf {
                    val layout = rowState.layoutInfo
                    val item = layout.visibleItemsInfo.firstOrNull { it.key == card.label }
                    if (item == null || layout.viewportSize.width <= 0) {
                        0f
                    } else {
                        val viewportCenter = layout.viewportStartOffset + layout.viewportSize.width / 2f
                        val itemCenter = item.offset + item.size / 2f
                        ((itemCenter - viewportCenter) / layout.viewportSize.width.toFloat()).coerceIn(-1f, 1f)
                    }
                }
            }
            ReplayCreditCard(
                label = card.label,
                value = card.value,
                detail = card.detail,
                artworkUrl = card.artworkUrl,
                holder = holder,
                memberSince = memberSince,
                onClick = { onCardClick(card.page) },
                modifier = Modifier
                    .width(300.dp)
                    .graphicsLayer {
                        val absOff = cardOffset.absoluteValue
                        val scale = 1f - absOff * 0.045f
                        scaleX = scale
                        scaleY = scale
                        rotationY = cardOffset * -4.2f
                        cameraDistance = 16f * density
                        alpha = 1f - absOff * 0.14f
                    },
            )
        }
    }
}

private fun replayChartIndex(summary: ReplaySummary, page: ReplayStoryPage, showAnnualOverview: Boolean): Int {
    val firstChart = if (showAnnualOverview) 3 else 2
    val songs = summary.songRows(CHART_LENGTH)
    val artists = summary.artistRows(CHART_LENGTH)
    fun span(rows: List<ReplayRow>): Int = if (rows.isEmpty()) 0 else rows.size + 2

    return when (page) {
        ReplayStoryPage.MINUTES -> if (showAnnualOverview) firstChart - 1 else 0
        ReplayStoryPage.SONGS -> firstChart
        ReplayStoryPage.ARTISTS -> firstChart + span(songs)
        ReplayStoryPage.ALBUMS -> firstChart + span(songs) + span(artists)
        else -> 0
    }
}

@Composable
private fun ReplayActionRow(icon: ImageVector, label: String, dark: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val textColor = if (dark) Color.White else Color.Black
    Row(
        Modifier
            .padding(horizontal = PAGE_GUTTER + 4.dp, vertical = 18.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(textColor.copy(alpha = 0.12f))
            .clickable {
                haptics.play(Haptic.Select)
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = textColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = textColor,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = AurelisIcons.ChevronRight,
            contentDescription = null,
            tint = textColor.copy(alpha = 0.5f),
            modifier = Modifier.size(16.dp),
        )
    }
}

// ── Charts ──────────────────────────────────────────────────────────────────

private fun LazyListScope.chart(
    key: String,
    title: String,
    rows: List<ReplayRow>,
    dark: Boolean,
    onClick: ((Int) -> Unit)? = null,
    circular: Boolean = false,
) {
    if (rows.isEmpty()) return
    item("$key-title") { SectionTitle(title, dark) }
    items(rows, key = { "$key-${it.key}" }) { row ->
        val rowClick = onClick?.let { handler -> { handler(row.rank - 1) } }
        ReplayChartRow(row, circular, dark, rowClick)
    }
    item("$key-gap") { Spacer(Modifier.height(20.dp)) }
}

@Composable
private fun SectionTitle(text: String, dark: Boolean) {
    val textColor = if (dark) Color.White else Color.Black
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.W800,
        color = textColor,
        modifier = Modifier.padding(
            start = PAGE_GUTTER + 4.dp,
            end = PAGE_GUTTER + 4.dp,
            top = 8.dp,
            bottom = 10.dp,
        ),
    )
}

@Composable
private fun ReplayChartRow(row: ReplayRow, circular: Boolean, dark: Boolean, onClick: (() -> Unit)?) {
    val haptics = rememberHaptics()
    val textColor = if (dark) Color.White else Color.Black
    val textVariant = if (dark) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.55f)
    val shape = if (circular) CircleShape else RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable {
                        haptics.play(Haptic.Tap)
                        onClick()
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = PAGE_GUTTER + 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RankBadge(row.rank, AccentRed)
        if (row.artworkUrl != null) {
            AsyncImage(
                model = row.artworkUrl.artworkAt(ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(shape),
            )
        } else {
            InitialTile(row.title, 48.dp, shape)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.W600,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(row.subtitle, formatListening(LocalContext.current, row.ms))
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = textVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.plays > 0) {
            Text(
                text = row.plays.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = textColor.copy(alpha = 0.45f),
            )
        }
    }
}

// ── Tail ────────────────────────────────────────────────────────────────────

@Composable
private fun Habits(summary: ReplaySummary, dark: Boolean) {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = PAGE_GUTTER + 4.dp)) {
        SectionTitleInline(stringResource(R.string.listening_shape), dark)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(stringResource(R.string.songs), summary.distinctSongs.toString(), dark, Modifier.weight(1f))
            StatTile(stringResource(R.string.artists), summary.distinctArtists.toString(), dark, Modifier.weight(1f))
            StatTile(stringResource(R.string.albums), summary.distinctAlbums.toString(), dark, Modifier.weight(1f))
        }
        summary.peakHour?.let {
            Spacer(Modifier.height(10.dp))
            Note(stringResource(R.string.listen_most_around, formatHour(context, it)), dark)
        }
        summary.busiestDay?.let {
            Spacer(Modifier.height(6.dp))
            Note(
                stringResource(
                    R.string.biggest_day_note,
                    formatDay(context, it),
                    formatListening(context, summary.busiestDayMs),
                ),
                dark,
            )
        }
    }
}

@Composable
private fun SectionTitleInline(text: String, dark: Boolean) {
    val textColor = if (dark) Color.White else Color.Black
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.W800,
        color = textColor,
        modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
    )
}

@Composable
private fun StatTile(label: String, value: String, dark: Boolean, modifier: Modifier = Modifier) {
    val textColor = if (dark) Color.White else Color.Black
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(textColor.copy(alpha = 0.09f))
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.W800,
            color = textColor,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = textColor.copy(alpha = 0.55f),
            letterSpacing = 1.sp,
        )
    }
}

@Composable
private fun Note(text: String, dark: Boolean, modifier: Modifier = Modifier) {
    val textColor = if (dark) Color.White else Color.Black
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = textColor.copy(alpha = 0.6f),
        modifier = modifier,
    )
}

@Composable
private fun EmptyReplay(period: ReplayPeriod, dark: Boolean) {
    val emptyColor = if (dark) Color.White else Color.Black
    val emptyVariant = if (dark) Color.White.copy(alpha = 0.4f) else Color.Black.copy(alpha = 0.4f)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = AurelisIcons.Clock,
            contentDescription = null,
            tint = emptyVariant,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.not_enough_listening),
            style = MaterialTheme.typography.titleLarge,
            color = emptyColor,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (period) {
                ReplayPeriod.THIS_WEEK -> stringResource(R.string.not_enough_this_week)
                ReplayPeriod.THIS_MONTH -> stringResource(R.string.not_enough_this_month)
                else -> stringResource(R.string.replay_empty_description)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = emptyColor.copy(alpha = 0.6f),
            textAlign = TextAlign.Center,
        )
    }
}


@Composable
private fun AnnualReplayBento(
    period: ReplayPeriod,
    headerLabel: String,
    durationEquivalent: String?,
    annual: AnnualReplayHighlights,
    distinctArtists: Int,
    leadArtworkUrl: String?,
    dark: Boolean,
    onOpenStory: () -> Unit,
    onPlayLocal: (Song) -> Unit,
) {
    val haptics = rememberHaptics()
    val textColor = if (dark) Color.White else Color.Black

    // Distinct Liquid Glass visual identity for each of the 3 Replay versions
    val periodAccent = when (period) {
        ReplayPeriod.THIS_MONTH -> Color(0xFF38BDF8) // Editorial Capsule Cyan
        ReplayPeriod.ALL_TIME -> Color(0xFFFBBF24)   // Hall of Fame Gold
        else -> AccentRed                             // Annual Magazine Crimson
    }
    val cardBrush = when (period) {
        ReplayPeriod.THIS_MONTH -> Brush.linearGradient(
            listOf(
                Color(0xFF0EA5E9).copy(alpha = if (dark) 0.22f else 0.14f),
                Color(0xFF4F46E5).copy(alpha = if (dark) 0.14f else 0.08f),
                textColor.copy(alpha = if (dark) 0.06f else 0.04f),
            ),
        )
        ReplayPeriod.ALL_TIME -> Brush.linearGradient(
            listOf(
                Color(0xFFD97706).copy(alpha = if (dark) 0.24f else 0.14f),
                Color(0xFF9333EA).copy(alpha = if (dark) 0.14f else 0.08f),
                textColor.copy(alpha = if (dark) 0.06f else 0.04f),
            ),
        )
        else -> Brush.linearGradient(
            listOf(
                AccentRed.copy(alpha = if (dark) 0.22f else 0.12f),
                Color(0xFF7C3AED).copy(alpha = if (dark) 0.14f else 0.08f),
                textColor.copy(alpha = if (dark) 0.06f else 0.04f),
            ),
        )
    }
    val tileBg = textColor.copy(alpha = if (dark) 0.09f else 0.055f)
    val borderBrush = Brush.verticalGradient(
        listOf(periodAccent.copy(alpha = 0.42f), textColor.copy(alpha = 0.08f)),
    )
    val cardShape = when (period) {
        ReplayPeriod.THIS_MONTH -> RoundedCornerShape(28.dp)
        ReplayPeriod.ALL_TIME -> RoundedCornerShape(20.dp)
        else -> RoundedCornerShape(24.dp)
    }

    val reveal = remember(period, headerLabel, annual.minutes) { Animatable(0f) }
    LaunchedEffect(period, headerLabel, annual.minutes) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(680, easing = FastOutSlowInEasing))
    }
    val ctaInteraction = remember { MutableInteractionSource() }
    val ctaPressed by ctaInteraction.collectIsPressedAsState()
    val ctaScale by animateFloatAsState(
        targetValue = if (ctaPressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "annualCtaScale",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp, vertical = 10.dp)
            .graphicsLayer {
                // Smooth Liquid Glass opacity crystallization with zero vertical jump
                alpha = 0.25f + 0.75f * reveal.value
            }
            .clip(cardShape)
            .background(cardBrush)
            .border(1.dp, borderBrush, cardShape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = headerLabel.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.W800,
                    letterSpacing = 1.2.sp,
                    color = periodAccent,
                )
                Text(
                    text = stringResource(R.string.replay_annual_unique_songs, annual.uniqueSongs),
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.65f),
                )
            }
            if (leadArtworkUrl != null) {
                AsyncImage(
                    model = leadArtworkUrl.artworkAt(ROW_ART_PX),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(if (period == ReplayPeriod.ALL_TIME) CircleShape else RoundedCornerShape(14.dp))
                        .border(
                            1.dp,
                            periodAccent.copy(alpha = 0.45f),
                            if (period == ReplayPeriod.ALL_TIME) CircleShape else RoundedCornerShape(14.dp),
                        ),
                )
            }
        }
        if (period == ReplayPeriod.ALL_TIME && distinctArtists > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatTile(stringResource(R.string.songs), annual.uniqueSongs.toString(), dark, Modifier.weight(1f))
                StatTile(stringResource(R.string.artists), distinctArtists.toString(), dark, Modifier.weight(1f))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val shownMinutes = scaled(annual.minutes, reveal.value)
            Text(
                text = grouped(shownMinutes),
                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.W800,
                color = textColor,
            )
            Text(
                text = stringResource(R.string.minutes),
                style = MaterialTheme.typography.bodyMedium,
                color = textColor.copy(alpha = 0.68f),
            )
            if (!durationEquivalent.isNullOrBlank()) {
                Text(
                    text = durationEquivalent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.W600,
                    color = periodAccent.copy(alpha = 0.92f),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = ctaScale
                    scaleY = ctaScale
                }
                .clip(RoundedCornerShape(24.dp))
                .background(if (dark) Color.White else Color.Black)
                .clickable(
                    interactionSource = ctaInteraction,
                    indication = null,
                    onClick = {
                        haptics.play(Haptic.ChapterDrop)
                        onOpenStory()
                    },
                )
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.rewind_open_story),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.W700,
                color = if (dark) Color.Black else Color.White,
            )
        }

        val bentoTiles = buildList {
            annual.topSong?.let { add(stringResource(R.string.top_song) to it) }
            annual.topArtist?.let { add(stringResource(R.string.top_artist) to it) }
            annual.topAlbum?.let { add(stringResource(R.string.top_album) to it) }
            annual.topGenre?.let { add(stringResource(R.string.top_genre) to it) }
        }
        bentoTiles.chunked(2).forEachIndexed { rowIdx, pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val t = ((reveal.value - rowIdx * 0.14f) / 0.86f).coerceIn(0f, 1f)
                        alpha = t
                    },
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { (kicker, value) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(tileBg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = kicker.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.W700,
                            letterSpacing = 0.8.sp,
                            color = textColor.copy(alpha = 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.W700,
                            color = textColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        annual.personality?.let { personality ->
            val personalityLabel = when (personality) {
                AnnualListeningPersonality.NIGHT_OWL -> R.string.replay_personality_night
                AnnualListeningPersonality.EARLY_BIRD -> R.string.replay_personality_early
                AnnualListeningPersonality.GOLDEN_HOUR -> R.string.replay_personality_evening
                AnnualListeningPersonality.DAYTIME -> R.string.replay_personality_day
                AnnualListeningPersonality.ALL_DAY -> R.string.replay_personality_all
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tileBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.replay_annual_personality),
                    style = MaterialTheme.typography.labelMedium,
                    color = textColor.copy(alpha = 0.65f),
                )
                Text(
                    text = stringResource(personalityLabel),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.W700,
                    color = textColor,
                )
            }
        }

        annual.localHighlight?.let { highlight ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(periodAccent.copy(alpha = 0.18f))
                    .clickable {
                        haptics.play(Haptic.Resume)
                        onPlayLocal(highlight)
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.replay_annual_play_local),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.W700,
                    color = textColor,
                )
            }
        }
    }
}

private const val CHART_LENGTH = 5
