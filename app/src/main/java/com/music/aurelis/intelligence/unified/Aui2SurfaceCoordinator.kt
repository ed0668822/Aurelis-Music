// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.PreparedMusicRanker
import com.music.aurelis.playback.smart.TrackAnalysis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phase 5: Unified surface ranking coordinator connecting [MusicPreferenceEngine],
 * [Aui2AutoMixAdvisor], and cached AUI 2.0 specialist metadata for AutoPlay, Home,
 * Top Picks, Explore, Search, and Library while preserving opt-out and privacy isolation.
 */
internal object Aui2SurfaceCoordinator {

    private val _searchRecommendations = MutableStateFlow<List<Song>>(emptyList())
    val searchRecommendations: StateFlow<List<Song>> = _searchRecommendations.asStateFlow()

    private val _preferredArtists = MutableStateFlow<Set<String>>(emptySet())
    val preferredArtists: StateFlow<Set<String>> = _preferredArtists.asStateFlow()

    private val _preferredGenres = MutableStateFlow<List<String>>(emptyList())
    val preferredGenres: StateFlow<List<String>> = _preferredGenres.asStateFlow()

    fun publishDiscoveryContext(
        searchRecommendations: List<Song>,
        preferredArtists: Set<String>,
        preferredGenres: List<String>,
    ) {
        _searchRecommendations.value = searchRecommendations
        _preferredArtists.value = preferredArtists
        _preferredGenres.value = preferredGenres
    }

    /**
     * Ranks candidates for a requested surface using [MusicPreferenceEngine] when
     * intelligence is enabled. Returns [candidates] untouched if disabled or < 2 items.
     */
    fun rankSurface(
        surface: RecommendSurface,
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot = IntelligenceMemory.snapshot.value,
        budget: IntelligenceBudget = IntelligenceBudget(64, 64),
        nowMs: Long = System.currentTimeMillis(),
        enabled: Boolean = AppSettings.intelligenceEnabled.value,
        includeOnline: Boolean = surface != RecommendSurface.LIBRARY && AppSettings.intelligenceOnlineDiscovery.value,
    ): List<Song> {
        if (!enabled || candidates.size < 2) return candidates
        return MusicPreferenceEngine.rankForSurface(
            surface = surface,
            candidates = candidates,
            snapshot = snapshot,
            budget = budget,
            nowMs = nowMs,
            includeOnline = includeOnline,
        )
    }

    /**
     * Ranks local/library songs strictly offline (never mixes online discovery signals)
     * when both Intelligence and Library taste ordering are enabled.
     */
    fun rankLibrarySongs(
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot = IntelligenceMemory.snapshot.value,
        budget: IntelligenceBudget = IntelligenceBudget(64, 64),
        nowMs: Long = System.currentTimeMillis(),
        enabled: Boolean = AppSettings.intelligenceEnabled.value && AppSettings.intelligenceLibrary.value,
    ): List<Song> {
        if (!enabled || candidates.size < 2) return candidates
        return rankSurface(
            surface = RecommendSurface.LIBRARY,
            candidates = candidates,
            snapshot = snapshot,
            budget = budget,
            nowMs = nowMs,
            enabled = true,
            includeOnline = false,
        )
    }

    /**
     * Ranks Explore shelves using personal taste signals (artists, acoustic tag labels,
     * and learned profile) while preserving Explore shelf diversity.
     */
    fun rankExploreShelves(
        shelves: List<HomeShelf>,
        signedIn: Boolean,
        preferredArtists: Set<String> = _preferredArtists.value,
        preferredGenres: List<String> = _preferredGenres.value,
        snapshot: IntelligenceSnapshot = IntelligenceMemory.snapshot.value,
        ranker: PreparedMusicRanker? = null,
        enabled: Boolean = AppSettings.intelligenceEnabled.value,
    ): List<HomeShelf> {
        val hasPersonalProfile = signedIn || preferredArtists.isNotEmpty() || snapshot.tracks.isNotEmpty()
        if (!enabled || !hasPersonalProfile || shelves.isEmpty()) return shelves
        return IntelligenceFeedRanker.orderShelvesForHome(
            shelves = shelves,
            hasPersonalProfile = true,
            signedIn = signedIn,
            preferredArtists = preferredArtists,
            preferredGenres = preferredGenres,
        ).mapNotNull { shelf ->
            val items = IntelligenceFeedRanker.filterAndRankHomeShelfItems(
                shelfTitle = shelf.title,
                items = shelf.items,
                preferredArtists = preferredArtists,
                preferredGenres = preferredGenres,
                aiEnabled = true,
                ranker = ranker,
            )
            if (items.isEmpty()) null else shelf.copy(items = items)
        }
    }

    /**
     * Ranks AutoPlay candidates combining personal taste with harmonic/tempo/energy
     * smoothness using cached [Aui2EnrichedTrackMetadata] for both seed and candidates.
     */
    fun rankAutoPlayWithSpecialists(
        seedTrackId: String?,
        currentTrack: TrackAnalysis?,
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot = IntelligenceMemory.snapshot.value,
        budget: IntelligenceBudget = IntelligenceBudget(64, 64),
        nowMs: Long = System.currentTimeMillis(),
        enabled: Boolean = AppSettings.intelligenceEnabled.value,
        analysisOf: (Song) -> TrackAnalysis? = { null },
    ): List<Song> {
        if (!enabled || candidates.size < 2) return candidates
        val seedMeta = seedTrackId?.let(AurelisUnifiedIntelligence::metadataForTrack)
        return MusicPreferenceEngine.rankAutoPlayCandidates(
            currentTrack = currentTrack,
            currentMeta = seedMeta,
            candidates = candidates,
            snapshot = snapshot,
            budget = budget,
            nowMs = nowMs,
            analysisOf = analysisOf,
            metaOf = { song -> AurelisUnifiedIntelligence.metadataForTrack(song.videoId) },
        )
    }

