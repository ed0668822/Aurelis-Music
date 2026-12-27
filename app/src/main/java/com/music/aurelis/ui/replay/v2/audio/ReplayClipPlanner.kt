// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.audio

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import java.util.Locale

/**
 * Assigns a verified playable [Song] to each Replay v2 story scene from [ReplaySnapshot],
 * reserving signature tracks for spotlight scenes and avoiding adjacent duplicates whenever
 * at least two distinct playable tracks exist.
 */
fun planSceneClips(
    snapshot: ReplaySnapshot,
    scenes: List<SceneSpec>,
): Map<ReplaySceneKind, Song?> {
    val playableSongs = snapshot.playableTracks
        .mapNotNull { it.song }
        .distinctBy { it.videoId }
    if (playableSongs.isEmpty() || scenes.isEmpty()) return emptyMap()

    val sceneKinds = scenes.map { it.kind }
    val first = playableSongs.first()
    val used = mutableSetOf<String>()
    val planned = LinkedHashMap<ReplaySceneKind, Song?>()

    fun claim(song: Song?): Song? = song?.also { used += it.videoId }

    fun topSongByArtist(artistName: String?, avoid: Set<String>): Song? {
        val want = artistName?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        return playableSongs.firstOrNull { song ->
            if (song.videoId in avoid) return@firstOrNull false
            val lead = (ListeningStats.primaryArtist(song.artist) ?: song.artist)
                .trim()
                .lowercase(Locale.ROOT)
            lead == want || song.artist.trim().lowercase(Locale.ROOT) == want
        }
    }

    fun nextUnused(avoidAdjacentTo: Set<String> = emptySet()): Song? {
        val fresh = playableSongs.firstOrNull { it.videoId !in used && it.videoId !in avoidAdjacentTo }
        if (fresh != null) return claim(fresh)
        val nonAdjacent = playableSongs.firstOrNull { it.videoId !in avoidAdjacentTo }
        return nonAdjacent ?: first
    }

    // Reserve signature tracks for scenes that explicitly showcase them.
    if (ReplaySceneKind.INTRO in sceneKinds) planned[ReplaySceneKind.INTRO] = claim(first)
    if (ReplaySceneKind.TIME in sceneKinds) planned[ReplaySceneKind.TIME] = claim(playableSongs.getOrNull(1) ?: first)
    if (ReplaySceneKind.TRACK in sceneKinds) {
        planned[ReplaySceneKind.TRACK] = claim(first)
    }
    if (ReplaySceneKind.FINAL in sceneKinds) {
        planned[ReplaySceneKind.FINAL] = first
        used += first.videoId
    }
    if (ReplaySceneKind.ARTIST in sceneKinds) {
        val topArtist = snapshot.artists.firstOrNull()?.title
        val artistSong = topSongByArtist(topArtist, emptySet())
            ?: first
        planned[ReplaySceneKind.ARTIST] = claim(artistSong)
    }
    if (ReplaySceneKind.ALBUM in sceneKinds) {
        val topAlbum = snapshot.albums.firstOrNull()?.title?.trim()?.lowercase(Locale.ROOT)
        val albumSong = if (!topAlbum.isNullOrEmpty()) {
            playableSongs.firstOrNull {
                it.videoId !in used && it.albumName?.trim()?.lowercase(Locale.ROOT) == topAlbum
            } ?: playableSongs.firstOrNull {
                it.albumName?.trim()?.lowercase(Locale.ROOT) == topAlbum
            }
        } else {
            null
        }
        planned[ReplaySceneKind.ALBUM] = claim(albumSong)
    }
    if (ReplaySceneKind.COMEBACK in sceneKinds) {
        val comebackId = snapshot.comeback.value?.trackId
        val comebackSong = comebackId?.let { id -> playableSongs.firstOrNull { it.videoId == id } }
        if (comebackSong != null) {
            planned[ReplaySceneKind.COMEBACK] = claim(comebackSong)
        }
    }

    // Fill remaining scenes in storyboard order, avoiding adjacent duplicates when possible.
    sceneKinds.forEachIndexed { idx, kind ->
        if (planned[kind] != null) return@forEachIndexed
        val avoid = mutableSetOf<String>()
        sceneKinds.getOrNull(idx - 1)?.let { prev -> planned[prev]?.videoId?.let(avoid::add) }
        sceneKinds.getOrNull(idx + 1)?.let { next -> planned[next]?.videoId?.let(avoid::add) }
        planned[kind] = nextUnused(avoid)
    }

    // Final adjacent de-duplication pass in case reserved assignments collided with neighbors.
    if (planned[ReplaySceneKind.TIME]?.videoId == planned[ReplaySceneKind.ARTIST]?.videoId &&
        sceneKinds.indexOf(ReplaySceneKind.ARTIST) == sceneKinds.indexOf(ReplaySceneKind.TIME) + 1 &&
        ReplaySceneKind.TIME in sceneKinds) {
        playableSongs.firstOrNull { it.videoId != first.videoId && it.videoId != planned[ReplaySceneKind.ARTIST]?.videoId }
            ?.let { planned[ReplaySceneKind.TIME] = it }
    }
    if (playableSongs.size >= 2) {
        for (idx in 1 until sceneKinds.size) {
            val prevKind = sceneKinds[idx - 1]
            val curKind = sceneKinds[idx]
            // Preserve explicit showcase assignments for TRACK, ARTIST, and FINAL.
            if (curKind == ReplaySceneKind.TRACK || curKind == ReplaySceneKind.FINAL) continue
            val prevId = planned[prevKind]?.videoId
            val curId = planned[curKind]?.videoId
            if (prevId != null && prevId == curId) {
                val nextId = sceneKinds.getOrNull(idx + 1)?.let { planned[it]?.videoId }
                val replacement = playableSongs.firstOrNull { it.videoId != prevId && it.videoId != nextId }
                    ?: playableSongs.firstOrNull { it.videoId != prevId }
                if (replacement != null && curKind != ReplaySceneKind.ARTIST && curKind != ReplaySceneKind.COMEBACK) {
                    planned[curKind] = replacement
                }
            }
        }
    }

    return LinkedHashMap<ReplaySceneKind, Song?>().apply {
        sceneKinds.forEach { kind -> put(kind, planned[kind]) }
    }
}
