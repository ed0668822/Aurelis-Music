// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import com.music.aurelis.ui.components.CompactArtworkBox
import com.music.aurelis.ui.components.homeSections
import com.music.aurelis.ui.components.LocalCrimsonTopBarActionsWidth
import com.music.aurelis.ui.components.TopBarContentHeight
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.sync.withPermit
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.innertube.InnertubeParser
import com.music.aurelis.data.settings.AppSettings
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Size
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.HomeChip
import com.music.aurelis.data.model.HomeLayout
import com.music.aurelis.data.model.HomeSectionPref
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.arrange
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.model.TopPickMood
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.ui.components.AppleMusicTopSongsList
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactHeroPortraitCard
import com.music.aurelis.ui.components.EditorialArtistSpotlightRow
import com.music.aurelis.ui.components.EditorialChipRow
import com.music.aurelis.ui.components.EditorialTonalIconButton
import com.music.aurelis.ui.components.isEditorialArtistShelf
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.thumbnailBorder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.compactTweenOrSnap
import com.music.aurelis.ui.components.ProvideSharedShimmerClock
import com.music.aurelis.ui.components.rememberReducedMotion
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.components.crimsonHeading
import java.util.Calendar

private data class HomeHeroMixCard(
    val id: String,
    val item: ShelfItem,
    val songs: List<Song> = emptyList(),
    val source: String = item.title,
    val badge: String? = null,
)

