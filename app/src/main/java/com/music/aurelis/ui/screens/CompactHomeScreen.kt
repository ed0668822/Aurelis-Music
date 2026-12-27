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
import androidx.compose.foundation.lazy.LazyColumn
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
        }.take(500)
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
        signedIn, hasPersonalProfile, selectedChip, shelves, newReleaseShelves, recentShelf, quickPicksShelf, topMusicShelf,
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
        val chipShelfSongs = if (selectedChip != null) {
            (fromShelf + shelves.flatMap { it.items }.mapNotNull(InnertubeParser::songFromShelfItem))
                .distinctBy { it.videoId }
        } else {
            emptyList()
        }
        val replaySongs = replaySummary?.songs.orEmpty().map { it.song }
        val rawPool = when {
            selectedChip != null && chipShelfSongs.isNotEmpty() -> chipShelfSongs
            hasPersonalProfile && aiEnabled && dailyPicksTaste.intelligenceMix.isNotEmpty() ->
                (fromShelf + dailyPicksTaste.intelligenceMix + favorites).distinctBy { it.videoId }
            !aiEnabled && (fromShelf.isNotEmpty() || favorites.isNotEmpty() || replaySongs.isNotEmpty()) ->
                // Deterministic standard algorithm: blend shelf picks, favorites, and Replay top tracks
                (fromShelf + favorites + replaySongs).distinctBy { it.videoId }
            fromShelf.size >= 4 -> fromShelf
            signedIn && fromShelf.isNotEmpty() -> fromShelf
            fromShelf.isNotEmpty() -> fromShelf
            favorites.isNotEmpty() -> favorites + replaySongs
            else -> replaySongs
        }
        val uniquePool = if (selectedChip != null) {
            rawPool.distinctBy { it.videoId }
        } else {
            IntelligenceFeedRanker.filterStrictRecommendations(
                candidates = rawPool,
                knownSongs = knownSongs,
                preferredArtists = userPreferredArtists,
                preferredGenres = userPreferredGenres,
            )
        }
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

        val ordered = (coordinated.quickPicks + dedupedPicks)
            .distinctBy { it.localUri ?: it.videoId }
            .take(500)
        // Interleave artists in the first screen without losing any ranked candidates.
        val artists = mutableSetOf<String>()
        val (first, rest) = ordered.take(12).partition { artists.add(it.artist.trim().lowercase()) }
        val finalQuickPicks = first + rest + ordered.drop(12)
        val seenVideoIds = (recentItems.mapNotNull { it.videoId } + finalQuickPicks.take(12).map { it.videoId }).toMutableSet()
        val seenBrowseIds = recentItems.mapNotNull { it.browseId }.toMutableSet()
        val seenTrackKeys = (
            recentItems.map { IntelligenceFeedRanker.normalizedTrackKey(it.title, InnertubeParser.artistOf(it)) } +
                finalQuickPicks.take(12).map { IntelligenceFeedRanker.normalizedTrackKey(it.title, it.artist) }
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

    // Keep a bounded number of expanded rows while the vertical list recycles its children.
    val windows = remember(signedIn, selectedChip, shelves.firstOrNull()) {
        object : LinkedHashMap<String, DiscoveryPage<ShelfItem>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DiscoveryPage<ShelfItem>>?): Boolean = size > 12
        }
    }
    val picksState = rememberLazyListState()
    val pickSource = if (!hasPersonalProfile && topMusicShelf != null) topMusicShelf else quickPicksShelf
    val quickPickSongs = discoveryWindow(
        rankedHomeFeed.quickPicks, pickSource, picksState, perColumn = 4,
        identity = { it.localUri ?: it.videoId },
        convert = { item -> if (item.isVideo) null else InnertubeParser.songFromShelfItem(item) },
    )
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
        ranked.take(500)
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
                rankedItems.take(480).map { item ->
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
                    fallbackColors = listOf(Color(0xFF232634), Color(0xFF121319)),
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
                        fallbackColors = listOf(Color(0xFF202533), Color(0xFF111318)),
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
                        fallbackColors = listOf(Color(0xFF22242C), Color(0xFF121317)),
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
                        fallbackColors = listOf(Color(0xFF1F232E), Color(0xFF121317)),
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
                        fallbackColors = listOf(Color(0xFF282230), Color(0xFF131218)),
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
            dailyPicksTaste.genreMixes.entries.filter { it.value.isNotEmpty() }.take(12).forEach { (genre, tracks) ->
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

    val homeLayout by AppSettings.homeLayout.collectAsStateWithLifecycle()
    val homeSpeedDial by AppSettings.homeSpeedDial.collectAsStateWithLifecycle()
    val hideHomeChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()

    val speedDialTitle = stringResource(R.string.speed_dial)
    val mixesReplayTitle = stringResource(R.string.compact_home_mixes_replay)
    val recentlyPlayedTitle = stringResource(R.string.compact_recently_played)
    val recommendationsTitle = stringResource(R.string.compact_home_recommendations)
    val trendingArtistsTitle = stringResource(R.string.compact_home_trending_top_artists)

    val speedDialItems = remember(recentItems, quickPickSongs) {
        val base = recentItems.take(9)
        if (base.size >= 3) {
            base
        } else {
            val extra = quickPickSongs.map { song ->
                ShelfItem(
                    title = song.title,
                    subtitle = song.artist,
                    thumbnailUrl = song.thumbnailUrl,
                    videoId = song.videoId,
                    browseId = null,
                )
            }
            (base + extra).distinctBy { it.videoId ?: it.browseId ?: it.title }.take(9)
        }
    }

    val shelvesByKey = remember(remainingShelves) {
        remainingShelves.associateBy { HomeLayout.shelfKey(it.title) }
    }
    val trendingKey = remember(trendingArtistsTitle) { HomeLayout.shelfKey(trendingArtistsTitle) }

    val naturalSections = remember(
        homeSpeedDial, speedDialItems, speedDialTitle,
        showDailyPicks, mixesReplayTitle,
        recentlyPlayedLoading, recentItems, recentlyPlayedTitle,
        quickPickSongs, recommendationsTitle,
        remainingShelves, trendingTopArtistItems, trendingKey, trendingArtistsTitle,
    ) {
        buildList {
            if (homeSpeedDial && speedDialItems.isNotEmpty()) {
                add(HomeSectionPref(HomeLayout.SPEED_DIAL, speedDialTitle))
            }
            if (showDailyPicks) {
                add(HomeSectionPref(HomeLayout.MIXES_REPLAY, mixesReplayTitle))
            }
            if (recentlyPlayedLoading || recentItems.isNotEmpty()) {
                add(HomeSectionPref(HomeLayout.RECENTS, recentlyPlayedTitle))
            }
            if (quickPickSongs.isNotEmpty()) {
                add(HomeSectionPref(HomeLayout.QUICK_PICKS, recommendationsTitle))
            }
            remainingShelves.forEach { shelf ->
                add(HomeSectionPref(HomeLayout.shelfKey(shelf.title), shelf.title))
            }
            if (trendingTopArtistItems.isNotEmpty()) {
                add(HomeSectionPref(trendingKey, trendingArtistsTitle))
            }
        }
    }

    LaunchedEffect(naturalSections) {
        onNaturalSectionsChanged(naturalSections)
    }

    val effectiveLayout = if (selectedChip != null) HomeLayout.Default else homeLayout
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
                artwork = recentItems.firstOrNull()?.thumbnailUrl,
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
                        onCustomizeClick = { onCustomizeLayout(naturalSections) },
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

                // Loading / Error / Content sections
                when (state) {
                    is UiState.Loading -> {
                        if (showDailyPicks && selectedChip == null && effectiveLayout.isVisible(HomeLayout.MIXES_REPLAY)) {
                            item(key = "home:mixes_replay", contentType = "hero_carousel") {
                                CompactMixesReplaySection(
                                    title = mixesReplayTitle,
                                    heroCards = heroCards,
                                    onMoodsShowAll = onMoodsShowAll,
                                )
                            }
                        }
                        if (selectedChip == null) {
                            item(key = "home:skeleton_recent", contentType = "skeleton_shelf") {
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    CompactSectionHeader(title = recentlyPlayedTitle)
                                    CompactSkeletonRow(cardWidth = 152.dp, cardAspectRatio = 1f)
                                }
                            }
                        }
                        item(key = "home:skeleton_shelves", contentType = "skeleton_shelf") {
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(title = recommendationsTitle)
                                CompactSkeletonRow(cardWidth = 140.dp, cardAspectRatio = 1f, count = 3)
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
                        if (selectedChip != null) {
                            item(key = "home:mood_hero:${selectedChip.params}", contentType = "hero_banner") {
                                CompactMoodEditorialHero(
                                    moodTitle = selectedChip.title,
                                    subtitle = recommendationsTitle,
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
                                            onItemClick = { item -> onItemClick(item, speedDialTitle) },
                                            onItemLongPress = onItemLongPress,
                                        )
                                    }
                                }

                                HomeLayout.MIXES_REPLAY -> if (selectedChip == null && showDailyPicks) {
                                    item(key = "home:mixes_replay", contentType = "hero_carousel") {
                                        CompactMixesReplaySection(
                                            title = mixesReplayTitle,
                                            heroCards = heroCards,
                                            onMoodsShowAll = onMoodsShowAll,
                                        )
                                    }
                                }

                                HomeLayout.RECENTS -> if (selectedChip == null && (recentlyPlayedLoading || recentItems.isNotEmpty())) {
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
                                                val recentPage = shelfWindow(recentItems, recentShelf, recentRowState, windows, "recent")
                                                LazyRow(
                                                    state = recentRowState,
                                                    flingBehavior = rememberSnapFlingBehavior(lazyListState = recentRowState),
                                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    modifier = Modifier.testTag("home_recent_carousel"),
                                                ) {
                                                    items(
                                                        items = recentPage,
                                                        key = { "recent:${it.discoveryKey()}" },
                                                        contentType = { "square_card" },
                                                    ) { item ->
                                                        CompactSquareCard(
                                                            title = item.title,
                                                            subtitle = item.subtitle,
                                                            artworkUrl = item.thumbnailUrl,
                                                            isCircular = item.browseId?.startsWith("UC") == true,
                                                            onClick = { onItemClick(item, shelfLabel) },
                                                            onLongPress = { onItemLongPress(item) },
                                                            modifier = Modifier.width(150.dp),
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
                                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                                val pageWidth = maxWidth * 0.93f
                                                LazyRow(state = picksState, flingBehavior = rememberSnapFlingBehavior(lazyListState = picksState)) {
                                                    items((quickPickSongs.size + 3) / 4) { column ->
                                                        val start = column * 4
                                                        val page = quickPickSongs.subList(start, minOf(start + 4, quickPickSongs.size))
                                                        AppleMusicTopSongsList(
                                                            songs = page,
                                                            modifier = Modifier.width(pageWidth),
                                                            isCurrentRow = isCurrentRow,
                                                            isPlaying = isPlaying,
                                                            showRank = false,
                                                            showDuration = true,
                                                            onSongClick = { local ->
                                                                val index = start + local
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
                                        }
                                    }
                                }

                                trendingKey -> if (trendingTopArtistItems.isNotEmpty()) {
                                    item(key = "home:trending_top_artists", contentType = "square_shelf") {
                                        Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                            CompactSectionHeader(
                                                title = trendingArtistsTitle,
                                                showChevron = true,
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
                                            val window = shelfWindow(trendingTopArtistItems, topMusicShelf, trendingRowState, windows, "trending")
                                            if (isEditorialArtistShelf(trendingTopArtistItems)) {
                                                EditorialArtistSpotlightRow(
                                                    items = window,
                                                    rowState = trendingRowState,
                                                    cardWidth = 112.dp,
                                                    keyPrefix = "trending_artist",
                                                    onItemClick = { item -> onItemClick(item, trendingArtistsTitle) },
                                                    onItemLongPress = onItemLongPress,
                                                    modifier = Modifier.testTag("home_trending_top_artists_carousel"),
                                                )
                                            } else {
                                                LazyRow(
                                                    state = trendingRowState,
                                                    flingBehavior = rememberSnapFlingBehavior(lazyListState = trendingRowState),
                                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    modifier = Modifier.testTag("home_trending_top_artists_carousel"),
                                                ) {
                                                    items(
                                                        items = window,
                                                        key = { "trending_artist:${it.discoveryKey()}" },
                                                        contentType = { "square_card" },
                                                    ) { item ->
                                                        CompactSquareCard(
                                                            title = item.title,
                                                            subtitle = item.subtitle,
                                                            artworkUrl = item.thumbnailUrl,
                                                            isCircular = item.browseId?.startsWith("UC") == true,
                                                            onClick = { onItemClick(item, trendingArtistsTitle) },
                                                            onLongPress = { onItemLongPress(item) },
                                                            modifier = Modifier.width(140.dp),
                                                        )
                                                    }
                                                }
                                            }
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
                                            val shelfRowState = rememberLazyListState()
                                            val window = shelfWindow(shelf.items, shelf, shelfRowState, windows, "shelf:" + shelf.title)
                                            if (isEditorialArtistShelf(shelf.items)) {
                                                EditorialArtistSpotlightRow(
                                                    items = window,
                                                    rowState = shelfRowState,
                                                    cardWidth = 112.dp,
                                                    keyPrefix = shelf.title,
                                                    onItemClick = { item -> onItemClick(item, shelf.title) },
                                                    onItemLongPress = onItemLongPress,
                                                )
                                            } else {
                                                LazyRow(
                                                    state = shelfRowState,
                                                    flingBehavior = rememberSnapFlingBehavior(lazyListState = shelfRowState),
                                                    contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    items(
                                                        items = window,
                                                        key = { "${shelf.title}:${it.discoveryKey()}" },
                                                        contentType = { "square_card" },
                                                    ) { item ->
                                                        CompactSquareCard(
                                                            title = item.title,
                                                            subtitle = item.subtitle,
                                                            artworkUrl = item.thumbnailUrl,
                                                            isCircular = item.browseId?.startsWith("UC") == true,
                                                            onClick = { onItemClick(item, shelf.title) },
                                                            onLongPress = { onItemLongPress(item) },
                                                            modifier = Modifier.width(140.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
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
private fun CompactMixesReplaySection(
    title: String,
    heroCards: List<HomeHeroMixCard>,
    onMoodsShowAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
        CompactSectionHeader(
            title = title,
            showChevron = true,
            onActionClick = onMoodsShowAll,
        )
        val rowState = rememberLazyListState()
        LazyRow(
            state = rowState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.testTag("home_mixes_carousel"),
        ) {
            items(heroCards, key = { it.id }, contentType = { "hero_card" }) { card ->
                CompactHeroPortraitCard(
                    title = card.title,
                    subtitle = card.subtitle,
                    artworkUrl = card.artworkUrl,
                    badgeText = card.badge,
                    fallbackColors = card.fallbackColors,
                    width = 218.dp,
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
                        rowItems.forEach { item ->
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
                                        onClick = { onItemClick(item) },
                                        onLongClick = { onItemLongPress(item) },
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

private val shelfRequests = kotlinx.coroutines.sync.Semaphore(2)

private fun ShelfItem.discoveryKey() = videoId?.takeIf { it.isNotBlank() }
    ?: browseId?.takeIf { it.isNotBlank() } ?: "$title|$subtitle"

private class DiscoveryPage<T>(val seed: List<T>, val source: String?, val params: String?) {
    var rows by mutableStateOf(seed)
    var token by mutableStateOf<String?>(null)
    var exhausted = source.isNullOrBlank()
    val visited = hashSetOf<String?>()
    var limit by mutableStateOf(12)
}

@Composable
private fun shelfWindow(
    seed: List<ShelfItem>,
    shelf: HomeShelf?,
    state: LazyListState,
    cache: MutableMap<String, DiscoveryPage<ShelfItem>>,
    key: String,
): List<ShelfItem> = discoveryWindow(
    seed, shelf, state, 1, ShelfItem::discoveryKey, { it }, cache, key,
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
    LaunchedEffect(nearEnd, window, window.rows.size, window.token, window.limit) {
        if (!nearEnd) return@LaunchedEffect
        with(window) {
            if (limit < rows.size) {
                limit = minOf(500, limit + 16)
            } else if (source != null && !exhausted && rows.size < 500 && token !in visited) {
                val page = shelfRequests.withPermit {
                    com.music.aurelis.data.YtMusicRepository.homeShelfPage(source, params, token)
                }.getOrNull() ?: return@LaunchedEffect
                visited.add(token)
                val combined = (rows + page.items.mapNotNull(convert)).distinctBy(identity).take(500)
                exhausted = page.continuation.isNullOrBlank() || page.continuation in visited ||
                    (combined.size == rows.size && token != null) || visited.size >= 32
                rows = combined
                token = page.continuation
                limit = minOf(500, limit + 16)
            }
        }
    }
    return window.rows.take(window.limit)
}
