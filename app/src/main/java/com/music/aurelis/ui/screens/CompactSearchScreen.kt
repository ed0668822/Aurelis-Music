// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.LocalSearchEngine
import com.music.aurelis.data.settings.SearchHistory
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator
import com.music.aurelis.data.model.BrowseItem
import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.EntityType
import com.music.aurelis.data.model.MoodGenre
import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.SearchFilter
import com.music.aurelis.data.model.SearchHistoryEntity
import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.ui.SearchSource
import com.music.aurelis.ui.components.CompactArtworkBox
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactHairlineDivider
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.rememberIsDeviceOnline
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactTrackRow
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.Brush
import com.music.aurelis.ui.components.compactTweenOrSnap
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberReducedMotion
import com.music.aurelis.ui.components.liquidGlassRim
import com.music.aurelis.ui.theme.LocalAurelisGlassTokens
import com.music.aurelis.ui.theme.AccentRed
import androidx.compose.foundation.interaction.MutableInteractionSource

private data class FallbackCategorySpec(
    val labelRes: Int,
    val colors: List<Color>,
)

private val FallbackBrowseCategories: List<FallbackCategorySpec> = listOf(
    FallbackCategorySpec(R.string.compact_cat_spatial, listOf(Color(0xFF8C1630), Color(0xFF1E1117))),
    FallbackCategorySpec(R.string.compact_cat_electronic, listOf(Color(0xFF123C4A), Color(0xFF0F181D))),
    FallbackCategorySpec(R.string.compact_cat_chill, listOf(Color(0xFF164A42), Color(0xFF0E1B19))),
    FallbackCategorySpec(R.string.compact_cat_indie, listOf(Color(0xFF6E3414), Color(0xFF1C140F))),
    FallbackCategorySpec(R.string.compact_cat_urban, listOf(Color(0xFF6B1B2E), Color(0xFF1A1216))),
    FallbackCategorySpec(R.string.compact_cat_focus, listOf(Color(0xFF2B2E36), Color(0xFF141418))),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactSearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    filter: SearchFilter,
    onFilterChange: (SearchFilter) -> Unit,
    searchSource: SearchSource,
    onSearchSourceChange: (SearchSource) -> Unit,
    hasActiveAddons: Boolean,
    results: UiState<List<SearchResult>>?,
    loadingMore: Boolean,
    onLoadMore: () -> Unit,
    listState: LazyListState,
    scrollResetTrigger: Int,
    focusRequester: FocusRequester,
    focusRequested: Boolean,
    onFocusHandled: () -> Unit,
    currentSong: Song?,
    isPlaying: Boolean,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onTopResultPlay: (Song) -> Unit,
    onTopResultPlaylist: (Song) -> Unit,
    onBrowseClick: (BrowseItem) -> Unit,
    onBrowseLongPress: (BrowseItem) -> Unit,
    history: List<SearchHistoryEntity>,
    suggestions: List<String>,
    typeaheadResults: List<SearchResult>,
    onSubmit: () -> Unit,
    onSuggestionClick: (String) -> Unit,
    onHistoryClick: (SearchHistoryEntity) -> Unit,
    onHistoryRemove: (SearchHistoryEntity) -> Unit,
    onHistoryClear: () -> Unit,
    onTypeaheadLongPress: (Song) -> Unit,
    libraryResults: List<Song>,
    libraryLoading: Boolean = false,
    addonResults: UiState<List<Song>>?,
    isBlocked: (Song) -> Boolean,
    onBlockedSongClick: (Song) -> Unit,
    addonHistory: List<String>,
    onAddonHistoryClick: (String) -> Unit,
    onAddonHistoryRemove: (String) -> Unit,
    onAddonHistoryClear: () -> Unit,
    onLibrarySongClick: (List<Song>, Int) -> Unit,
    exploreSections: List<MoodGenreSection>,
    onCategoryClick: (MoodGenre) -> Unit,
    aiRecommendedSongs: List<Song> = emptyList(),
    offlineBanner: String? = null,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val isDeviceOnline = rememberIsDeviceOnline()
    val resolvedOfflineBanner = offlineBanner ?: if (!isDeviceOnline) {
        stringResource(R.string.compact_offline_banner)
    } else {
        null
    }
    val aiEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val publishedAiRecs by Aui2SurfaceCoordinator.searchRecommendations.collectAsStateWithLifecycle()
    val preferredArtists by Aui2SurfaceCoordinator.preferredArtists.collectAsStateWithLifecycle()
    val localHistory by SearchHistory.localRecent.collectAsStateWithLifecycle()
    val intelligenceSnapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val effectiveAiRecs = remember(aiEnabled, aiRecommendedSongs, publishedAiRecs, libraryResults) {
        if (aiEnabled) {
            aiRecommendedSongs.ifEmpty { publishedAiRecs }
        } else {
            // Deterministic standard algorithm: surface catalog/library picks without AI
            aiRecommendedSongs.ifEmpty { libraryResults.distinctBy { it.videoId }.take(6) }
        }
    }
    val localAiRecs = remember(aiEnabled, effectiveAiRecs, libraryResults) {
        if (aiEnabled) {
            val strict = LocalSearchEngine.strictlyLocalSuggestions(effectiveAiRecs, libraryResults)
            if (strict.size >= 5) {
                strict
            } else {
                val seen = strict.mapTo(HashSet()) { it.videoId }
                (strict + libraryResults.filter { seen.add(it.videoId) }).take(6)
            }
        } else {
            libraryResults.distinctBy { it.videoId }.take(6)
        }
    }
    val localSectioned = remember(query, libraryResults, intelligenceSnapshot, searchSource, aiEnabled) {
        if (searchSource == SearchSource.LIBRARY && query.isNotBlank()) {
            if (aiEnabled) {
                LocalSearchEngine.search(query, libraryResults, intelligenceSnapshot)
            } else {
                LocalSearchEngine.search(query, libraryResults)
            }
        } else {
            null
        }
    }
    val refinedSuggestions = remember(query, suggestions, effectiveAiRecs, preferredArtists, aiEnabled, libraryResults) {
        val mergedArtists = HashSet<String>()
        if (aiEnabled) {
            mergedArtists.addAll(preferredArtists)
        } else {
            libraryResults.take(24).forEach { if (it.artist.isNotBlank()) mergedArtists += it.artist }
        }
        effectiveAiRecs.forEach { if (it.artist.isNotBlank()) mergedArtists += it.artist }
        IntelligenceFeedRanker.refineSearchSuggestions(
            query = query,
            rawSuggestions = suggestions,
            preferredArtists = mergedArtists,
        )
    }
    var searchFocused by remember { mutableStateOf(false) }

    LaunchedEffect(focusRequested) {
        if (focusRequested) {
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
            onFocusHandled()
        }
    }

    LaunchedEffect(scrollResetTrigger) {
        if (scrollResetTrigger > 0) {
            listState.scrollToItem(0)
        }
    }

    val shouldLoadMore by remember(listState, loadingMore, results, searchSource) {
        derivedStateOf {
            if (loadingMore || searchSource != SearchSource.YOUTUBE || results !is UiState.Success) {
                false
            } else {
                val total = listState.layoutInfo.totalItemsCount
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                total > 5 && lastVisible >= total - 4
            }
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    val browseCategories = remember(exploreSections) {
        exploreSections.flatMap { it.items }.distinctBy { it.browseId }.take(10)
    }

    // Search is intentionally limited to YouTube Music and the on-device library.
    // Addon providers remain available to playback and source resolution, not as a
    // separate search catalogue.
    val sourceOptions = remember {
        listOf(SearchSource.YOUTUBE, SearchSource.LIBRARY)
    }

    val searchPlaceholder = when (searchSource) {
        SearchSource.YOUTUBE -> stringResource(R.string.search_hint)
        SearchSource.LIBRARY -> stringResource(R.string.compact_search_library_hint)
        SearchSource.ADDONS -> stringResource(R.string.compact_search_addons)
    }

    val glassTokens = LocalAurelisGlassTokens.current
    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        modifier = modifier
            .fillMaxSize()
            .testTag("compact_search_list"),
    ) {
        // Header + Searchbar + Segmented Source Control
        item(key = "search:header_block") {
            Column(
                modifier = Modifier.padding(bottom = CompactSpacing.GutterMd),
                verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
            ) {
                CompactPageHeader(title = stringResource(R.string.search))

                // Liquid Glass editorial Searchbar with animated AccentRed focus ring
                val reducedMotion = rememberReducedMotion()
                val borderColor by animateColorAsState(
                    targetValue = if (searchFocused) AccentRed else Color.Transparent,
                    animationSpec = compactTweenOrSnap(180, reducedMotion),
                    label = "searchBorderColor",
                )
                val searchBg by animateColorAsState(
                    targetValue = if (searchFocused) glassTokens.cardFillElevated else glassTokens.cardFill,
                    animationSpec = compactTweenOrSnap(180, reducedMotion),
                    label = "searchBgColor",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CompactSpacing.PageMargin)
                        .heightIn(min = 52.dp)
                        .clip(CompactShapes.Large)
                        .background(searchBg)
                        .liquidGlassRim(CompactShapes.Large)
                        .border(
                            width = if (searchFocused) 1.25.dp else 0.75.dp,
                            color = if (searchFocused) borderColor else glassTokens.specularBorderSubtle,
                            shape = CompactShapes.Large,
                        )
                        .padding(horizontal = CompactSpacing.GutterMd, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = if (searchFocused) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = searchPlaceholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(AccentRed),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboard?.hide()
                                    if (searchSource == SearchSource.LIBRARY && query.isNotBlank()) {
                                        SearchHistory.recordLocalQuery(query)
                                    }
                                    onSubmit()
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onFocusChanged { searchFocused = it.isFocused }
                                .testTag("compact_search_input"),
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { onQueryChange("") }
                                .testTag("compact_search_clear_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.clear_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                // Apple Music Liquid Glass Source Segmented Control
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CompactSpacing.PageMargin)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                        .liquidGlassRim(CircleShape)
                        .padding(3.dp)
                        .testTag("compact_search_source_segmented"),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    sourceOptions.forEach { source ->
                        val selected = source == searchSource
                        val label = when (source) {
                            SearchSource.YOUTUBE -> stringResource(R.string.compact_search_catalogue)
                            SearchSource.LIBRARY -> stringResource(R.string.compact_search_your_library)
                            SearchSource.ADDONS -> stringResource(R.string.compact_search_addons)
                        }
                        val segBg by animateColorAsState(
                            targetValue = if (selected) AccentRed else Color.Transparent,
                            animationSpec = compactTweenOrSnap(180, reducedMotion),
                            label = "searchSourceBg",
                        )
                        val segFg by animateColorAsState(
                            targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = compactTweenOrSnap(180, reducedMotion),
                            label = "searchSourceFg",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .pressScale()
                                .clip(CircleShape)
                                .background(segBg)
                                .clickable { onSearchSourceChange(source) }
                                .padding(horizontal = CompactSpacing.GutterSm, vertical = 6.dp)
                                .testTag("search_source_${source.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = segFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (!resolvedOfflineBanner.isNullOrBlank()) {
            item(key = "search:offline") {
                CompactOfflineBanner(message = resolvedOfflineBanner)
            }
        }

        // Blank query state: Recent Searches + Browse Categories Grid
        if (query.isBlank()) {
            if (searchSource == SearchSource.ADDONS) {
                if (addonHistory.isNotEmpty()) {
                    item(key = "search:addon_history_header") {
                        CompactSectionHeader(
                            title = stringResource(R.string.recent_searches),
                            actionLabel = stringResource(R.string.clear),
                            onActionClick = onAddonHistoryClear,
                            modifier = Modifier.padding(top = CompactSpacing.GutterSm, bottom = CompactSpacing.GutterXs),
                        )
                    }
                    itemsIndexed(
                        items = addonHistory,
                        key = { index, term -> "search:addon_hist:$index:$term" },
                    ) { index, term ->
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clickable { onAddonHistoryClick(term) }
                                    .padding(horizontal = CompactSpacing.PageMargin, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = term,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onAddonHistoryRemove(term) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.recent_search_remove, term),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            if (index < addonHistory.lastIndex) {
                                CompactHairlineDivider(startInset = 52.dp)
                            }
                        }
                    }
                }
            } else if (searchSource == SearchSource.LIBRARY) {
                if (localHistory.isNotEmpty()) {
                    item(key = "search:local_history_header") {
                        CompactSectionHeader(
                            title = stringResource(R.string.compact_search_local_recent),
                            actionLabel = stringResource(R.string.clear),
                            onActionClick = { SearchHistory.clearLocalQueries() },
                            modifier = Modifier.padding(top = CompactSpacing.GutterSm, bottom = CompactSpacing.GutterXs),
                        )
                    }
                    item(key = "search:local_history_row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                            modifier = Modifier.testTag("search_local_history_row"),
                        ) {
                            itemsIndexed(
                                items = localHistory.take(12),
                                key = { index, term -> "search:loc_hist:$index:$term" },
                            ) { _, term ->
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                        .clickable { onQueryChange(term) }
                                        .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = term,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable { SearchHistory.removeLocalQuery(term) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.recent_search_remove, term),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (localAiRecs.isNotEmpty()) {
                    item(key = "search:local_ai_recs") {
                        val isCurrentRow = remember(localAiRecs, currentSong) {
                            playingRowMatcher(localAiRecs, currentSong)
                        }
                        Column(
                            modifier = Modifier.padding(top = CompactSpacing.GutterLg),
                            verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = CompactSpacing.PageMargin),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (aiEnabled) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = AccentRed,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        if (aiEnabled) R.string.compact_search_local_ai_picks
                                        else R.string.auto_quick_picks,
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Column(modifier = Modifier.fillMaxWidth()) {
                                localAiRecs.forEachIndexed { index, song ->
                                    val active = isCurrentRow(song)
                                    CompactTrackRow(
                                        song = song,
                                        isCurrent = active,
                                        isPlaying = active && isPlaying,
                                        onClick = { onLibrarySongClick(localAiRecs, index) },
                                        onMoreClick = { onSongLongPress(song) },
                                    )
                                    if (index < localAiRecs.lastIndex) {
                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "search:local_moods") {
                    Column(
                        modifier = Modifier.padding(top = CompactSpacing.GutterLg),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        CompactSectionHeader(title = stringResource(R.string.compact_search_local_moods))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                        ) {
                            items(LocalSearchEngine.QUICK_LOCAL_MOODS, key = { "local_mood:$it" }) { mood ->
                                Box(
                                    modifier = Modifier
                                        .clip(CompactShapes.Pill)
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Pill)
                                        .clickable {
                                            SearchHistory.recordLocalQuery(mood)
                                            onQueryChange(mood)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                ) {
                                    Text(
                                        text = mood,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (history.isNotEmpty()) {
                item(key = "search:history_compact_strip") {
                    Column(
                        modifier = Modifier.padding(top = CompactSpacing.GutterSm),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        CompactSectionHeader(
                            title = stringResource(R.string.recent_searches),
                            actionLabel = stringResource(R.string.clear),
                            onActionClick = onHistoryClear,
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                            modifier = Modifier.testTag("search_compact_history_row"),
                        ) {
                            itemsIndexed(
                                items = history.take(16),
                                key = { index, entity -> "search:hist_chip:${entity.id}:$index" },
                            ) { _, entity ->
                                val isArtist = entity.entityType == EntityType.ARTIST
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .pressScale()
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                                        .liquidGlassRim(CircleShape)
                                        .combinedClickable(
                                            onClick = {
                                                if (entity.id.startsWith("q:")) {
                                                    onSuggestionClick(entity.title)
                                                } else {
                                                    onHistoryClick(entity)
                                                }
                                            },
                                            onLongClick = { onHistoryRemove(entity) },
                                        )
                                        .padding(start = 5.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CompactArtworkBox(
                                        artworkUrl = entity.artworkUrl,
                                        contentDescription = entity.title,
                                        shape = if (isArtist) CircleShape else CompactShapes.Small,
                                        fallbackIcon = when (entity.entityType) {
                                            EntityType.ARTIST -> Icons.Rounded.Mic
                                            EntityType.ALBUM -> Icons.Rounded.Album
                                            EntityType.PLAYLIST -> Icons.Rounded.QueueMusic
                                            else -> Icons.Rounded.MusicNote
                                        },
                                        artPx = ROW_ART_PX,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Text(
                                        text = entity.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable { onHistoryRemove(entity) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.recent_search_remove, entity.title),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // AI Recommended Songs for Blank Search State (Catalogue only)
            if (effectiveAiRecs.isNotEmpty() && searchSource == SearchSource.YOUTUBE) {
                item(key = "search:ai_recommendations_section") {
                    val isCurrentRow = remember(effectiveAiRecs, currentSong) {
                        playingRowMatcher(effectiveAiRecs, currentSong)
                    }
                    Column(
                        modifier = Modifier.padding(top = CompactSpacing.GutterLg),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CompactSpacing.PageMargin),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (aiEnabled) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = AccentRed,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = stringResource(
                                    if (aiEnabled) R.string.compact_search_ai_recommended
                                    else R.string.compact_home_recommendations,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_ai_recommendations_list"),
                        ) {
                            effectiveAiRecs.forEachIndexed { index, song ->
                                val active = isCurrentRow(song)
                                CompactTrackRow(
                                    song = song,
                                    isCurrent = active,
                                    isPlaying = active && isPlaying,
                                    onClick = { onSongClick(effectiveAiRecs, index) },
                                    onMoreClick = { onSongLongPress(song) },
                                )
                                if (index < effectiveAiRecs.lastIndex) {
                                    CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                }
                            }
                        }
                    }
                }
            }

            // Browse Categories 2-Column 16:10 Grid (Catalogue only)
            if (searchSource == SearchSource.YOUTUBE) item(key = "search:categories_section") {
                Column(
                    modifier = Modifier.padding(top = CompactSpacing.GutterLg),
                    verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                ) {
                    CompactSectionHeader(title = stringResource(R.string.compact_search_browse_categories))
                    if (browseCategories.size >= 4) {
                        MoodGenreTwoColumnGrid(
                            items = browseCategories,
                            onCategoryClick = onCategoryClick,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CompactSpacing.PageMargin),
                            verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                        ) {
                            FallbackBrowseCategories.chunked(2).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                ) {
                                    row.forEach { spec ->
                                        val label = stringResource(spec.labelRes)
                                        CompactCategoryTile(
                                            title = label,
                                            artworkUrl = null,
                                            fallbackColors = spec.colors,
                                            onClick = { onSuggestionClick(label) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Active query state by selected SearchSource
            when (searchSource) {
                SearchSource.LIBRARY -> {
                    val sectioned = localSectioned
                    val displaySongs = sectioned?.songs?.ifEmpty { libraryResults } ?: libraryResults
                    if (libraryLoading && displaySongs.isEmpty()) {
                        item(key = "search:lib_loading") {
                            CompactSkeletonRow()
                        }
                    } else if (displaySongs.isEmpty() && (sectioned == null || sectioned.isEmpty)) {
                        item(key = "search:lib_empty") {
                            CompactEmptyCard(
                                title = stringResource(R.string.compact_search_no_results, query),
                            )
                        }
                    } else {
                        if (sectioned != null && sectioned.suggestions.isNotEmpty()) {
                            item(key = "search:lib_suggestions") {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                                    modifier = Modifier.padding(bottom = CompactSpacing.GutterSm),
                                ) {
                                    items(sectioned.suggestions, key = { "lib_sug:$it" }) { suggestion ->
                                        Box(
                                            modifier = Modifier
                                                .clip(CompactShapes.Pill)
                                                .background(MaterialTheme.colorScheme.surface)
                                                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Pill)
                                                .clickable {
                                                    SearchHistory.recordLocalQuery(suggestion)
                                                    onQueryChange(suggestion)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 7.dp),
                                        ) {
                                            Text(
                                                text = suggestion,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (sectioned != null && sectioned.artists.isNotEmpty()) {
                            item(key = "search:lib_artists_hdr") {
                                CompactSectionHeader(
                                    title = stringResource(R.string.compact_search_local_artists),
                                    modifier = Modifier.padding(top = CompactSpacing.GutterXs, bottom = CompactSpacing.GutterXs),
                                )
                            }
                            itemsIndexed(
                                items = sectioned.artists,
                                key = { index, grp -> "search:lib_art:${grp.browseId}:$index" },
                            ) { index, grp ->
                                Column {
                                    CompactBrowseResultRow(
                                        item = BrowseItem(
                                            browseId = grp.browseId,
                                            title = grp.title,
                                            subtitle = stringResource(R.string.compact_entity_artist),
                                            thumbnailUrl = grp.thumbnailUrl,
                                            type = BrowseType.ARTIST,
                                        ),
                                        onClick = {
                                            SearchHistory.recordLocalQuery(grp.title)
                                            onQueryChange(grp.title)
                                        },
                                        onLongPress = {},
                                    )
                                    if (index < sectioned.artists.lastIndex) {
                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                    }
                                }
                            }
                        }
                        if (sectioned != null && sectioned.albums.isNotEmpty()) {
                            item(key = "search:lib_albums_hdr") {
                                CompactSectionHeader(
                                    title = stringResource(R.string.compact_search_local_albums),
                                    modifier = Modifier.padding(top = CompactSpacing.GutterMd, bottom = CompactSpacing.GutterXs),
                                )
                            }
                            itemsIndexed(
                                items = sectioned.albums,
                                key = { index, grp -> "search:lib_alb:${grp.browseId}:$index" },
                            ) { index, grp ->
                                Column {
                                    CompactBrowseResultRow(
                                        item = BrowseItem(
                                            browseId = grp.browseId,
                                            title = grp.title,
                                            subtitle = listOfNotNull(
                                                stringResource(R.string.compact_entity_album),
                                                grp.subtitle.takeIf(String::isNotBlank),
                                            ).joinToString(" · "),
                                            thumbnailUrl = grp.thumbnailUrl,
                                            type = BrowseType.ALBUM,
                                        ),
                                        onClick = {
                                            SearchHistory.recordLocalQuery(grp.title)
                                            onQueryChange(grp.title)
                                        },
                                        onLongPress = {},
                                    )
                                    if (index < sectioned.albums.lastIndex) {
                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                    }
                                }
                            }
                        }
                        if (displaySongs.isNotEmpty()) {
                            item(key = "search:lib_songs_hdr") {
                                CompactSectionHeader(
                                    title = stringResource(R.string.compact_search_local_songs),
                                    modifier = Modifier.padding(top = CompactSpacing.GutterMd, bottom = CompactSpacing.GutterXs),
                                )
                            }
                            val isCurrentRow = playingRowMatcher(displaySongs, currentSong)
                            itemsIndexed(
                                items = displaySongs,
                                key = { index, song -> "search:lib:${song.videoId}:$index" },
                            ) { index, song ->
                                val isCurrent = isCurrentRow(song)
                                Column {
                                    CompactTrackRow(
                                        song = song,
                                        isCurrent = isCurrent,
                                        isPlaying = isCurrent && isPlaying,
                                        onClick = {
                                            SearchHistory.recordLocalQuery(query)
                                            onLibrarySongClick(displaySongs, index)
                                        },
                                        onMoreClick = { onSongLongPress(song) },
                                    )
                                    if (index < displaySongs.lastIndex) {
                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                    }
                                }
                            }
                        }
                    }
                }

                SearchSource.ADDONS -> {
                    when (addonResults) {
                        null -> {
                            item(key = "search:addons_hint") {
                                CompactEmptyCard(
                                    title = stringResource(R.string.search_source_addons),
                                    actionLabel = stringResource(R.string.search),
                                    onAction = onSubmit,
                                )
                            }
                        }
                        is UiState.Loading -> {
                            item(key = "search:addons_loading") {
                                CompactSkeletonRow(cardWidth = 144.dp, count = 3)
                            }
                        }
                        is UiState.Error -> {
                            item(key = "search:addons_error") {
                                CompactEmptyCard(
                                    title = addonResults.message,
                                    actionLabel = stringResource(R.string.try_again),
                                    onAction = onSubmit,
                                )
                            }
                        }
                        is UiState.Success -> {
                            val songs = addonResults.data
                            if (songs.isEmpty()) {
                                item(key = "search:addons_empty") {
                                    CompactEmptyCard(
                                        title = stringResource(R.string.compact_search_no_results, query),
                                    )
                                }
                            } else {
                                val isCurrentRow = playingRowMatcher(songs, currentSong)
                                itemsIndexed(
                                    items = songs,
                                    key = { index, song -> "search:addon:${song.videoId}:$index" },
                                ) { index, song ->
                                    val isCurrent = isCurrentRow(song)
                                    Column {
                                        CompactTrackRow(
                                            song = song,
                                            isCurrent = isCurrent,
                                            isPlaying = isCurrent && isPlaying,
                                            onClick = {
                                                if (isBlocked(song)) onBlockedSongClick(song)
                                                else onLibrarySongClick(songs, index)
                                            },
                                            onMoreClick = { onSongLongPress(song) },
                                        )
                                        if (index < songs.lastIndex) {
                                            CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SearchSource.YOUTUBE -> {
                    if (results == null) {
                        // Keep text query suggestions pinned at the top while typing (Apple Music UX)
                        if (refinedSuggestions.isNotEmpty()) {
                            item(key = "search:suggestions_header") {
                                CompactSectionHeader(
                                    title = stringResource(R.string.compact_search_suggestions),
                                    modifier = Modifier.padding(top = CompactSpacing.GutterXs, bottom = CompactSpacing.GutterXs),
                                )
                            }
                            itemsIndexed(
                                items = refinedSuggestions,
                                key = { index, suggestion -> "search:sug:$index:$suggestion" },
                            ) { index, suggestion ->
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clickable {
                                                keyboard?.hide()
                                                onSuggestionClick(suggestion)
                                            }
                                            .padding(horizontal = CompactSpacing.PageMargin, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = suggestion,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (index < refinedSuggestions.lastIndex) {
                                        CompactHairlineDivider(startInset = 50.dp)
                                    }
                                }
                            }
                        }

                        // Compact quick matches appear smoothly below suggestions without displacing them
                        if (typeaheadResults.isNotEmpty()) {
                            val quickMatches = typeaheadResults.take(4)
                            val typeaheadSongs = quickMatches.mapNotNull {
                                when (it) {
                                    is SearchResult.TopTrack -> it.song
                                    is SearchResult.Track -> it.song
                                    is SearchResult.Browse -> null
                                }
                            }
                            val isCurrentRow = playingRowMatcher(typeaheadSongs, currentSong)
                            item(key = "search:quick_results_header") {
                                CompactSectionHeader(
                                    title = stringResource(R.string.compact_search_quick_results),
                                    modifier = Modifier.padding(top = CompactSpacing.GutterMd, bottom = CompactSpacing.GutterXs),
                                )
                            }
                            itemsIndexed(
                                items = quickMatches,
                                key = { index, res -> "search:ta:$index:${res.hashCode()}" },
                            ) { index, res ->
                                Column {
                                    when (res) {
                                        is SearchResult.TopTrack -> {
                                            val songIdx = typeaheadSongs.indexOfFirst { it.videoId == res.song.videoId }
                                            val isCurrent = isCurrentRow(res.song)
                                            CompactTrackRow(
                                                song = res.song,
                                                isCurrent = isCurrent,
                                                isPlaying = isCurrent && isPlaying,
                                                onClick = { onSongClick(typeaheadSongs, songIdx.coerceAtLeast(0)) },
                                                onMoreClick = { onTypeaheadLongPress(res.song) },
                                            )
                                        }
                                        is SearchResult.Track -> {
                                            val songIdx = typeaheadSongs.indexOfFirst { it.videoId == res.song.videoId }
                                            val isCurrent = isCurrentRow(res.song)
                                            CompactTrackRow(
                                                song = res.song,
                                                isCurrent = isCurrent,
                                                isPlaying = isCurrent && isPlaying,
                                                onClick = { onSongClick(typeaheadSongs, songIdx.coerceAtLeast(0)) },
                                                onMoreClick = { onTypeaheadLongPress(res.song) },
                                            )
                                        }
                                        is SearchResult.Browse -> {
                                            CompactBrowseResultRow(
                                                item = res.item,
                                                onClick = { onBrowseClick(res.item) },
                                                onLongPress = { onBrowseLongPress(res.item) },
                                            )
                                        }
                                    }
                                    if (index < quickMatches.lastIndex) {
                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                    }
                                }
                            }
                        }
                    } else {
                        // Filter pills for YouTube results
                        item(key = "search:filter_pills") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                                modifier = Modifier
                                    .padding(bottom = CompactSpacing.GutterMd)
                                    .testTag("search_filter_chips"),
                            ) {
                                items(SearchFilter.entries, key = { it.name }) { option ->
                                    val selected = option == filter
                                    val label = when (option) {
                                        SearchFilter.ALL -> stringResource(R.string.compact_search_filter_all)
                                        SearchFilter.SONGS -> stringResource(R.string.compact_search_filter_songs)
                                        SearchFilter.VIDEOS -> stringResource(R.string.compact_search_filter_videos)
                                        SearchFilter.ALBUMS -> stringResource(R.string.compact_search_filter_albums)
                                        SearchFilter.ARTISTS -> stringResource(R.string.compact_search_filter_artists)
                                        SearchFilter.PLAYLISTS -> stringResource(R.string.compact_search_filter_playlists)
                                    }
                                    val chipReduced = rememberReducedMotion()
                                    val chipBg by animateColorAsState(
                                        targetValue = if (selected) AccentRed else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                        animationSpec = compactTweenOrSnap(180, chipReduced),
                                        label = "searchFilterBg",
                                    )
                                    val chipFg by animateColorAsState(
                                        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                        animationSpec = compactTweenOrSnap(180, chipReduced),
                                        label = "searchFilterFg",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .pressScale()
                                            .clip(CompactShapes.Pill)
                                            .background(chipBg)
                                            .then(
                                                if (!selected) {
                                                    Modifier.liquidGlassRim(CompactShapes.Pill)
                                                } else {
                                                    Modifier
                                                },
                                            )
                                            .clickable { onFilterChange(option) }
                                            .heightIn(min = 36.dp)
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = chipFg,
                                        )
                                    }
                                }
                            }
                        }

                        when (results) {
                            is UiState.Loading -> {
                                item(key = "search:results_loading") {
                                    CompactSkeletonRow(cardWidth = 144.dp, count = 3)
                                }
                            }
                            is UiState.Error -> {
                                item(key = "search:results_error") {
                                    CompactEmptyCard(
                                        title = results.message,
                                        actionLabel = stringResource(R.string.try_again),
                                        onAction = onSubmit,
                                    )
                                }
                            }
                            is UiState.Success -> {
                                val rows = results.data
                                if (rows.isEmpty()) {
                                    item(key = "search:results_empty") {
                                        CompactEmptyCard(
                                            title = stringResource(R.string.compact_search_no_results, query),
                                        )
                                    }
                                } else {
                                    val trackList = rows.mapNotNull {
                                        when (it) {
                                            is SearchResult.TopTrack -> it.song
                                            is SearchResult.Track -> it.song
                                            is SearchResult.Browse -> null
                                        }
                                    }
                                    val isCurrentRow = playingRowMatcher(trackList, currentSong)
                                    if (filter == SearchFilter.ALL) {
                                        val topTrack = rows.filterIsInstance<SearchResult.TopTrack>().firstOrNull()
                                        val songsSection = rows.filterIsInstance<SearchResult.Track>()
                                        val artistsSection = rows.filterIsInstance<SearchResult.Browse>().filter { it.item.type == BrowseType.ARTIST }
                                        val albumsSection = rows.filterIsInstance<SearchResult.Browse>().filter { it.item.type == BrowseType.ALBUM }
                                        val playlistsSection = rows.filterIsInstance<SearchResult.Browse>().filter { it.item.type == BrowseType.PLAYLIST || it.item.type == BrowseType.OTHER }

                                        if (topTrack != null) {
                                            item(key = "search:all:top:${topTrack.song.videoId}") {
                                                CompactTopResultCard(
                                                    song = topTrack.song,
                                                    onPlay = { onTopResultPlay(topTrack.song) },
                                                    onAddToPlaylist = { onTopResultPlaylist(topTrack.song) },
                                                    onLongPress = { onSongLongPress(topTrack.song) },
                                                )
                                            }
                                        }
                                        if (artistsSection.isNotEmpty() && rows.firstOrNull() is SearchResult.Browse && (rows.first() as SearchResult.Browse).item.type == BrowseType.ARTIST) {
                                            item(key = "search:all:artists_hdr_top") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_artists),
                                                    modifier = Modifier.padding(top = CompactSpacing.GutterSm, bottom = CompactSpacing.GutterXs),
                                                )
                                            }
                                            itemsIndexed(
                                                items = artistsSection,
                                                key = { idx, r -> "search:all:art_top:${r.item.browseId}:$idx" },
                                            ) { idx, res ->
                                                Column {
                                                    CompactBrowseResultRow(
                                                        item = res.item,
                                                        onClick = { onBrowseClick(res.item) },
                                                        onLongPress = { onBrowseLongPress(res.item) },
                                                    )
                                                    if (idx < artistsSection.lastIndex) {
                                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                    }
                                                }
                                            }
                                        }
                                        if (songsSection.isNotEmpty()) {
                                            item(key = "search:all:songs_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_songs),
                                                    modifier = Modifier.padding(top = CompactSpacing.GutterSm, bottom = CompactSpacing.GutterXs),
                                                )
                                            }
                                            itemsIndexed(
                                                items = songsSection,
                                                key = { idx, r -> "search:all:song:${r.song.videoId}:$idx" },
                                            ) { idx, res ->
                                                val songIdx = trackList.indexOfFirst { it.videoId == res.song.videoId }
                                                val isCurrent = isCurrentRow(res.song)
                                                Column {
                                                    CompactTrackRow(
                                                        song = res.song,
                                                        isCurrent = isCurrent,
                                                        isPlaying = isCurrent && isPlaying,
                                                        onClick = { onSongClick(trackList, songIdx.coerceAtLeast(0)) },
                                                        onMoreClick = { onSongLongPress(res.song) },
                                                    )
                                                    if (idx < songsSection.lastIndex) {
                                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                    }
                                                }
                                            }
                                        }
                                        if (artistsSection.isNotEmpty() && !(rows.firstOrNull() is SearchResult.Browse && (rows.first() as SearchResult.Browse).item.type == BrowseType.ARTIST)) {
                                            item(key = "search:all:artists_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_artists),
                                                    modifier = Modifier.padding(top = CompactSpacing.GutterMd, bottom = CompactSpacing.GutterXs),
                                                )
                                            }
                                            itemsIndexed(
                                                items = artistsSection,
                                                key = { idx, r -> "search:all:art:${r.item.browseId}:$idx" },
                                            ) { idx, res ->
                                                Column {
                                                    CompactBrowseResultRow(
                                                        item = res.item,
                                                        onClick = { onBrowseClick(res.item) },
                                                        onLongPress = { onBrowseLongPress(res.item) },
                                                    )
                                                    if (idx < artistsSection.lastIndex) {
                                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                    }
                                                }
                                            }
                                        }
                                        if (albumsSection.isNotEmpty()) {
                                            item(key = "search:all:albums_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_albums),
                                                    modifier = Modifier.padding(top = CompactSpacing.GutterMd, bottom = CompactSpacing.GutterXs),
                                                )
                                            }
                                            itemsIndexed(
                                                items = albumsSection,
                                                key = { idx, r -> "search:all:alb:${r.item.browseId}:$idx" },
                                            ) { idx, res ->
                                                Column {
                                                    CompactBrowseResultRow(
                                                        item = res.item,
                                                        onClick = { onBrowseClick(res.item) },
                                                        onLongPress = { onBrowseLongPress(res.item) },
                                                    )
                                                    if (idx < albumsSection.lastIndex) {
                                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                    }
                                                }
                                            }
                                        }
                                        if (playlistsSection.isNotEmpty()) {
                                            item(key = "search:all:playlists_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_playlists),
                                                    modifier = Modifier.padding(top = CompactSpacing.GutterMd, bottom = CompactSpacing.GutterXs),
                                                )
                                            }
                                            itemsIndexed(
                                                items = playlistsSection,
                                                key = { idx, r -> "search:all:pl:${r.item.browseId}:$idx" },
                                            ) { idx, res ->
                                                Column {
                                                    CompactBrowseResultRow(
                                                        item = res.item,
                                                        onClick = { onBrowseClick(res.item) },
                                                        onLongPress = { onBrowseLongPress(res.item) },
                                                    )
                                                    if (idx < playlistsSection.lastIndex) {
                                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        itemsIndexed(
                                            items = rows,
                                            key = { index, res -> "search:res:$index:${res.hashCode()}" },
                                        ) { index, res ->
                                            when (res) {
                                                is SearchResult.TopTrack -> {
                                                    CompactTopResultCard(
                                                        song = res.song,
                                                        onPlay = { onTopResultPlay(res.song) },
                                                        onAddToPlaylist = { onTopResultPlaylist(res.song) },
                                                        onLongPress = { onSongLongPress(res.song) },
                                                    )
                                                }
                                                is SearchResult.Track -> {
                                                    val songIdx = trackList.indexOfFirst { it.videoId == res.song.videoId }
                                                    val isCurrent = isCurrentRow(res.song)
                                                    Column {
                                                        CompactTrackRow(
                                                            song = res.song,
                                                            isCurrent = isCurrent,
                                                            isPlaying = isCurrent && isPlaying,
                                                            onClick = { onSongClick(trackList, songIdx.coerceAtLeast(0)) },
                                                            onMoreClick = { onSongLongPress(res.song) },
                                                        )
                                                        if (index < rows.lastIndex) {
                                                            CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                        }
                                                    }
                                                }
                                                is SearchResult.Browse -> {
                                                    Column {
                                                        CompactBrowseResultRow(
                                                            item = res.item,
                                                            onClick = { onBrowseClick(res.item) },
                                                            onLongPress = { onBrowseLongPress(res.item) },
                                                        )
                                                        if (index < rows.lastIndex) {
                                                            CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (loadingMore) {
                                        item(key = "search:loading_more") {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = CompactSpacing.GutterMd),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator(
                                                    color = AccentRed,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(22.dp),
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
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactTopResultCard(
    song: Song,
    onPlay: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = CompactSpacing.PageMargin,
                end = CompactSpacing.PageMargin,
                bottom = CompactSpacing.GutterSm,
            )
            .clip(CompactShapes.ExtraLarge)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        AccentRed.copy(alpha = 0.18f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.76f),
                    ),
                ),
            )
            .liquidGlassRim(CompactShapes.ExtraLarge)
            .pressScale(pressedScale = 0.985f)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onLongPress,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
    ) {
        Text(
            text = stringResource(R.string.compact_search_top_result).uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = AccentRed,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.TrackTextGap),
        ) {
            CompactArtworkBox(
                artworkUrl = song.thumbnailUrl,
                contentDescription = song.title,
                shape = CompactShapes.TrackArt,
                artPx = CARD_ART_PX,
                modifier = Modifier.size(64.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song.artist.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onAddToPlaylist,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlaylistAdd,
                    contentDescription = stringResource(R.string.add_to_playlist),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .pressScale()
                    .clip(CircleShape)
                    .background(AccentRed)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.play),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactBrowseResultRow(
    item: BrowseItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isArtist = item.type == BrowseType.ARTIST
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .pressScale(pressedScale = 0.985f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongPress,
            )
            .padding(horizontal = CompactSpacing.PageMargin, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.TrackTextGap),
    ) {
        CompactArtworkBox(
            artworkUrl = item.thumbnailUrl,
            contentDescription = item.title,
            shape = if (isArtist) CircleShape else CompactShapes.TrackArt,
            fallbackIcon = when (item.type) {
                BrowseType.ARTIST -> Icons.Rounded.Mic
                BrowseType.ALBUM -> Icons.Rounded.Album
                BrowseType.PLAYLIST -> Icons.Rounded.QueueMusic
                BrowseType.OTHER -> Icons.Rounded.MusicNote
            },
            artPx = CARD_ART_PX,
            modifier = Modifier.size(CompactSpacing.TrackArtSize),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val entityLabel = when (item.type) {
                BrowseType.ARTIST -> stringResource(R.string.compact_entity_artist)
                BrowseType.ALBUM -> stringResource(R.string.compact_entity_album)
                BrowseType.PLAYLIST -> stringResource(R.string.compact_entity_playlist)
                BrowseType.OTHER -> stringResource(R.string.compact_entity_track)
            }
            val displaySubtitle = when {
                item.subtitle.isBlank() -> entityLabel
                item.subtitle.startsWith(entityLabel, ignoreCase = true) -> item.subtitle
                else -> "$entityLabel · ${item.subtitle}"
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = displaySubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
