// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.replay

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.durationMillis
import com.music.aurelis.data.stats.ArtistFacts
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.RankedSong
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.playback.resolvePlaybackUri
import java.util.Locale
import kotlin.math.abs

/** The recording a story card plays, with the song kept so the card can say what it is. */
internal data class ReplayTrack(val song: Song, val uri: String, val startMs: Long = 0L)

/**
 * Matches remote/history track IDs against local device recordings by normalized title,
 * artist, and duration (±3s) so both live Replay stories and MP4 export find the same audio.
 */
internal fun buildMatchingLocalLibrary(
    summary: ReplaySummary,
    librarySongs: List<Song>,
): Map<String, Song> {
    if (librarySongs.isEmpty()) return emptyMap()
    val library = librarySongs.associateBy { it.videoId }
    fun identity(value: String) = value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    val aliases = summary.songs.mapNotNull { entry ->
        val remote = entry.song
        if (remote.videoId in library) return@mapNotNull null
        val duration = remote.durationMillis()
        if (duration <= 0L) return@mapNotNull null
        val title = identity(remote.title)
        val artist = identity(remote.artist)
        val match = librarySongs.asSequence().filter { local ->
            val localDuration = local.durationMillis()
            identity(local.title) == title && identity(local.artist) == artist &&
                localDuration > 0L && abs(localDuration - duration) <= 3_000L
        }.minByOrNull { abs(it.durationMillis() - duration) }
        match?.let { remote.videoId to it }
    }.toMap()
    return library + aliases
}

/**
 * Guarantees continuous audio across all exported MP4 chapters whenever at least one
 * playable local/cached track exists, filling any unmatched chapter gaps without
 * repeating an adjacent chapter's track when alternatives are available.
 */
internal fun fillExportAudioGaps(
    pages: List<ReplayStoryPage>,
    tracks: Map<ReplayStoryPage, ReplayTrack>,
): Map<ReplayStoryPage, ReplayTrack> {
    if (tracks.isEmpty() || tracks.size >= pages.size) return tracks
    val pool = tracks.values.distinctBy { it.uri }
    if (pool.isEmpty()) return tracks
    val filled = LinkedHashMap<ReplayStoryPage, ReplayTrack>(pages.size)
    pages.forEachIndexed { index, page ->
        val existing = tracks[page]
        if (existing != null) {
            filled[page] = existing
        } else {
            val prevUri = pages.getOrNull(index - 1)?.let { filled[it]?.uri }
            val nextUri = pages.getOrNull(index + 1)?.let { tracks[it]?.uri }
            val candidate = pool.firstOrNull { it.uri != prevUri && it.uri != nextUri }
                ?: pool.firstOrNull { it.uri != prevUri }
                ?: pool.first()
            filled[page] = candidate
        }
    }
    return filled
}

/**
 * Assign playable recordings to the story's cards once for the entire story,
 * not once per swipe.
 *
 * Category truth comes first: the song card plays its actual winner, the artist
 * card a track by the winning artist, and so on. A recording may repeat to
 * preserve that correspondence. Unrelated recordings are used only by general
 * pages; a category without a playable matching recording is silent.
 *
 * General pages prefer unused recordings, then reuse a least-used recording
 * that differs from neighbouring cards whenever possible.
 *
 * Only recordings that are already on the device are considered — local files
 * and complete, previously played cache entries. No network request is made.
 */