private fun Song.homeCard() = ShelfItem(
    title, artist, thumbnailUrl, videoId, null, isVideo, artist, artistId, artists, albumName, albumId, durationText,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompactHomeScreen(
    feedCache: HomeFeedCache,
    publishedArtists: Set<String>,
    publishedGenres: List<String>,
    state: UiState<List<HomeShelf>>,
    shimmerVisible: Boolean,
    offlineBanner: String?,
    listState: LazyListState,
    currentSong: Song?,
    isPlaying: Boolean,
    festiveLogo: Boolean,
    onFestiveLogoClick: () -> Unit,
    signedIn: Boolean,
    onSignIn: () -> Unit,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onSongClick: (List<Song>, Int, String) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    onLoadMore: () -> Unit,
    loadingMore: Boolean,
    recentlyPlayedLoading: Boolean,
    newReleaseShelves: List<HomeShelf>,
    libraryShelves: List<HomeShelf>,
    favorites: List<Song>,
    dailyPicksTaste: DailyPicksTaste,
    replaySummary: ReplaySummary?,
    onOpenReplay: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onShowAllShelf: (HomeShelf) -> Unit = {},
    onMoodClick: (TopPickMood, String) -> Unit,
    onShowMixes: (HomeShelf, Map<ShelfItem, List<Song>>) -> Unit,
    onShowTracks: (HomeShelf, List<Song>) -> Unit,
    onMoodsShowAll: () -> Unit,
    chips: List<HomeChip> = emptyList(),
    selectedChip: HomeChip? = null,
    onChipClick: (HomeChip?) -> Unit = {},
    onCustomizeLayout: () -> Unit,
    onNaturalSectionsChanged: (List<HomeSectionPref>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val replayTitle = stringResource(R.string.compact_replay_your_summary)
    val replayBadge = stringResource(R.string.compact_replay_badge, currentYear)
    val replaySubtitle = when {
        replaySummary != null && !replaySummary.isEmpty ->
            stringResource(R.string.compact_replay_top_songs_count, replaySummary.distinctSongs.coerceAtLeast(replaySummary.songs.size))
        replaySummary != null && replaySummary.hasRecordedListening ->
            stringResource(R.string.replay_v2_duration_minutes, (replaySummary.recordedMs / 60_000L).toInt().coerceAtLeast(1))
        else ->
            stringResource(R.string.compact_replay_start_listening)
    }
    val shelves = (state as? UiState.Success)?.data.orEmpty()

    val intelligence by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val intelligenceHome by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val aiEnabled = intelligence && intelligenceHome
    val hideVideos by AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
    val aiOnlineEnabled by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val intelligenceSnapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()

    val visibleFavorites = remember(favorites, hideVideos) {
        if (hideVideos) favorites.filterNot { it.isVideo } else favorites
    }
    val feedInput = HomeFeedInput(
        shelves = shelves,
        newReleaseShelves = newReleaseShelves,
        libraryShelves = libraryShelves,
        favorites = visibleFavorites,
        dailyPicksTaste = dailyPicksTaste,
        replaySummary = replaySummary,
        signedIn = signedIn,
        selectedChip = selectedChip,
        aiEnabled = aiEnabled,
        aiOnlineEnabled = aiOnlineEnabled,
        intelligenceSnapshot = intelligenceSnapshot,
        publishedArtists = publishedArtists,
        publishedGenres = publishedGenres,
    )
    val feed = feedCache.rememberPage(feedInput)
    val feedReady = feed?.input == feedInput
    val recentShelf = feed?.recentShelf
    val recentItems = feed?.recentItems.orEmpty()
    val userPreferredGenres = feed?.preferredGenres.orEmpty()
    val artistItems = feed?.artists.orEmpty()
    val ytMixItems = feed?.mixes.orEmpty()

    // Keep a bounded number of expanded rows while the vertical list recycles its children.
    val windows = remember(feedCache, feed?.input?.shelves?.firstOrNull()) {
        object : LinkedHashMap<String, DiscoveryPage<ShelfItem>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DiscoveryPage<ShelfItem>>?): Boolean = size > 12
        }
    }
    val picksState = androidx.compose.runtime.key(selectedChip?.params) { rememberLazyListState() }
    val quickPickSongs = discoveryWindow(
        feed?.ranked?.quickPicks.orEmpty(), feed?.pickSource, picksState, perColumn = 4,
        identity = { it.localUri ?: it.videoId },
        convert = { item -> if (hideVideos && item.isVideo) null else InnertubeParser.songFromShelfItem(item) },
    )
    val remainingShelves = feed?.ranked?.shelves.orEmpty()

    val favoritesLabel = stringResource(R.string.compact_mix_favorites)
    val updatedTodayLabel = stringResource(R.string.compact_mix_updated_today)
    val chillLabel = stringResource(R.string.compact_mix_chill)
    val energyLabel = stringResource(R.string.compact_mix_energy)
    val mixLabel = stringResource(R.string.home_daily_mix)
    val shuffledFavorites = remember(feedInput.favorites) { feedInput.favorites.shuffled() }
    val heroCards = remember(
        shuffledFavorites, dailyPicksTaste, ytMixItems, favoritesLabel, updatedTodayLabel,
        chillLabel, energyLabel, mixLabel, aiEnabled, quickPickSongs,
    ) {
        buildList<HomeHeroMixCard> {
            fun mix(id: String, label: String, tracks: List<Song>, badge: String? = null) {
                if (tracks.isEmpty()) return
                val artwork = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
                val item = ShelfItem(label, updatedTodayLabel, artwork, videoId = null, browseId = null)
                add(HomeHeroMixCard(id, item, tracks, badge = badge))
            }
            val smart = aiEnabled && dailyPicksTaste.intelligenceMix.isNotEmpty()
            val daily = if (smart) dailyPicksTaste.intelligenceMix else quickPickSongs
            mix("daily", mixLabel, daily, if (smart) "Aurelis Intelligence" else null)
            mix("favorites", favoritesLabel, shuffledFavorites)
            ytMixItems.forEach { (source, item) ->
                add(HomeHeroMixCard("remote:" + item.discoveryKey(), item, source = source))
            }
            mix("relax", chillLabel, dailyPicksTaste.localMoodMixes[TopPickMood.RELAX].orEmpty())
            mix("energy", energyLabel, dailyPicksTaste.localMoodMixes[TopPickMood.ENERGY].orEmpty())
            dailyPicksTaste.genreMixes.entries.take(12).forEach { (genre, tracks) ->
                mix("genre:$genre", genre, tracks)
            }
        }.distinctBy { it.id }
    }

    // Trigger infinite pagination as the user approaches the bottom of the feed.
    val shouldLoadMore by remember(listState, shelves.size, loadingMore) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 4 && lastVisible >= info.totalItemsCount - 3 && !loadingMore
        }
    }
    LaunchedEffect(shouldLoadMore, feedReady) {
        if (selectedChip == null && feedReady && shouldLoadMore && state is UiState.Success) {
            onLoadMore()
        }
    }

    // Warm Coil's memory/disk cache for above-the-fold Home covers so cached
    // artwork renders immediately with zero placeholder flash.
    val platformContext = LocalPlatformContext.current
    val prefetchTargets = remember(heroCards, recentItems, quickPickSongs) {
        buildList {
            heroCards.take(4).forEach { card ->
                card.item.thumbnailUrl.artworkAt(CARD_ART_PX)?.let { add(it to CARD_ART_PX) }
            }
            recentItems.take(4).forEach { item ->
                item.thumbnailUrl.artworkAt(CARD_ART_PX)?.let { add(it to CARD_ART_PX) }
            }
            quickPickSongs.take(4).forEach { song ->
                song.thumbnailUrl.artworkAt(ROW_ART_PX)?.let { add(it to ROW_ART_PX) }
            }
        }.distinctBy { it.first }
    }
    LaunchedEffect(prefetchTargets) {
        if (prefetchTargets.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(platformContext)
        prefetchTargets.forEach { (url, px) ->
            loader.enqueue(
                ImageRequest.Builder(platformContext)
                    .data(url)
                    .size(Size(px, px))
                    .precision(Precision.INEXACT)
                    .memoryCacheKey(url)
                    .diskCacheKey(url)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build(),
            )
        }
    }

    val homeLayout by AppSettings.homeLayout.collectAsStateWithLifecycle()
    val hideHomeChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()
    val trendingKey = HomeLayout.shelfKey(stringResource(R.string.compact_home_trending_top_artists))
    val recommendationsTitle = stringResource(R.string.compact_home_recommendations)
    val shortcuts = remember(recentItems, libraryShelves, quickPickSongs, hideVideos) {
        val saved = libraryShelves.asSequence().flatMap { it.items.asSequence() }
            .filter { !it.browseId.isNullOrBlank() && !(hideVideos && it.isVideo) }
            .take(6)
        (recentItems.asSequence().take(3) + saved + quickPickSongs.asSequence().map { it.homeCard() } + recentItems)
            .distinctBy { it.discoveryKey() }.take(9).toList()
    }
    val songIndex = remember(quickPickSongs) { quickPickSongs.associateBy { it.videoId } }
    val shelvesByKey = remember(remainingShelves) {
        remainingShelves.associateBy { HomeLayout.shelfKey(it.title) }
    }
    val extraSections = remember(shelvesByKey) {
        shelvesByKey.map { (key, shelf) -> HomeSectionPref(key, shelf.title) }
    }
    val natural = homeSections(extraSections)
    LaunchedEffect(extraSections, feedReady, selectedChip) {
        if (selectedChip == null && feedReady && state is UiState.Success) onNaturalSectionsChanged(extraSections)
    }
    LaunchedEffect(hideHomeChips, selectedChip) {
        if (hideHomeChips && selectedChip != null) onChipClick(null)
    }
    val orderedSections = if (selectedChip == null) homeLayout.arrange(natural) else buildList {
        if (quickPickSongs.isNotEmpty()) add(HomeSectionPref(HomeLayout.QUICK_PICKS, recommendationsTitle))
        addAll(extraSections)
    }
    val loading = (state is UiState.Loading && offlineBanner == null) || (feed == null && state is UiState.Success)

    ProvideSharedShimmerClock(active = shimmerVisible) {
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
                artwork = recentItems.firstOrNull()?.thumbnailUrl,
                homeWash = true,
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(CompactSpacing.Section),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("compact_home_list"),
                header = {
                    CompactHomeBrandHeader(
                        currentYear = currentYear,
                        hasReplayData = replaySummary?.hasRecordedListening == true,
                        replayContentDescription = replayTitle,
                        onOpenReplay = onOpenReplay,
                        festiveLogo = festiveLogo,
                        onFestiveLogoClick = onFestiveLogoClick,
                        onCustomizeClick = onCustomizeLayout,
                    )
                },
            ) {

                // Mood / Activity Filter Chips
                if (!hideHomeChips && (chips.isNotEmpty() || selectedChip != null)) {
                    item(key = "home:chips", contentType = "chips") {
                        EditorialChipRow(
                            items = (chips + listOfNotNull(selectedChip)).distinctBy { it.params },
                            selected = chips.firstOrNull { it.params == selectedChip?.params } ?: selectedChip,
                            onSelect = onChipClick,
                            labelOf = { it.title },
                            keyOf = { it.params },
                            modifier = Modifier.testTag("home_category_chips"),
                        )
                    }
                }

                item(key = "home:offline", contentType = "banner") {
                    val reducedMotion = rememberReducedMotion()
                    AnimatedVisibility(
                        visible = !offlineBanner.isNullOrBlank(),
                        enter = if (reducedMotion) EnterTransition.None else fadeIn(compactTweenOrSnap(200, false)) + expandVertically(),
                        exit = if (reducedMotion) ExitTransition.None else fadeOut(compactTweenOrSnap(160, false)) + shrinkVertically(),
                    ) {
                        if (!offlineBanner.isNullOrBlank()) {
                            CompactOfflineBanner(message = offlineBanner)
                        }
                    }
                }

                if (state is UiState.Error) {
                    item(key = "home:error") {
                        CompactEmptyCard(state.message, actionLabel = stringResource(R.string.try_again), onAction = onRetry)
                    }
                }
                if (selectedChip != null && state !is UiState.Error) {
                    item(key = "home:mood:${selectedChip.params}") {
                        CompactMoodEditorialHero(
                            moodTitle = selectedChip.title,
                            subtitle = recommendationsTitle,
                            canPlay = quickPickSongs.isNotEmpty(),
                            onPlayClick = { onSongClick(quickPickSongs, 0, selectedChip.title) },
                        )
                    }
                }
                if (orderedSections.isEmpty() && selectedChip == null) {
                    item(key = "home:hidden") {
                        CompactEmptyCard(
                            title = stringResource(R.string.home_all_hidden),
                            subtitle = stringResource(R.string.home_restore_hint),
                            actionLabel = stringResource(R.string.compact_library_edit),
                            onAction = onCustomizeLayout,
                        )
                    }
                } else if (orderedSections.isEmpty() && state !is UiState.Error) {
                    item(key = "home:activity_state") {
                        if (loading) CompactSkeletonRow(cardWidth = 140.dp, cardAspectRatio = 1f)
                        else CompactEmptyCard(
                            title = stringResource(R.string.home_empty_filter),
                            actionLabel = stringResource(R.string.try_again),
                            onAction = onRetry,
                        )
                    }
                }
                orderedSections.forEach { section ->
                    item(key = "home:${section.key}", contentType = section.key) {
                        val title = section.title
                        when (section.key) {
                            HomeLayout.RECENTS -> {
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    CompactSectionHeader(title, showChevron = true, onActionClick = onOpenHistory)
                                    if (recentItems.isEmpty()) {
                                        HomeHint(
                                            loading || recentlyPlayedLoading,
                                            if (signedIn) R.string.home_empty_recents else R.string.history_sign_in_required,
                                        )
                                    } else {
                                        val row = rememberLazyListState()
                                        val items = shelfWindow(recentItems, recentShelf, row, windows, "recent")
                                        HomeCards(items, row, title, onItemClick, onItemLongPress, "home_recent_carousel")
                                    }
                                }
                            }
                            HomeLayout.MIXES_REPLAY -> {
                                val cards = heroCards.map { it.item }
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    CompactSectionHeader(title, showChevron = cards.isNotEmpty(), onActionClick = {
                                        onShowMixes(
                                            HomeShelf(title, cards),
                                            heroCards.filter { it.songs.isNotEmpty() }.associate { it.item to it.songs },
                                        )
                                    })
                                    val row = rememberLazyListState()
                                    LazyRow(
                                        state = row,
                                        flingBehavior = rememberSnapFlingBehavior(lazyListState = row),
                                        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.testTag("home_mixes_carousel"),
                                    ) {
                                        items(heroCards, key = { it.id }) { card ->
                                            CompactHeroPortraitCard(
                                                title = card.item.title,
                                                subtitle = card.item.subtitle.ifBlank { card.source },
                                                artworkUrl = card.item.thumbnailUrl,
                                                badgeText = card.badge,
                                                width = 176.dp,
                                                showPlayBadge = card.songs.isNotEmpty() || card.item.videoId != null,
                                                onClick = {
                                                    if (card.songs.isEmpty()) onItemClick(card.item, card.source)
                                                    else onSongClick(card.songs, 0, card.item.title)
                                                },
                                                onLongPress = {
                                                    if (card.songs.isEmpty()) onItemLongPress(card.item)
                                                    else onSongLongPress(card.songs.first())
                                                },
                                                modifier = Modifier.testTag("home_hero_${card.id}"),
                                            )
                                        }
                                        item(key = "hero:replay") {
                                            CompactHeroPortraitCard(
                                                title = replayTitle,
                                                subtitle = replaySubtitle,
                                                artworkUrl = replaySummary?.songs?.firstOrNull()?.song?.thumbnailUrl
                                                    ?: visibleFavorites.firstOrNull()?.thumbnailUrl
                                                    ?: shelves.firstOrNull()?.items?.firstOrNull()?.thumbnailUrl,
                                                badgeText = replayBadge,
                                                fallbackColors = listOf(Color(0xFF232634), Color(0xFF121319)),
                                                width = 176.dp,
                                                showPlayBadge = false,
                                                onClick = onOpenReplay,
                                                modifier = Modifier.testTag("home_hero_replay"),
                                            )
                                        }
                                    }
                                }
                            }
                            HomeLayout.SPEED_DIAL -> if (shortcuts.isEmpty()) {
                                Column {
                                    CompactSectionHeader(title)
                                    HomeHint(loading)
                                }
                            } else {
                                CompactSpeedDialSection(
                                    title, shortcuts,
                                    onItemClick = { item ->
                                        val song = songIndex[item.videoId]
                                        if (song?.localUri != null) onSongClick(listOf(song), 0, title)
                                        else onItemClick(item, title)
                                    },
                                    onItemLongPress = { item ->
                                        val song = songIndex[item.videoId]
                                        if (song != null) onSongLongPress(song) else onItemLongPress(item)
                                    },
                                )
                            }
                            HomeLayout.FIND_YOUR_MOOD -> FindYourMoodShelf(onMoodClick, onMoodsShowAll)
                            HomeLayout.QUICK_PICKS -> {
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                                    if (quickPickSongs.isEmpty()) {
                                        CompactSectionHeader(title)
                                        HomeHint(loading)
                                    } else {
                                        CompactSectionHeader(title, showChevron = true, onActionClick = {
                                            onShowTracks(HomeShelf(title, quickPickSongs.map { it.homeCard() }), quickPickSongs)
                                        })
                                        val playing = remember(quickPickSongs, currentSong) {
                                            playingRowMatcher(quickPickSongs, currentSong)
                                        }
                                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                                            val pageWidth = maxWidth * 0.93f
                                            LazyRow(state = picksState, flingBehavior = rememberSnapFlingBehavior(lazyListState = picksState)) {
                                                items((quickPickSongs.size + 3) / 4) { column ->
                                                    val start = column * 4
                                                    AppleMusicTopSongsList(
                                                        songs = quickPickSongs.subList(start, minOf(start + 4, quickPickSongs.size)),
                                                        modifier = Modifier.width(pageWidth),
                                                        isCurrentRow = playing,
                                                        isPlaying = isPlaying,
                                                        showRank = false,
                                                        showDuration = true,
                                                        onSongClick = { local ->
                                                            val index = start + local
                                                            ListeningStats.rememberRecommendationGenres(quickPickSongs[index], userPreferredGenres)
                                                            onSongClick(quickPickSongs, index, title)
                                                        },
                                                        onSongMoreClick = onSongLongPress,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            else -> {
                                val shelf = if (section.key == trendingKey && selectedChip == null) {
                                    HomeShelf(title, artistItems)
                                } else shelvesByKey[section.key] ?: return@item
                                val row = rememberLazyListState()
                                val visible = shelfWindow(shelf.items, shelf, row, windows, section.key)
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    if (visible.isEmpty()) {
                                        CompactSectionHeader(title)
                                        HomeHint(loading)
                                    } else {
                                        CompactSectionHeader(title, showChevron = true, onActionClick = {
                                            onShowAllShelf(shelf.copy(items = visible))
                                        })
                                        if (isEditorialArtistShelf(visible)) {
                                            EditorialArtistSpotlightRow(
                                                items = visible,
                                                rowState = row,
                                                cardWidth = 112.dp,
                                                keyPrefix = section.key,
                                                onItemClick = { onItemClick(it, title) },
                                                onItemLongPress = onItemLongPress,
                                            )
                                        } else HomeCards(visible, row, title, onItemClick, onItemLongPress, section.key)
                                    }
                                }
                            }
                        }
                    }
                }
                if (!signedIn && selectedChip == null) {
                    item(key = "home:signin") {
                        CompactEmptyCard(
                            title = stringResource(R.string.personalized_recommendations),
                            subtitle = stringResource(R.string.compact_library_sign_in_banner),
                            actionLabel = stringResource(R.string.sign_in),
                            onAction = onSignIn,
                        )
                    }
                }

                if (loadingMore && selectedChip == null) {
                    item(key = "home:loading_more", contentType = "loading_more") {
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

@Composable
private fun CompactHomeBrandHeader(
    currentYear: Int,
    hasReplayData: Boolean,
    replayContentDescription: String,
    onOpenReplay: () -> Unit,
    festiveLogo: Boolean,
    onFestiveLogoClick: () -> Unit,
    onCustomizeClick: () -> Unit,
) {
    val logoHeight = with(LocalDensity.current) {
        (MaterialTheme.typography.headlineLarge.fontSize * 0.68f).toDp()
    }
    val actionsWidth = LocalCrimsonTopBarActionsWidth.current
    val endClearance = if (actionsWidth > 0.dp) actionsWidth + 8.dp else 0.dp
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val availableRowWidth = maxWidth - endClearance
        val stackControls = LocalDensity.current.fontScale >= 1.25f || festiveLogo || availableRowWidth < 300.dp
        val brandTitle: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            Icon(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                tint = AccentRed,
                modifier = Modifier
                    .height(logoHeight)
                    .aspectRatio(28f / 18f),
            )
            Text(
                text = "Aurelis",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false).crimsonHeading()
                    .semantics { heading() },
            )
        }
        val replayPill: @Composable () -> Unit = {
            if (hasReplayData) {
                val shortYear = (currentYear % 100).toString().padStart(2, '0')
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
                        .pressScale()
                        .clickable(onClick = onOpenReplay)
                        .heightIn(min = 30.dp)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "REPLAY '$shortYear",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = replayContentDescription,
                        tint = AccentRed,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        val actionButtons: @Composable () -> Unit = {
            if (festiveLogo) {
                EditorialTonalIconButton(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = onFestiveLogoClick,
                )
            }
            EditorialTonalIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = stringResource(R.string.customize_home),
                tint = AccentRed,
                onClick = onCustomizeClick,
            )
        }
        if (stackControls) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = TopBarContentHeight)
                        .padding(
                            start = CompactSpacing.PageMargin,
                            end = CompactSpacing.PageMargin + endClearance,
                            top = 4.dp,
                            bottom = 2.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    brandTitle()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CompactSpacing.PageMargin)
                        .padding(bottom = CompactSpacing.GutterSm),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    replayPill()
                    actionButtons()
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TopBarContentHeight)
                    .padding(
                        start = CompactSpacing.PageMargin,
                        end = CompactSpacing.PageMargin + endClearance,
                        top = 4.dp,
                        bottom = CompactSpacing.GutterSm,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    brandTitle()
                    replayPill()
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actionButtons()
                }
            }
        }
    }
}

