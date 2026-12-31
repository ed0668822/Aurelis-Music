// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.model.HEADER_ART_PX
import com.music.aurelis.ui.components.CompactFeatureCard
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.innertube.InnertubeParser
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.MoodGenre
import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.LocalMusicIntelligence
import com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator
import com.music.aurelis.ui.components.AppleMusicTopSongsList
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.EditorialChipRow
import com.music.aurelis.ui.components.editorialAdaptiveColumns
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberArtworkRequest
import com.music.aurelis.ui.components.thumbnailBorder

internal enum class ExploreFilterChip(val labelRes: Int) {
    NEW(R.string.compact_explore_filter_new),
    CHARTS(R.string.compact_explore_filter_charts),
    MOODS(R.string.compact_explore_filter_moods),
}

private val CategoryFallbackGradients: List<List<Color>> = listOf(
    listOf(Color(0xFF8C1630), Color(0xFF1E1117)),
    listOf(Color(0xFF164A42), Color(0xFF0E1B19)),
    listOf(Color(0xFF6E3414), Color(0xFF1C140F)),
    listOf(Color(0xFF2B2E36), Color(0xFF141418)),
    listOf(Color(0xFF6B1B2E), Color(0xFF1A1216)),
    listOf(Color(0xFF123C4A), Color(0xFF0F181D)),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun CompactExploreScreen(
    state: UiState<List<MoodGenreSection>>,
    offlineBanner: String?,
    listState: LazyListState,
    homeShelves: List<HomeShelf>,
    newReleases: UiState<List<HomeShelf>>,
    editorial: UiState<List<HomeShelf>>,
    charts: UiState<List<HomeShelf>>,
    activeFilter: ExploreFilterChip?,
    fallbackSongs: List<Song>,
    preferredArtists: Set<String> = emptySet(),
    preferredGenres: List<String> = emptyList(),
    currentSong: Song?,
    isPlaying: Boolean,
    onCategoryClick: (MoodGenre) -> Unit,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onSongClick: (List<Song>, Int, String) -> Unit,
    onPlayRelease: (ShelfItem) -> Unit,
    onShowAllShelf: (HomeShelf) -> Unit,
    onShowChart: (HomeShelf, List<Song>) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    onFilterChanged: (ExploreFilterChip?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val aiEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val intelligenceSnapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val publishedArtists by Aui2SurfaceCoordinator.preferredArtists.collectAsStateWithLifecycle()
    val publishedPicks by Aui2SurfaceCoordinator.searchRecommendations.collectAsStateWithLifecycle()
    val picks = remember(aiEnabled, publishedPicks) {
        if (!aiEnabled) emptyList() else publishedPicks.asSequence()
            .filter { it.title.isNotBlank() }.distinctBy { it.localUri ?: it.videoId }.take(12).toList()
    }
    val picksTitle = stringResource(R.string.compact_search_ai_recommended)
    val publishedGenres by Aui2SurfaceCoordinator.preferredGenres.collectAsStateWithLifecycle()
    val genresAllowed by AppSettings.replayGenres.collectAsStateWithLifecycle()
    val revision by ArtistFacts.revision.collectAsStateWithLifecycle()
    val replayGenres = remember(aiEnabled, genresAllowed, revision, preferredArtists) {
        if (!aiEnabled && genresAllowed) ListeningStats.learnedGenres() else emptyList()
    }
    val exploreRanker = remember(aiEnabled, intelligenceSnapshot) {
        if (aiEnabled && intelligenceSnapshot.tracks.isNotEmpty()) {
            LocalMusicIntelligence.prepare(
                snapshot = intelligenceSnapshot,
                nowMs = SystemClock.elapsedRealtime(),
                budget = IntelligenceBudget(48, 48),
            )
        } else {
            null
        }
    }
    val effectiveArtists = remember(aiEnabled, preferredArtists, publishedArtists, fallbackSongs) {
        AppleMusicRedesignCoordinator.resolveEffectiveArtists(
            aiEnabled = aiEnabled,
            explicitArtists = preferredArtists,
            aiPublishedArtists = publishedArtists,
            fallbackTrackArtists = fallbackSongs.map { it.artist },
        )
    }
    val effectiveGenres = remember(aiEnabled, preferredGenres, publishedGenres, replayGenres) {
        AppleMusicRedesignCoordinator.resolveEffectiveGenres(
            aiEnabled = aiEnabled,
            explicitGenres = preferredGenres,
            aiPublishedGenres = publishedGenres,
            replayGenres = replayGenres,
            keyNormalizer = IntelligenceFeedRanker::genreKey,
        )
    }

    val releaseShelves = (newReleases as? UiState.Success)?.data.orEmpty()
    val editorialShelves = (editorial as? UiState.Success)?.data.orEmpty()
    val collections = remember(
        releaseShelves, editorialShelves, homeShelves, effectiveArtists, effectiveGenres, exploreRanker, revision,
    ) {
        exploreCollections(releaseShelves, editorialShelves, homeShelves, effectiveArtists, effectiveGenres, exploreRanker)
    }
    val featuredItem = collections.featured
    val chart = (charts as? UiState.Success)?.data?.firstOrNull()
    val chartTracks = remember(chart) {
        chart?.items.orEmpty().mapNotNull(InnertubeParser::songFromShelfItem)
    }
    val artistLabel = stringResource(R.string.explore_artist_releases)
    val newReleasesLabel = stringResource(R.string.compact_explore_new_releases)
    val topSongsLabel = stringResource(R.string.compact_explore_top_songs)
    val showNew = activeFilter == null || activeFilter == ExploreFilterChip.NEW
    val showCharts = activeFilter == null || activeFilter == ExploreFilterChip.CHARTS
    val showCategories = activeFilter == null || activeFilter == ExploreFilterChip.MOODS
    val chipLabels = mapOf(
        ExploreFilterChip.NEW to stringResource(ExploreFilterChip.NEW.labelRes),
        ExploreFilterChip.CHARTS to stringResource(ExploreFilterChip.CHARTS.labelRes),
        ExploreFilterChip.MOODS to stringResource(ExploreFilterChip.MOODS.labelRes),
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = refreshing,
                state = pullState,
                onRefresh = onRefresh,
            ),
    ) {
        com.music.aurelis.ui.components.CrimsonList(
            artwork = if (showNew) featuredItem?.thumbnailUrl else null,
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(CompactSpacing.Section),
            modifier = Modifier
                .fillMaxSize()
                .testTag("compact_explore_list"),
            header = {
                CompactPageHeader(title = stringResource(R.string.explore))
            },
        ) {

            if (!offlineBanner.isNullOrBlank()) {
                item(key = "explore:offline") {
                    CompactOfflineBanner(message = offlineBanner)
                }
            }

            // Editorial Category Filter Chips
            item(key = "explore:chips") {
                EditorialChipRow(
                    items = ExploreFilterChip.entries,
                    selected = activeFilter,
                    onSelect = onFilterChanged,
                    labelOf = { chipLabels[it].orEmpty() },
                    keyOf = { it.name },
                    itemTestTag = { chip -> "explore_chip_${chip.name.lowercase()}" },
                    modifier = Modifier.testTag("explore_filter_chips"),
                )
            }

            if (showNew) {
                item(key = "explore:featured") {
                    if (featuredItem != null) {
                        val label = if (collections.featuredArtist) artistLabel else newReleasesLabel
                        FeaturedRelease(
                            item = featuredItem,
                            label = if (collections.featuredArtist && collections.fromArtists.isEmpty()) {
                                artistLabel
                            } else stringResource(R.string.compact_explore_featured_eyebrow),
                            onOpen = { onItemClick(featuredItem, label) },
                            onPlay = { onPlayRelease(featuredItem) },
                            onHold = { onItemLongPress(featuredItem) },
                        )
                    } else {
                        ExploreUnavailable(
                            title = newReleasesLabel,
                            message = stringResource(R.string.explore_releases_empty),
                            loading = newReleases is UiState.Loading || editorial is UiState.Loading,
                            onRetry = onRetry,
                        )
                    }
                }
            if (activeFilter == null && picks.isNotEmpty()) {
                item(key = "explore:aurelis_picks") {
                    val current = remember(picks, currentSong) { playingRowMatcher(picks, currentSong) }
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                        CompactSectionHeader(title = picksTitle)
                        AppleMusicTopSongsList(
                            songs = picks,
                            isCurrentRow = current,
                            isPlaying = isPlaying,
                            onSongClick = { index -> onSongClick(picks, index, picksTitle) },
                            onSongMoreClick = onSongLongPress,
                        )
                    }
                }
            }
                if (collections.fromArtists.isNotEmpty()) {
                    item(key = "explore:artists") {
                        ExploreShelf(
                            HomeShelf(artistLabel, collections.fromArtists),
                            onItemClick, onItemLongPress, onShowAllShelf,
                        )
                    }
                }
                if (collections.releases.isNotEmpty()) {
                    item(key = "explore:releases") {
                        ExploreShelf(
                            HomeShelf(newReleasesLabel, collections.releases),
                            onItemClick, onItemLongPress, onShowAllShelf,
                            modifier = Modifier.testTag("explore_new_releases_carousel"),
                        )
                    }
                }
            }

            if (showCharts) {
                item(key = "explore:top_songs") {
                    if (chart == null || chartTracks.isEmpty()) {
                        ExploreUnavailable(
                            title = topSongsLabel,
                            message = stringResource(R.string.explore_chart_empty),
                            loading = charts is UiState.Loading,
                            onRetry = onRetry,
                        )
                    } else {
                        val current = remember(chartTracks, currentSong) { playingRowMatcher(chartTracks, currentSong) }
                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                            CompactSectionHeader(
                                title = topSongsLabel,
                                subtitle = chart.title.takeIf { it.isNotBlank() && !it.equals(topSongsLabel, true) },
                                showChevron = true,
                                onActionClick = { onShowChart(chart, chartTracks) },
                            )
                            AppleMusicTopSongsList(
                                songs = if (activeFilter == null) chartTracks.take(5) else chartTracks,
                                isCurrentRow = current,
                                isPlaying = isPlaying,
                                showRank = true,
                                onSongClick = { index -> onSongClick(chartTracks, index, chart.title) },
                                onSongMoreClick = onSongLongPress,
                            )
                        }
                    }
                }
            }

            if (showCategories) {
                val sections = (state as? UiState.Success)?.data.orEmpty().filter { it.items.isNotEmpty() }
                if (sections.isEmpty()) {
                    item(key = "explore:categories_state") {
                        ExploreUnavailable(
                            title = stringResource(R.string.compact_explore_browse_moods),
                            message = (state as? UiState.Error)?.message ?: stringResource(R.string.nothing_to_explore),
                            loading = state is UiState.Loading,
                            onRetry = onRetry,
                        )
                    }
                }
                sections.forEachIndexed { index, section ->
                    item(key = "explore:section:$index:${section.title}") {
                        val categories = section.items.distinctBy { it.browseId to it.params }
                        val preview = activeFilter == null && categories.size > 8
                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                            CompactSectionHeader(
                                title = section.title,
                                showChevron = preview,
                                onActionClick = if (preview) ({ onFilterChanged(ExploreFilterChip.MOODS) }) else null,
                            )
                            MoodGenreTwoColumnGrid(
                                items = if (preview) categories.take(8) else categories,
                                onCategoryClick = onCategoryClick,
                            )
                        }
                    }
                }
            }
            if (activeFilter == null) {
                items(collections.editorial, key = { "explore:editorial:${it.title}" }) { shelf ->
                    ExploreShelf(shelf, onItemClick, onItemLongPress, onShowAllShelf)
                }
            }
        }
    }
}

