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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.music.aurelis.intelligence.unified.RecommendSurface
import com.music.aurelis.ui.components.AppleMusicTopSongsList
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.components.EditorialArtistSpotlightRow
import com.music.aurelis.ui.components.EditorialChipRow
import com.music.aurelis.ui.components.EditorialSpotlightCard
import com.music.aurelis.ui.components.editorialAdaptiveColumns
import com.music.aurelis.ui.components.isEditorialArtistShelf
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberArtworkRequest
import com.music.aurelis.ui.components.thumbnailBorder

private enum class ExploreFilterChip(val labelRes: Int) {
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
fun CompactExploreScreen(
    state: UiState<List<MoodGenreSection>>,
    emptyMessage: String?,
    offlineBanner: String?,
    listState: LazyListState,
    homeShelves: List<HomeShelf>,
    newReleaseShelves: List<HomeShelf>,
    fallbackSongs: List<Song>,
    preferredArtists: Set<String> = emptySet(),
    preferredGenres: List<String> = emptyList(),
    currentSong: Song?,
    isPlaying: Boolean,
    onCategoryClick: (MoodGenre) -> Unit,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onSongClick: (List<Song>, Int, String) -> Unit,
    onShowAllShelf: (HomeShelf) -> Unit = {},
    onSongLongPress: (Song) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onFilterChanged: () -> Unit = {},
) {
    var activeFilter by rememberSaveable { mutableStateOf<ExploreFilterChip?>(null) }
    var filterInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(activeFilter) {
        if (filterInitialized) {
            listState.scrollToItem(0)
        } else {
            filterInitialized = true
        }
    }
    val aiEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val intelligenceSnapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val publishedArtists by Aui2SurfaceCoordinator.preferredArtists.collectAsStateWithLifecycle()
    val publishedGenres by Aui2SurfaceCoordinator.preferredGenres.collectAsStateWithLifecycle()
    val replayGenres = remember { ListeningStats.learnedGenres() }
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

    val newReleases = remember(newReleaseShelves, homeShelves, effectiveArtists, effectiveGenres, aiEnabled, exploreRanker) {
        val fromDedicated = newReleaseShelves.flatMap { it.items }
        val fromHome = homeShelves
            .filter { shelf ->
                val lower = shelf.title.lowercase()
                lower.contains("new") || lower.contains("nuevo") ||
                    lower.contains("release") || lower.contains("lanzamiento") ||
                    lower.contains("album") || lower.contains("álbum")
            }
            .flatMap { it.items }
        val unique = (fromDedicated + fromHome)
            .filter { it.browseId != null || it.videoId != null }
            .distinctBy { it.browseId ?: it.videoId ?: it.title }
        IntelligenceFeedRanker.rankExploreItems(
            items = unique,
            preferredArtists = effectiveArtists,
            preferredGenres = effectiveGenres,
            ranker = if (aiEnabled) exploreRanker else null,
        )
    }

    val featuredItems = remember(newReleases, homeShelves, effectiveArtists, effectiveGenres, aiEnabled, exploreRanker) {
        val personalizedPool = IntelligenceFeedRanker.rankExploreItems(
            items = (newReleases + homeShelves.flatMap { it.items })
                .filter { !it.thumbnailUrl.isNullOrBlank() && (it.browseId != null || it.videoId != null) }
                .distinctBy { it.browseId ?: it.videoId ?: it.title },
            preferredArtists = effectiveArtists,
            preferredGenres = effectiveGenres,
            ranker = if (aiEnabled) exploreRanker else null,
        )
        personalizedPool.take(6).ifEmpty {
            listOfNotNull(newReleases.firstOrNull() ?: homeShelves.firstOrNull()?.items?.firstOrNull())
        }
    }

    val featuredItem = featuredItems.firstOrNull()
    val chart = remember(homeShelves, newReleaseShelves) {
        (homeShelves + newReleaseShelves).firstOrNull { shelf ->
            val label = shelf.title.lowercase()
            listOf("chart", "top ", "éxito", "trending", "popular").any { label.contains(it) } &&
                shelf.items.any { it.videoId != null }
        }
    }
    val chartTracks = remember(chart) {
        chart?.items.orEmpty().mapNotNull(InnertubeParser::songFromShelfItem).distinctBy { it.videoId }
    }
    val topChartSongs = remember(homeShelves, newReleaseShelves, fallbackSongs, effectiveArtists, effectiveGenres, aiEnabled) {
        if (chartTracks.isNotEmpty()) return@remember chartTracks.take(12)
        val fromShelves = (homeShelves.flatMap { it.items } + newReleaseShelves.flatMap { it.items })
            .mapNotNull(InnertubeParser::songFromShelfItem)
        val chartCandidates = if (fromShelves.isNotEmpty()) fromShelves else fallbackSongs
        val combined = if (fromShelves.isNotEmpty()) {
            chartCandidates.distinctBy { it.videoId }
        } else {
            IntelligenceFeedRanker.filterStrictRecommendations(
                candidates = chartCandidates,
                knownSongs = fallbackSongs,
                preferredArtists = effectiveArtists,
                preferredGenres = effectiveGenres,
            )
        }
        val ranked = if (aiEnabled) {
            Aui2SurfaceCoordinator.rankSurface(
                surface = RecommendSurface.EXPLORE,
                candidates = combined,
            )
        } else {
            // Deterministic standard algorithm: preserve chart + local taste order without AI
            combined
        }
        ranked.take(12)
    }

    val extraExploreShelves = remember(homeShelves, newReleaseShelves, newReleases, topChartSongs, effectiveArtists, effectiveGenres, aiEnabled, exploreRanker) {
        val usedIds = (
            newReleases.mapNotNull { it.videoId ?: it.browseId } +
                topChartSongs.map { it.videoId }
            ).toMutableSet()
        (homeShelves + newReleaseShelves).distinctBy { IntelligenceFeedRanker.genreKey(it.title) }.mapNotNull { shelf ->
            if (IntelligenceFeedRanker.isMusicVideoShelf(shelf.title)) return@mapNotNull null
            val rankedItems = IntelligenceFeedRanker.rankExploreItems(
                items = shelf.items,
                preferredArtists = effectiveArtists,
                preferredGenres = effectiveGenres,
                ranker = if (aiEnabled) exploreRanker else null,
            ).filter { item ->
                val id = item.videoId ?: item.browseId ?: return@filter false
                usedIds.add(id)
            }
            if (rankedItems.size < 3) null else shelf.copy(items = rankedItems.take(18))
        }.take(5)
    }

    val topSongsLabel = chart?.title?.takeIf { chartTracks.isNotEmpty() } ?: stringResource(R.string.compact_home_recommendations)
    val newReleasesLabel = stringResource(R.string.compact_explore_new_releases)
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
            artwork = featuredItem?.thumbnailUrl,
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
                    onSelect = { next ->
                        if (next != activeFilter) {
                            activeFilter = next
                            onFilterChanged()
                        }
                    },
                    labelOf = { chipLabels[it].orEmpty() },
                    keyOf = { it.name },
                    itemTestTag = { chip -> "explore_chip_${chip.name.lowercase()}" },
                    modifier = Modifier.testTag("explore_filter_chips"),
                )
            }

            // Featured Editorial Spotlight Card (Full feed / Novedades)
            if ((activeFilter == null || activeFilter == ExploreFilterChip.NEW) && featuredItem != null) {
                item(key = "explore:featured") {
                    val eyebrowText = stringResource(
                        if (aiEnabled && (effectiveArtists.isNotEmpty() || effectiveGenres.isNotEmpty())) {
                            R.string.compact_explore_featured_for_you
                        } else {
                            R.string.compact_explore_featured_eyebrow
                        },
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        Text(
                            modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
                            text = eyebrowText.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        val carousel = rememberLazyListState()
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val width = if (featuredItems.size == 1) maxWidth - 32.dp else (maxWidth * .84f).coerceAtMost(440.dp)
                            LazyRow(
                                state = carousel,
                                contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                flingBehavior = rememberSnapFlingBehavior(lazyListState = carousel),
                            ) {
                                items(featuredItems, key = { it.browseId ?: it.videoId ?: it.title }) { feature ->
                                    Box(Modifier.width(width)) {
                                        EditorialSpotlightCard(
                                            title = feature.title,
                                            subtitle = feature.subtitle,
                                            artworkUrl = feature.thumbnailUrl,
                                            playContentDescription = stringResource(R.string.play),
                                            onClick = { onItemClick(feature, newReleasesLabel) },
                                            onLongPress = { onItemLongPress(feature) },
                                            modifier = Modifier.testTag("explore_featured_card"),
                                        )
                                    }
                                }
                            }
                        }
                        if (featuredItems.size > 1) {
                            Text(
                                text = "${(if (!carousel.canScrollForward) featuredItems.size else carousel.firstVisibleItemIndex + 1).coerceAtMost(featuredItems.size)} / ${featuredItems.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
                            )
                        }
                    }
                }
            }

            // Top Canciones (Compact Numbered List)
            if (activeFilter == ExploreFilterChip.CHARTS && chartTracks.isEmpty()) {
                item(key = "explore:no_chart") {
                    CompactEmptyCard(
                        title = stringResource(R.string.no_results),
                        actionLabel = stringResource(R.string.try_again),
                        onAction = onRetry,
                    )
                }
            }
            if (topChartSongs.isNotEmpty() && (activeFilter == null || (activeFilter == ExploreFilterChip.CHARTS && chartTracks.isNotEmpty()))) {
                item(key = "explore:top_songs") {
                    val isCurrentRow = remember(topChartSongs, currentSong) {
                        playingRowMatcher(topChartSongs, currentSong)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                        CompactSectionHeader(
                            title = topSongsLabel,
                            showChevron = true,
                            onActionClick = {
                                onShowAllShelf(
                                    HomeShelf(
                                        title = topSongsLabel,
                                        items = chartTracks.ifEmpty { topChartSongs }.map { song ->
                                            ShelfItem(
                                                title = song.title,
                                                subtitle = song.artist,
                                                thumbnailUrl = song.thumbnailUrl,
                                                videoId = song.videoId,
                                                browseId = null,
                                            )
                                        },
                                    ),
                                )
                            },
                        )
                        AppleMusicTopSongsList(
                            songs = topChartSongs,
                            isCurrentRow = isCurrentRow,
                            isPlaying = isPlaying,
                            showRank = chartTracks.isNotEmpty(),
                            showDuration = false,
                            onSongClick = { index -> onSongClick(topChartSongs, index, topSongsLabel) },
                            onSongMoreClick = onSongLongPress,
                        )
                    }
                }
            }

            // Nuevos lanzamientos Editorial Showcase Shelf
            if ((activeFilter == null || activeFilter == ExploreFilterChip.NEW) && newReleases.isNotEmpty()) {
                item(key = "explore:new_releases") {
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        CompactSectionHeader(
                            title = newReleasesLabel,
                            showChevron = true,
                            onActionClick = { onShowAllShelf(HomeShelf(title = newReleasesLabel, items = newReleases)) },
                        )
                        val newReleasesRowState = rememberLazyListState()
                        LazyRow(
                            state = newReleasesRowState,
                            flingBehavior = rememberSnapFlingBehavior(lazyListState = newReleasesRowState),
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            modifier = Modifier.testTag("explore_new_releases_carousel"),
                        ) {
                            items(
                                items = newReleases.take(18),
                                key = { "new:${it.browseId ?: it.videoId ?: it.title}:${it.subtitle}" },
                            ) { item ->
                                CompactSquareCard(
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    artworkUrl = item.thumbnailUrl,
                                    isCircular = item.browseId?.startsWith("UC") == true,
                                    onClick = { onItemClick(item, newReleasesLabel) },
                                    onLongPress = { onItemLongPress(item) },
                                    modifier = Modifier.width(156.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Extra curated shelves in Explore aligned with Home rounded-square carousels
            if (activeFilter == null && extraExploreShelves.isNotEmpty()) {
                items(
                    items = extraExploreShelves,
                    key = { shelf -> "explore:extra:${shelf.title}" },
                ) { shelf ->
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        CompactSectionHeader(
                            title = shelf.title,
                            showChevron = true,
                            onActionClick = { onShowAllShelf(shelf) },
                        )
                        if (isEditorialArtistShelf(shelf.items)) {
                            EditorialArtistSpotlightRow(
                                items = shelf.items,
                                keyPrefix = "explore:extra:${shelf.title}",
                                onItemClick = { item -> onItemClick(item, shelf.title) },
                                onItemLongPress = onItemLongPress,
                            )
                        } else {
                            val extraRowState = rememberLazyListState()
                            LazyRow(
                                state = extraRowState,
                                flingBehavior = rememberSnapFlingBehavior(lazyListState = extraRowState),
                                contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            ) {
                                items(
                                    items = shelf.items,
                                    key = { "explore:extra:${shelf.title}:${it.browseId ?: it.videoId ?: it.title}" },
                                ) { item ->
                                    CompactSquareCard(
                                        title = item.title,
                                        subtitle = item.subtitle,
                                        artworkUrl = item.thumbnailUrl,
                                        isCircular = item.browseId?.startsWith("UC") == true,
                                        onClick = { onItemClick(item, shelf.title) },
                                        onLongPress = { onItemLongPress(item) },
                                        modifier = Modifier.width(156.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Moods & Genres Sections from live Explore feed
            if (activeFilter == null || activeFilter == ExploreFilterChip.MOODS) {
                when (state) {
                    is UiState.Loading -> {
                        item(key = "explore:loading") {
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(title = stringResource(R.string.compact_explore_browse_moods))
                                CompactSkeletonRow(cardWidth = 160.dp, cardAspectRatio = 1.72f, count = 2)
                            }
                        }
                    }

                    is UiState.Error -> {
                        item(key = "explore:error") {
                            CompactEmptyCard(
                                title = state.message,
                                actionLabel = stringResource(R.string.try_again),
                                onAction = onRetry,
                            )
                        }
                    }

                    is UiState.Success -> {
                        val sections = state.data.filter { it.items.isNotEmpty() }
                        if (sections.isEmpty() && !emptyMessage.isNullOrBlank()) {
                            item(key = "explore:empty") {
                                CompactEmptyCard(
                                    title = emptyMessage,
                                    actionLabel = stringResource(R.string.try_again),
                                    onAction = onRetry,
                                )
                            }
                        } else {
                            items(
                                items = sections,
                                key = { "explore:section:${it.title}" },
                            ) { section ->
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    CompactSectionHeader(title = section.title)
                                    val visibleItems = if (activeFilter == ExploreFilterChip.MOODS) {
                                        section.items
                                    } else {
                                        section.items.take(12)
                                    }
                                    MoodGenreTwoColumnGrid(
                                        items = visibleItems,
                                        onCategoryClick = onCategoryClick,
                                    )
                                }
                            }
                        }
                    }
                }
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
