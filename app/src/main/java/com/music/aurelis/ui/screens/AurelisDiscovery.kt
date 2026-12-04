// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.intelligence.DecisionMode
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.LocalGroups
import com.music.aurelis.data.model.MoodGenreSection
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.TopPickMood
import com.music.aurelis.intelligence.AcousticTasteProfile
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.isUnresolvedSpotify
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.HomeIntelligenceRanking
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceCore
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.LocalMusicIntelligence
import com.music.aurelis.playback.smart.LocalAcousticCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class AurelisDiscoveryState(
    val localAlbumsForPicks: List<ShelfItem>,
    val favoriteSongsForPicks: List<Song>,
    val dailyPicksTaste: DailyPicksTaste,
    val filteredExplore: UiState<List<MoodGenreSection>>,
    val exploreEmptyMessage: Int?,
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
    hideTopPicks: Boolean,
    hideHomeVideos: Boolean,
    exploreState: UiState<List<MoodGenreSection>>,
): AurelisDiscoveryState {
    val intelligenceEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val intelligenceHome by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val intelligenceOnlineDiscovery by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val useIntelligenceHome = intelligenceEnabled && intelligenceHome
    val useIntelligenceOnline = useIntelligenceHome && intelligenceOnlineDiscovery
    val intelligenceSnapshot by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val preparedProfile by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val workerActivity by IntelligenceCore.activity.collectAsStateWithLifecycle()
    val analysisRevision = workerActivity[IntelligenceWorker.AUDIO]
    val intelligencePerformance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val songsForPicks = deviceSongs.takeUnless { hideTopPicks }.orEmpty()
    val localAlbumsForPicks by produceState(emptyList<ShelfItem>(), songsForPicks) {
        value = withContext(Dispatchers.Default) {
            LocalGroups.albumsOf("local:all", songsForPicks, emptyList()).map { album ->
                ShelfItem(album.title, album.subtitle, album.thumbnailUrl, videoId = null, browseId = album.browseId)
            }
        }
    }
    // Read the complete device listening chart without requesting artist metadata.
    // Refresh on entry, pull-to-refresh and periodically while Home is visible.
    val listeningTaste by produceState<ReplaySummary?>(null, homeVisible, refreshKey, hideTopPicks) {
        if (hideTopPicks || !homeVisible) return@produceState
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
        null, listeningTaste, songsForPicks, favoriteSongsForPicks, genreFactsRevision, replayGenresAllowed,
        hideTopPicks, hideHomeVideos, homeTastePolicy, intelligenceSnapshot, preparedProfile, intelligencePerformance, homeVisible, analysisRevision,
    ) {
        if (hideTopPicks || !homeVisible) return@produceState
        val (taste, decisionMode) = withContext(Dispatchers.Default) {
            val history = listeningTaste
            val budget = if (useIntelligenceHome) IntelligenceBudget.resolve(context, intelligencePerformance)
                else IntelligenceBudget(0, 0)
            val ranker = if (useIntelligenceHome) LocalMusicIntelligence.prepare(
                intelligenceSnapshot, enabled = true, nowMs = android.os.SystemClock.elapsedRealtime(), budget = budget,
            ) else null
            fun songKey(song: Song) = song.localUri?.takeIf { it.isNotBlank() } ?: song.videoId
            val knownSongs = (songsForPicks + favoriteSongsForPicks).associateBy(::songKey)
            val youtubeId = Regex("[A-Za-z0-9_-]{11}")
            val heard = history?.songs.orEmpty().mapNotNull { entry ->
                knownSongs[songKey(entry.song)] ?: entry.song.takeIf {
                    it.videoId.matches(youtubeId) && !it.isUnresolvedSpotify
                }
            }
            val playable = (heard + favoriteSongsForPicks + songsForPicks)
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
            val artists = (history?.artists.orEmpty().map { it.title } + favoriteSongsForPicks.map { it.artist })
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
            if (ranker != null) IntelligenceMemory.evaluated(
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
        if (useIntelligenceHome && taste.intelligenceMix.isNotEmpty() &&
            AppSettings.intelligenceEnabled.value && AppSettings.intelligenceHome.value &&
            intelligenceSnapshot.resetEpoch == IntelligenceMemory.snapshot.value.resetEpoch
        ) IntelligenceCore.record(IntelligenceWorker.HOME)
        if (intelligenceSnapshot.resetEpoch == IntelligenceMemory.snapshot.value.resetEpoch) {
            IntelligenceCore.decided(IntelligenceWorker.HOME, decisionMode)
            IntelligenceCore.decided(IntelligenceWorker.DISCOVERY, decisionMode)
        }
        value = homeTastePolicy to taste
    }
    val dailyPicksTaste = preparedHomeTaste?.takeIf { it.first == homeTastePolicy }?.second ?: DailyPicksTaste()
    // Explore reads cached metadata only. Never let a Replay aggregate restore a
    // genre preference after clearing the independent Intelligence memory.
    val exploreTastePolicy = Triple(intelligenceEnabled, replayGenresAllowed, intelligenceSnapshot.resetEpoch)
    val preparedExplore by produceState<Pair<Triple<Boolean, Boolean, Long>, List<String>>?>(
        null, exploreVisible, exploreTastePolicy, intelligenceSnapshot, genreFactsRevision,
    ) {
        if (!exploreVisible) return@produceState
        value = exploreTastePolicy to if (intelligenceEnabled && replayGenresAllowed) {
            withContext(Dispatchers.Default) {
                IntelligenceFeedRanker.preferredGenres(intelligenceSnapshot.tracks.values) { artist ->
                    ArtistFacts.genresFor(ListeningStats.primaryArtist(artist) ?: artist)
                }
            }
        } else emptyList()
    }
    val exploreGenres = preparedExplore?.takeIf { it.first == exploreTastePolicy }?.second.orEmpty()
    val filteredExplore = remember(intelligenceEnabled, exploreState, exploreGenres) {
        val loaded = exploreState as? UiState.Success
        if (intelligenceEnabled && loaded != null) {
            UiState.Success(IntelligenceFeedRanker.exploreOrFallback(loaded.data, exploreGenres))
        } else exploreState
    }
    return AurelisDiscoveryState(
        localAlbumsForPicks,
        favoriteSongsForPicks,
        dailyPicksTaste,
        filteredExplore,
        when {
            !intelligenceEnabled -> null
            exploreGenres.isEmpty() -> R.string.intelligence_no_data
            else -> R.string.nothing_to_explore
        },
    )
}