@Composable
private fun ExploreUnavailable(title: String, message: String, loading: Boolean, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
        CompactSectionHeader(title)
        if (loading) CompactSkeletonRow(cardWidth = 156.dp, cardAspectRatio = 1f)
        else CompactEmptyCard(message, actionLabel = stringResource(R.string.try_again), onAction = onRetry)
    }
}

@Composable
private fun FeaturedRelease(
    item: ShelfItem,
    label: String,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onHold: () -> Unit,
) {
    CompactFeatureCard(
        title = item.title,
        subtitle = item.subtitle.ifBlank { InnertubeParser.artistOf(item) },
        artworkUrl = item.thumbnailUrl,
        onClick = onOpen,
        onLongPress = onHold,
        modifier = Modifier.fillMaxWidth().padding(horizontal = CompactSpacing.PageMargin)
            .testTag("explore_featured_card"),
        badge = label,
        fallbackColors = CategoryFallbackGradients.first(),
        aspectRatio = 1.72f,
        artPx = HEADER_ART_PX,
        showPlayBadge = true,
        playContentDescription = stringResource(R.string.explore_play_release, item.title),
        onPlayClick = onPlay,
    )
}

@Composable
internal fun ExploreShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onShowAll: (HomeShelf) -> Unit,
    modifier: Modifier = Modifier,
) {
    val row = rememberLazyListState()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
        CompactSectionHeader(
            title = shelf.title,
            subtitle = shelf.subtitle,
            showChevron = true,
            onActionClick = { onShowAll(shelf) },
        )
        LazyRow(
            state = row,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = row),
            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
        ) {
            items(shelf.items.size) { index ->
                val item = shelf.items[index]
                CatalogShelfCard(
                    item = item,
                    onClick = { onItemClick(item, shelf.title) },
                    onLongPress = { onItemLongPress(item) },
                    modifier = Modifier.width(if (item.isVideo) 216.dp else 148.dp),
                )
            }
        }
    }
}

