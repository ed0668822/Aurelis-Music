// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.aurelis.data.innertube.InnertubeParser
import com.music.aurelis.data.model.HomeChip
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.LocalMusicIntelligence
import com.music.aurelis.intelligence.PreparedMusicRanker
import com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class HomeFeedInput(
    val shelves: List<HomeShelf>,
    val newReleaseShelves: List<HomeShelf>,
    val libraryShelves: List<HomeShelf>,
    val localAlbums: List<ShelfItem>,
    val favorites: List<Song>,
    val dailyPicksTaste: DailyPicksTaste,
    val replaySummary: ReplaySummary?,
    val signedIn: Boolean,
    val selectedChip: HomeChip?,
    val aiEnabled: Boolean,
    val aiOnlineEnabled: Boolean,
    val intelligenceSnapshot: IntelligenceSnapshot,
    val publishedArtists: Set<String>,
    val publishedGenres: List<String>,
)

internal class PreparedHomeFeed(
    val input: HomeFeedInput,
    val ranker: PreparedMusicRanker?,
    val recentShelf: HomeShelf?,
    val recentItems: List<ShelfItem>,
    val topMusicShelf: HomeShelf?,
    val pickSource: HomeShelf?,
    val ranked: Aui2SurfaceCoordinator.RankedHomeFeed,
    val trending: List<ShelfItem>,
    val mixes: List<Pair<String, ShelfItem>>,
    val preferredGenres: List<String>,
)

/**
 * The host retains one page across tab changes and replaces this cache on
 * account, profile or filter changes. Refreshes can keep the displayed rows
 * and scroll position while a replacement is being prepared.
 */
internal class HomeFeedCache {
    private var page by mutableStateOf<PreparedHomeFeed?>(null)

    @Composable
    fun rememberPage(input: HomeFeedInput): PreparedHomeFeed? {
        LaunchedEffect(this, input) {
            if (page?.input == input) return@LaunchedEffect
            val reusable = page?.takeIf {
                it.input.intelligenceSnapshot === input.intelligenceSnapshot && input.aiEnabled
            }?.ranker
            val prepared = withContext(Dispatchers.Default) { input.prepare(reusable) }
            // The flow can advance before Compose cancels the old effect.
            if (input.intelligenceSnapshot === IntelligenceMemory.snapshot.value &&
                input.aiEnabled == AppSettings.intelligenceEnabled.value &&
                input.aiOnlineEnabled == AppSettings.intelligenceOnlineDiscovery.value
            ) page = prepared
        }
        return page?.takeIf {
            (it.input.shelves.isNotEmpty() || input.shelves.isEmpty()) &&
                it.input.aiEnabled == input.aiEnabled &&
                it.input.aiOnlineEnabled == input.aiOnlineEnabled &&
                it.input.intelligenceSnapshot.resetEpoch == input.intelligenceSnapshot.resetEpoch
        }
    }
}

