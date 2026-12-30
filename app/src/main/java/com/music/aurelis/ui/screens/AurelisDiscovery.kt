// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.AurelisApplication
import com.music.aurelis.intelligence.DecisionMode
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.auth.SignedIn
import com.music.aurelis.data.LikeState
import com.music.aurelis.data.LocalGroups
import com.music.aurelis.data.innertube.InnertubeParser
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.TopPickMood
import com.music.aurelis.intelligence.AcousticTasteProfile
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.isUnresolvedSpotify
import com.music.aurelis.data.model.isLiveStream
import com.music.aurelis.data.sources.SourceKind
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.HomeIntelligenceRanking
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.LocalMusicIntelligence
import com.music.aurelis.intelligence.PreparedMusicRanker
import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.ui.MainViewModel
import com.music.aurelis.playback.smart.LocalAcousticCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class AurelisDiscoveryState(
    val localAlbumsForPicks: List<ShelfItem>,
    val favoriteSongsForPicks: List<Song>,
    val dailyPicksTaste: DailyPicksTaste,
    val organizedHome: UiState<List<HomeShelf>>,
    val filteredExplore: UiState<List<MoodGenreSection>>,
    val searchRecommendations: List<Song> = emptyList(),
    val preferredArtists: Set<String> = emptySet(),
    val preferredGenres: List<String> = emptyList(),
)