/** Responsive editorial visual category tile grid (2 columns on phones, 3–4 on landscape/tablets) shared by Explore and Search. */
@Composable
fun MoodGenreTwoColumnGrid(
    items: List<MoodGenre>,
    onCategoryClick: (MoodGenre) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin),
    ) {
        val columns = editorialAdaptiveColumns(maxWidth = maxWidth, compactColumns = 2, maxColumns = 4)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
        ) {
            items.chunked(columns).forEachIndexed { rowIndex, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                ) {
                    rowItems.forEachIndexed { colIndex, mood ->
                        val gradient = CategoryFallbackGradients[(rowIndex * columns + colIndex) % CategoryFallbackGradients.size]
                        CompactCategoryTile(
                            title = mood.title,
                            artworkUrl = mood.thumbnailUrl,
                            fallbackColors = gradient,
                            stripeColor = mood.stripeColor,
                            onClick = { onCategoryClick(mood) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Duotone tinted browse category sleeve with a 28% left stripe and 72% luminance-mapped artwork. */
@Composable
fun CompactCategoryTile(
    title: String,
    artworkUrl: String?,
    fallbackColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stripeColor: Long? = null,
) {
    val shape = CompactShapes.Large
    val request = rememberArtworkRequest(artworkUrl = artworkUrl, artPx = CARD_ART_PX)
    val palette = remember(fallbackColors, stripeColor) {
        val raw = if (stripeColor != null) {
            Color(stripeColor.toInt()).copy(alpha = 1f)
        } else {
            (fallbackColors.firstOrNull() ?: Color(0xFF3A3F4B)).copy(alpha = 1f)
        }
        val base = lerp(raw, Color(0xFF371421), 0.18f)
        val stripeTone = lerp(base, Color.Black, 0.34f)
        val shadowTone = lerp(base, Color.Black, 0.56f)
        val highlightTone = lerp(base, Color.White, 0.36f)
        val dr = highlightTone.red - shadowTone.red
        val dg = highlightTone.green - shadowTone.green
        val db = highlightTone.blue - shadowTone.blue
        val duotoneFilter = ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    dr * 0.2126f, dr * 0.7152f, dr * 0.0722f, 0f, shadowTone.red * 255f,
                    dg * 0.2126f, dg * 0.7152f, dg * 0.0722f, 0f, shadowTone.green * 255f,
                    db * 0.2126f, db * 0.7152f, db * 0.0722f, 0f, shadowTone.blue * 255f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        Triple(stripeTone, shadowTone to highlightTone, duotoneFilter)
    }
    val (stripeTone, artTones, duotoneFilter) = palette
    val (shadowTone, highlightTone) = artTones
    Box(
        modifier = modifier
            .aspectRatio(1.72f)
            .clip(shape)
            .background(stripeTone)
            .thumbnailBorder(shape)
            .pressScale()
            .clickable(onClick = onClick),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(0.28f)
                    .fillMaxHeight()
                    .background(stripeTone),
            )
            Box(
                modifier = Modifier
                    .weight(0.72f)
                    .fillMaxHeight()
                    .background(
                        Brush.linearGradient(
                            listOf(highlightTone.copy(alpha = 0.78f), shadowTone),
                        ),
                    ),
            ) {
                if (request != null) {
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = duotoneFilter,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.24f),
                        0.52f to Color.Transparent,
                    ),
                ),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.35f),
                    offset = Offset(0f, 1f),
                    blurRadius = 4f,
                ),
            ),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}
