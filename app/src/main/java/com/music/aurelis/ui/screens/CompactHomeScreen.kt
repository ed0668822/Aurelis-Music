// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import com.music.aurelis.ui.components.LocalCrimsonTopBarActionsWidth
import com.music.aurelis.ui.components.TopBarContentHeight
import android.os.SystemClock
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import coil3.compose.AsyncImage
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
import com.music.aurelis.data.model.forEditorialSections
import com.music.aurelis.data.model.withoutVideos
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.model.TopPickMood
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.LocalMusicIntelligence
import com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator
import com.music.aurelis.ui.components.AppleMusicTopSongsList
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactHeroPortraitCard
import com.music.aurelis.ui.components.EditorialArtistSpotlightRow
import com.music.aurelis.ui.components.EditorialChipRow
import com.music.aurelis.ui.components.EditorialTonalIconButton
import com.music.aurelis.ui.components.editorialAdaptiveColumns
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
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.components.crimsonHeading
import java.util.Calendar

private data class HomeHeroMixCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val badge: String? = null,
    val fallbackColors: List<Color>,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactHomeScreen(
    state: UiState<List<HomeShelf>>,
    offlineBanner: String?,
    listState: LazyListState,
    currentSong: Song?,
    isPlaying: Boolean,
    title: String,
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
    showDailyPicks: Boolean,
    newReleaseShelves: List<HomeShelf>,
    libraryShelves: List<HomeShelf>,
    localAlbums: List<ShelfItem>,
    favorites: List<Song>,
    dailyPicksTaste: DailyPicksTaste,
    replaySummary: ReplaySummary?,
    onOpenReplay: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onShowAllShelf: (HomeShelf) -> Unit = {},
    onPlayFavorites: (List<Song>, String) -> Unit,
    intelligenceMixTitle: String,
    onPlayIntelligenceMix: (List<Song>, String) -> Unit,
    onMoodsShowAll: () -> Unit,
    chips: List<HomeChip> = emptyList(),
    selectedChip: HomeChip? = null,
    onChipClick: (HomeChip?) -> Unit = {},
    onCustomizeLayout: (List<HomeSectionPref>) -> Unit = {},
    onNaturalSectionsChanged: (List<HomeSectionPref>) -> Unit = {},
    localSongs: List<Song> = emptyList(),
    hideRecents: Boolean = false,
    hideVideos: Boolean = false,
    hideMoods: Boolean = false,
    onOpenListenTogether: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val online = offlineBanner == null
    val shelves = remember(state, online, hideVideos, hideRecents) {
        val available = if (online) (state as? UiState.Success)?.data.orEmpty() else emptyList()
        val visible = if (hideVideos) available.withoutVideos() else available
        visible.filterNot { shelf ->
            val titleKey = IntelligenceFeedRanker.genreKey(shelf.title)
            (hideRecents && IntelligenceFeedRanker.isRecentsOrHistoryShelf(shelf.title)) ||
                titleKey == "from the community" || titleKey == "de la comunidad"
        }
    }
    val availableFavorites = remember(favorites, online, hideVideos) {
        homePlayableSongs(favorites, online, hideVideos)
    }
    val availableLocal = remember(localSongs, online, hideVideos) {
        homePlayableSongs(localSongs, online, hideVideos).take(120)
    }

    // Identify authentic Recents / Listen Again and Quick Picks shelves without stealing unrelated YT Music shelves.
    val recentShelf = remember(shelves) {
        shelves.firstOrNull { shelf ->
            IntelligenceFeedRanker.isRecentsOrHistoryShelf(shelf.title)
        }
    }
    val topMusicShelf = remember(shelves) {
        shelves.firstOrNull { shelf ->
            IntelligenceFeedRanker.isTopMusicOrChartShelf(shelf.title) &&
                shelf.items.any { it.videoId != null }
        }
    }
    val quickPicksShelf = remember(shelves, recentShelf, topMusicShelf, signedIn) {
        if (!signedIn && topMusicShelf != null) {
            topMusicShelf
        } else {
            shelves.firstOrNull { shelf ->
                val lower = shelf.title.lowercase()
                (lower.contains("quick") || lower.contains("pick") ||
                    lower.contains("selecci") || lower.contains("rápid") ||
                    lower.contains("speed")) && shelf.items.any { it.videoId != null }
            } ?: topMusicShelf ?: shelves.firstOrNull { shelf ->
                shelf != recentShelf &&
                    !IntelligenceFeedRanker.isRecentsOrHistoryShelf(shelf.title) &&
                    !IntelligenceFeedRanker.isMusicVideoShelf(shelf.title) &&
                    shelf.items.count { it.videoId != null && !it.isVideo } >= 3
            }
        }
    }

    // History and library are different sources; hiding history must not
    // repopulate it with a library fallback.
    val recentItems = remember(recentShelf, hideRecents) {
        if (hideRecents) emptyList()
        else recentShelf?.items.orEmpty().distinctBy(::homeShelfItemKey).take(12)
    }

    val globalIntelligence by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val homeIntelligence by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val onlineIntelligence by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val aiEnabled = globalIntelligence && homeIntelligence
    val aiOnlineEnabled = aiEnabled && onlineIntelligence && online
    val taste = remember(dailyPicksTaste, online, hideVideos, aiEnabled) {
        dailyPicksTaste.copy(
            intelligenceMix = if (aiEnabled) homePlayableSongs(dailyPicksTaste.intelligenceMix, online, hideVideos) else emptyList(),
            genreMixes = dailyPicksTaste.genreMixes.mapValues { (_, tracks) ->
                homePlayableSongs(tracks, online, hideVideos)
            }.filterValues { it.size >= 3 },
            artistMixes = dailyPicksTaste.artistMixes.mapValues { (_, tracks) ->
                homePlayableSongs(tracks, online, hideVideos)
            }.filterValues { it.size >= 3 },
            localMoodMixes = dailyPicksTaste.localMoodMixes.mapValues { (_, tracks) ->
                homePlayableSongs(tracks, online, hideVideos)
            }.filterValues { it.size >= 3 },
        )
    }
    val intelligenceSnapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val publishedArtists by Aui2SurfaceCoordinator.preferredArtists.collectAsStateWithLifecycle()
    val publishedGenres by Aui2SurfaceCoordinator.preferredGenres.collectAsStateWithLifecycle()

    val homeRanker = remember(aiEnabled, intelligenceSnapshot) {
        if (aiEnabled && intelligenceSnapshot.tracks.isNotEmpty()) {
            LocalMusicIntelligence.prepare(
                snapshot = intelligenceSnapshot,
                enabled = true,
                nowMs = SystemClock.elapsedRealtime(),
                budget = IntelligenceBudget(64, 64),
            )
        } else {
            null
        }
    }

    val userPreferredArtists = remember(publishedArtists, favorites, replaySummary, recentItems, aiEnabled) {
        buildSet {
            if (aiEnabled) addAll(publishedArtists.filterNot(InnertubeParser::isNoiseArtistToken))
            favorites.mapNotNullTo(this) { it.artist.takeUnless(InnertubeParser::isNoiseArtistToken) }
            replaySummary?.songs.orEmpty().mapNotNullTo(this) { it.song.artist.takeUnless(InnertubeParser::isNoiseArtistToken) }
            recentItems
                .filter { it.videoId != null || !it.artist.isNullOrBlank() }
                .mapNotNullTo(this) { InnertubeParser.artistOf(it).takeUnless(InnertubeParser::isNoiseArtistToken) }
        }
    }
    val replayLearnedGenres = remember(replaySummary) { ListeningStats.learnedGenres() }
    val userPreferredGenres = remember(publishedGenres, replaySummary, replayLearnedGenres, aiEnabled) {
        ((if (aiEnabled) publishedGenres else emptyList()) + replaySummary?.genres.orEmpty().map { it.title } + replayLearnedGenres)
            .distinctBy(IntelligenceFeedRanker::genreKey)
    }

    val hasPersonalProfile = signedIn || userPreferredArtists.isNotEmpty() || (aiEnabled && intelligenceSnapshot.tracks.isNotEmpty())

    val rankedHomeFeed = remember(
        signedIn, hasPersonalProfile, selectedChip, shelves, newReleaseShelves, recentShelf, quickPicksShelf, topMusicShelf,
        availableFavorites, availableLocal, replaySummary, taste, recentItems, aiEnabled, aiOnlineEnabled, online, hideVideos,
        userPreferredArtists, userPreferredGenres, intelligenceSnapshot, homeRanker,
    ) {
        val recentIds = recentItems.mapNotNull { it.videoId }.toSet()
        val recentKeys = recentItems.map { item ->
            IntelligenceFeedRanker.normalizedTrackKey(item.title, InnertubeParser.artistOf(item))
        }.filter { it.isNotEmpty() }.toSet()
        val favoriteIds = availableFavorites.mapTo(HashSet()) { it.videoId }
        val knownSongs = buildList {
            addAll(availableFavorites)
            replaySummary?.songs.orEmpty().mapTo(this) { it.song }
            recentItems.mapNotNullTo(this, InnertubeParser::songFromShelfItem)
        }

        val pickSourceShelf = if (!hasPersonalProfile && topMusicShelf != null) topMusicShelf else quickPicksShelf
        val fromShelf = pickSourceShelf?.items.orEmpty().mapNotNull(InnertubeParser::songFromShelfItem)
        val chipShelfSongs = if (selectedChip != null) {
            (fromShelf + shelves.flatMap { it.items }.mapNotNull(InnertubeParser::songFromShelfItem))
                .distinctBy { it.videoId }
        } else {
            emptyList()
        }
        val replaySongs = replaySummary?.songs.orEmpty().map { it.song }
        val rawPool = when {
            !online -> if (selectedChip == null) availableFavorites + availableLocal else emptyList()
            selectedChip != null && chipShelfSongs.isNotEmpty() -> chipShelfSongs
            hasPersonalProfile && aiEnabled && taste.intelligenceMix.isNotEmpty() ->
                fromShelf + taste.intelligenceMix + availableFavorites
            !aiEnabled && (fromShelf.isNotEmpty() || availableFavorites.isNotEmpty() || replaySongs.isNotEmpty()) ->
                // Deterministic standard algorithm: blend shelf picks, favorites, and Replay top tracks
                fromShelf + availableFavorites + replaySongs
            fromShelf.size >= 4 -> fromShelf
            signedIn && fromShelf.isNotEmpty() -> fromShelf
            fromShelf.isNotEmpty() -> fromShelf
            availableFavorites.isNotEmpty() -> availableFavorites + replaySongs
            else -> replaySongs + availableLocal
        }
        val playablePool = homePlayableSongs(rawPool, online, hideVideos).ifEmpty { if (selectedChip == null) availableLocal else emptyList() }
        val uniquePool = if (selectedChip != null || !online) {
            playablePool
        } else {
            IntelligenceFeedRanker.filterStrictRecommendations(
                candidates = playablePool,
                knownSongs = knownSongs,
                preferredArtists = userPreferredArtists,
                preferredGenres = userPreferredGenres,
            )
        }
        val fallbackPool = uniquePool.ifEmpty {
            (if (selectedChip == null) availableLocal else emptyList()).filterNot { homeRanker?.isExplicitlyRejected(homeSongKey(it)) == true }
        }
        val withoutRecents = fallbackPool.filter { song ->
            song.videoId !in recentIds &&
                IntelligenceFeedRanker.normalizedTrackKey(song.title, song.artist) !in recentKeys
        }
        val dedupedPicks = if (withoutRecents.size >= 4) withoutRecents else fallbackPool

        val usedTitles = setOfNotNull(
            recentShelf?.title?.let(IntelligenceFeedRanker::genreKey),
            pickSourceShelf?.title?.let(IntelligenceFeedRanker::genreKey),
        )
        val candidateShelves = shelves.filter { shelf ->
            val key = IntelligenceFeedRanker.genreKey(shelf.title)
            key.isEmpty() || key !in usedTitles
        }

        val coordinated = Aui2SurfaceCoordinator.rankHomeFeed(
            quickPickCandidates = dedupedPicks,
            shelves = candidateShelves,
            signedIn = signedIn,
            preferredArtists = userPreferredArtists,
            preferredGenres = userPreferredGenres,
            favoriteIds = favoriteIds,
            snapshot = intelligenceSnapshot,
            ranker = homeRanker,
            nowMs = SystemClock.elapsedRealtime(),
            enabled = aiEnabled,
            includeOnline = aiOnlineEnabled,
        )

        val finalQuickPicks = homePlayableSongs(coordinated.quickPicks, online, hideVideos).take(if (signedIn && fromShelf.isNotEmpty()) 8 else 6)
        val seenVideoIds = (recentItems.mapNotNull { it.videoId } + finalQuickPicks.map { it.videoId }).toMutableSet()
        val seenBrowseIds = recentItems.mapNotNull { it.browseId }.toMutableSet()
        val seenTrackKeys = (
            recentItems.map { IntelligenceFeedRanker.normalizedTrackKey(it.title, InnertubeParser.artistOf(it)) } +
                finalQuickPicks.map { IntelligenceFeedRanker.normalizedTrackKey(it.title, it.artist) }
            ).filter { it.isNotEmpty() }.toMutableSet()
        val seenShelfTitles = HashSet<String>(usedTitles)

        val dedupedShelves = coordinated.shelves.mapNotNull { shelf ->
            val shelfKey = IntelligenceFeedRanker.genreKey(shelf.title)
                .ifEmpty { shelf.title.trim().lowercase() }
            if (shelfKey.isNotEmpty() && !seenShelfTitles.add(shelfKey)) return@mapNotNull null
            val filteredItems = shelf.items.filter { item ->
                val vid = item.videoId?.takeIf { it.isNotBlank() }
                val bid = item.browseId?.takeIf { it.isNotBlank() }
                val idOk = when {
                    vid != null -> seenVideoIds.add(vid)
                    bid != null -> seenBrowseIds.add(bid)
                    else -> true
                }
                if (!idOk) return@filter false
                val key = IntelligenceFeedRanker.normalizedTrackKey(
                    item.title,
                    InnertubeParser.artistOf(item),
                )
                key.isEmpty() || seenTrackKeys.add(key)
            }
            if (filteredItems.isEmpty()) null else shelf.copy(items = filteredItems)
        }

        Aui2SurfaceCoordinator.RankedHomeFeed(
            quickPicks = finalQuickPicks,
            shelves = dedupedShelves,
        )
    }

    val quickPickSongs = rankedHomeFeed.quickPicks
    val remainingShelves = rankedHomeFeed.shelves

    // A chart label is justified only by a chart/top-music shelf, not by
    // arbitrary recommendations or new releases.
    val trendingSongs = remember(shelves, quickPickSongs, online, hideVideos, userPreferredArtists, userPreferredGenres, homeRanker) {
        if (!online) emptyList()
        else {
            val picked = quickPickSongs.mapTo(hashSetOf()) { it.videoId }
            val chartItems = shelves.filter { IntelligenceFeedRanker.isTopMusicOrChartShelf(it.title) }
                .flatMap { it.items }.filter { it.videoId != null && !it.isVideo }
                .distinctBy(::homeShelfItemKey)
                .filterNot { item -> item.videoId?.let { it in picked } == true }
            val ranked = IntelligenceFeedRanker.rankExploreItems(
                chartItems, userPreferredArtists, userPreferredGenres, homeRanker,
            )
            homePlayableSongs(ranked.mapNotNull(InnertubeParser::songFromShelfItem), online, hideVideos).take(8)
        }
    }
    // Releases are supplied by the existing ViewModel even for signed-in users.
    val releaseItems = remember(newReleaseShelves, online, hideVideos, userPreferredArtists, userPreferredGenres, homeRanker) {
        if (!online) emptyList()
        else IntelligenceFeedRanker.rankExploreItems(
            newReleaseShelves.flatMap { it.items }
                .filter { (it.browseId != null || it.videoId != null) && (!hideVideos || !it.isVideo) }
                .distinctBy(::homeShelfItemKey),
            userPreferredArtists, userPreferredGenres, homeRanker,
        ).take(24)
    }
    val discoveryDay = rememberHomeDiscoveryDay()
    val dailySongs = remember(discoveryDay, taste, quickPickSongs, shelves, availableFavorites,
        availableLocal, recentItems, replaySummary, online, hideVideos, homeRanker, showDailyPicks, selectedChip) {
        if (!showDailyPicks || selectedChip != null) return@remember emptyList<Song>()
        val known = (availableFavorites + replaySummary?.songs.orEmpty().map { it.song })
            .mapTo(hashSetOf(), ::homeSongKey)
        recentItems.mapNotNullTo(known) { it.videoId }
        val candidates = (taste.intelligenceMix + quickPickSongs +
            shelves.asSequence().flatMap { it.items.asSequence() }
                .mapNotNull(InnertubeParser::songFromShelfItem).take(100).toList() +
            availableLocal + availableFavorites)
            .filterNot { homeRanker?.isExplicitlyRejected(homeSongKey(it)) == true }
        buildHomeDailyMix(discoveryDay, candidates, known, online, hideVideos)
    }

    val ytMixItems = remember(shelves, signedIn, userPreferredArtists, userPreferredGenres, aiEnabled, homeRanker) {
        if (!signedIn || !online) emptyList()
        else {
            val mixShelves = shelves.filter { IntelligenceFeedRanker.isPersonalizedMixShelf(it.title) }
            val candidates = mixShelves.flatMap { shelf ->
                shelf.items
                    .filter { !it.browseId.isNullOrBlank() || !it.videoId.isNullOrBlank() }
                    .map { item -> shelf.title to item }
            }.distinctBy { (_, item) -> item.browseId ?: item.videoId ?: item.title }
            if (candidates.isEmpty()) emptyList()
            else {
                val rankedItems = IntelligenceFeedRanker.rankExploreItems(
                    items = candidates.map { it.second },
                    preferredArtists = userPreferredArtists,
                    preferredGenres = userPreferredGenres,
                    ranker = if (aiEnabled) homeRanker else null,
                )
                val shelfByKey = candidates.associate { (shelfTitle, item) ->
                    (item.browseId ?: item.videoId ?: item.title) to shelfTitle
                }
                rankedItems.take(4).map { item ->
                    val sourceTitle = shelfByKey[item.browseId ?: item.videoId ?: item.title].orEmpty()
                    sourceTitle to item
                }
            }
        }
    }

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
    val favoritesLabel = stringResource(R.string.compact_mix_favorites)
    val updatedTodayLabel = stringResource(R.string.compact_mix_updated_today)
    val chillLabel = stringResource(R.string.compact_mix_chill)
    val energyLabel = stringResource(R.string.compact_mix_energy)

    val quickPicksLabel = stringResource(R.string.auto_quick_picks)
    val replayCard = HomeHeroMixCard(
        id = "hero:replay",
        title = replayTitle,
        subtitle = replaySubtitle,
        artworkUrl = replaySummary?.songs?.firstOrNull()?.song?.thumbnailUrl
            ?: availableFavorites.firstOrNull()?.thumbnailUrl,
        badge = replayBadge,
        fallbackColors = listOf(Color(0xFF232634), Color(0xFF121319)),
        onClick = onOpenReplay,
    )
    val heroCards = buildList {
        val rankedMix = taste.intelligenceMix
        if (rankedMix.isNotEmpty()) {
            add(HomeHeroMixCard("hero:intelligence", intelligenceMixTitle, updatedTodayLabel,
                rankedMix.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl, "AI",
                listOf(Color(0xFF202533), Color(0xFF111318))) {
                onPlayIntelligenceMix(rankedMix, intelligenceMixTitle)
            })
        } else if (quickPickSongs.isNotEmpty()) {
            add(HomeHeroMixCard("hero:standard_mix", quickPicksLabel, updatedTodayLabel,
                quickPickSongs.firstOrNull()?.thumbnailUrl, null,
                listOf(Color(0xFF22242C), Color(0xFF121317))) {
                onPlayIntelligenceMix(quickPickSongs, quickPicksLabel)
            })
        }
        ytMixItems.forEachIndexed { index, (sourceShelf, item) ->
            add(HomeHeroMixCard("hero:ytmix:" + (item.browseId ?: item.videoId ?: index),
                item.title, item.subtitle.ifBlank { sourceShelf }, item.thumbnailUrl, null,
                listOf(Color(0xFF1F232E), Color(0xFF121317))) {
                onItemClick(item, sourceShelf.ifBlank { item.title })
            })
        }
        if (availableFavorites.isNotEmpty()) {
            add(HomeHeroMixCard("hero:favorites", favoritesLabel, updatedTodayLabel,
                availableFavorites.firstOrNull()?.thumbnailUrl, null,
                listOf(Color(0xFF282230), Color(0xFF131218))) {
                onPlayFavorites(availableFavorites, favoritesLabel)
            })
        }
        taste.genreMixes.entries.take(3).forEach { (genre, tracks) ->
            add(HomeHeroMixCard("hero:genre:" + genre, genre, updatedTodayLabel,
                tracks.firstOrNull()?.thumbnailUrl, null,
                listOf(Color(0xFF33262C), Color(0xFF141417))) {
                onPlayIntelligenceMix(tracks, genre)
            })
        }
    }
    val artistCards = taste.artistMixes.entries.take(4).map { (artist, tracks) ->
        HomeHeroMixCard("hero:artist:" + artist, artist, updatedTodayLabel,
            tracks.firstOrNull()?.thumbnailUrl, null,
            listOf(Color(0xFF292330), Color(0xFF151419))) {
            onPlayIntelligenceMix(tracks, artist)
        }
    }
    val providerMoodShelves = remember(shelves) {
        shelves.filter { shelf ->
            val key = IntelligenceFeedRanker.genreKey(shelf.title)
            listOf("chill", "relax", "sleep", "calm", "descanso", "relaj", "tranquil").any { it in key }
        }
    }
    val moodCards = buildList {
        taste.localMoodMixes[TopPickMood.RELAX]?.let { tracks ->
            add(HomeHeroMixCard("hero:chill", chillLabel, updatedTodayLabel,
                tracks.firstOrNull()?.thumbnailUrl, null,
                listOf(Color(0xFF134047), Color(0xFF10191E))) {
                onPlayIntelligenceMix(tracks, chillLabel)
            })
        }
        taste.localMoodMixes[TopPickMood.ENERGY]?.let { tracks ->
            add(HomeHeroMixCard("hero:energy", energyLabel, updatedTodayLabel,
                tracks.firstOrNull()?.thumbnailUrl, null,
                listOf(Color(0xFF5C2810), Color(0xFF1E1410))) {
                onPlayIntelligenceMix(tracks, energyLabel)
            })
        }
        providerMoodShelves.flatMap { shelf -> shelf.items.map { shelf.title to it } }
            .distinctBy { (_, item) -> homeShelfItemKey(item) }.take(4)
            .forEach { (label, item) ->
                if (item.browseId != null || item.videoId != null) {
                    add(HomeHeroMixCard("hero:mood:" + homeShelfItemKey(item), item.title,
                        item.subtitle.ifBlank { label }, item.thumbnailUrl, null,
                        listOf(Color(0xFF134047), Color(0xFF10191E))) { onItemClick(item, label) })
                }
            }
    }

    // Trigger infinite pagination as the user approaches the bottom of the feed.
    val shouldLoadMore by remember(listState, shelves.size, loadingMore) {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 4 && lastVisible >= info.totalItemsCount - 3 && !loadingMore
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && online && selectedChip == null && state is UiState.Success) {
            onLoadMore()
        }
    }

    // Warm Coil's memory/disk cache for above-the-fold Home covers so cached
    // artwork renders immediately with zero placeholder flash.
    val platformContext = LocalPlatformContext.current
    val prefetchTargets = remember(heroCards.map { it.artworkUrl }, recentItems, quickPickSongs, online) {
        buildList {
            heroCards.take(4).forEach { card ->
                card.artworkUrl.artworkAt(CARD_ART_PX)?.let { add(it to CARD_ART_PX) }
            }
            recentItems.take(4).forEach { item ->
                item.thumbnailUrl.artworkAt(CARD_ART_PX)?.let { add(it to CARD_ART_PX) }
            }
            quickPickSongs.take(4).forEach { song ->
                song.thumbnailUrl.artworkAt(ROW_ART_PX)?.let { add(it to ROW_ART_PX) }
            }
        }.distinctBy { it.first }
    }
    LaunchedEffect(prefetchTargets, online) {
        if (prefetchTargets.isEmpty() || !online) return@LaunchedEffect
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
    val homeSpeedDial by AppSettings.homeSpeedDial.collectAsStateWithLifecycle()
    val hideHomeChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()

    val speedDialTitle = stringResource(R.string.speed_dial)
    val mixesReplayTitle = stringResource(R.string.home_editorial_mixes)
    val recentlyPlayedTitle = stringResource(R.string.compact_recently_played)
    val recommendationsTitle = stringResource(R.string.auto_quick_picks)
    val legacyTrendingTitle = stringResource(R.string.compact_home_trending_top_artists)
    val trendingTitle = stringResource(R.string.home_editorial_trending)
    val artistTitle = stringResource(R.string.home_editorial_artists)
    val moodTitle = stringResource(R.string.home_editorial_mood)
    val releasesTitle = stringResource(R.string.shelf_new_releases)
    val discoveryTitle = stringResource(R.string.home_editorial_daily)
    val discoveryMixTitle = stringResource(R.string.home_editorial_daily_mix)
    val listenTogetherTitle = stringResource(R.string.listen_together)
    val listenTogetherSubtitle = stringResource(R.string.listen_together_subtitle)
    val replaySectionTitle = stringResource(R.string.replay)

    val speedDialItems = remember(recentItems, availableFavorites, availableLocal, quickPickSongs, libraryShelves, localAlbums, online, hideVideos) {
        val collections = if (online) libraryShelves.flatMap { it.items } + localAlbums else localAlbums
        homeQuickTiles(recentItems,
            homePlayableSongs(availableFavorites + quickPickSongs + availableLocal, online, hideVideos),
            collections.filter { it.browseId != null && (!hideVideos || !it.isVideo) })
    }
    val relatedArtistItems = remember(remainingShelves, userPreferredArtists, online, homeRanker) {
        if (!online || userPreferredArtists.isEmpty()) emptyList()
        else {
            val artistKeys = userPreferredArtists.map(IntelligenceFeedRanker::genreKey).toSet()
            remainingShelves.flatMap { it.items }.filter { item ->
                item.browseId != null && !item.isVideo &&
                    IntelligenceFeedRanker.genreKey(InnertubeParser.artistOf(item)) in artistKeys &&
                    homeRanker?.isExplicitlyRejected(homeShelfItemKey(item)) != true
            }.distinctBy(::homeShelfItemKey).take(12)
        }
    }
    // Avoid showing identical provider cards again beneath the dedicated areas.
    // On a selected chip preserve the provider's complete filtered feed.
    val editorialShelves = remember(remainingShelves, selectedChip, releaseItems, trendingSongs,
        ytMixItems, providerMoodShelves, relatedArtistItems, hideMoods, showDailyPicks) {
        if (selectedChip != null) remainingShelves
        else {
            val consumed = if (showDailyPicks) relatedArtistItems + ytMixItems.map { it.second } +
                (if (!hideMoods) providerMoodShelves.flatMap { it.items } else emptyList()) else emptyList()
            val usedIds = (releaseItems + consumed).mapTo(hashSetOf(), ::homeShelfItemKey)
            usedIds.addAll(trendingSongs.map { it.videoId })
            remainingShelves.mapNotNull { shelf ->
                val isMood = providerMoodShelves.any { it.title == shelf.title }
                if (isMood && (hideMoods || showDailyPicks)) null
                else {
                    val items = shelf.items.filterNot { homeShelfItemKey(it) in usedIds }
                    if (items.isEmpty()) null else shelf.copy(items = items)
                }
            }
        }
    }
    val shelvesByKey = remember(editorialShelves) {
        editorialShelves.associateBy { HomeLayout.shelfKey(it.title) }
    }

    // Default order follows the discovery journey; saved custom order stays
    // authoritative via HomeLayout.arrange. Render only sections with content.
    val naturalSections = buildList {
        if (quickPickSongs.isNotEmpty()) add(HomeSectionPref(HomeLayout.QUICK_PICKS, recommendationsTitle))
        if (selectedChip == null) {
            if (homeSpeedDial && speedDialItems.isNotEmpty()) add(HomeSectionPref(HomeLayout.SPEED_DIAL, speedDialTitle))
            if (onOpenListenTogether != null) add(HomeSectionPref(HomeLayout.LISTEN_TOGETHER, listenTogetherTitle))
            if (trendingSongs.isNotEmpty()) add(HomeSectionPref(HomeLayout.TRENDING_SONGS, trendingTitle))
            if (showDailyPicks && (artistCards.isNotEmpty() || relatedArtistItems.isNotEmpty())) {
                add(HomeSectionPref(HomeLayout.RELATED_ARTISTS, artistTitle))
            }
            if (showDailyPicks && heroCards.isNotEmpty()) add(HomeSectionPref(HomeLayout.MIXES_REPLAY, mixesReplayTitle))
            if (showDailyPicks && !hideMoods && moodCards.isNotEmpty()) {
                add(HomeSectionPref(HomeLayout.FIND_YOUR_MOOD, moodTitle))
            }
            if (releaseItems.isNotEmpty()) add(HomeSectionPref(HomeLayout.NEW_RELEASES, releasesTitle))
            if (showDailyPicks && dailySongs.isNotEmpty()) add(HomeSectionPref(HomeLayout.DAILY_DISCOVERY, discoveryTitle))
            if (showDailyPicks) add(HomeSectionPref(HomeLayout.REPLAY, replaySectionTitle))
            if (!hideRecents && (recentlyPlayedLoading || recentItems.isNotEmpty())) {
                add(HomeSectionPref(HomeLayout.RECENTS, recentlyPlayedTitle))
            }
        }
        editorialShelves.forEach { shelf ->
            add(HomeSectionPref(HomeLayout.shelfKey(shelf.title), shelf.title))
        }
    }

    LaunchedEffect(naturalSections, selectedChip) {
        if (selectedChip == null) onNaturalSectionsChanged(naturalSections)
    }

    val effectiveLayout = remember(homeLayout, selectedChip, legacyTrendingTitle) {
        if (selectedChip != null) HomeLayout.Default else homeLayout.forEditorialSections(legacyTrendingTitle)
    }
    val orderedSections = remember(effectiveLayout, naturalSections) {
        effectiveLayout.arrange(naturalSections)
    }

    ProvideSharedShimmerClock {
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
                artwork = recentItems.firstOrNull()?.thumbnailUrl ?: quickPickSongs.firstOrNull()?.thumbnailUrl,
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(CompactSpacing.Section),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("compact_home_list"),
                header = {
                    // Brand Header: ic_logo + Aurelis wordmark + optional neutral Replay year pill
                    CompactHomeBrandHeader(
                        currentYear = currentYear,
                        hasReplayData = replaySummary != null && replaySummary.hasRecordedListening,
                        replayContentDescription = replayTitle,
                        onOpenReplay = onOpenReplay,
                        festiveLogo = festiveLogo,
                        onFestiveLogoClick = onFestiveLogoClick,
                        onCustomizeClick = if (selectedChip == null) ({ onCustomizeLayout(naturalSections) }) else null,
                    )
                },
            ) {

                // Mood / Activity Filter Chips
                if (!hideHomeChips && chips.isNotEmpty()) {
                    item(key = "home:chips", contentType = "chips") {
                        EditorialChipRow(
                            items = chips,
                            selected = chips.firstOrNull { it.params == selectedChip?.params },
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

                // Status rows are independent from data already available locally.
                // This keeps Replay, local picks and private room access reachable
                // when the remote feed is loading, empty, or unavailable.
                when (state) {
                    is UiState.Loading -> if (online && quickPickSongs.isEmpty()) {
                        item(key = "home:skeleton_shelves", contentType = "skeleton_shelf") {
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(title = recommendationsTitle)
                                CompactSkeletonRow(cardWidth = 156.dp, cardAspectRatio = 1f, count = 3)
                            }
                        }
                    }
                    is UiState.Error -> {
                        item(key = "home:error", contentType = "empty_card") {
                            CompactEmptyCard(title = state.message,
                                actionLabel = stringResource(R.string.try_again), onAction = onRetry)
                        }
                    }
                    is UiState.Success -> Unit
                }
                if (selectedChip != null && state is UiState.Success) {
                    item(key = "home:mood_hero:" + selectedChip.params, contentType = "hero_banner") {
                        CompactMoodEditorialHero(
                            moodTitle = selectedChip.title, subtitle = recommendationsTitle,
                            canPlay = quickPickSongs.isNotEmpty(),
                            onPlayClick = { onSongClick(quickPickSongs, 0, selectedChip.title) },
                        )
                    }
                }
                orderedSections.forEach { section ->
                            when (section.key) {
                                HomeLayout.SPEED_DIAL -> if (selectedChip == null && speedDialItems.isNotEmpty()) {
                                    item(key = "home:speed_dial", contentType = "speed_dial") {
                                        CompactSpeedDialSection(
                                            title = speedDialTitle,
                                            items = speedDialItems,
                                            onTileClick = { tile ->
                                                val song = tile.song
                                                if (song != null) onSongClick(listOf(song), 0, speedDialTitle)
                                                else onItemClick(tile.item, speedDialTitle)
                                            },
                                            onTileLongPress = { tile ->
                                                val song = tile.song
                                                if (song != null) onSongLongPress(song) else onItemLongPress(tile.item)
                                            },
                                        )
                                    }
                                }

                                HomeLayout.LISTEN_TOGETHER -> onOpenListenTogether?.let { open ->
                                    item(key = "home:listen_together", contentType = "private_room") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                                            CompactSectionHeader(title = listenTogetherTitle, showChevron = true, onActionClick = open)
                                            HomeEditorialFeatureCard(stringResource(R.string.listen_together_landing_title), listenTogetherSubtitle, null,
                                                onClick = open, modifier = Modifier.testTag("home_listen_together_private"))
                                        }
                                    }
                                }

                                HomeLayout.MIXES_REPLAY -> if (heroCards.isNotEmpty()) {
                                    item(key = "home:mixes_replay", contentType = "hero_carousel") {
                                        CompactMixesReplaySection(mixesReplayTitle, heroCards, onMoodsShowAll = null)
                                    }
                                }

                                HomeLayout.RELATED_ARTISTS -> {
                                    item(key = "home:related_artists", contentType = "related_artists") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            if (artistCards.isNotEmpty()) {
                                                CompactMixesReplaySection(artistTitle, artistCards, onMoodsShowAll = null,
                                                    testTag = "home_related_artists_mixes")
                                            }
                                            if (relatedArtistItems.isNotEmpty()) {
                                                if (artistCards.isEmpty()) CompactSectionHeader(
                                                    title = artistTitle, showChevron = true,
                                                    onActionClick = { onShowAllShelf(HomeShelf(artistTitle, relatedArtistItems)) })
                                                HomeDiscoveryShelfRow(relatedArtistItems, "home_related_artists",
                                                    onClick = { onItemClick(it, artistTitle) }, onLongClick = onItemLongPress)
                                            }
                                        }
                                    }
                                }

                                HomeLayout.FIND_YOUR_MOOD -> if (moodCards.isNotEmpty()) {
                                    item(key = "home:editorial_mood", contentType = "hero_carousel") {
                                        CompactMixesReplaySection(moodTitle, moodCards, onMoodsShowAll,
                                            testTag = "home_mood_carousel")
                                    }
                                }

                                HomeLayout.NEW_RELEASES -> if (releaseItems.isNotEmpty()) {
                                    item(key = "home:new_releases", contentType = "square_shelf") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            CompactSectionHeader(title = releasesTitle, showChevron = true,
                                                onActionClick = { onShowAllShelf(HomeShelf(releasesTitle, releaseItems)) })
                                            HomeDiscoveryShelfRow(releaseItems, "home_new_releases",
                                                onClick = { onItemClick(it, releasesTitle) }, onLongClick = onItemLongPress)
                                        }
                                    }
                                }

                                HomeLayout.DAILY_DISCOVERY -> if (dailySongs.isNotEmpty()) {
                                    item(key = "home:daily_discovery", contentType = "hero_banner") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            val playDaily = { onSongClick(dailySongs, 0, discoveryMixTitle) }
                                            CompactSectionHeader(discoveryTitle, showChevron = true, onActionClick = playDaily)
                                            HomeEditorialFeatureCard(discoveryMixTitle, updatedTodayLabel,
                                                dailySongs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                                                onClick = playDaily, modifier = Modifier.testTag("home_daily_discovery"), play = true)
                                        }
                                    }
                                }

                                HomeLayout.REPLAY -> {
                                    item(key = "home:replay", contentType = "hero_banner") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            CompactSectionHeader(replaySectionTitle, showChevron = true, onActionClick = onOpenReplay)
                                            HomeEditorialFeatureCard(replayBadge, replayCard.subtitle, replayCard.artworkUrl,
                                                onClick = replayCard.onClick, modifier = Modifier.testTag("home_hero_hero:replay"))
                                        }
                                    }
                                }

                                HomeLayout.RECENTS -> if (!hideRecents && selectedChip == null && (recentlyPlayedLoading || recentItems.isNotEmpty())) {
                                    item(key = "home:recently_played", contentType = "square_shelf") {
                                        val shelfLabel = recentShelf?.title?.takeIf { it.isNotBlank() }
                                            ?: recentlyPlayedTitle
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            CompactSectionHeader(
                                                title = recentlyPlayedTitle,
                                                showChevron = true,
                                                onActionClick = onOpenHistory,
                                            )
                                            if (recentlyPlayedLoading && recentItems.isEmpty()) {
                                                CompactSkeletonRow(cardWidth = 152.dp, cardAspectRatio = 1f)
                                            } else {
                                                val recentRowState = rememberLazyListState()
                                                LazyRow(
                                                    state = recentRowState,
                                                    flingBehavior = rememberSnapFlingBehavior(lazyListState = recentRowState),
                                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                                    modifier = Modifier.testTag("home_recent_carousel"),
                                                ) {
                                                    items(
                                                        items = recentItems,
                                                        key = { "recent:${it.browseId ?: it.videoId ?: it.title}:${it.subtitle}" },
                                                        contentType = { "square_card" },
                                                    ) { item ->
                                                        CompactSquareCard(
                                                            title = item.title,
                                                            subtitle = item.subtitle,
                                                            artworkUrl = item.thumbnailUrl,
                                                            isCircular = item.browseId?.startsWith("UC") == true,
                                                            onClick = { onItemClick(item, shelfLabel) },
                                                            onLongPress = { onItemLongPress(item) },
                                                            modifier = Modifier.width(166.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                HomeLayout.QUICK_PICKS -> if (quickPickSongs.isNotEmpty()) {
                                    item(key = "home:quick_picks", contentType = "top_songs") {
                                        val isCurrentRow = remember(quickPickSongs, currentSong) {
                                            playingRowMatcher(quickPickSongs, currentSong)
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                                            CompactSectionHeader(
                                                title = recommendationsTitle,
                                                showChevron = true,
                                                onActionClick = { onSongClick(quickPickSongs, 0, recommendationsTitle) },
                                                modifier = Modifier.testTag("home_quick_picks_play_all"),
                                            )
                                            AppleMusicTopSongsList(
                                                songs = quickPickSongs,
                                                isCurrentRow = isCurrentRow,
                                                isPlaying = isPlaying,
                                                showRank = false,
                                                showDuration = true,
                                                onSongClick = { index ->
                                                    quickPickSongs.getOrNull(index)?.let {
                                                        ListeningStats.rememberRecommendationGenres(it, userPreferredGenres)
                                                    }
                                                    onSongClick(quickPickSongs, index, recommendationsTitle)
                                                },
                                                onSongMoreClick = onSongLongPress,
                                            )
                                        }
                                    }
                                }

                                HomeLayout.TRENDING_SONGS -> if (trendingSongs.isNotEmpty()) {
                                    item(key = "home:trending_songs", contentType = "top_songs") {
                                        val matcher = remember(trendingSongs, currentSong) {
                                            playingRowMatcher(trendingSongs, currentSong)
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                                            CompactSectionHeader(trendingTitle, showChevron = true,
                                                onActionClick = { onSongClick(trendingSongs, 0, trendingTitle) })
                                            AppleMusicTopSongsList(
                                                songs = trendingSongs, isCurrentRow = matcher, isPlaying = isPlaying,
                                                showRank = false, showDuration = true,
                                                onSongClick = { onSongClick(trendingSongs, it, trendingTitle) },
                                                onSongMoreClick = onSongLongPress,
                                                modifier = Modifier.testTag("home_trending_songs"),
                                            )
                                        }
                                    }
                                }

                                else -> shelvesByKey[section.key]?.let { shelf ->
                                    item(key = "home:shelf:${shelf.title}", contentType = "square_shelf") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            CompactSectionHeader(
                                                title = shelf.title,
                                                showChevron = true,
                                                onActionClick = { onShowAllShelf(shelf) },
                                            )
                                            if (isEditorialArtistShelf(shelf.items)) {
                                                EditorialArtistSpotlightRow(
                                                    items = shelf.items,
                                                    keyPrefix = shelf.title,
                                                    onItemClick = { item -> onItemClick(item, shelf.title) },
                                                    onItemLongPress = onItemLongPress,
                                                )
                                            } else {
                                                val shelfRowState = rememberLazyListState()
                                                LazyRow(
                                                    state = shelfRowState,
                                                    flingBehavior = rememberSnapFlingBehavior(lazyListState = shelfRowState),
                                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                                ) {
                                                    items(
                                                        items = shelf.items,
                                                        key = { "${shelf.title}:${it.browseId ?: it.videoId ?: it.title}:${it.subtitle}" },
                                                        contentType = { "square_card" },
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
                            }
                        }

                // Sign-in is a separate optional action, not a prerequisite
                // for local listening or daily discovery.
                if (online && state is UiState.Success && !signedIn && shelves.isEmpty()) {
                    item(key = "home:signin", contentType = "empty_card") {
                        CompactEmptyCard(
                            title = stringResource(R.string.personalized_recommendations),
                            subtitle = stringResource(R.string.compact_library_sign_in_banner),
                            actionLabel = stringResource(R.string.sign_in),
                            onAction = onSignIn,
                        )
                    }
                }

                if (loadingMore && online && selectedChip == null) {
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
    onCustomizeClick: (() -> Unit)?,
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
            if (onCustomizeClick != null) {
                EditorialTonalIconButton(
                    icon = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.customize_home),
                    tint = AccentRed,
                    onClick = onCustomizeClick,
                )
            }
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
private fun CompactMixesReplaySection(
    title: String,
    heroCards: List<HomeHeroMixCard>,
    onMoodsShowAll: (() -> Unit)?,
    testTag: String = "home_mixes_carousel",
) {
    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
        CompactSectionHeader(
            title = title,
            showChevron = onMoodsShowAll != null,
            onActionClick = onMoodsShowAll,
        )
        val rowState = rememberLazyListState()
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
            modifier = Modifier.testTag(testTag),
        ) {
            items(heroCards, key = { it.id }, contentType = { "hero_card" }) { card ->
                CompactHeroPortraitCard(
                    title = card.title,
                    subtitle = card.subtitle,
                    artworkUrl = card.artworkUrl,
                    badgeText = card.badge,
                    fallbackColors = card.fallbackColors,
                    width = 172.dp,
                    onClick = card.onClick,
                    modifier = Modifier.testTag("home_hero_${card.id}"),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactSpeedDialSection(
    title: String,
    items: List<HomeQuickTile>,
    onTileClick: (HomeQuickTile) -> Unit,
    onTileLongPress: (HomeQuickTile) -> Unit,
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
            val columns = editorialAdaptiveColumns(maxWidth = maxWidth, compactColumns = 3, maxColumns = 5)
            val rows = remember(items, columns) { items.take(9).chunked(columns) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { tile ->
                            val item = tile.item
                            val tileShape = RoundedCornerShape(10.dp)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .pressScale()
                                    .clip(tileShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .thumbnailBorder(tileShape)
                                    .combinedClickable(
                                        onClick = { onTileClick(tile) },
                                        onLongClick = { onTileLongPress(tile) },
                                    ),
                            ) {
                                AsyncImage(
                                    model = item.thumbnailUrl?.artworkAt(CARD_ART_PX),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colorStops = arrayOf(
                                                    0.42f to Color.Transparent,
                                                    1.0f to Color.Black.copy(alpha = 0.82f),
                                                ),
                                            ),
                                        ),
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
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
                    .size(44.dp)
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

@Composable
private fun HomeDiscoveryShelfRow(
    cards: List<ShelfItem>,
    keyPrefix: String,
    onClick: (ShelfItem) -> Unit,
    onLongClick: (ShelfItem) -> Unit,
) {
    val rowState = rememberLazyListState()
    LazyRow(
        state = rowState,
        flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
        modifier = Modifier.testTag(keyPrefix),
    ) {
        items(cards, key = { keyPrefix + ":" + homeShelfItemKey(it) }, contentType = { "square_card" }) { card ->
            CompactSquareCard(
                title = card.title, subtitle = card.subtitle, artworkUrl = card.thumbnailUrl,
                isCircular = card.browseId?.startsWith("UC") == true,
                onClick = { onClick(card) }, onLongPress = { onLongClick(card) },
                modifier = Modifier.width(156.dp),
            )
        }
    }
}