    /**
     * Produces a compact, artist-diversified, deduplicated list of AI song
     * recommendations for the blank Search surface.
     */
    fun rankSearchRecommendations(
        candidates: List<Song>,
        snapshot: IntelligenceSnapshot = IntelligenceMemory.snapshot.value,
        budget: IntelligenceBudget = IntelligenceBudget(64, 64),
        nowMs: Long = System.currentTimeMillis(),
        enabled: Boolean = AppSettings.intelligenceEnabled.value,
        limit: Int = 5,
    ): List<Song> {
        val unique = IntelligenceFeedRanker.deduplicateSongs(candidates)
        if (unique.isEmpty()) return emptyList()
        val ordered = if (enabled && unique.size >= 2) {
            rankSurface(
                surface = RecommendSurface.TOP_PICKS,
                candidates = unique,
                snapshot = snapshot,
                budget = budget,
                nowMs = nowMs,
                enabled = true,
            )
        } else {
            unique
        }
        val picked = mutableListOf<Song>()
        val seenArtists = HashSet<String>()
        for (song in ordered) {
            if (picked.size >= limit) break
            val artistKey = song.artist.trim().lowercase()
            if (artistKey.isEmpty() || seenArtists.add(artistKey)) {
                picked += song
            }
        }
        if (picked.size < limit) {
            for (song in ordered) {
                if (picked.size >= limit) break
                if (picked.none { it.videoId == song.videoId }) picked += song
            }
        }
        return picked
    }

    data class RankedHomeFeed(
        val quickPicks: List<Song>,
        val shelves: List<HomeShelf>,
    )

    /**
     * Unified AI <-> Home bridge:
     * - Signed-in (YouTube Music): reorders YouTube Music recommendations & shelves via
     *   [MusicPreferenceEngine] and taste signals while keeping YT Music mixes intact.
     * - Guest with local listening history: prioritizes local/learned taste and suggests
     *   matching songs across quick picks and shelves.
     * - Cold-start guest (no history yet): leads with clean Top Music / Charts and filters
     *   out unfamiliar random videos.
     */
    fun rankHomeFeed(
        quickPickCandidates: List<Song>,
        shelves: List<HomeShelf>,
        signedIn: Boolean,
        preferredArtists: Set<String>,
        preferredGenres: List<String>,
        favoriteIds: Set<String>,
        snapshot: IntelligenceSnapshot = IntelligenceMemory.snapshot.value,
        ranker: PreparedMusicRanker? = null,
        budget: IntelligenceBudget = IntelligenceBudget(64, 64),
        nowMs: Long = System.currentTimeMillis(),
        enabled: Boolean = AppSettings.intelligenceEnabled.value,
        includeOnline: Boolean = AppSettings.intelligenceOnlineDiscovery.value,
    ): RankedHomeFeed {
        val hasPersonalProfile = signedIn || preferredArtists.isNotEmpty() || snapshot.tracks.isNotEmpty()
        val dedupedPicks = IntelligenceFeedRanker.deduplicateSongs(quickPickCandidates)
        val cleanPicks = if (!hasPersonalProfile) {
            val audioOnly = dedupedPicks.filterNot { it.isVideo }
            if (audioOnly.isNotEmpty()) audioOnly else dedupedPicks
        } else {
            dedupedPicks
        }
        val rankedPicks = if (enabled && cleanPicks.size >= 2 && hasPersonalProfile) {
            rankSurface(
                surface = RecommendSurface.HOME,
                candidates = cleanPicks,
                snapshot = snapshot,
                budget = budget,
                nowMs = nowMs,
                enabled = true,
                includeOnline = includeOnline,
            )
        } else if (hasPersonalProfile) {
            IntelligenceFeedRanker.rankBasicSongsByHistory(
                songs = cleanPicks,
                preferredArtists = preferredArtists,
                favoriteIds = favoriteIds,
            )
        } else {
            cleanPicks
        }

        val orderedShelves = IntelligenceFeedRanker.orderShelvesForHome(
            shelves = shelves,
            hasPersonalProfile = hasPersonalProfile,
            signedIn = signedIn,
            preferredArtists = preferredArtists,
            preferredGenres = preferredGenres,
        ).mapNotNull { shelf ->
            val items = IntelligenceFeedRanker.filterAndRankHomeShelfItems(
                shelfTitle = shelf.title,
                items = shelf.items,
                preferredArtists = preferredArtists,
                preferredGenres = preferredGenres,
                aiEnabled = enabled && hasPersonalProfile,
                ranker = if (enabled && hasPersonalProfile) ranker else null,
            )
            if (items.isEmpty()) null else shelf.copy(items = items)
        }

        return RankedHomeFeed(
            quickPicks = rankedPicks,
            shelves = orderedShelves,
        )
    }
}
