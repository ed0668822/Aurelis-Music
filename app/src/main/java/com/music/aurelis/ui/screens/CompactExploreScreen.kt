// SPDX-FileCopyrightText: © 2026 Aurelis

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.music.aurelis.ui.components.EditorialCompactReleaseRow
import com.music.aurelis.ui.components.EditorialFilterChip
import com.music.aurelis.ui.components.EditorialSpotlightCard
import com.music.aurelis.ui.components.editorialAdaptiveColumns
import com.music.aurelis.ui.components.isEditorialArtistShelf
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberArtworkRequest
import com.music.aurelis.ui.components.thumbnailBorder
import com.music.aurelis.ui.theme.AccentRed

private enum class ExploreFilterChip(val labelRes: Int) {
    ALL(R.string.compact_explore_filter_all),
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
) {
    var activeFilter by rememberSaveable { mutableStateOf(ExploreFilterChip.ALL) }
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

    val featuredItem = remember(newReleases, homeShelves, effectiveArtists, effectiveGenres, aiEnabled, exploreRanker) {
        val personalizedPool = IntelligenceFeedRanker.rankExploreItems(
            items = (newReleases + homeShelves.flatMap { it.items })
                .filter { !it.thumbnailUrl.isNullOrBlank() && (it.browseId != null || it.videoId != null) }
                .distinctBy { it.browseId ?: it.videoId ?: it.title },
            preferredArtists = effectiveArtists,
            preferredGenres = effectiveGenres,
            ranker = if (aiEnabled) exploreRanker else null,
        )
        personalizedPool.firstOrNull()
            ?: newReleases.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }
            ?: newReleases.firstOrNull()
            ?: homeShelves.firstOrNull()?.items?.firstOrNull()
    }

    val topChartSongs = remember(homeShelves, newReleaseShelves, fallbackSongs, effectiveArtists, effectiveGenres, aiEnabled) {
        val chartShelf = (homeShelves + newReleaseShelves).firstOrNull { shelf ->
            val lower = shelf.title.lowercase()
            (lower.contains("chart") || lower.contains("top") ||
                lower.contains("éxito") || lower.contains("trending") ||
                lower.contains("popular")) && shelf.items.any { it.videoId != null }
        }
        val fromShelves = (chartShelf?.items.orEmpty() + homeShelves.flatMap { it.items } + newReleaseShelves.flatMap { it.items })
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

    val topSongsLabel = stringResource(R.string.compact_explore_top_songs)
    val newReleasesLabel = stringResource(R.string.compact_explore_new_releases)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = refreshing,
                state = pullState,
                onRefresh = onRefresh,
            ),
    ) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(CompactSpacing.Section),
            modifier = Modifier
                .fillMaxSize()
                .testTag("compact_explore_list"),
        ) {
            item(key = "explore:header") {
                CompactPageHeader(title = stringResource(R.string.explore))
            }

            if (!offlineBanner.isNullOrBlank()) {
                item(key = "explore:offline") {
                    CompactOfflineBanner(message = offlineBanner)
                }
            }

            // Editorial Category Filter Chips
            item(key = "explore:chips") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    modifier = Modifier.testTag("explore_filter_chips"),
                ) {
                    items(ExploreFilterChip.entries, key = { it.name }) { chip ->
                        EditorialFilterChip(
                            label = stringResource(chip.labelRes),
                            selected = chip == activeFilter,
                            onClick = { activeFilter = chip },
                            modifier = Modifier.testTag("explore_chip_${chip.name.lowercase()}"),
                        )
                    }
                }
            }

            // Featured Editorial Spotlight Card (Todo / Novedades)
            if ((activeFilter == ExploreFilterChip.ALL || activeFilter == ExploreFilterChip.NEW) && featuredItem != null) {
                item(key = "explore:featured") {
                    val eyebrowText = stringResource(
                        if (aiEnabled && (effectiveArtists.isNotEmpty() || effectiveGenres.isNotEmpty())) {
                            R.string.compact_explore_featured_for_you
                        } else {
                            R.string.compact_explore_featured_eyebrow
                        },
                    )
                    val resolvedFeaturedArt = remember(featuredItem, topChartSongs, newReleases) {
                        AppleMusicRedesignCoordinator.selectFeaturedArtworkUrl(
                            primaryUrl = featuredItem.thumbnailUrl,
                            chartFallbackUrls = topChartSongs.map { it.thumbnailUrl },
                            releaseFallbackUrls = newReleases.map { it.thumbnailUrl },
                        )
                    }
                    Column(
                        modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        Text(
                            text = eyebrowText.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = AccentRed,
                            maxLines = 1,
                        )
                        EditorialSpotlightCard(
                            title = featuredItem.title,
                            subtitle = featuredItem.subtitle,
                            artworkUrl = resolvedFeaturedArt,
                            playContentDescription = stringResource(R.string.play),
                            onClick = { onItemClick(featuredItem, newReleasesLabel) },
                            onLongPress = { onItemLongPress(featuredItem) },
                            modifier = Modifier.testTag("explore_featured_card"),
                        )
                    }
                }
            }

            // Top Canciones (Compact Numbered List)
            if ((activeFilter == ExploreFilterChip.ALL || activeFilter == ExploreFilterChip.CHARTS) && topChartSongs.isNotEmpty()) {
                item(key = "explore:top_songs") {
                    val isCurrentRow = remember(topChartSongs, currentSong) {
                        playingRowMatcher(topChartSongs, currentSong)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                        CompactSectionHeader(
                            title = topSongsLabel,
                            actionLabel = stringResource(R.string.compact_explore_see_list),
                            showChevron = true,
                            onActionClick = {
                                onShowAllShelf(
                                    HomeShelf(
                                        title = topSongsLabel,
                                        items = topChartSongs.map { song ->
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
                            showRank = true,
                            showDuration = false,
                            onSongClick = { index -> onSongClick(topChartSongs, index, topSongsLabel) },
                            onSongMoreClick = onSongLongPress,
                        )
                    }
                }
            }

            // Nuevos lanzamientos Editorial Showcase Shelf
            if ((activeFilter == ExploreFilterChip.ALL || activeFilter == ExploreFilterChip.NEW) && newReleases.isNotEmpty()) {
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
                                    modifier = Modifier.width(162.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Extra curated shelves in Explore with varied editorial presentations
            if (activeFilter == ExploreFilterChip.ALL && extraExploreShelves.isNotEmpty()) {
                itemsIndexed(
                    items = extraExploreShelves,
                    key = { _, shelf -> "explore:extra:${shelf.title}" },
                ) { shelfIndex, shelf ->
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        CompactSectionHeader(
                            title = shelf.title,
                            showChevron = true,
                            onActionClick = { onShowAllShelf(shelf) },
                        )
                        when {
                            isEditorialArtistShelf(shelf.items) -> {
                                EditorialArtistSpotlightRow(
                                    items = shelf.items,
                                    keyPrefix = "explore:extra:${shelf.title}",
                                    onItemClick = { item -> onItemClick(item, shelf.title) },
                                    onItemLongPress = onItemLongPress,
                                )
                            }
                            shelfIndex % 2 == 0 && shelf.items.size >= 3 -> {
                                EditorialCompactReleaseRow(
                                    items = shelf.items,
                                    keyPrefix = "explore:extra:${shelf.title}",
                                    onItemClick = { item -> onItemClick(item, shelf.title) },
                                    onItemLongPress = onItemLongPress,
                                )
                            }
                            else -> {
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
                                            modifier = Modifier.width(152.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Moods & Genres Sections from live Explore feed
            if (activeFilter == ExploreFilterChip.ALL || activeFilter == ExploreFilterChip.MOODS) {
                when (state) {
                    is UiState.Loading -> {
                        item(key = "explore:loading") {
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(title = stringResource(R.string.compact_explore_browse_moods))
                                CompactSkeletonRow(cardWidth = 160.dp, cardAspectRatio = 16f / 10f, count = 2)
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

/** 16:10 visual browse category card rendering real category artwork when available with crisp editorial overlay. */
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
    val resolvedFallback = remember(fallbackColors, stripeColor) {
        if (stripeColor != null) {
            val accent = Color(stripeColor.toInt())
            listOf(
                Color(
                    red = accent.red * 0.42f + 0.06f,
                    green = accent.green * 0.42f + 0.06f,
                    blue = accent.blue * 0.42f + 0.06f,
                    alpha = 1f,
                ),
                Color(0xFF14151A),
            )
        } else {
            fallbackColors
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(16f / 10f)
            .clip(shape)
            .background(Brush.linearGradient(resolvedFallback))
            .thumbnailBorder(shape)
            .pressScale()
            .clickable(onClick = onClick),
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = if (request != null) 0.14f else 0.06f),
                        0.48f to Color.Black.copy(alpha = if (request != null) 0.30f else 0.14f),
                        1.0f to Color.Black.copy(alpha = if (request != null) 0.80f else 0.60f),
                    ),
                ),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = CompactSpacing.GutterMd, vertical = 10.dp),
        )
    }
}
