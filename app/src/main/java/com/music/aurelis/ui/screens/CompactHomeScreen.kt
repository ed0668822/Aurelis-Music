// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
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
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactPlayPillButton
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.theme.AccentRed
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
    modifier: Modifier = Modifier,
) {
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val shelves = (state as? UiState.Success)?.data.orEmpty()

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

    val recentItems = remember(recentShelf, libraryShelves, localAlbums) {
        val raw = when {
            recentShelf != null && recentShelf.items.isNotEmpty() -> recentShelf.items
            libraryShelves.isNotEmpty() -> libraryShelves.flatMap { it.items }
            else -> localAlbums
        }
        val seenKeys = HashSet<String>()
        raw.filter { item ->
            val id = item.videoId ?: item.browseId
            val artist = InnertubeParser.artistOf(item)
            val semantic = IntelligenceFeedRanker.normalizedTrackKey(item.title, artist)
            val key = semantic.ifEmpty { id ?: item.title.lowercase() }
            seenKeys.add(key)
        }.take(12)
    }

    val aiEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val aiOnlineEnabled by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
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

    val userPreferredArtists = remember(publishedArtists, favorites, replaySummary, recentItems) {
        buildSet {
            addAll(publishedArtists.filterNot(InnertubeParser::isNoiseArtistToken))
            favorites.mapNotNullTo(this) { it.artist.takeUnless(InnertubeParser::isNoiseArtistToken) }
            replaySummary?.songs.orEmpty().mapNotNullTo(this) { it.song.artist.takeUnless(InnertubeParser::isNoiseArtistToken) }
            recentItems
                .filter { it.videoId != null || !it.artist.isNullOrBlank() }
                .mapNotNullTo(this) { InnertubeParser.artistOf(it).takeUnless(InnertubeParser::isNoiseArtistToken) }
        }
    }
    val replayLearnedGenres = remember(replaySummary) { ListeningStats.learnedGenres() }
    val userPreferredGenres = remember(publishedGenres, replaySummary, replayLearnedGenres) {
        (publishedGenres + replaySummary?.genres.orEmpty().map { it.title } + replayLearnedGenres)
            .distinctBy(IntelligenceFeedRanker::genreKey)
    }

    val hasPersonalProfile = signedIn || userPreferredArtists.isNotEmpty() || intelligenceSnapshot.tracks.isNotEmpty()

    val rankedHomeFeed = remember(
        signedIn, hasPersonalProfile, shelves, newReleaseShelves, recentShelf, quickPicksShelf, topMusicShelf,
        favorites, replaySummary, dailyPicksTaste, recentItems, aiEnabled, aiOnlineEnabled,
        userPreferredArtists, userPreferredGenres, intelligenceSnapshot, homeRanker,
    ) {
        val recentIds = recentItems.mapNotNull { it.videoId }.toSet()
        val recentKeys = recentItems.map { item ->
            IntelligenceFeedRanker.normalizedTrackKey(item.title, InnertubeParser.artistOf(item))
        }.filter { it.isNotEmpty() }.toSet()
        val favoriteIds = favorites.mapTo(HashSet()) { it.videoId }
        val knownSongs = buildList {
            addAll(favorites)
            replaySummary?.songs.orEmpty().mapTo(this) { it.song }
            recentItems.mapNotNullTo(this, InnertubeParser::songFromShelfItem)
        }

        val pickSourceShelf = if (!hasPersonalProfile && topMusicShelf != null) topMusicShelf else quickPicksShelf
        val fromShelf = pickSourceShelf?.items.orEmpty().mapNotNull(InnertubeParser::songFromShelfItem)
        val replaySongs = replaySummary?.songs.orEmpty().map { it.song }
        val rawPool = when {
            hasPersonalProfile && aiEnabled && dailyPicksTaste.intelligenceMix.isNotEmpty() ->
                dailyPicksTaste.intelligenceMix + fromShelf + favorites
            !aiEnabled && (fromShelf.isNotEmpty() || favorites.isNotEmpty() || replaySongs.isNotEmpty()) ->
                // Deterministic standard algorithm: blend shelf picks, favorites, and Replay top tracks
                (fromShelf + favorites + replaySongs).distinctBy { it.videoId }
            fromShelf.size >= 4 -> fromShelf
            signedIn && fromShelf.isNotEmpty() -> fromShelf
            fromShelf.isNotEmpty() -> fromShelf
            favorites.isNotEmpty() -> favorites + replaySongs
            else -> replaySongs
        }
        val uniquePool = IntelligenceFeedRanker.filterStrictRecommendations(
            candidates = rawPool,
            knownSongs = knownSongs,
            preferredArtists = userPreferredArtists,
            preferredGenres = userPreferredGenres,
        )
        val withoutRecents = uniquePool.filter { song ->
            song.videoId !in recentIds &&
                IntelligenceFeedRanker.normalizedTrackKey(song.title, song.artist) !in recentKeys
        }
        val dedupedPicks = if (withoutRecents.size >= 4) withoutRecents else uniquePool

        val usedTitles = setOfNotNull(
            recentShelf?.title?.let(IntelligenceFeedRanker::genreKey),
            pickSourceShelf?.title?.let(IntelligenceFeedRanker::genreKey),
        )
        val candidateShelves = if (signedIn && shelves.size >= 2) {
            shelves
        } else {
            shelves + newReleaseShelves
        }.filter { shelf ->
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

        val finalQuickPicks = coordinated.quickPicks.take(if (signedIn && fromShelf.isNotEmpty()) 8 else 6)
        val seenVideoIds = (recentItems.mapNotNull { it.videoId } + finalQuickPicks.map { it.videoId }).toMutableSet()
        val seenBrowseIds = recentItems.mapNotNull { it.browseId }.toMutableSet()
        val seenTrackKeys = (
            recentItems.map { IntelligenceFeedRanker.normalizedTrackKey(it.title, InnertubeParser.artistOf(it)) } +
                finalQuickPicks.map { IntelligenceFeedRanker.normalizedTrackKey(it.title, it.artist) }
            ).filter { it.isNotEmpty() }.toMutableSet()
        val seenShelfTitles = HashSet<String>(usedTitles)

        val dedupedShelves = coordinated.shelves.mapNotNull { shelf ->
            val shelfKey = IntelligenceFeedRanker.genreKey(shelf.title)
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

    val trendingTopArtistItems = remember(
        shelves, newReleaseShelves, replaySummary, userPreferredArtists, userPreferredGenres, aiEnabled, homeRanker,
    ) {
        val topArtists = buildSet {
            replaySummary?.artists.orEmpty().take(10).mapTo(this) { it.title }
            addAll(userPreferredArtists.take(12))
        }
        val allCandidates = (
            shelves.filter { IntelligenceFeedRanker.isTopMusicOrChartShelf(it.title) }.flatMap { it.items } +
                newReleaseShelves.flatMap { it.items } +
                shelves.flatMap { it.items }
            )
            .filter { !it.isVideo && (it.videoId != null || it.browseId != null) }
            .distinctBy { it.videoId ?: it.browseId ?: "${it.title}|${it.subtitle}" }
        val ranked = IntelligenceFeedRanker.rankExploreItems(
            items = allCandidates,
            preferredArtists = topArtists,
            preferredGenres = userPreferredGenres,
            ranker = if (aiEnabled) homeRanker else null,
        )
        ranked.take(14)
    }

    val ytMixItems = remember(shelves, signedIn, userPreferredArtists, userPreferredGenres, aiEnabled, homeRanker) {
        if (!signedIn) emptyList()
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
    val replaySubtitle = if (replaySummary != null && !replaySummary.isEmpty) {
        stringResource(R.string.compact_replay_top_songs_count, replaySummary.distinctSongs.coerceAtLeast(replaySummary.songs.size))
    } else {
        stringResource(R.string.compact_replay_start_listening)
    }
    val favoritesLabel = stringResource(R.string.compact_mix_favorites)
    val updatedTodayLabel = stringResource(R.string.compact_mix_updated_today)
    val chillLabel = stringResource(R.string.compact_mix_chill)
    val energyLabel = stringResource(R.string.compact_mix_energy)

    val quickPicksLabel = stringResource(R.string.auto_quick_picks)
    val heroCards = remember(
        replaySummary, favorites, dailyPicksTaste, shelves, ytMixItems,
        replayTitle, replayBadge, replaySubtitle, favoritesLabel,
        updatedTodayLabel, chillLabel, energyLabel, intelligenceMixTitle,
        quickPicksLabel, aiEnabled, quickPickSongs,
    ) {
        buildList {
            // 1. Always lead with Replay hero card connected to AppRoute.Replay
            val replayArt = replaySummary?.songs?.firstOrNull()?.song?.thumbnailUrl
                ?: favorites.firstOrNull()?.thumbnailUrl
                ?: shelves.firstOrNull()?.items?.firstOrNull()?.thumbnailUrl
            add(
                HomeHeroMixCard(
                    id = "hero:replay",
                    title = replayTitle,
                    subtitle = replaySubtitle,
                    artworkUrl = replayArt,
                    badge = replayBadge,
                    fallbackColors = listOf(Color(0xFF8E142D), Color(0xFF1F0A12)),
                    onClick = onOpenReplay,
                ),
            )

            // 2. Aurelis Intelligence Mix (when AI is on) or deterministic Standard Mix (when AI is off)
            if (aiEnabled && dailyPicksTaste.intelligenceMix.isNotEmpty()) {
                val mixSongs = dailyPicksTaste.intelligenceMix
                add(
                    HomeHeroMixCard(
                        id = "hero:intelligence",
                        title = intelligenceMixTitle,
                        subtitle = updatedTodayLabel,
                        artworkUrl = mixSongs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                        badge = "AI",
                        fallbackColors = listOf(Color(0xFF6B142C), Color(0xFF141117)),
                        onClick = { onPlayIntelligenceMix(mixSongs, intelligenceMixTitle) },
                    ),
                )
            } else if (!aiEnabled && quickPickSongs.isNotEmpty()) {
                add(
                    HomeHeroMixCard(
                        id = "hero:standard_mix",
                        title = quickPicksLabel,
                        subtitle = updatedTodayLabel,
                        artworkUrl = quickPickSongs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                        badge = null,
                        fallbackColors = listOf(Color(0xFF5A1628), Color(0xFF141417)),
                        onClick = { onPlayIntelligenceMix(quickPickSongs, quickPicksLabel) },
                    ),
                )
            }

            // 3. Personalized YouTube Music mixes ordered by Aurelis AI (My Supermix, Discover Mix, etc.)
            ytMixItems.forEachIndexed { idx, (sourceShelf, item) ->
                add(
                    HomeHeroMixCard(
                        id = "hero:ytmix:${item.browseId ?: item.videoId ?: idx}",
                        title = item.title,
                        subtitle = item.subtitle.ifBlank { sourceShelf.ifBlank { updatedTodayLabel } },
                        artworkUrl = item.thumbnailUrl,
                        fallbackColors = listOf(Color(0xFF471828), Color(0xFF141417)),
                        onClick = { onItemClick(item, sourceShelf.ifBlank { item.title }) },
                    ),
                )
            }

            // 4. Mix Favoritos (live favorite tracks)
            if (favorites.isNotEmpty()) {
                add(
                    HomeHeroMixCard(
                        id = "hero:favorites",
                        title = favoritesLabel,
                        subtitle = updatedTodayLabel,
                        artworkUrl = favorites.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                        fallbackColors = listOf(Color(0xFF7A1732), Color(0xFF161318)),
                        onClick = { onPlayFavorites(favorites, favoritesLabel) },
                    ),
                )
            }

            // 5. Local acoustic mood mixes (Chill / Energy)
            dailyPicksTaste.localMoodMixes[TopPickMood.RELAX]?.takeIf { it.isNotEmpty() }?.let { tracks ->
                add(
                    HomeHeroMixCard(
                        id = "hero:chill",
                        title = chillLabel,
                        subtitle = tracks.firstOrNull()?.artist.orEmpty().ifBlank { updatedTodayLabel },
                        artworkUrl = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                        fallbackColors = listOf(Color(0xFF134047), Color(0xFF10191E)),
                        onClick = { onPlayIntelligenceMix(tracks, chillLabel) },
                    ),
                )
            }
            dailyPicksTaste.localMoodMixes[TopPickMood.ENERGY]?.takeIf { it.isNotEmpty() }?.let { tracks ->
                add(
                    HomeHeroMixCard(
                        id = "hero:energy",
                        title = energyLabel,
                        subtitle = tracks.firstOrNull()?.artist.orEmpty().ifBlank { updatedTodayLabel },
                        artworkUrl = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                        fallbackColors = listOf(Color(0xFF5C2810), Color(0xFF1E1410)),
                        onClick = { onPlayIntelligenceMix(tracks, energyLabel) },
                    ),
                )
            }

            // 6. Learned genre mixes
            dailyPicksTaste.genreMixes.entries.take(2).forEach { (genre, tracks) ->
                add(
                    HomeHeroMixCard(
                        id = "hero:genre:$genre",
                        title = genre,
                        subtitle = updatedTodayLabel,
                        artworkUrl = tracks.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                        fallbackColors = listOf(Color(0xFF33262C), Color(0xFF141417)),
                        onClick = { onPlayIntelligenceMix(tracks, genre) },
                    ),
                )
            }

            // 7. If the user has fewer than 3 hero cards, top up from real feed shelves
            if (size < 3) {
                val extraShelf = shelves.firstOrNull { shelf ->
                    shelf.items.any { it.browseId != null }
                }
                extraShelf?.items?.take(3 - size)?.forEachIndexed { idx, item ->
                    add(
                        HomeHeroMixCard(
                            id = "hero:feed:${item.browseId ?: idx}",
                            title = item.title,
                            subtitle = item.subtitle.ifBlank { extraShelf.title },
                            artworkUrl = item.thumbnailUrl,
                            fallbackColors = listOf(Color(0xFF2B2B30), Color(0xFF16161A)),
                            onClick = { onItemClick(item, extraShelf.title) },
                        ),
                    )
                }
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
        if (shouldLoadMore && state is UiState.Success) {
            onLoadMore()
        }
    }

    // Warm Coil's memory/disk cache for above-the-fold Home covers so cached
    // artwork renders immediately with zero placeholder flash.
    val platformContext = LocalPlatformContext.current
    val prefetchTargets = remember(heroCards, recentItems, quickPickSongs) {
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

    ProvideSharedShimmerClock {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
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
                .testTag("compact_home_list"),
        ) {
            // Compact Apple Music Header
            item(key = "home:header", contentType = "header") {
                CompactPageHeader(
                    title = title,
                    trailing = if (festiveLogo) {
                        {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CompactShapes.Pill)
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Pill)
                                    .clickable(onClick = onFestiveLogoClick),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = AccentRed,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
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

            // Priority Section: Tus Mixes y Replay (4:5 portrait hero carousel)
            if (showDailyPicks) {
                item(key = "home:mixes_replay", contentType = "hero_carousel") {
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        CompactSectionHeader(
                            title = stringResource(R.string.compact_home_mixes_replay),
                            leadingIcon = if (aiEnabled) Icons.Rounded.AutoAwesome else null,
                            actionLabel = stringResource(R.string.compact_see_all),
                            showChevron = true,
                            onActionClick = onMoodsShowAll,
                        )
                        val rowState = rememberLazyListState()
                        LazyRow(
                            state = rowState,
                            flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            modifier = Modifier.testTag("home_mixes_carousel"),
                        ) {
                            items(heroCards, key = { it.id }, contentType = { "hero_card" }) { card ->
                                CompactHeroPortraitCard(
                                    title = card.title,
                                    subtitle = card.subtitle,
                                    artworkUrl = card.artworkUrl,
                                    badgeText = card.badge,
                                    fallbackColors = card.fallbackColors,
                                    onClick = card.onClick,
                                    modifier = Modifier.testTag("home_hero_${card.id}"),
                                )
                            }
                        }
                    }
                }
            }

            // Loading / Error / Content sections
            when (state) {
                is UiState.Loading -> {
                    item(key = "home:skeleton_recent", contentType = "skeleton_shelf") {
                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                            CompactSectionHeader(title = stringResource(R.string.compact_recently_played))
                            CompactSkeletonRow(cardWidth = 136.dp, cardAspectRatio = 1f)
                        }
                    }
                    item(key = "home:skeleton_shelves", contentType = "skeleton_shelf") {
                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                            CompactSectionHeader(title = stringResource(R.string.compact_home_recommendations))
                            CompactSkeletonRow(cardWidth = 148.dp, cardAspectRatio = 1f, count = 3)
                        }
                    }
                }

                is UiState.Error -> {
                    item(key = "home:error", contentType = "empty_card") {
                        CompactEmptyCard(
                            title = state.message,
                            actionLabel = stringResource(R.string.try_again),
                            onAction = onRetry,
                        )
                    }
                }

                is UiState.Success -> {
                    // Recently Played Compact Horizontal Shelf
                    if (recentlyPlayedLoading || recentItems.isNotEmpty()) {
                        item(key = "home:recently_played", contentType = "square_shelf") {
                            val shelfLabel = recentShelf?.title?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.compact_recently_played)
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(
                                    title = stringResource(R.string.compact_recently_played),
                                    showChevron = true,
                                    onActionClick = onOpenHistory,
                                )
                                if (recentlyPlayedLoading && recentItems.isEmpty()) {
                                    CompactSkeletonRow(cardWidth = 136.dp, cardAspectRatio = 1f)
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
                                                modifier = Modifier.width(136.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Recommendations (Apple Music Top Songs list with strict title+artist validation)
                    if (quickPickSongs.isNotEmpty()) {
                        item(key = "home:quick_picks", contentType = "top_songs") {
                            val recommendationsTitle = stringResource(R.string.compact_home_recommendations)
                            val isCurrentRow = remember(quickPickSongs, currentSong) {
                                playingRowMatcher(quickPickSongs, currentSong)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm)) {
                                CompactSectionHeader(
                                    title = recommendationsTitle,
                                    trailing = {
                                        CompactPlayPillButton(
                                            label = stringResource(R.string.compact_play_all),
                                            onClick = { onSongClick(quickPickSongs, 0, recommendationsTitle) },
                                            modifier = Modifier.testTag("home_quick_picks_play_all"),
                                        )
                                    },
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

                    // Sign-in prompt if guest with very sparse feed
                    if (!signedIn && shelves.isEmpty()) {
                        item(key = "home:signin", contentType = "empty_card") {
                            CompactEmptyCard(
                                title = stringResource(R.string.personalized_recommendations),
                                subtitle = stringResource(R.string.compact_library_sign_in_banner),
                                actionLabel = stringResource(R.string.sign_in),
                                onAction = onSignIn,
                            )
                        }
                    }

                    // Remaining Home & New Release Shelves
                    items(
                        items = remainingShelves,
                        key = { "home:shelf:${it.title}" },
                        contentType = { "square_shelf" },
                    ) { shelf ->
                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                            CompactSectionHeader(
                                title = shelf.title,
                                showChevron = shelf.items.size > 3,
                                onActionClick = { onShowAllShelf(shelf) },
                            )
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
                                        modifier = Modifier.width(148.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Section: Tendencias por Top Artistas
                    if (trendingTopArtistItems.isNotEmpty()) {
                        item(key = "home:trending_top_artists", contentType = "square_shelf") {
                            val trendingArtistsTitle = stringResource(R.string.compact_home_trending_top_artists)
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(
                                    title = trendingArtistsTitle,
                                    leadingIcon = Icons.Rounded.TrendingUp,
                                    showChevron = trendingTopArtistItems.size > 3,
                                    onActionClick = {
                                        onShowAllShelf(
                                            HomeShelf(
                                                title = trendingArtistsTitle,
                                                items = trendingTopArtistItems,
                                            ),
                                        )
                                    },
                                )
                                val trendingRowState = rememberLazyListState()
                                LazyRow(
                                    state = trendingRowState,
                                    flingBehavior = rememberSnapFlingBehavior(lazyListState = trendingRowState),
                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    modifier = Modifier.testTag("home_trending_top_artists_carousel"),
                                ) {
                                    items(
                                        items = trendingTopArtistItems,
                                        key = { "trending_artist:${it.browseId ?: it.videoId ?: it.title}:${it.subtitle}" },
                                        contentType = { "square_card" },
                                    ) { item ->
                                        CompactSquareCard(
                                            title = item.title,
                                            subtitle = item.subtitle,
                                            artworkUrl = item.thumbnailUrl,
                                            isCircular = item.browseId?.startsWith("UC") == true,
                                            onClick = { onItemClick(item, trendingArtistsTitle) },
                                            onLongPress = { onItemLongPress(item) },
                                            modifier = Modifier.width(148.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (loadingMore) {
                item(key = "home:loading_more", contentType = "loading_more") {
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
