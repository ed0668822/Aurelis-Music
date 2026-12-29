// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data

import com.music.aurelis.data.model.BrowseType
import com.music.aurelis.data.model.Song
import com.music.aurelis.intelligence.AcousticSignature
import com.music.aurelis.intelligence.IntelligenceSearchRanker
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.SearchIntentClassifier
import com.music.aurelis.intelligence.unified.LightweightIntelligenceEngine
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

data class LocalSearchSectionedResults(
    val songs: List<Song> = emptyList(),
    val artists: List<LocalGroup> = emptyList(),
    val albums: List<LocalGroup> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val matchedMoodTags: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty()
}

/**
 * Strictly offline search and real-time suggestion engine for the device library.
 * Groups matching songs, artists, and albums with typo tolerance and 98-tag acoustic matching.
 */
object LocalSearchEngine {

    val QUICK_LOCAL_MOODS: List<String> = listOf(
        "Chill",
        "Focus",
        "Workout",
        "Acoustic",
        "Energetic",
        "Late Night",
    )

    internal fun search(
        query: String,
        librarySongs: List<Song>,
        snapshot: IntelligenceSnapshot = IntelligenceSnapshot(),
        lookup: ((Song) -> AcousticSignature?)? = null,
        context: CoroutineContext = EmptyCoroutineContext,
        songsOnly: Boolean = false,
    ): LocalSearchSectionedResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || librarySongs.isEmpty()) return LocalSearchSectionedResults()

        val knownArtists = librarySongs.mapNotNullTo(HashSet()) {
            context.ensureActive()
            it.artist.takeIf(String::isNotBlank)
        }
        val intent = SearchIntentClassifier.classify(trimmed, knownArtists = knownArtists, forceLocal = true)
        val ranker = IntelligenceSearchRanker(
            rawQuery = trimmed,
            snapshot = snapshot,
            neural = null,
            lookup = lookup,
            knownArtists = knownArtists,
            intentOverride = intent,
        )

        val matchedSongs = ranker.rankSongs(librarySongs.filter {
            context.ensureActive()
            ranker.relevance(it) > 0
        })
        context.ensureActive()
        if (songsOnly) return LocalSearchSectionedResults(songs = matchedSongs, matchedMoodTags = intent.matchedAcousticTags)
        val normQuery = LightweightIntelligenceEngine.normalize(trimmed)

        val artistGroups = matchedSongs
            .filter { it.artist.isNotBlank() }
            .groupBy { it.artist.trim() }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Song>>> { (artist, _) ->
                    val n = LightweightIntelligenceEngine.normalize(artist)
                    when {
                        n == normQuery -> 3
                        n.startsWith(normQuery) -> 2
                        n.contains(normQuery) -> 1
                        else -> 0
                    }
                }.thenByDescending { it.value.size },
            )
            .take(6)
            .map { (artist, songs) ->
                LocalGroup(
                    browseId = LocalGroups.artistPageId("local:library", artist),
                    title = artist,
                    subtitle = "",
                    thumbnailUrl = songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                    type = BrowseType.ARTIST,
                    songs = songs,
                )
            }

        context.ensureActive()
        val albumGroups = matchedSongs
            .filter { !it.albumName.isNullOrBlank() }
            .groupBy { it.albumName!!.trim() }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Song>>> { (album, _) ->
                    val n = LightweightIntelligenceEngine.normalize(album)
                    when {
                        n == normQuery -> 3
                        n.startsWith(normQuery) -> 2
                        n.contains(normQuery) -> 1
                        else -> 0
                    }
                }.thenByDescending { it.value.size },
            )
            .take(6)
            .map { (album, songs) ->
                LocalGroup(
                    browseId = LocalGroups.albumPageId("local:library", album),
                    title = album,
                    subtitle = songs.firstOrNull()?.artist.orEmpty(),
                    thumbnailUrl = songs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl,
                    type = BrowseType.ALBUM,
                    songs = songs,
                )
            }

        val suggestionPool = LinkedHashSet<String>()
        artistGroups.forEach { suggestionPool += it.title }
        albumGroups.forEach { suggestionPool += it.title }
        matchedSongs.take(8).forEach { suggestionPool += it.title }
        val suggestions = suggestionPool
            .filterNot { LightweightIntelligenceEngine.normalize(it) == normQuery }
            .take(6)

        return LocalSearchSectionedResults(
            songs = matchedSongs,
            artists = artistGroups,
            albums = albumGroups,
            suggestions = suggestions,
            matchedMoodTags = intent.matchedAcousticTags,
        )
    }

    /** Filters AI recommendations strictly to songs present on the device. */
    fun strictlyLocalSuggestions(candidates: List<Song>, fallbackLibrary: List<Song>): List<Song> {
        val localCandidates = candidates.filter { !it.localUri.isNullOrBlank() }
        if (localCandidates.isNotEmpty()) return localCandidates.take(6)
        return fallbackLibrary.filter { !it.localUri.isNullOrBlank() }.take(6)
    }
}
