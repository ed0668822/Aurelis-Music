// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data

import com.music.aurelis.data.model.Song
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import kotlin.random.Random

/**
 * Songs to round out an editable playlist YouTube offered nothing for —
 * device playlists and user playlists whose page carried no suggestion shelf.
 */
object PlaylistSuggestions {

    /** How many suggestions a page shows. */
    const val MAX = 10

    /** How many of the playlist's tracks seed a station. */
    private const val SEEDS = 3

    private const val YOUTUBE_ID_LENGTH = 11

    suspend fun pick(
        playlist: List<Song>,
        random: Random = Random.Default,
        radio: suspend (videoId: String) -> List<Song>?,
    ): List<Song> {
        val seeds = seeds(playlist, random)
        if (seeds.isEmpty()) return emptyList()
        val stations = coroutineScope {
            seeds.map { seed -> async { radio(seed.videoId).orEmpty() } }.awaitAll()
        }
        return merge(stations, playlist)
    }

    /**
     * The newest playable track, then others picked at random.
     */
    fun seeds(playlist: List<Song>, random: Random = Random.Default): List<Song> {
        val playable = playlist
            .filter { it.localUri == null && !it.isPodcast && it.videoId.length == YOUTUBE_ID_LENGTH }
            .distinctBy { it.videoId }
        if (playable.isEmpty()) return emptyList()
        val newest = playable.last()
        return listOf(newest) + playable.dropLast(1).shuffled(random).take(SEEDS - 1)
    }

    /**
     * Interleaves stations, skipping tracks already in the playlist (by ID or normalized title|artist)
     * as well as videos and podcasts.
     */
    fun merge(stations: List<List<Song>>, playlist: List<Song>): List<Song> {
        val ids = playlist.mapTo(HashSet()) { it.videoId }
        val names = playlist.mapTo(HashSet()) { nameOf(it) }
        val out = ArrayList<Song>(MAX)
        val longest = stations.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (station in stations) {
                val song = station.getOrNull(i) ?: continue
                if (song.isVideo || song.isPodcast) continue
                if (!ids.add(song.videoId) || !names.add(nameOf(song))) continue
                out += song
                if (out.size == MAX) return out
            }
        }
        return out
    }

    private fun nameOf(song: Song): String {
        val title = song.title.lowercase(Locale.ROOT).substringBefore(" (").substringBefore(" [").trim()
        val artist = song.artist.lowercase(Locale.ROOT)
            .split(",", " & ", " x ", " feat", " ft.").first().trim()
        return "$title|$artist"
    }
}