/** Keep feed-derived state out of the top-level player/navigation composable. */
@Composable
internal fun rememberAurelisDiscovery(
    context: Context,
    homeVisible: Boolean,
    exploreVisible: Boolean,
    refreshKey: Any?,
    deviceSongs: List<Song>?,
    localFavorites: List<Song>,
    youtubeFavorites: List<Song>,
    hideHomeVideos: Boolean,
    homeState: UiState<List<HomeShelf>>,
    exploreState: UiState<List<MoodGenreSection>>,
): AurelisDiscoveryState {
    val intelligenceEnabled = AppSettings.intelligenceEnabled.collectAsStateWithLifecycle().value
    val intelligenceHome by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val intelligenceOnlineDiscovery by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val useIntelligenceHome = intelligenceEnabled && intelligenceHome
    val useIntelligenceOnline = useIntelligenceHome && intelligenceOnlineDiscovery
    val signedIn by SignedIn.state(context).collectAsStateWithLifecycle()
    val likeOverrides by LikeState.overrides.collectAsStateWithLifecycle()
    val recentlyLiked by LikeState.recentlyLikedSongs.collectAsStateWithLifecycle()
    // Capture one immutable revision for each worker, including its publication check.
    val intelligenceSnapshot = IntelligenceMemory.snapshot.collectAsStateWithLifecycle().value
    val preparedProfile by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val workerActivity by AurelisUnifiedIntelligence.workerActivity.collectAsStateWithLifecycle()
    val analysisRevision = workerActivity[IntelligenceWorker.AUDIO]
    val intelligencePerformance = AppSettings.intelligencePerformance.collectAsStateWithLifecycle().value

    val ytHistorySongs = remember(signedIn, homeState) {
        if (!signedIn) emptyList()
        else {
            val loaded = (homeState as? UiState.Success)?.data.orEmpty()
            val ytId = Regex("^[A-Za-z0-9_-]{11}$")
            loaded.asSequence()
                .filter { IntelligenceFeedRanker.isRecentsOrHistoryShelf(it.title) }
                .flatMap { it.items.asSequence() }
                .mapNotNull { item ->
                    val vid = item.videoId?.takeIf { ytId.matches(it) } ?: return@mapNotNull null
                    val artist = InnertubeParser.artistOf(item)
                    if (artist.isBlank()) return@mapNotNull null
                    Song(
                        videoId = vid,
                        title = item.title,
                        artist = artist,
                        thumbnailUrl = item.thumbnailUrl,
                        isVideo = item.isVideo,
                    )
                }
                .distinctBy(Song::videoId)
                .toList()
        }
    }

    val activeAccountKey = remember(signedIn, refreshKey) {
        if (!signedIn) null
        else runCatching {
            AurelisApplication.authStore.activeSession?.let { "${it.accountId}:${it.activeProfileId.orEmpty()}" }
        }.getOrNull()
    }

    LaunchedEffect(
        signedIn,
        activeAccountKey,
        youtubeFavorites,
        ytHistorySongs,
        likeOverrides,
        recentlyLiked,
        intelligenceEnabled,
    ) {
        if (!signedIn || !intelligenceEnabled) return@LaunchedEffect
        if (youtubeFavorites.isEmpty() && ytHistorySongs.isEmpty() && likeOverrides.isEmpty()) {
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            IntelligenceMemory.syncYouTubeTaste(
                accountKey = activeAccountKey,
                likedSongs = youtubeFavorites,
                historySongs = ytHistorySongs,
                ratingOverrides = likeOverrides,
                recentlyLiked = recentlyLiked,
            )
        }
    }

    val songsForPicks = deviceSongs.orEmpty()
    val localAlbumsForPicks by produceState(emptyList<ShelfItem>(), songsForPicks) {
        value = withContext(Dispatchers.Default) {
            LocalGroups.albumsOf("local:all", songsForPicks, emptyList()).map { album ->
                ShelfItem(album.title, album.subtitle, album.thumbnailUrl, videoId = null, browseId = album.browseId)
            }
        }
    }
    // Read the complete device listening chart without requesting artist metadata.
    // Refresh on entry, pull-to-refresh and periodically while Home is visible.
    val listeningTaste by produceState<ReplaySummary?>(null, homeVisible, refreshKey) {
        if (!homeVisible) return@produceState
        while (true) {
            value = try {
                ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                value
            }
            delay(180_000L)
        }
    }
    val favoriteSongsForPicks = remember(localFavorites, youtubeFavorites) {
        (localFavorites + youtubeFavorites)
            .distinctBy(Song::videoId).filterNot { it.isUnresolvedSpotify }
    }
    val genreFactsRevision by ArtistFacts.revision.collectAsStateWithLifecycle()
    val replayGenresAllowed by AppSettings.replayGenres.collectAsStateWithLifecycle()
    val homeTastePolicy = Triple(useIntelligenceHome, useIntelligenceOnline, intelligenceSnapshot.resetEpoch)
    val preparedHomeTaste by produceState<Pair<Triple<Boolean, Boolean, Long>, DailyPicksTaste>?>(
        null, listeningTaste, songsForPicks, favoriteSongsForPicks, ytHistorySongs, genreFactsRevision, replayGenresAllowed,
        hideHomeVideos, homeTastePolicy, intelligenceSnapshot, preparedProfile, intelligencePerformance, homeVisible, analysisRevision,
    ) {
        if (!homeVisible) return@produceState
        val (taste, decisionMode) = withContext(Dispatchers.Default) {
            val history = listeningTaste
            val budget = if (useIntelligenceHome) IntelligenceBudget.resolve(context, intelligencePerformance)
                else IntelligenceBudget(0, 0)
            val ranker = if (useIntelligenceHome) LocalMusicIntelligence.prepare(
                intelligenceSnapshot, enabled = true, nowMs = android.os.SystemClock.elapsedRealtime(), budget = budget,
            ) else null
            fun songKey(song: Song) = song.localUri?.takeIf { it.isNotBlank() } ?: song.videoId
            val knownSongs = (songsForPicks + favoriteSongsForPicks + ytHistorySongs).associateBy(::songKey)
            val youtubeId = Regex("[A-Za-z0-9_-]{11}")
            val heard = history?.songs.orEmpty().mapNotNull { entry ->
                knownSongs[songKey(entry.song)] ?: entry.song.takeIf {
                    it.videoId.matches(youtubeId) && !it.isUnresolvedSpotify
                }
            }
            val playable = (heard + favoriteSongsForPicks + ytHistorySongs + songsForPicks)
                .filterNot { it.isUnresolvedSpotify }.distinctBy(::songKey)
            val aiCandidates = if (hideHomeVideos) playable.filterNot { it.isVideo } else playable
            val localAcoustics = withContext(Dispatchers.IO) {
                val cache = LocalAcousticCache(context.applicationContext)
                aiCandidates.asSequence().filter { !it.localUri.isNullOrBlank() }
                    .take(minOf(budget.candidates, LocalAcousticCache.MAX_LOOKUPS))
                    .mapNotNull { song -> cache.read(song)?.let { songKey(song) to it } }.toMap()
            }
            val acousticContext = intelligenceSnapshot.tracks.values.asSequence()
                .filter { it.rating != -1 && (it.rating == 1 || it.plays > 0) && !it.acoustic?.approvedVector.isNullOrEmpty() }
                .maxByOrNull { it.last }?.acoustic
            val ranking = ranker?.let {
                IntelligenceFeedRanker.home(it, aiCandidates, useIntelligenceOnline, acousticContext, localAcoustics)
            }
                ?: HomeIntelligenceRanking()
            val genreCache = mutableMapOf<String, List<String>>()
            fun genresOf(artist: String) = genreCache.getOrPut(artist) {
                ArtistFacts.genresFor(ListeningStats.primaryArtist(artist) ?: artist)
            }
            val genreScores = linkedMapOf<String, Long>()
            history?.artists.orEmpty().forEach { artist ->
                genresOf(artist.title).distinct().forEach { genre ->
                    genreScores[genre] = (genreScores[genre] ?: 0L) + artist.ms
                }
            }
            favoriteSongsForPicks.forEach { song ->
                genresOf(song.artist).distinct().forEach { genre ->
                    genreScores[genre] = (genreScores[genre] ?: 0L) + 60_000L
                }
            }
            ytHistorySongs.forEach { song ->
                genresOf(song.artist).distinct().forEach { genre ->
                    genreScores[genre] = (genreScores[genre] ?: 0L) + 45_000L
                }
            }
            val learnedGenres = if (useIntelligenceHome && useIntelligenceOnline) {
                IntelligenceFeedRanker.preferredGenres(intelligenceSnapshot.tracks.values, ::genresOf)
            } else emptyList()
            val genres = (learnedGenres + genreScores.entries.sortedByDescending { it.value }.map { it.key })
                .distinctBy(IntelligenceFeedRanker::genreKey).take(12)
            val genreKeysByArtist = mutableMapOf<String, Set<String>>()
            val mixes = genres.mapNotNull { genre ->
                val key = IntelligenceFeedRanker.genreKey(genre)
                val candidates = playable.filter { song ->
                    key in genreKeysByArtist.getOrPut(song.artist) {
                        genresOf(song.artist).mapTo(hashSetOf(), IntelligenceFeedRanker::genreKey)
                    }
                }
                val tracks = IntelligenceFeedRanker.reorderHomeMix(candidates, ranking).take(60)
                if (tracks.size >= 3) genre to tracks else null
            }.take(3).toMap()
            val artists = (history?.artists.orEmpty().map { it.title } +
                favoriteSongsForPicks.map { it.artist } +
                ytHistorySongs.map { it.artist })
                .filter { it.isNotBlank() }.distinct()
            val leadArtists = playable.groupBy { song ->
                (ListeningStats.primaryArtist(song.artist) ?: song.artist).lowercase(java.util.Locale.ROOT)
            }
            val artistMixes = artists.asSequence()
                .mapNotNull { artist ->
                    val tracks = leadArtists[artist.lowercase(java.util.Locale.ROOT)].orEmpty()
                    tracks.takeIf { it.size >= 3 }?.let {
                        artist to IntelligenceFeedRanker.reorderHomeMix(it, ranking).take(40)
                    }
                }
                .take(2).toMap()
            val model = if (useIntelligenceOnline) intelligenceSnapshot.model() else null
            if (ranker != null && ranking.orderById.isNotEmpty()) IntelligenceMemory.evaluated(
                ranker.sourceRevision, home = true, candidates = ranking.orderById.size,
                neural = intelligenceSnapshot.neural(budget.examples),
            )
            val localEvidence = if (ranker == null) emptyList() else aiCandidates.asSequence()
                .filter { !it.localUri.isNullOrBlank() && !ranker.isExplicitlyRejected(songKey(it)) }
                .mapNotNull { song ->
                    (localAcoustics[songKey(song)] ?: intelligenceSnapshot.tracks[songKey(song)]?.acoustic)
                        ?.let { song to it }
                }
                .take(850).toList()
            val localMoods = listOf(TopPickMood.ENERGY, TopPickMood.RELAX).mapNotNull { mood ->
                val matches = localEvidence.filter { (_, signal) ->
                    val bpm = signal.bpm ?: return@filter false
                    val dynamics = signal.dynamics ?: return@filter false
                    if (mood == TopPickMood.ENERGY) bpm >= 115.0 && dynamics >= .40
                    else bpm <= 105.0 && dynamics <= .40
                }.map { it.first }
                val ordered = IntelligenceFeedRanker.reorderHomeMix(matches, ranking).take(40)
                ordered.takeIf { it.size >= 3 }?.let { mood to it }
            }.toMap()
            val visibleVectors = localEvidence.filter { (_, acoustic) -> acoustic.approvedVector.isNotEmpty() }
            val seed = visibleVectors.firstOrNull { (song, _) -> intelligenceSnapshot.tracks[songKey(song)]?.rating == 1 }
                ?: visibleVectors.maxByOrNull { (song, _) -> intelligenceSnapshot.tracks[songKey(song)]?.last ?: 0L }
            val similar = seed?.let { (song, acoustic) ->
                val related = localEvidence.asSequence().filter { songKey(it.first) != songKey(song) }
                    .mapNotNull { (candidate, other) ->
                        AcousticTasteProfile.approvedSimilarity(acoustic.approvedVector, other.approvedVector)
                            ?.takeIf { it >= .75 }?.let { candidate to it }
                    }.sortedByDescending { it.second }.map { it.first }
                    .distinctBy { it.artist.lowercase(java.util.Locale.ROOT) }.take(24).toList()
                related.takeIf { it.size >= 3 }?.let { song to it }
            }
            DailyPicksTaste(
                localMoodMixes = localMoods,
                localSimilar = similar,
                artists = (if (model == null) artists else artists.sortedByDescending { model.boost(it, null) }).take(24),
                albums = history?.albums.orEmpty().map { it.title }.take(24),
                genres = genres,
                genreMixes = mixes,
                artistMixes = artistMixes,
                intelligenceMix = ranking.mix,
            ) to if (ranker == null) DecisionMode.RULES else ranking.decisionMode
        }
        if (intelligenceSnapshot !== IntelligenceMemory.snapshot.value) return@produceState
        if (useIntelligenceHome && taste.intelligenceMix.isNotEmpty() &&
            AppSettings.intelligenceEnabled.value && AppSettings.intelligenceHome.value &&
            intelligenceSnapshot.resetEpoch == IntelligenceMemory.snapshot.value.resetEpoch
        ) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.HOME)
        if (intelligenceSnapshot.resetEpoch == IntelligenceMemory.snapshot.value.resetEpoch) {
            AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.HOME, decisionMode)
            AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.DISCOVERY, decisionMode)
        }
        value = homeTastePolicy to taste
    }
    val dailyPicksTaste = preparedHomeTaste?.takeIf { it.first == homeTastePolicy }?.second ?: DailyPicksTaste()
    // Explore reads cached metadata only. Never let a Replay aggregate restore a
    // genre preference after clearing the independent Intelligence memory.
    val exploreTastePolicy = Triple(intelligenceEnabled, replayGenresAllowed, intelligenceSnapshot.resetEpoch)
    val preparedExplore by produceState<Pair<Triple<Boolean, Boolean, Long>, List<String>>?>(
        null, exploreVisible, exploreTastePolicy, intelligenceSnapshot, genreFactsRevision, favoriteSongsForPicks, ytHistorySongs,
    ) {
        if (!exploreVisible) return@produceState
        val rankedGenres = if (intelligenceEnabled && replayGenresAllowed) {
            withContext(Dispatchers.Default) {
                IntelligenceFeedRanker.preferredGenres(intelligenceSnapshot.tracks.values) { artist ->
                    ArtistFacts.genresFor(ListeningStats.primaryArtist(artist) ?: artist)
                }
            }
        } else if (replayGenresAllowed) {
            withContext(Dispatchers.Default) {
                (favoriteSongsForPicks + ytHistorySongs).flatMap { song ->
                    ArtistFacts.genresFor(ListeningStats.primaryArtist(song.artist) ?: song.artist)
                }.distinctBy(IntelligenceFeedRanker::genreKey)
            }
        } else emptyList()
        if (intelligenceSnapshot.resetEpoch == IntelligenceMemory.snapshot.value.resetEpoch) {
            val exploreMode = when {
                !intelligenceEnabled -> DecisionMode.RULES
                rankedGenres.isNotEmpty() -> DecisionMode.LEARNING
                else -> DecisionMode.FALLBACK
            }
            AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.DISCOVERY, exploreMode)
            if (intelligenceEnabled && rankedGenres.isNotEmpty()) {
                AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.DISCOVERY)
            }
        }
        value = exploreTastePolicy to rankedGenres
    }
    val exploreGenres = preparedExplore?.takeIf { it.first == exploreTastePolicy }?.second.orEmpty()
    val organizedHome by produceState(
        homeState,
        useIntelligenceHome,
        homeState,
        intelligenceSnapshot,
        intelligencePerformance,
    ) {
        val loaded = homeState as? UiState.Success
        val next = if (useIntelligenceHome && loaded != null) {
            withContext(Dispatchers.Default) {
                val budget = IntelligenceBudget.resolve(context, intelligencePerformance)
                val ranker = LocalMusicIntelligence.prepare(
                    intelligenceSnapshot,
                    enabled = true,
                    nowMs = android.os.SystemClock.elapsedRealtime(),
                    budget = budget,
                )
                UiState.Success(
                    IntelligenceFeedRanker.organizeHome(loaded.data, ranker, intelligenceSnapshot.tracks),
                )
            }
        } else homeState
        if (intelligenceSnapshot === IntelligenceMemory.snapshot.value &&
            useIntelligenceHome == (AppSettings.intelligenceEnabled.value && AppSettings.intelligenceHome.value)
        ) value = next
    }
    val filteredExplore = remember(exploreState, exploreGenres) {
        val loaded = exploreState as? UiState.Success
        if (loaded != null) {
            UiState.Success(IntelligenceFeedRanker.orderExplore(loaded.data, exploreGenres))
        } else exploreState
    }
    val preferredArtists = remember(dailyPicksTaste, favoriteSongsForPicks, ytHistorySongs, intelligenceSnapshot, intelligenceEnabled) {
        buildSet {
            addAll(dailyPicksTaste.artists)
            favoriteSongsForPicks.forEach { if (it.artist.isNotBlank()) add(it.artist) }
            ytHistorySongs.forEach { if (it.artist.isNotBlank()) add(it.artist) }
            if (intelligenceEnabled) intelligenceSnapshot.tracks.values.asSequence()
                .filter { it.rating != -1 && (it.rating == 1 || it.plays >= 2) && it.artist.isNotBlank() }
                .forEach { add(it.artist) }
        }
    }
    val searchRecommendations by produceState<List<Song>>(
        emptyList(),
        intelligenceEnabled,
        dailyPicksTaste.intelligenceMix,
        favoriteSongsForPicks,
        songsForPicks,
        intelligenceSnapshot,
    ) {
        val ranked = withContext(Dispatchers.Default) {
            val homeTopIds = dailyPicksTaste.intelligenceMix.take(6).mapTo(HashSet()) { it.videoId }
            val freshPool = (songsForPicks.take(40) + favoriteSongsForPicks + dailyPicksTaste.intelligenceMix.drop(6))
                .filterNot { it.isUnresolvedSpotify || it.videoId in homeTopIds }
            val pool = if (freshPool.size >= 5) {
                freshPool
            } else {
                (freshPool + dailyPicksTaste.intelligenceMix).filterNot { it.isUnresolvedSpotify }
            }
            com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator.rankSearchRecommendations(
                candidates = pool,
                snapshot = intelligenceSnapshot,
                enabled = intelligenceEnabled,
                limit = 5,
            )
        }
        if (intelligenceSnapshot === IntelligenceMemory.snapshot.value &&
            intelligenceEnabled == AppSettings.intelligenceEnabled.value
        ) value = ranked
    }
    val combinedPreferredGenres = remember(exploreGenres, dailyPicksTaste.genres) {
        (exploreGenres + dailyPicksTaste.genres).distinct()
    }
    LaunchedEffect(searchRecommendations, preferredArtists, combinedPreferredGenres) {
        com.music.aurelis.intelligence.unified.Aui2SurfaceCoordinator.publishDiscoveryContext(
            searchRecommendations = searchRecommendations,
            preferredArtists = preferredArtists,
            preferredGenres = combinedPreferredGenres,
        )
    }
    return AurelisDiscoveryState(
        localAlbumsForPicks = localAlbumsForPicks,
        favoriteSongsForPicks = favoriteSongsForPicks,
        dailyPicksTaste = dailyPicksTaste,
        organizedHome = organizedHome,
        filteredExplore = filteredExplore,
        searchRecommendations = searchRecommendations,
        preferredArtists = preferredArtists,
        preferredGenres = combinedPreferredGenres,
    )
}