private suspend fun HomeFeedInput.prepare(reusableRanker: PreparedMusicRanker?): PreparedHomeFeed {
    // Identify authentic Recents / Listen Again and Quick Picks shelves without stealing unrelated YT Music shelves.
    val recentShelf = shelves.firstOrNull { shelf ->
        IntelligenceFeedRanker.isRecentsOrHistoryShelf(shelf.title)
    }
    val topMusicShelf = shelves.firstOrNull { shelf ->
        IntelligenceFeedRanker.isTopMusicOrChartShelf(shelf.title) &&
            shelf.items.any { it.videoId != null }
    }
    val quickPicksShelf = if (!signedIn && topMusicShelf != null) {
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

    val recentKeys = HashSet<String>()
    val recentItems = run {
        val raw = when {
            recentShelf != null && recentShelf.items.isNotEmpty() -> recentShelf.items
            libraryShelves.isNotEmpty() -> libraryShelves.flatMap { it.items }
            else -> localAlbums
        }
        val seenKeys = HashSet<String>()
        raw.asSequence().filter { item ->
            val id = item.videoId ?: item.browseId
            val artist = InnertubeParser.artistOf(item)
            val semantic = IntelligenceFeedRanker.normalizedTrackKey(item.title, artist)
            val key = semantic.ifEmpty { id ?: item.title.lowercase() }
            val unique = seenKeys.add(key)
            if (unique && semantic.isNotEmpty()) recentKeys.add(semantic)
            unique
        }.take(500).toList()
    }

    currentCoroutineContext().ensureActive()
    val homeRanker = if (aiEnabled && intelligenceSnapshot.tracks.isNotEmpty()) {
        reusableRanker ?: LocalMusicIntelligence.prepare(
            snapshot = intelligenceSnapshot,
            enabled = true,
            nowMs = SystemClock.elapsedRealtime(),
            budget = IntelligenceBudget(64, 64),
        )
    } else null

    val userPreferredArtists = buildSet {
        addAll(publishedArtists.filterNot(InnertubeParser::isNoiseArtistToken))
        favorites.mapNotNullTo(this) { it.artist.takeUnless(InnertubeParser::isNoiseArtistToken) }
        replaySummary?.songs.orEmpty().mapNotNullTo(this) { it.song.artist.takeUnless(InnertubeParser::isNoiseArtistToken) }
        recentItems
            .filter { it.videoId != null || !it.artist.isNullOrBlank() }
            .mapNotNullTo(this) { InnertubeParser.artistOf(it).takeUnless(InnertubeParser::isNoiseArtistToken) }
    }
    val replayLearnedGenres = ListeningStats.learnedGenres()
    val userPreferredGenres = (publishedGenres + replaySummary?.genres.orEmpty().map { it.title } + replayLearnedGenres)
        .distinctBy(IntelligenceFeedRanker::genreKey)

    val hasPersonalProfile = signedIn || userPreferredArtists.isNotEmpty() || intelligenceSnapshot.tracks.isNotEmpty()

    val pickSourceShelf = if (!hasPersonalProfile && topMusicShelf != null) topMusicShelf else quickPicksShelf
    currentCoroutineContext().ensureActive()
    val rankedHomeFeed = run {
        val recentIds = recentItems.mapNotNull { it.videoId }.toSet()
        val favoriteIds = favorites.mapTo(HashSet()) { it.videoId }
        val knownSongs = buildList {
            addAll(favorites)
            replaySummary?.songs.orEmpty().mapTo(this) { it.song }
            recentItems.mapNotNullTo(this, InnertubeParser::songFromShelfItem)
        }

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

        currentCoroutineContext().ensureActive()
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
        val seenVideoIds = recentIds.toMutableSet()
        finalQuickPicks.take(12).mapTo(seenVideoIds) { it.videoId }
        val seenBrowseIds = recentItems.mapNotNull { it.browseId }.toMutableSet()
        val seenTrackKeys = recentKeys.toMutableSet()
        finalQuickPicks.take(12).mapNotNullTo(seenTrackKeys) {
            IntelligenceFeedRanker.normalizedTrackKey(it.title, it.artist).takeIf(String::isNotEmpty)
        }
        val seenShelfTitles = HashSet<String>(usedTitles)

        val job = currentCoroutineContext()
        val dedupedShelves = coordinated.shelves.mapNotNull { shelf ->
            job.ensureActive()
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

    currentCoroutineContext().ensureActive()
    val trendingTopArtistItems = run {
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

    currentCoroutineContext().ensureActive()
    val ytMixItems = if (!signedIn) emptyList() else {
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

    return PreparedHomeFeed(
        input = this,
        ranker = homeRanker,
        recentShelf = recentShelf,
        recentItems = recentItems,
        topMusicShelf = topMusicShelf,
        pickSource = pickSourceShelf,
        ranked = rankedHomeFeed,
        trending = trendingTopArtistItems,
        mixes = ytMixItems,
        preferredGenres = userPreferredGenres,
    )
}
