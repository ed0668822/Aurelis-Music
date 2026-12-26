// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.spotify.LocalPlaylistStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Provenance split for saving Replay playlists without silently dropping mixed entries. */
data class ReplayPlaylistPartition(
    val streamingSongs: List<Song>,
    val localSongs: List<Song>,
    val unresolvedLocalCount: Int,
) {
    val isMixed: Boolean get() = streamingSongs.isNotEmpty() && localSongs.isNotEmpty()
    val hasAnySaveable: Boolean get() = streamingSongs.isNotEmpty() || localSongs.isNotEmpty()
    val totalPlayableCount: Int get() = streamingSongs.size + localSongs.size
}

enum class ReplayPlaylistSaveChoice {
    BOTH_SEPARATED,
    STREAMING_ONLY,
    LOCAL_M3U_ONLY,
}

data class ReplayPlaylistSaveResult(
    val savedStreamingCount: Int = 0,
    val savedLocalM3uCount: Int = 0,
    val unresolvedLocalCount: Int = 0,
    val localM3uName: String? = null,
    val errorMessage: String? = null,
) {
    val succeeded: Boolean get() = errorMessage == null && (savedStreamingCount > 0 || savedLocalM3uCount > 0)
}

/** Pure provenance partitioner preserving every song explicitly without touching protected stores. */
fun partitionReplayPlaylistTracks(snapshot: ReplaySnapshot): ReplayPlaylistPartition {
    val streaming = mutableListOf<Song>()
    val local = mutableListOf<Song>()
    var unresolved = 0
    for (row in snapshot.tracks) {
        val song = row.song
        if (row.isLocal) {
            if (row.playable && song != null && !song.localUri.isNullOrBlank()) {
                local += song
            } else {
                unresolved++
            }
        } else if (row.playable && song != null) {
            streaming += song
        }
    }
    return ReplayPlaylistPartition(
        streamingSongs = streaming.toList(),
        localSongs = local.toList(),
        unresolvedLocalCount = unresolved,
    )
}

/** Formats a valid UTF-8 `#EXTM3U` playlist using real local paths/URIs only. */
internal fun buildExtendedM3uContent(songs: List<Song>): String = buildString {
    appendLine("#EXTM3U")
    for (song in songs) {
        val location = song.localPath?.takeIf { it.isNotBlank() }
            ?: song.localUri?.takeIf { it.isNotBlank() }
            ?: continue
        val cleanArtist = song.artist.replace('\n', ' ').replace('\r', ' ').trim()
        val cleanTitle = song.title.replace('\n', ' ').replace('\r', ' ').trim()
        val label = if (cleanArtist.isNotEmpty()) "$cleanArtist - $cleanTitle" else cleanTitle
        appendLine("#EXTINF:-1,$label")
        appendLine(location)
    }
}

object ReplayPlaylistSaver {

    fun saveStreamingPlaylist(title: String, streamingSongs: List<Song>): Int {
        if (streamingSongs.isEmpty()) return 0
        LocalPlaylistStore.savePlaylist(title = title, songs = streamingSongs)
        return streamingSongs.size
    }

    suspend fun saveLocalM3uPlaylist(
        context: Context,
        title: String,
        localSongs: List<Song>,
    ): String? = withContext(Dispatchers.IO) {
        if (localSongs.isEmpty()) return@withContext null
        val content = buildExtendedM3uContent(localSongs)
        val safeBase = sanitizeFileName(title)
        val fileName = "$safeBase.m3u"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-mpegurl")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Playlists")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values)
                ?: return@withContext null
            try {
                val stream = resolver.openOutputStream(uri) ?: error("Unable to open MediaStore output stream")
                stream.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                val commit = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                check(resolver.update(uri, commit, null, null) == 1) { "Failed to publish M3U playlist" }
                fileName
            } catch (_: Throwable) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: File(context.filesDir, "music")
            val playlistsDir = File(musicDir, "Playlists")
            if (!(playlistsDir.isDirectory || playlistsDir.mkdirs() || playlistsDir.isDirectory)) {
                return@withContext null
            }
            val outFile = File(playlistsDir, fileName)
            val tmp = File(playlistsDir, "$fileName.tmp")
            return@withContext try {
                tmp.writeText(content, Charsets.UTF_8)
                if (outFile.exists()) outFile.delete()
                check(tmp.renameTo(outFile)) { "Could not commit M3U file" }
                fileName
            } catch (_: Throwable) {
                if (tmp.exists()) tmp.delete()
                null
            }
        }
    }

    suspend fun save(
        context: Context,
        baseTitle: String,
        streamingSuffix: String,
        localSuffix: String,
        partition: ReplayPlaylistPartition,
        choice: ReplayPlaylistSaveChoice,
    ): ReplayPlaylistSaveResult {
        var streamingSaved = 0
        var localSaved = 0
        var m3uName: String? = null

        val saveStreaming = choice == ReplayPlaylistSaveChoice.BOTH_SEPARATED ||
            choice == ReplayPlaylistSaveChoice.STREAMING_ONLY
        val saveLocal = choice == ReplayPlaylistSaveChoice.BOTH_SEPARATED ||
            choice == ReplayPlaylistSaveChoice.LOCAL_M3U_ONLY

        if (saveStreaming && partition.streamingSongs.isNotEmpty()) {
            val title = if (partition.isMixed) "$baseTitle ($streamingSuffix)" else baseTitle
            streamingSaved = saveStreamingPlaylist(title, partition.streamingSongs)
        }
        if (saveLocal && partition.localSongs.isNotEmpty()) {
            val title = if (partition.isMixed) "$baseTitle ($localSuffix)" else baseTitle
            m3uName = saveLocalM3uPlaylist(context, title, partition.localSongs)
            if (m3uName != null) {
                localSaved = partition.localSongs.size
            } else if (streamingSaved == 0) {
                return ReplayPlaylistSaveResult(
                    unresolvedLocalCount = partition.unresolvedLocalCount,
                    errorMessage = "m3u_write_failed",
                )
            }
        }

        return ReplayPlaylistSaveResult(
            savedStreamingCount = streamingSaved,
            savedLocalM3uCount = localSaved,
            unresolvedLocalCount = partition.unresolvedLocalCount,
            localM3uName = m3uName,
        )
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[/\\\\:*?\"<>|]+"), "-")
            .replace(Regex("\\s+"), "_")
            .take(72)
            .lowercase(Locale.ROOT)
        return cleaned.ifBlank { "aurelis_replay_playlist" }
    }
}