internal data class ExploreCollections(
    val featured: ShelfItem?,
    val fromArtists: List<ShelfItem>,
    val releases: List<ShelfItem>,
    val editorial: List<HomeShelf>,
    val featuredArtist: Boolean,
)

/** Only a release endpoint or an explicit release shelf can establish recency.
 * Recommendations can change ordering, never membership of a chart or artist credit.
 */
internal fun exploreCollections(
    dedicated: List<HomeShelf>,
    editorial: List<HomeShelf>,
    home: List<HomeShelf>,
    artists: Set<String>,
    genres: List<String>,
    ranker: PreparedMusicRanker?,
): ExploreCollections {
    fun ShelfItem.key() = videoId?.takeIf(String::isNotBlank) ?: browseId?.takeIf(String::isNotBlank)
    fun ShelfItem.isRelease() = !videoId.isNullOrBlank() ||
        browseId?.let { MainViewModel.browseTypeOf(it) } == BrowseType.ALBUM
    fun HomeShelf.isNew(): Boolean {
        val label = IntelligenceFeedRanker.genreKey(title)
        return listOf(
            "new releases", "new music", "new albums", "new singles", "new songs",
            "novedades", "nuevos lanzamientos", "lanzamientos recientes", "musica nueva",
            "nuevos albumes", "nuevas canciones", "estrenos",
        ).any { label == it || label.startsWith("$it ") }
    }

    val byArtist = artists.map { it.trim().lowercase() }.filterNot(InnertubeParser::isNoiseArtistToken).toSet()
    val artistIds = artists.mapNotNull(ArtistFacts::browseIdFor).toSet()
    fun ShelfItem.affinity(): Boolean {
        if (artistId in artistIds || this.artists.any { it.browseId in artistIds }) return true
        val names = this.artists.map { it.name } + InnertubeParser.artistOf(this)
        return names.any { it.trim().lowercase() in byArtist }
    }
    val genreKeys = genres.map(IntelligenceFeedRanker::genreKey).filter(String::isNotEmpty).toSet()
    fun ShelfItem.genreMatch(): Boolean {
        if (genreKeys.isEmpty()) return false
        val artist = InnertubeParser.artistOf(this)
        return ArtistFacts.genresFor(artist).any { IntelligenceFeedRanker.genreKey(it) in genreKeys } ||
            subtitle.split('•', '·').any { IntelligenceFeedRanker.genreKey(it) in genreKeys }
    }

    val sources = dedicated + (editorial + home).filter { it.isNew() }
    val pool = sources.flatMap { it.items }.filter { it.isRelease() && it.key() != null }
    // Restore a missing image only from another occurrence of this same release.
    val artwork = pool.filter { !it.thumbnailUrl.isNullOrBlank() }.associate { it.key() to it.thumbnailUrl }
    val unique = pool.groupBy { it.key() }.values.map { copies ->
        // One endpoint may omit artist credits present in another.
        val item = copies.firstOrNull { it.affinity() } ?: copies.first()
        if (!item.thumbnailUrl.isNullOrBlank()) item else item.copy(
            thumbnailUrl = AppleMusicRedesignCoordinator.selectFeaturedArtworkUrl(
                item.thumbnailUrl, emptyList(), listOf(artwork[item.key()]),
            ),
        )
    }
    val eligible = unique.filterNot { item -> item.key()?.let { ranker?.isExplicitlyRejected(it) } == true }
    val ranked = IntelligenceFeedRanker.rankExploreItems(eligible, artists, genres, ranker)
    val (matches, general) = ranked.partition { it.affinity() }
    val (related, rest) = general.partition { it.genreMatch() }
    val featured = matches.firstOrNull() ?: related.firstOrNull() ?: rest.firstOrNull()
    val used = unique.mapNotNullTo(HashSet()) { it.key() }
    val extra = editorial.distinctBy { IntelligenceFeedRanker.genreKey(it.title) }.mapNotNull { shelf ->
        if (shelf.isNew() || IntelligenceFeedRanker.isTopMusicOrChartShelf(shelf.title)) return@mapNotNull null
        val items = shelf.items.filter { item -> item.key()?.let { used.add(it) } == true }
        if (items.isEmpty()) null else shelf.copy(
            items = IntelligenceFeedRanker.rankExploreItems(items, artists, genres, ranker),
        )
    }
    return ExploreCollections(
        featured = featured,
        fromArtists = matches.filterNot { it == featured },
        releases = (related + rest).filterNot { it == featured },
        editorial = extra,
        featuredArtist = matches.isNotEmpty(),
    )
}

