// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.LocalSearchEngine
import com.music.aurelis.data.model.EntityType
import com.music.aurelis.data.model.SearchHistoryEntity
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.SearchHistory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchIntentAndLocalEngineTest {

    @After
    fun tearDown() {
        SearchHistory.clear()
        SearchHistory.clearLocalQueries()
    }

    private fun localSong(id: String, title: String, artist: String, album: String? = null) = Song(
        videoId = id,
        title = title,
        artist = artist,
        albumName = album,
        thumbnailUrl = null,
        localUri = "content://media/external/audio/media/$id",
    )

    @Test
    fun intentClassifierDetectsSongByArtistAndMoodAndLocal() {
        val songByArtist = SearchIntentClassifier.classify("canción Yellow de Coldplay")
        assertEquals(SearchIntent.SONG_BY_ARTIST, songByArtist.intent)
        assertEquals("Yellow", songByArtist.songQuery)
        assertEquals("Coldplay", songByArtist.artistQuery)

        val mood = SearchIntentClassifier.classify("música tranquila para estudiar")
        assertEquals(SearchIntent.MOOD_ACTIVITY, mood.intent)
        assertTrue("Focus" in mood.matchedAcousticTags)
        assertTrue("Chill" in mood.matchedAcousticTags)

        val local = SearchIntentClassifier.classify("Cerati en mi biblioteca")
        assertTrue(local.localOnly)
    }

    @Test
    fun localSearchEngineSupportsTypoToleranceAndGroupedEntities() {
        val library = listOf(
            localSong("1", "Persiana Americana", "Soda Stereo", "Signos"),
            localSong("2", "De Música Ligera", "Soda Stereo", "Canción Animal"),
            localSong("3", "Bohemian Rhapsody", "Queen", "A Night at the Opera"),
        )
        // Typo: "Persina" -> "Persiana"
        val res = LocalSearchEngine.search("Persina", library)
        assertEquals(listOf("1"), res.songs.map { it.videoId })
        assertEquals(listOf("Soda Stereo"), res.artists.map { it.title })
        assertEquals(listOf("Signos"), res.albums.map { it.title })
    }

    @Test
    fun localSearchEngineStrictlyFiltersOnlineSongsFromLocalAiPicks() {
        val online = Song(videoId = "yt1", title = "Online Hit", artist = "Pop Star", thumbnailUrl = null, localUri = null)
        val offline = localSong("loc1", "Offline Gem", "Local Artist")
        val picked = LocalSearchEngine.strictlyLocalSuggestions(listOf(online, offline), emptyList())
        assertEquals(listOf(offline), picked)
    }

    @Test
    fun refineSearchSuggestionsDropsIndexZeroEchoWhenCompletionsExist() {
        val refined = IntelligenceFeedRanker.refineSearchSuggestions(
            query = "linkin park",
            rawSuggestions = listOf("linkin park", "linkin park numb", "linkin park in the end"),
            preferredArtists = setOf("Linkin Park"),
        )
        assertFalse(refined.first().equals("linkin park", ignoreCase = true))
        assertEquals("linkin park numb", refined.first())
    }

    @Test
    fun searchHistoryIsolatesLocalQueriesFromCatalogueHistory() {
        SearchHistory.clear()
        SearchHistory.clearLocalQueries()

        SearchHistory.record(
            SearchHistoryEntity(
                id = "yt_1",
                title = "Catalogue Song",
                subtitle = "Online Artist",
                artworkUrl = null,
                entityType = EntityType.TRACK,
            ),
        )
        SearchHistory.recordLocalQuery("Soda Stereo")

        assertEquals(listOf("Soda Stereo"), SearchHistory.localRecent.value)
        assertEquals(listOf("yt_1"), SearchHistory.recent.value.map { it.id })

        SearchHistory.clearLocalQueries()
        assertTrue(SearchHistory.localRecent.value.isEmpty())
        assertEquals(1, SearchHistory.recent.value.size)
    }
}