@Composable
private fun HomeHint(loading: Boolean, message: Int = R.string.home_empty_suggestions) {
    if (loading) CompactSkeletonRow(cardWidth = 140.dp, cardAspectRatio = 1f)
    else Text(
        stringResource(message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin, vertical = 8.dp),
    )
}

@Composable
private fun HomeCards(
    cards: List<ShelfItem>,
    state: LazyListState,
    title: String,
    onItemClick: (ShelfItem, String) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    tag: String,
) {
    LazyRow(
        state = state,
        flingBehavior = rememberSnapFlingBehavior(lazyListState = state),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.testTag(tag),
    ) {
        items(cards, key = { it.discoveryKey() }) { card ->
            CatalogShelfCard(
                item = card,
                onClick = { onItemClick(card, title) },
                onLongPress = { onItemLongPress(card) },
                modifier = Modifier.width(if (card.isVideo) 212.dp else 140.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactSpeedDialSection(
    title: String,
    items: List<ShelfItem>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
        modifier = Modifier.testTag("home_speed_dial_grid"),
    ) {
        CompactSectionHeader(title = title)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CompactSpacing.PageMargin),
        ) {
            val columns = when { maxWidth >= 700.dp -> 4; maxWidth >= 510.dp -> 3; else -> 2 }
            val rows = remember(items, columns) { items.take(columns * 3).chunked(columns) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { item ->
                            val tileShape = RoundedCornerShape(10.dp)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .pressScale()
                                    .clip(tileShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .thumbnailBorder(tileShape)
                                    .combinedClickable(
                                        onClick = { onItemClick(item) },
                                        onLongClick = { onItemLongPress(item) },
                                    ),
                            ) {
                                CompactArtworkBox(
                                    artworkUrl = item.thumbnailUrl,
                                    contentDescription = null,
                                    shape = tileShape,
                                    modifier = Modifier.size(52.dp),
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                )
                            }
                        }
                        repeat(columns - rowItems.size) {
                            Box(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Calm editorial mood hero banner for active Home mood filters (Relax, Sad, Energize, Sleep, Romance).
 * Uses a static, mood-tuned atmospheric gradient on a clean Material 3 container with zero infinite animations.
 */
@Composable
private fun CompactMoodEditorialHero(
    moodTitle: String,
    subtitle: String,
    canPlay: Boolean,
    onPlayClick: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val moodShape = CompactShapes.ExtraLarge
    val (targetPrimary, targetSecondary) = remember(moodTitle) { resolveMoodEditorialColors(moodTitle) }
    val primaryGlow by animateColorAsState(
        targetValue = targetPrimary,
        animationSpec = compactTweenOrSnap(280, reducedMotion),
        label = "moodPrimaryGlow",
    )
    val secondaryGlow by animateColorAsState(
        targetValue = targetSecondary,
        animationSpec = compactTweenOrSnap(280, reducedMotion),
        label = "moodSecondaryGlow",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(moodShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryGlow.copy(alpha = 0.22f),
                            secondaryGlow.copy(alpha = 0.08f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.16f, size.height * 0.18f),
                        radius = size.width * 0.82f,
                    ),
                )
            }
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, moodShape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = moodTitle,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (canPlay) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .pressScale()
                    .clip(CompactShapes.Pill)
                    .background(AccentRed)
                    .clickable(onClick = onPlayClick),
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

private fun resolveMoodEditorialColors(moodTitle: String): Pair<Color, Color> {
    val normalized = moodTitle.lowercase()
    return when {
        "relax" in normalized || "chill" in normalized || "calm" in normalized ->
            Color(0xFF0F766E) to Color(0xFF1E3A5F)
        "sad" in normalized || "trist" in normalized || "melanch" in normalized ->
            Color(0xFF284664) to Color(0xFF1D2D3E)
        "energ" in normalized || "workout" in normalized || "entren" in normalized || "party" in normalized || "fiesta" in normalized ->
            Color(0xFFC2410C) to Color(0xFFD95B16)
        "sleep" in normalized || "dorm" in normalized || "night" in normalized || "noche" in normalized ->
            Color(0xFF1C3554) to Color(0xFF142136)
        "romanc" in normalized || "love" in normalized || "amor" in normalized ->
            Color(0xFFBE185D) to Color(0xFF7A1026)
        "focus" in normalized || "concentr" in normalized || "study" in normalized ->
            Color(0xFF0E7490) to Color(0xFF1E4068)
        else -> Color(0xFF334155) to Color(0xFF1E293B)
    }
}

private val shelfRequests = kotlinx.coroutines.sync.Semaphore(2)

private fun ShelfItem.discoveryKey() = videoId?.takeIf { it.isNotBlank() }
    ?: browseId?.takeIf { it.isNotBlank() } ?: "$title|$subtitle"

private class DiscoveryPage<T>(val seed: List<T>, val source: String?, val params: String?) {
    var rows by mutableStateOf(seed)
    var token by mutableStateOf<String?>(null)
    var exhausted = source.isNullOrBlank()
    val visited = hashSetOf<String?>()
}

@Composable
private fun shelfWindow(
    seed: List<ShelfItem>,
    shelf: HomeShelf?,
    state: LazyListState,
    cache: MutableMap<String, DiscoveryPage<ShelfItem>>,
    key: String,
): List<ShelfItem> = discoveryWindow(
    seed, shelf, state, 1, ShelfItem::discoveryKey,
    { it.takeUnless { item -> item.isVideo && AppSettings.hideHomeVideos.value } }, cache, key,
)

@Composable
private fun <T : Any> discoveryWindow(
    seed: List<T>,
    shelf: HomeShelf?,
    state: LazyListState,
    perColumn: Int,
    identity: (T) -> String,
    convert: (ShelfItem) -> T?,
    cache: MutableMap<String, DiscoveryPage<T>>? = null,
    key: String = "",
): List<T> {
    val source = shelf?.moreBrowseId
    val params = shelf?.moreParams
    val base = remember(seed) { seed.distinctBy(identity).take(500) }
    val window = remember(base, source, params, cache, key) {
        cache?.get(key)?.takeIf { it.seed == base && it.source == source && it.params == params }
            ?: DiscoveryPage(base, source, params).also { cache?.put(key, it) }
    }
    val nearEnd by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            state.canScrollBackward && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - (4 / perColumn)
        }
    }
    LaunchedEffect(nearEnd, window, window.rows.size, window.token) {
        if (!nearEnd) return@LaunchedEffect
        with(window) {
            if (source != null && !exhausted && rows.size < 500 && token !in visited) {
                val page = shelfRequests.withPermit {
                    com.music.aurelis.data.YtMusicRepository.homeShelfPage(source, params, token)
                }.getOrNull() ?: return@LaunchedEffect
                visited.add(token)
                val combined = (rows + page.items.mapNotNull(convert)).distinctBy(identity).take(500)
                exhausted = page.continuation.isNullOrBlank() || page.continuation in visited ||
                    (combined.size == rows.size && token != null) || visited.size >= 32
                rows = combined
                token = page.continuation
            }
        }
    }
    return window.rows
}