internal data class RadioPicks(
    val ranked: List<Song>,
    val recent: List<Song>,
)

internal fun Song.canSeedRadio(): Boolean {
    if (videoId.isBlank() || isLiveStream(this) || isUnresolvedSpotify) return false
    val config = SourceRegistry.parseTrackKey(videoId)?.first ?: return true
    return SourceRegistry.config(config)?.kind != SourceKind.RADIO_BROWSER
}

/** Rank recordings independently of the current queue. Ties preserve the source ranking. */
internal fun AurelisDiscoveryState.radioPicks(
    history: List<Song>,
    replay: ReplaySummary?,
    home: List<HomeShelf>,
    releases: List<HomeShelf>,
    shelfSong: (ShelfItem) -> Song?,
    useGenres: Boolean,
): RadioPicks {
    fun recordings(shelves: List<HomeShelf>) = shelves.flatMap { shelf ->
        shelf.items.mapNotNull { item ->
            if (isLiveStream(item.durationText)) null
            else shelfSong(item)?.copy(artist = InnertubeParser.artistOf(item), durationText = item.durationText)
        }
    }
    val recents = recordings(home.filter { IntelligenceFeedRanker.isRecentsOrHistoryShelf(it.title) })
    val recent = (history + recents).filter(Song::canSeedRadio).distinctBy(Song::videoId)
    val heard = replay?.songs.orEmpty().map { it.song }.filter(Song::canSeedRadio)
    val favorites = favoriteSongsForPicks.filter(Song::canSeedRadio)
    val personal = (dailyPicksTaste.intelligenceMix + searchRecommendations).filter(Song::canSeedRadio)
    val catalog = recordings(home + releases).filter(Song::canSeedRadio)
    val likedIds = favorites.mapTo(hashSetOf(), Song::videoId)
    val heardIds = (heard + recent).mapTo(hashSetOf(), Song::videoId)
    val personalIds = personal.mapTo(hashSetOf(), Song::videoId)
    fun artistKey(name: String) = (ListeningStats.primaryArtist(name) ?: name).trim().lowercase()
    val artists = preferredArtists.mapTo(hashSetOf(), ::artistKey)
    val genres = if (useGenres) preferredGenres.map(IntelligenceFeedRanker::genreKey).toSet() else emptySet()
    val affinity = mutableMapOf<String, Int>()
    val ranked = (personal + favorites + heard + recent + catalog).distinctBy(Song::videoId).map { song ->
        val artist = artistKey(song.artist)
        val match = affinity.getOrPut(artist) {
            val genreMatch = genres.isNotEmpty() && ArtistFacts.genresFor(artist).any {
                IntelligenceFeedRanker.genreKey(it) in genres
            }
            (if (artist.isNotBlank() && artist in artists) 4 else 0) + (if (genreMatch) 5 else 0)
        }
        val score = match + (if (song.videoId in likedIds) 6 else 0) +
            (if (song.videoId in heardIds) 3 else 0) + (if (song.videoId in personalIds) 2 else 0)
        song to score
    }.sortedByDescending { it.second }.map { it.first }
    return RadioPicks(ranked, recent.take(8))
}