internal fun replaySoundtrack(
    summary: ReplaySummary,
    pages: List<ReplayStoryPage>,
    library: Map<String, Song>,
    cachedSources: Map<String, String> = emptyMap(),
    aiPreferredTrackId: String? = null,
    discoveryTrackId: String? = null,
): Map<ReplayStoryPage, ReplayTrack> {
    val ranked: List<Pair<Song, String>> = summary.songs
        .sortedWith(
            compareByDescending<RankedSong> { it.ms }
                .thenByDescending { it.plays }
                .thenBy { it.song.videoId },
        )
        .mapNotNull { entry ->
            val song = entry.song
            val local = library[song.videoId]
            val source = local?.localUri ?: song.videoId.takeIf { it.startsWith("content://media/") }
            val playable = source?.let { resolvePlaybackUri(it, local?.localPath) }
                ?: cachedSources[song.videoId]
            playable?.let { song to it }
        }
        .distinctBy { it.first.videoId }
    val result = linkedMapOf<ReplayStoryPage, ReplayTrack>()
    val usedIds = mutableSetOf<String>()
    val usedUris = mutableSetOf<String>()

    fun assign(page: ReplayStoryPage, allowReuse: Boolean = false, matches: (Song) -> Boolean) {
        if (page !in pages || page in result) return
        val (song, uri) = ranked.firstOrNull { (song, uri) ->
            (allowReuse || (song.videoId !in usedIds && uri !in usedUris)) && matches(song)
        } ?: return
        result[page] = ReplayTrack(song, uri)
        usedIds += song.videoId
        usedUris += uri
    }

    // The top-song card gets the most listened available track. Artist,
    // album and genre get their strongest remaining matching recordings.
    val leadingId = summary.songs.firstOrNull()?.song?.videoId
    assign(ReplayStoryPage.SONGS, allowReuse = true) { it.videoId == leadingId }
    // The opening collage and the final summary both feature the leading cover.
    assign(ReplayStoryPage.INTRO, allowReuse = true) { it.videoId == leadingId }
    assign(ReplayStoryPage.SUMMARY, allowReuse = true) { it.videoId == leadingId }
    summary.artists.firstOrNull()?.let { artist ->
        assign(ReplayStoryPage.ARTISTS, allowReuse = true) { song ->
            (song.artistId != null && song.artistId == artist.browseId) ||
                (ListeningStats.primaryArtist(song.artist) ?: song.artist).equals(artist.title, true)
        }
    }
    summary.albums.firstOrNull()?.let { album ->
        assign(ReplayStoryPage.ALBUMS, allowReuse = true) { song ->
            (song.albumId != null && song.albumId == album.browseId) ||
                (song.albumName.equals(album.title, true) &&
                    (album.subtitle.isNullOrBlank() || song.artist.equals(album.subtitle, true)))
        }
    }
    summary.genres.firstOrNull()?.let { genre ->
        assign(ReplayStoryPage.GENRES, allowReuse = true) { song ->
            ArtistFacts.genresFor(ListeningStats.primaryArtist(song.artist) ?: song.artist)
                .any { it.equals(genre.title, true) }
        }
    }
    // Aurelis Intelligence personality & discoveries chapters sync to their standout tracks.
    if (!aiPreferredTrackId.isNullOrBlank()) {
        assign(ReplayStoryPage.AI_PERSONALITY) { it.videoId == aiPreferredTrackId }
    }
    if (!discoveryTrackId.isNullOrBlank()) {
        assign(ReplayStoryPage.DISCOVERIES) { it.videoId == discoveryTrackId }
    }
    summary.annual?.let { annual ->
        annual.mostRepeatedSong?.let { title ->
            assign(ReplayStoryPage.ANNUAL_MOMENTS, allowReuse = true) { it.title.equals(title, true) }
        }
        listOf(
            ReplayStoryPage.ANNUAL_MONTHS_FIRST to 1..6,
            ReplayStoryPage.ANNUAL_MONTHS_SECOND to 7..12,
        ).forEach { (page, months) ->
            val artist = annual.months.filter { it.month.monthValue in months }
                .maxByOrNull { it.milliseconds }?.topArtist
            if (!artist.isNullOrBlank()) {
                assign(page) { song ->
                    (ListeningStats.primaryArtist(song.artist) ?: song.artist).equals(artist, true)
                }
            }
        }
    }

    // Only unthemed pages may use an unrelated recording.
    // A missing category match is silent rather than misrepresenting the winner.
    val contextual = setOf(
        ReplayStoryPage.SONGS,
        ReplayStoryPage.ARTISTS,
        ReplayStoryPage.ALBUMS,
        ReplayStoryPage.GENRES,
        ReplayStoryPage.SUMMARY,
    )
    val required = contextual.filter { page ->
        when (page) {
            ReplayStoryPage.SONGS, ReplayStoryPage.SUMMARY -> summary.songs.isNotEmpty()
            ReplayStoryPage.ARTISTS -> summary.artists.isNotEmpty()
            ReplayStoryPage.ALBUMS -> summary.albums.isNotEmpty()
            ReplayStoryPage.GENRES -> summary.genres.isNotEmpty()
            else -> false
        }
    }.toSet()
    pages.filter { it !in required }.forEach { assign(it) { true } }

    // Whatever is still without music reuses the least-used recording, never
    // the one the card before it is playing nor the one the card after it is
    // already assigned, so neighbouring cards still change.
    if (ranked.isNotEmpty()) {
        val uses = mutableMapOf<String, Int>()
        result.values.forEach { uses[it.song.videoId] = (uses[it.song.videoId] ?: 0) + 1 }
        var previous: String? = null
        pages.forEachIndexed { index, page ->
            val next = pages.getOrNull(index + 1)?.let { result[it]?.song?.videoId }
            if (page in required && page !in result) {
                previous = null
                return@forEachIndexed
            }
            val track = result[page] ?: run {
                val (song, uri) = ranked
                    .filter { it.first.videoId != previous && it.first.videoId != next }
                    .ifEmpty { ranked }
                    .minWith(compareBy<Pair<Song, String>> { uses[it.first.videoId] ?: 0 })
                uses[song.videoId] = (uses[song.videoId] ?: 0) + 1
                ReplayTrack(song, uri).also { result[page] = it }
            }
            previous = track.song.videoId
        }
    }
    return result
}

/**
 * Where in a recording a card's preview starts.
 *
 * A heuristic and not a detection: the first chorus of most songs lands between
 * a quarter and a third of the way in, so the preview starts at 28% of the
 * duration, never before 12 seconds and never so late that fewer than
 * [REPLAY_PREVIEW_WINDOW_MS] remain. A recording shorter than the window plays
 * from its start, and an unknown duration (negative, as `C.TIME_UNSET` is)
 * does too.
 */
internal fun replayPreviewStartMs(durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    val room = durationMs - REPLAY_PREVIEW_WINDOW_MS
    if (room <= 0L) return 0L
    val target = (durationMs * 0.28).toLong().coerceIn(MIN_PREVIEW_START_MS, MAX_PREVIEW_START_MS)
    return target.coerceAtMost(room)
}

/** What a preview has to be able to play: the card, the crossfade out of it, and some slack. */
internal const val REPLAY_PREVIEW_WINDOW_MS = 20_000L
private const val MIN_PREVIEW_START_MS = 12_000L
private const val MAX_PREVIEW_START_MS = 70_000L
