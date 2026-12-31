// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.LocalSearchEngine
import com.music.aurelis.data.LocalSearchSectionedResults
import com.music.aurelis.data.settings.SearchHistory
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator
import com.music.aurelis.data.model.BrowseItem
import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.MoodGenre
import com.music.aurelis.data.model.MoodGenreSection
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
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactRowSkeletonList
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactTrackRow
import com.music.aurelis.ui.components.EditorialFilterChip
import com.music.aurelis.ui.components.EditorialSearchField
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.core.animateDpAsState
import com.music.aurelis.ui.components.editorialAdaptiveColumns
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberArtworkRequest
import com.music.aurelis.ui.components.rememberIsDeviceOnline
import com.music.aurelis.ui.components.thumbnailBorder
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.rememberArtworkPalette
import androidx.compose.ui.draw.rotate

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
    searchTabTap: Int,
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
    sectioned: LocalSearchSectionedResults?,
    libraryLoading: Boolean = false,
    libraryError: String? = null,
    retryLibrary: () -> Unit = {},
    artistSample: List<Song> = emptyList(),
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
        val candidates = if (aiEnabled) {
            aiRecommendedSongs.ifEmpty { publishedAiRecs }
        } else {
            // Deterministic standard algorithm: surface catalog/library picks without AI
            aiRecommendedSongs.ifEmpty { libraryResults.asSequence().distinctBy { it.videoId }.take(6).toList() }
        }
        candidates.asSequence().filter { it.title.isNotBlank() }
            .distinctBy { it.localUri ?: it.videoId }.take(12).toList()
    }
    val localAiRecs = remember(aiEnabled, effectiveAiRecs, libraryResults) {
        if (aiEnabled) {
            val strict = LocalSearchEngine.strictlyLocalSuggestions(effectiveAiRecs, libraryResults)
            if (strict.size >= 5) {
                strict
            } else {
                val seen = strict.mapTo(HashSet()) { it.videoId }
                strict + libraryResults.asSequence().filter { seen.add(it.videoId) }.take(6 - strict.size).toList()
            }
        } else {
            libraryResults.asSequence().distinctBy { it.videoId }.take(6).toList()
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

    val focusManager = LocalFocusManager.current
    fun dismissInput() {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    // Runs on entry, including a return from a detail page, and on each tab tap.
    LaunchedEffect(searchTabTap) { dismissInput() }

    var handledReset by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(scrollResetTrigger) {
        if (scrollResetTrigger != handledReset) {
            handledReset = scrollResetTrigger
            listState.scrollToItem(0)
        }
    }

    val shouldLoadMore by remember(listState, loadingMore, results, searchSource, query) {
        derivedStateOf {
            if (query.isBlank() || loadingMore || searchSource != SearchSource.YOUTUBE || results !is UiState.Success) {
                false
            } else {
                val total = listState.layoutInfo.totalItemsCount
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                total > 5 && lastVisible >= total - 4
            }
        }
    }
    var lastPage by remember(query, searchSource, filter) { mutableStateOf(-1) }
    LaunchedEffect(shouldLoadMore, results) {
        val count = (results as? UiState.Success)?.data?.size ?: 0
        if (!shouldLoadMore && !loadingMore) lastPage = -1
        if (shouldLoadMore && count > 0 && count != lastPage) {
            lastPage = count
            onLoadMore()
        }
    }

    val browseCategories = remember(exploreSections) {
        exploreSections.flatMap { it.items }.distinctBy { it.browseId to it.params }.take(12)
    }

    val sourceOptions = remember { listOf(SearchSource.YOUTUBE, SearchSource.LIBRARY) }
    LaunchedEffect(searchSource) {
        if (searchSource == SearchSource.ADDONS) onSearchSourceChange(SearchSource.YOUTUBE)
    }
    val searchPlaceholder = when (searchSource) {
        SearchSource.YOUTUBE -> stringResource(R.string.compact_search_catalogue_hint)
        SearchSource.LIBRARY -> stringResource(R.string.compact_search_library_hint)
        SearchSource.ADDONS -> stringResource(R.string.compact_search_addons_hint)
    }
    var expandedHistory by rememberSaveable(searchSource) { mutableStateOf(false) }
    val quickArtists = remember(query.isBlank(), aiEnabled, intelligenceSnapshot, artistSample, libraryResults, searchSource, effectiveAiRecs) {
        val local = searchSource == SearchSource.LIBRARY
        val sample = if (local) libraryResults else artistSample
        val available = if (query.isBlank()) {
            sample.take(120).map { it.artist } + if (local) emptyList() else effectiveAiRecs.map { it.artist }
        } else emptyList()
        val plays = if (aiEnabled && query.isBlank()) {
            intelligenceSnapshot.tracks.values.map { it.artist to it.plays }
        } else emptyList()
        selectQuickArtists(available, plays, local)
    }

    val displaySongs = sectioned?.songs ?: libraryResults
    com.music.aurelis.ui.components.CrimsonList(
        artwork = if (searchSource == SearchSource.LIBRARY) localAiRecs.firstOrNull()?.thumbnailUrl else effectiveAiRecs.firstOrNull()?.thumbnailUrl,
        state = listState,
        contentPadding = contentPadding,
        modifier = modifier
            .fillMaxSize()
            .testTag("compact_search_list"),
        header = {
            CompactPageHeader(title = stringResource(R.string.search))
        },
    ) {
        item(key = "search:header_block") {
            Column(
                modifier = Modifier.padding(bottom = CompactSpacing.GutterSm),
                verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
            ) {
                // Neutral rounded search field using shared EditorialTokens
                EditorialSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    placeholder = searchPlaceholder,
                    onSubmit = {
                        dismissInput()
                        if (searchSource == SearchSource.LIBRARY && query.isNotBlank()) {
                            SearchHistory.recordLocalQuery(query)
                        }
                        onSubmit()
                    },
                    clearContentDescription = stringResource(R.string.clear_search),
                    inputTestTag = "compact_search_input",
                    clearTestTag = "compact_search_clear_button",
                    modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
                )

                // Clean editorial segmented source selector
                val segmentedOptions = sourceOptions.map { source ->
                    val label = when (source) {
                        SearchSource.YOUTUBE -> stringResource(R.string.compact_search_catalogue)
                        SearchSource.LIBRARY -> stringResource(R.string.compact_search_your_library)
                        SearchSource.ADDONS -> stringResource(R.string.compact_search_addons)
                    }
                    source to label
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = CompactSpacing.PageMargin)
                        .selectableGroup()
                        .testTag("compact_search_source_segmented"),
                ) {
                    segmentedOptions.forEach { (source, label) ->
                        val active = searchSource == source
                        val underline by animateDpAsState(if (active) 40.dp else 0.dp, label = "scope")
                        Column(
                            modifier = Modifier.weight(if (source == SearchSource.ADDONS) 1.2f else 1f)
                                .clip(CompactShapes.Medium)
                                .selectable(selected = active, role = Role.Tab) {
                                    dismissInput()
                                    onSearchSourceChange(source)
                                }
                                .testTag("search_source_${source.name.lowercase()}").heightIn(min = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(label, style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center)
                            Spacer(Modifier.height(6.dp))
                            Spacer(Modifier.width(underline).height(3.dp).background(AccentRed, CircleShape))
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

        if (searchSource == SearchSource.ADDONS && !hasActiveAddons) {
            item(key = "search:addons_disabled") {
                CompactEmptyCard(
                    title = stringResource(R.string.compact_search_addons),
                    subtitle = stringResource(R.string.search_addons_none),
                    icon = Icons.Rounded.Search,
                )
            }
            if (query.isNotBlank()) return@CrimsonList
        }

        // Blank query state: Recent Searches + Recommendations + Browse Categories Grid
        if (query.isBlank()) {
            if (searchSource == SearchSource.ADDONS) {
                if (addonHistory.isNotEmpty()) {
                    val visible = if (expandedHistory) addonHistory else addonHistory.take(3)
                    item(key = "search:addon_history_header") {
                        CompactSectionHeader(
                            title = stringResource(R.string.recent_searches),
                            actionLabel = stringResource(R.string.clear),
                            onActionClick = onAddonHistoryClear,
                            modifier = Modifier.padding(top = CompactSpacing.GutterSm, bottom = CompactSpacing.GutterXs),
                        )
                    }
                    itemsIndexed(
                        items = visible,
                        key = { index, term -> "search:addon_hist:$index:$term" },
                    ) { index, term ->
                        SearchRecentRow(
                            title = term,
                            onClick = {
                                dismissInput()
                                onAddonHistoryClick(term)
                            },
                            onRemove = { onAddonHistoryRemove(term) },
                            removeContentDescription = stringResource(R.string.recent_search_remove, term),
                            showDivider = index < visible.lastIndex,
                        )
                    }
                    if (addonHistory.size > 3) {
                        item(key = "search:addon_history_toggle") {
                            HistoryToggle(expandedHistory) { expandedHistory = !expandedHistory }
                        }
                    }
                } else if (hasActiveAddons) {
                    item(key = "search:addons_ready") {
                        CompactEmptyCard(title = stringResource(R.string.compact_search_addons_hint))
                    }
                }
            } else if (searchSource == SearchSource.LIBRARY) {
                if (localHistory.isNotEmpty()) {
                    val visibleLocalHistory = if (expandedHistory) localHistory else localHistory.take(3)
                    item(key = "search:local_history_header") {
                        CompactSectionHeader(
                            title = stringResource(R.string.compact_search_local_recent),
                            actionLabel = stringResource(R.string.clear),
                            onActionClick = { SearchHistory.clearLocalQueries() },
                            modifier = Modifier.padding(top = CompactSpacing.GutterSm, bottom = CompactSpacing.GutterXs),
                        )
                    }
                    item(key = "search:local_history_row") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_local_history_row"),
                        ) {
                            visibleLocalHistory.forEachIndexed { index, term ->
                                SearchRecentRow(
                                    title = term,
                                    onClick = { onQueryChange(term) },
                                    onRemove = { SearchHistory.removeLocalQuery(term) },
                                    removeContentDescription = stringResource(R.string.recent_search_remove, term),
                                    showDivider = index < visibleLocalHistory.lastIndex,
                                )
                            }
                        }
                        if (localHistory.size > 3) {
                            HistoryToggle(expandedHistory) { expandedHistory = !expandedHistory }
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
                            CompactSectionHeader(
                                title = stringResource(
                                    if (aiEnabled) R.string.compact_search_local_ai_picks
                                    else R.string.auto_quick_picks,
                                ),
                                showChevron = true,
                                onActionClick = { onLibrarySongClick(localAiRecs, 0) },
                            )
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
            } else if (history.isNotEmpty()) {
                val visibleHistory = if (expandedHistory) history else history.take(3)
                item(key = "search:history_compact_strip") {
                    Column(
                        modifier = Modifier.padding(top = CompactSpacing.GutterSm),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterXs),
                    ) {
                        CompactSectionHeader(
                            title = stringResource(R.string.recent_searches),
                            actionLabel = stringResource(R.string.clear),
                            onActionClick = onHistoryClear,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_compact_history_row"),
                        ) {
                            visibleHistory.forEachIndexed { index, entity ->
                                SearchRecentRow(
                                    title = entity.title,
                                    subtitle = entity.subtitle.takeIf { it.isNotBlank() && !entity.id.startsWith("q:") },
                                    artwork = entity.artworkUrl,
                                    roundArtwork = entity.entityType == com.music.aurelis.data.model.EntityType.ARTIST,
                                    onClick = {
                                        dismissInput()
                                        onHistoryClick(entity)
                                    },
                                    onLongClick = { onHistoryRemove(entity) },
                                    onRemove = { onHistoryRemove(entity) },
                                    removeContentDescription = stringResource(R.string.recent_search_remove, entity.title),
                                    showDivider = index < visibleHistory.lastIndex,
                                )
                            }
                        }
                        if (history.size > 3) {
                            HistoryToggle(expandedHistory) { expandedHistory = !expandedHistory }
                        }
                    }
                }
            }

            if (searchSource != SearchSource.ADDONS) {
                // Browse Categories Responsive Visual Grid (Catalogue only)
                if (searchSource == SearchSource.YOUTUBE) item(key = "search:categories_section") {
                    Column(
                        modifier = Modifier.padding(top = CompactSpacing.GutterLg),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                    ) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                        ) {
                            items(genreShortcuts) { id ->
                                val genre = stringResource(id)
                                EditorialFilterChip(genre, selected = false, onClick = {
                                    dismissInput()
                                    val category = exploreSections.asSequence().flatMap { it.items.asSequence() }
                                        .firstOrNull { it.title.equals(genre, ignoreCase = true) }
                                    if (category != null) onCategoryClick(category) else onSuggestionClick(genre)
                                })
                            }
                        }
                        CompactSectionHeader(title = stringResource(R.string.compact_search_browse_categories))
                        if (browseCategories.isNotEmpty()) {
                            SearchBrowseCategoriesGrid(
                                items = browseCategories,
                                onCategoryClick = onCategoryClick,
                            )
                        } else {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = CompactSpacing.PageMargin),
                            ) {
                                val columns = searchCategoryColumns(maxWidth)
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                ) {
                                    FallbackBrowseCategories.chunked(columns).forEach { row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                        ) {
                                            row.forEach { spec ->
                                                val label = stringResource(spec.labelRes)
                                                SearchCategoryTile(
                                                    title = label,
                                                    illustration = FallbackBrowseCategories.indexOf(spec),
                                                    artworkUrl = null,
                                                    fallbackColors = spec.colors,
                                                    onClick = { onSuggestionClick(label) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (quickArtists.names.isNotEmpty()) {
                    item(key = "search:quick_artists") {
                        QuickArtistRow(quickArtists, if (searchSource == SearchSource.YOUTUBE) history else emptyList()) { artist ->
                            if (searchSource == SearchSource.LIBRARY) {
                                SearchHistory.recordLocalQuery(artist)
                                onQueryChange(artist)
                            } else onSuggestionClick(artist)
                        }
                    }
                }
                item(key = "search:local_moods") {
                    Column(
                        modifier = Modifier.padding(top = CompactSpacing.GutterLg),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        CompactSectionHeader(title = stringResource(if (searchSource == SearchSource.LIBRARY) R.string.compact_search_local_moods else R.string.compact_explore_filter_moods))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                        ) {
                            items(LocalSearchEngine.QUICK_LOCAL_MOODS, key = { "local_mood:$it" }) { mood ->
                                Box(Modifier.width(128.dp).heightIn(min = 68.dp).clip(CompactShapes.Medium)
                                    .background(Brush.linearGradient(SearchCategoryFallbackGradients[
                                        (mood.hashCode() and Int.MAX_VALUE) % SearchCategoryFallbackGradients.size]))
                                    .clickable {
                                        if (searchSource == SearchSource.LIBRARY) {
                                            SearchHistory.recordLocalQuery(mood)
                                            onQueryChange(mood)
                                        } else onSuggestionClick(mood)
                                    } .padding(12.dp), contentAlignment = Alignment.CenterStart) {
                                        Text(mood, color = Color.White, fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                        CompactSectionHeader(
                            title = stringResource(
                                if (aiEnabled) R.string.compact_search_ai_recommended
                                else R.string.compact_home_recommendations,
                            ),
                            showChevron = true,
                            onActionClick = { onSongClick(effectiveAiRecs, 0) },
                        )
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
        } else {
            // Active query state by selected SearchSource
            when (searchSource) {
                SearchSource.LIBRARY -> {
                    if (libraryError != null) {
                        item(key = "search:local_error") {
                            CompactEmptyCard(
                                title = libraryError,
                                actionLabel = stringResource(R.string.try_again),
                                onAction = retryLibrary,
                            )
                        }
                    } else if (libraryLoading && displaySongs.isEmpty()) {
                        item(key = "search:lib_loading") {
                            CompactRowSkeletonList(count = 6)
                        }
                    } else if (displaySongs.isEmpty() && (sectioned == null || sectioned.isEmpty)) {
                        item(key = "search:lib_empty") {
                            CompactEmptyCard(
                                title = stringResource(R.string.compact_search_no_results, query),
                                icon = Icons.Rounded.Search,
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
                                        EditorialFilterChip(
                                            label = suggestion,
                                            selected = false,
                                            onClick = {
                                                SearchHistory.recordLocalQuery(suggestion)
                                                onQueryChange(suggestion)
                                            },
                                        )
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
                                    title = stringResource(R.string.compact_search_addons_hint),
                                    actionLabel = stringResource(R.string.search),
                                    onAction = {
                                        dismissInput()
                                        onSubmit()
                                    },
                                    icon = Icons.Rounded.Search,
                                )
                            }
                        }
                        is UiState.Loading -> {
                            item(key = "search:addons_loading") {
                                CompactRowSkeletonList(count = 6)
                            }
                        }
                        is UiState.Error -> {
                            item(key = "search:addons_error") {
                                CompactEmptyCard(
                                    title = addonResults.message,
                                    actionLabel = stringResource(R.string.try_again),
                                    onAction = onSubmit,
                                    icon = Icons.Rounded.CloudOff,
                                )
                            }
                        }
                        is UiState.Success -> {
                            val songs = addonResults.data
                            if (songs.isEmpty()) {
                                item(key = "search:addons_empty") {
                                    CompactEmptyCard(
                                        title = stringResource(R.string.compact_search_no_results, query),
                                        icon = Icons.Rounded.Search,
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
                    stickyHeader(key = "search:filter_pills") {
                        SearchFilters(filter) { option ->
                            dismissInput()
                            onFilterChange(option)
                        }
                    }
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
                                                dismissInput()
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
                                        if (suggestion != query) {
                                            IconButton(onClick = { onQueryChange(suggestion) }) {
                                                Icon(
                                                    Icons.Rounded.ChevronRight,
                                                    contentDescription = stringResource(R.string.recent_search_edit, suggestion),
                                                    tint = AccentRed,
                                                    modifier = Modifier.rotate(-135f),
                                                )
                                            }
                                        }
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
                        when (results) {
                            is UiState.Loading -> {
                                item(key = "search:results_loading") {
                                    CompactRowSkeletonList(count = 6)
                                }
                            }
                            is UiState.Error -> {
                                item(key = "search:results_error") {
                                    CompactEmptyCard(
                                        title = results.message,
                                        actionLabel = stringResource(R.string.try_again),
                                        onAction = onSubmit,
                                        icon = Icons.Rounded.CloudOff,
                                    )
                                }
                            }
                            is UiState.Success -> {
                                val rows = results.data
                                if (rows.isEmpty()) {
                                    item(key = "search:results_empty") {
                                        CompactEmptyCard(
                                            title = stringResource(R.string.compact_search_no_results, query),
                                            icon = Icons.Rounded.Search,
                                            )
                                            val alternatives = remember(query, history) {
                                                val terms = query.trim().split(' ').filter { it.length > 2 }
                                                val title = query.substringBefore(" - ").substringBefore(" de ").trim()
                                                (listOf(title) + history.map { it.title }.filter { name ->
                                                    terms.any { name.contains(it, ignoreCase = true) || it.contains(name, ignoreCase = true) }
                                                }).filter { it.isNotBlank() && !it.equals(query.trim(), true) }.distinct().take(3)
                                            }
                                            if (alternatives.isNotEmpty()) {
                                                Column(Modifier.padding(horizontal = CompactSpacing.PageMargin)) {
                                                    CompactSectionHeader(title = stringResource(R.string.compact_search_suggestions))
                                                    alternatives.forEach { term ->
                                                        androidx.compose.material3.TextButton(onClick = { onSuggestionClick(term) }) {
                                                            Text(term, color = AccentRed)
                                                        }
                                                    }
                                                }
                                            }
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
                                        val topTrack = rows.firstOrNull() as? SearchResult.TopTrack
                                        val topBrowse = if (topTrack == null) rows.firstOrNull() as? SearchResult.Browse else null
                                        val songsSection = rows.filterIsInstance<SearchResult.Track>()
                                        val browseRows = rows.filterIsInstance<SearchResult.Browse>().filterNot { it === topBrowse }
                                        val albumsSection = browseRows.filter { it.item.type == BrowseType.ALBUM }
                                        val artistsSection = browseRows.filter { it.item.type == BrowseType.ARTIST }
                                        val playlistsSection = browseRows.filter {
                                            it.item.type == BrowseType.PLAYLIST || it.item.type == BrowseType.OTHER
                                        }

                                        if (topTrack != null || topBrowse != null) {
                                            item(key = "search:all:top_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_top_result),
                                                    modifier = Modifier.padding(top = CompactSpacing.GutterXs, bottom = CompactSpacing.GutterXs),
                                                )
                                            }
                                        }
                                        if (topTrack != null) {
                                            item(key = "search:all:top:${topTrack.song.videoId}") {
                                                CompactTopResultCard(
                                                    song = topTrack.song,
                                                    onPlay = { onTopResultPlay(topTrack.song) },
                                                    onAddToPlaylist = { onTopResultPlaylist(topTrack.song) },
                                                    onLongPress = { onSongLongPress(topTrack.song) },
                                                )
                                            }
                                        } else if (topBrowse != null) {
                                            item(key = "search:all:top_browse:${topBrowse.item.browseId}") {
                                                CompactTopBrowseResultCard(
                                                    item = topBrowse.item,
                                                    onClick = { onBrowseClick(topBrowse.item) },
                                                    onLongPress = { onBrowseLongPress(topBrowse.item) },
                                                )
                                            }
                                        }
                                        if (songsSection.isNotEmpty()) {
                                            item(key = "search:all:songs_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_songs),
                                                    showChevron = true,
                                                    onActionClick = { onFilterChange(SearchFilter.SONGS) },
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
                                        if (albumsSection.isNotEmpty()) {
                                            item(key = "search:all:albums_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_albums),
                                                    showChevron = true,
                                                    onActionClick = { onFilterChange(SearchFilter.ALBUMS) },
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
                                        if (artistsSection.isNotEmpty()) {
                                            item(key = "search:all:artists_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_artists),
                                                    showChevron = true,
                                                    onActionClick = { onFilterChange(SearchFilter.ARTISTS) },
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
                                        if (playlistsSection.isNotEmpty()) {
                                            item(key = "search:all:playlists_hdr") {
                                                CompactSectionHeader(
                                                    title = stringResource(R.string.compact_search_filter_playlists),
                                                    showChevron = true,
                                                    onActionClick = { onFilterChange(SearchFilter.PLAYLISTS) },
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
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun searchFilterLabel(filter: SearchFilter): String = stringResource(
    when (filter) {
        SearchFilter.ALL -> R.string.compact_search_filter_all
        SearchFilter.SONGS -> R.string.compact_search_filter_songs
        SearchFilter.ALBUMS -> R.string.compact_search_filter_albums
        SearchFilter.VIDEOS -> R.string.compact_search_filter_videos
        SearchFilter.ARTISTS -> R.string.compact_search_filter_artists
        SearchFilter.PLAYLISTS -> R.string.compact_search_filter_playlists
    },
)

private val genreShortcuts = listOf(
    R.string.compact_search_pop,
    R.string.compact_search_latin,
    R.string.compact_search_rock,
)

private val primaryFilters = listOf(SearchFilter.ALL, SearchFilter.SONGS, SearchFilter.ALBUMS)
private val moreFilters = SearchFilter.entries.filterNot { it in primaryFilters }

@Composable
private fun SearchFilters(filter: SearchFilter, onSelect: (SearchFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(vertical = CompactSpacing.GutterSm)
            .testTag("search_filter_chips"),
    ) {
        items(primaryFilters, key = { it.name }) { option ->
            EditorialFilterChip(
                label = searchFilterLabel(option),
                selected = option == filter,
                onClick = { onSelect(option) },
            )
        }
        item(key = "more") {
            var expanded by remember { mutableStateOf(false) }
            Box {
                val more = stringResource(R.string.more)
                EditorialFilterChip(
                    label = if (filter in moreFilters) "$more · ${searchFilterLabel(filter)}" else more,
                    selected = filter in moreFilters,
                    onClick = { expanded = true },
                )
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    moreFilters.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(searchFilterLabel(option)) },
                            onClick = {
                                expanded = false
                                onSelect(option)
                            },
                        )
                    }
                }
            }
        }
    }
}

private val SearchCategoryFallbackGradients: List<List<Color>> = listOf(
    listOf(Color(0xFF8C1630), Color(0xFF1E1117)),
    listOf(Color(0xFF164A42), Color(0xFF0E1B19)),
    listOf(Color(0xFF6E3414), Color(0xFF1C140F)),
    listOf(Color(0xFF2B2E36), Color(0xFF141418)),
    listOf(Color(0xFF6B1B2E), Color(0xFF1A1216)),
    listOf(Color(0xFF123C4A), Color(0xFF0F181D)),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchRecentRow(
    title: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    removeContentDescription: String,
    subtitle: String? = null,
    artwork: String? = null,
    roundArtwork: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    showDivider: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .then(
                    if (onLongClick != null) {
                        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    } else {
                        Modifier.clickable(onClick = onClick)
                    },
                )
                .padding(start = CompactSpacing.PageMargin, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!artwork.isNullOrBlank()) {
                CompactArtworkBox(artworkUrl = artwork, contentDescription = title,
                    shape = if (roundArtwork) CircleShape else CompactShapes.Small,
                    artPx = CARD_ART_PX, modifier = Modifier.size(44.dp))
            } else {
                Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(CompactSpacing.GutterMd))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = removeContentDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (showDivider) {
            CompactHairlineDivider(startInset = 52.dp)
        }
    }
}

@Composable
private fun searchCategoryColumns(width: androidx.compose.ui.unit.Dp): Int {
    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    if (width < 250.dp * scale) return 1
    return editorialAdaptiveColumns(maxWidth = width, compactColumns = 2, maxColumns = 4)
}

@Composable
private fun SearchBrowseCategoriesGrid(
    items: List<MoodGenre>,
    onCategoryClick: (MoodGenre) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin),
    ) {
        val columns = searchCategoryColumns(maxWidth)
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
                        val gradient = SearchCategoryFallbackGradients[(rowIndex * columns + colIndex) % SearchCategoryFallbackGradients.size]
                        SearchCategoryTile(
                            title = mood.title,
                            artworkUrl = mood.thumbnailUrl,
                            illustration = rowIndex * columns + colIndex,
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

@Composable
private fun SearchCategoryTile(
    title: String,
    artworkUrl: String?,
    fallbackColors: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    stripeColor: Long? = null,
    illustration: Int,
) {
    val shape = CompactShapes.Large
    val request = rememberArtworkRequest(artworkUrl = artworkUrl, artPx = CARD_ART_PX)
    val resolvedBackground = remember(fallbackColors, stripeColor) {
        if (stripeColor != null) {
            val accent = Color(stripeColor.toInt())
            listOf(
                Color(
                    red = accent.red * 0.44f + 0.06f,
                    green = accent.green * 0.44f + 0.06f,
                    blue = accent.blue * 0.44f + 0.06f,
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
            .height(112.dp)
            .clip(shape)
            .background(Brush.linearGradient(resolvedBackground))
            .thumbnailBorder(shape)
            .pressScale()
            .clickable(onClick = onClick),
    ) {
        val sleeve = Modifier.align(Alignment.BottomEnd).size(76.dp).rotate(13f).clip(CompactShapes.Medium)
        // A local sleeve remains visible on a missing URL, offline or while Coil loads.
        androidx.compose.foundation.Canvas(sleeve) {
            val side = size.minDimension
            val ink = Color.White.copy(alpha = 0.72f)
            drawRect(Brush.linearGradient(listOf(resolvedBackground.first(), Color.Black)))
            when (illustration % 6) {
                0 -> repeat(9) { n ->
                    drawOval(ink, androidx.compose.ui.geometry.Offset(side * n / 24f, side * .1f),
                        androidx.compose.ui.geometry.Size(side * (1f - n / 12f), side * .8f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(side * .009f))
                }
                1 -> repeat(15) { n ->
                    val height = side * (.2f + .6f * kotlin.math.abs(kotlin.math.sin(n * 1.2f)))
                    drawRect(ink, androidx.compose.ui.geometry.Offset(side * n / 15f, (side - height) / 2),
                        androidx.compose.ui.geometry.Size(side / 25f, height))
                }
                2 -> {
                    drawCircle(Color(0xFFFFC184), side * .27f)
                    repeat(7) { n ->
                        drawRect(resolvedBackground.first(), androidx.compose.ui.geometry.Offset(0f, side * (.5f + n * .05f)),
                            androidx.compose.ui.geometry.Size(side, side * .024f))
                    }
                }
                3 -> repeat(12) { n ->
                    val theta = n * kotlin.math.PI / 6
                    drawCircle(ink.copy(alpha = .36f), side * .16f,
                        center + androidx.compose.ui.geometry.Offset(kotlin.math.cos(theta).toFloat(), kotlin.math.sin(theta).toFloat()) * (side * .24f))
                }
                4 -> repeat(10) { n ->
                    val height = side * (.24f + (n * 7 % 9) * .06f)
                    drawRect(ink, androidx.compose.ui.geometry.Offset(side * n / 10f, side - height),
                        androidx.compose.ui.geometry.Size(side * .084f, height))
                }
                else -> repeat(11) { n ->
                    drawCircle(ink, side * (.06f + n * .042f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(side * .009f))
                }
            }
        }
        if (request != null) {
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = if (request != null) 0.14f else 0.06f),
                        0.48f to Color.Black.copy(alpha = if (request != null) 0.34f else 0.16f),
                        1.0f to Color.Black.copy(alpha = 0.82f),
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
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
    val cover = com.music.aurelis.ui.components.rememberRemoteArtworkUrl(song)
    val palette = rememberArtworkPalette(
        imageUrl = cover,
        artPx = CARD_ART_PX,
    )
    val hasArtwork = !cover.isNullOrBlank()
    val cardBg = if (hasArtwork) palette.background else MaterialTheme.colorScheme.surfaceContainerLow
    val cardElev = if (hasArtwork) palette.elevated else MaterialTheme.colorScheme.surfaceContainerHigh
    val titleColor = if (hasArtwork) palette.onBackground else MaterialTheme.colorScheme.onSurface
    val subtitleColor = if (hasArtwork) palette.onBackgroundVariant else MaterialTheme.colorScheme.onSurfaceVariant
    val borderStroke = if (hasArtwork) palette.divider else MaterialTheme.colorScheme.outlineVariant

    Row(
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
                    colors = listOf(cardElev, cardBg),
                ),
            )
            .border(0.75.dp, borderStroke, CompactShapes.ExtraLarge)
            .pressScale(pressedScale = 0.985f)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onLongPress,
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.TrackTextGap),
    ) {
        CompactArtworkBox(
            artworkUrl = cover,
            contentDescription = song.title,
            shape = CompactShapes.Medium,
            artPx = CARD_ART_PX,
            modifier = Modifier.size(80.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleLarge,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val metaText = buildString {
                if (song.artist.isNotBlank()) append(song.artist)
                val duration = song.durationText?.takeIf { it.isNotBlank() }
                if (duration != null) {
                    if (isNotEmpty()) append(" · ")
                    append(duration)
                }
            }
            if (metaText.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .pressScale()
                .clip(CircleShape)
                .background(titleColor.copy(alpha = 0.12f))
                .clickable(onClick = onAddToPlaylist),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlaylistAdd,
                contentDescription = stringResource(R.string.add_to_playlist),
                tint = titleColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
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
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactTopBrowseResultCard(
    item: BrowseItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isArtist = item.type == BrowseType.ARTIST
    val entityLabel = when (item.type) {
        BrowseType.ARTIST -> stringResource(R.string.compact_entity_artist)
        BrowseType.ALBUM -> stringResource(R.string.compact_entity_album)
        BrowseType.PLAYLIST -> stringResource(R.string.compact_entity_playlist)
        BrowseType.OTHER -> stringResource(R.string.compact_entity_track)
    }
    val palette = rememberArtworkPalette(
        imageUrl = item.thumbnailUrl,
        artPx = CARD_ART_PX,
    )
    val hasArtwork = !item.thumbnailUrl.isNullOrBlank()
    val cardBg = if (hasArtwork) palette.background else MaterialTheme.colorScheme.surfaceContainerLow
    val cardElev = if (hasArtwork) palette.elevated else MaterialTheme.colorScheme.surfaceContainerHigh
    val titleColor = if (hasArtwork) palette.onBackground else MaterialTheme.colorScheme.onSurface
    val subtitleColor = if (hasArtwork) palette.onBackgroundVariant else MaterialTheme.colorScheme.onSurfaceVariant
    val borderStroke = if (hasArtwork) palette.divider else MaterialTheme.colorScheme.outlineVariant
    val cleanedSubtitle = remember(item.subtitle, entityLabel) {
        val trimmed = item.subtitle.trim()
        when {
            trimmed.isEmpty() -> ""
            trimmed.equals(entityLabel, ignoreCase = true) -> ""
            trimmed.startsWith("$entityLabel ·", ignoreCase = true) -> trimmed.substringAfter("·").trim()
            trimmed.startsWith("$entityLabel •", ignoreCase = true) -> trimmed.substringAfter("•").trim()
            else -> trimmed
        }
    }
    val metaLine = listOfNotNull(
        entityLabel,
        cleanedSubtitle.takeIf(String::isNotBlank),
    ).joinToString(" · ")

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = CompactSpacing.PageMargin,
                end = CompactSpacing.PageMargin,
                bottom = CompactSpacing.GutterSm,
            )
            .clip(CompactShapes.ExtraLarge)
            .background(Brush.horizontalGradient(listOf(cardElev, cardBg)))
            .border(0.75.dp, borderStroke, CompactShapes.ExtraLarge)
            .pressScale(pressedScale = 0.985f)
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.TrackTextGap),
    ) {
        CompactArtworkBox(
            artworkUrl = item.thumbnailUrl,
            contentDescription = item.title,
            shape = if (isArtist) CircleShape else CompactShapes.Medium,
            fallbackIcon = when (item.type) {
                BrowseType.ARTIST -> Icons.Rounded.Mic
                BrowseType.ALBUM -> Icons.Rounded.Album
                BrowseType.PLAYLIST -> Icons.Rounded.QueueMusic
                BrowseType.OTHER -> Icons.Rounded.MusicNote
            },
            artPx = CARD_ART_PX,
            modifier = Modifier.size(72.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleLarge,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = subtitleColor,
            modifier = Modifier.size(22.dp),
        )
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
    val entityLabel = when (item.type) {
        BrowseType.ARTIST -> stringResource(R.string.compact_entity_artist)
        BrowseType.ALBUM -> stringResource(R.string.compact_entity_album)
        BrowseType.PLAYLIST -> stringResource(R.string.compact_entity_playlist)
        BrowseType.OTHER -> stringResource(R.string.compact_entity_track)
    }
    val cleanedSubtitle = remember(item.subtitle, entityLabel) {
        val trimmed = item.subtitle.trim()
        when {
            trimmed.isEmpty() -> ""
            trimmed.equals(entityLabel, ignoreCase = true) -> ""
            trimmed.startsWith("$entityLabel ·", ignoreCase = true) -> trimmed.substringAfter("·").trim()
            trimmed.startsWith("$entityLabel •", ignoreCase = true) -> trimmed.substringAfter("•").trim()
            else -> trimmed
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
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
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CompactShapes.Small)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = entityLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (cleanedSubtitle.isNotBlank()) {
                    Text(
                        text = cleanedSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun HistoryToggle(expanded: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (expanded) R.string.less else R.string.show_all))
    }
}

internal data class QuickArtists(val names: List<String>, val frequent: Boolean)

internal fun selectQuickArtists(
    available: List<String>,
    plays: List<Pair<String, Int>>,
    local: Boolean,
): QuickArtists {
    val names = available.map { it.trim() }.filter { it.isNotEmpty() }
        .sorted().distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    val labels = names.associateBy { it.lowercase() }.toMutableMap()
    val totals = mutableMapOf<String, Long>()
    for ((raw, count) in plays) {
        val key = raw.trim().lowercase()
        if (key.isEmpty() || count <= 0 || (local && key !in labels)) continue
        labels.putIfAbsent(key, raw.trim())
        totals[key] = (totals[key] ?: 0L) + count
    }
    val frequent = totals.keys.filter { totals.getValue(it) >= 2 }
        .sortedWith(compareByDescending<String> { totals.getValue(it) }.thenBy { it })
        .take(8).map { labels.getValue(it) }
    return if (frequent.isEmpty()) QuickArtists(names.take(8), false) else QuickArtists(frequent, true)
}

@Composable
internal fun QuickArtistRow(artists: QuickArtists, history: List<SearchHistoryEntity> = emptyList(), onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
        CompactSectionHeader(title = stringResource(
            if (artists.frequent) R.string.top_artists else R.string.compact_search_filter_artists,
        ))
        LazyRow(
            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
            modifier = Modifier.testTag("search_quick_artists"),
        ) {
            items(artists.names, key = { it }) { artist ->
                val photo = history.firstOrNull {
                    it.entityType == com.music.aurelis.data.model.EntityType.ARTIST && it.title.equals(artist, true)
                }?.artworkUrl
                Column(modifier = Modifier.width(84.dp).clip(CompactShapes.Medium).clickable { onSelect(artist) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(68.dp).clip(CircleShape).background(Brush.linearGradient(
                        SearchCategoryFallbackGradients[(artist.hashCode() and Int.MAX_VALUE) % SearchCategoryFallbackGradients.size])),
                        contentAlignment = Alignment.Center) {
                        Text(artist.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(),
                            color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (!photo.isNullOrBlank()) AsyncImage(model = photo, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(artist, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
