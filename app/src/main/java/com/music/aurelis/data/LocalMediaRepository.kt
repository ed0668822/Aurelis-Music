// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.music.aurelis.data.DebugLog as Log
import androidx.core.content.ContextCompat
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.download.DownloadStore
import com.music.aurelis.download.Downloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object LocalMediaRepository {

    private const val TAG = "Aurelis Music"
    private const val MIN_LOCAL_MUSIC_DURATION_MS = 30_000L

    // `mp4` only ever reaches this list as an audio row — MediaStore files a
    // video .mp4 under Video, not Audio — so it is the audio-only MP4s Dolby
    // and Apple music downloads come as (AC-4, E-AC-3, ALAC). `dsf`/`dff` are
    // DSD, which DsdExtractor plays.
    private val localMusicExtensions = setOf(
        "mp3", "m4a", "mp4", "flac", "ogg", "opus", "aac", "webm", "dsf", "dff",
    )

    private val nonMusicPathSegments = listOf(
        "/alarms/",
        "/notifications/",
        "/ringtones/",
        "/podcasts/",
        "/audiobooks/",
        "/recordings/",
        "/voice recorder/",
        "/sound_recorder/",
        "/call_rec/",
        "/whatsapp voice notes/",
    )

    /** Check if storage/audio permission is granted to query device local music. */
    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * Retrieves all songs in the `Music/Aurelis` directory, combining app downloads
     * with any local audio files present in that folder.
     *
     * The download record is the better source for a title and a credit — it
     * holds what the catalogue row said, not what a scanner guessed off a
     * filename — but it only started carrying the album at all recently, and
     * an album page's rows never name their own release. So whatever the media
     * scanner read off each file is collected alongside and used to fill the
     * gaps, which is what keeps the Albums tab from being empty for everything
     * downloaded before that field existed.
     */
    suspend fun getDownloadedSongs(context: Context): List<Song> = withContext(Dispatchers.IO) {
        val appDownloads = Downloads.getDownloadedSongs(context)
        val knownUris = appDownloads.mapNotNull { it.localUri }.toSet()
        val extraSongs = mutableListOf<Song>()

        /** uri to what the media scanner read off that file. */
        val scanned = mutableMapOf<String, ScannedTags>()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.RELATIVE_PATH,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DATE_ADDED,
                    MediaStore.Audio.Media.DATE_MODIFIED,
                )
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                val selectionArgs = arrayOf("%${DownloadStore.FOLDER}%")

                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                    val dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                    val albumArtBaseUri = Uri.parse("content://media/external/audio/albumart")

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: continue
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                        val albumId = cursor.getLong(albumIdCol)
                        val tags = ScannedTags(
                            albumName = cursor.getString(albumCol).cleanTag(),
                            artworkUrl = if (android.os.Build.VERSION.SDK_INT >= 29) {
                                trackArtworkUrl(contentUri)
                            } else if (albumId > 0) {
                                ContentUris.withAppendedId(albumArtBaseUri, albumId).toString()
                            } else {
                                null
                            },
                            dateAddedSeconds = cursor.getLong(dateAddedCol),
                            dateModifiedSeconds = cursor.getLong(dateModifiedCol),
                        )
                        scanned[contentUri] = tags
                        if (contentUri !in knownUris && isAudioFileName(name)) {
                            extraSongs.add(buildSongFromUri(context, contentUri, name, tags))
                        }
                    }
                }
            } else {
                val folder = File(
                    android.os.Environment.getExternalStoragePublicDirectory(
                        android.os.Environment.DIRECTORY_MUSIC,
                    ),
                    DownloadStore.FOLDER,
                )
                if (folder.exists() && folder.isDirectory) {
                    folder.listFiles()?.forEach { file ->
                        if (file.isFile && isAudioFileName(file.name)) {
                            val uriStr = Uri.fromFile(file).toString()
                            if (uriStr !in knownUris) {
                                val modified = file.lastModified().takeIf { it > 0 }?.div(1_000)
                                extraSongs.add(
                                    buildSongFromUri(
                                        context,
                                        uriStr,
                                        file.name,
                                        ScannedTags(null, null, modified, modified),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }.onFailure { Log.w(TAG, "Failed scanning Music/Aurelis directory: ${it.message}") }

        val filled = appDownloads.map { song ->
            val uri = song.localUri ?: return@map song
            val tags = scanned[uri] ?: return@map song
            song.copy(
                albumName = song.albumName ?: tags.albumName,
                thumbnailUrl = song.thumbnailUrl ?: tags.artworkUrl,
                localDateAddedSeconds = tags.dateAddedSeconds,
                localDateModifiedSeconds = tags.dateModifiedSeconds,
            )
        }

        (filled + extraSongs).distinctBy { it.localUri ?: it.videoId }
    }

    /**
     * The parts of a scanner row worth reading back — everything else about a
     * download is better known from the record that made it.
     */
    private class ScannedTags(
        val albumName: String?,
        val artworkUrl: String?,
        val dateAddedSeconds: Long?,
        val dateModifiedSeconds: Long?,
    )

    /** What MediaStore writes into a column it has nothing for. */
    private fun String?.cleanTag(): String? =
        takeUnless { it.isNullOrBlank() || it == "<unknown>" }

    /**
     * Queries MediaStore for all audio files available on the device.
     */
    suspend fun getLocalMusic(context: Context): List<Song> = withContext(Dispatchers.IO) {
        if (!hasStoragePermission(context)) {
            return@withContext emptyList()
        }

        val songs = mutableListOf<Song>()
        // This scan runs over every audio file on the device, which includes
        // whatever this app has downloaded into Music/Aurelis alongside
        // everything else — but by content URI, the only thing MediaStore
        // offers here, that download is indistinguishable from a file the
        // user copied on by hand. Reversing [Downloads.saved] hands a
        // downloaded track its real YouTube id back, which is what lets
        // PlaybackTracker recognise it as a video worth registering a play
        // for — a content URI fails its id check on purpose, since most rows
        // here really are just local files with nothing to sync.
        val videoIdByUri = Downloads.saved.value.entries.associate { (id, uri) -> uri to id }

        val filterNonMusic = AppSettings.filterNonMusicAudio.value
        val selection = if (filterNonMusic) {
            buildString {
                append("${MediaStore.Audio.Media.IS_MUSIC} != 0")
                // A duration of 0 or NULL is the scanner failing to read one,
                // not a short clip — fragmented MP4 (how ALAC downloads often
                // come) reads as 0, high-rate DSD as NULL — so it is let
                // through to the extension and path checks rather than
                // dropped as too short.
                append(
                    " AND (${MediaStore.Audio.Media.DURATION} >= ?" +
                        " OR ${MediaStore.Audio.Media.DURATION} <= 0" +
                        " OR ${MediaStore.Audio.Media.DURATION} IS NULL)",
                )
                append(" AND ${MediaStore.Audio.Media.IS_ALARM} = 0")
                append(" AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0")
                append(" AND ${MediaStore.Audio.Media.IS_RINGTONE} = 0")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    append(" AND ${MediaStore.Audio.Media.IS_PODCAST} = 0")
                }
            }
        } else {
            "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        }
        val selectionArgs = if (filterNonMusic) {
            arrayOf(MIN_LOCAL_MUSIC_DURATION_MS.toString())
        } else {
            null
        }
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                AUDIO_PROJECTION,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val columns = AudioColumns(cursor)
                // Parsed once for the scan rather than once per row.
                val treeUri = AppSettings.localMusicFolderUri.value
                val chosen = if (treeUri.isBlank()) null else selectedFolder(treeUri)
                while (cursor.moveToNext()) {
                    // A superseded refresh must not keep probing metadata for thousands of files.
                    coroutineContext.ensureActive()
                    val displayName = cursor.getString(columns.displayName).orEmpty()
                    val durationMs = cursor.getLong(columns.duration)
                    val path = cursor.getString(columns.data)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        cursor.getLong(columns.id),
                    ).toString()

                    // App downloads belong exclusively in Library -> Downloads, never as a
                    // duplicated/bugged folder inside Library -> Local Music.
                    if (isAppDownloadPath(path) || contentUri in videoIdByUri) continue

                    if (filterNonMusic && !isEligibleLocalMusic(durationMs, displayName, path)) continue
                    if (treeUri.isNotBlank() && !isInFolder(path, chosen)) continue

                    songs.add(fillMissingLocalTags(context, columns.song(cursor, videoIdByUri)))
                }
            }
        }.onFailure {
            if (it is CancellationException) throw it
            Log.w(TAG, "Failed scanning device local music: ${it.message}")
        }

        songs
    }

    /**
     * MediaStore can mark the artist as unknown even when FLAC/MP3 tags exist.
     * Probe only incomplete rows, on the scanner's IO dispatcher. Never replace
     * usable MediaStore tags with a guessed online match.
     */
    private fun fillMissingLocalTags(context: Context, song: Song): Song {
        val unknownArtist = song.artist.equals("Unknown Artist", ignoreCase = true)
        if (!unknownArtist && !song.albumName.isNullOrBlank()) return song
        val uri = song.localUri ?: return song
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uri))
                val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).cleanTag()
                val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).cleanTag()
                song.copy(
                    artist = if (unknownArtist) artist ?: song.artist else song.artist,
                    albumName = song.albumName ?: album,
                )
            } finally {
                retriever.release()
            }
        }.getOrDefault(song)
    }

    private val AUDIO_PROJECTION = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.DISPLAY_NAME,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.DATE_MODIFIED,
        MediaStore.Audio.Media.TRACK,
    )

    /**
     * Where [AUDIO_PROJECTION]'s columns landed in one cursor, looked up once
     * rather than per row — and the one reading of a row into a [Song], so a
     * file opened from a file manager comes out exactly as the same file does
     * in Local Music. That sameness is what lets a like or a playlist entry
     * made from either be found from the other.
     */
    private class AudioColumns(cursor: Cursor) {
        val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val displayName = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artist = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val duration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val data = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
        val dateAdded = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        val dateModified = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
        val track = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)

        fun song(cursor: Cursor, videoIdByUri: Map<String, String>): Song {
            val rowId = cursor.getLong(id)
            val name = cursor.getString(displayName).orEmpty()
            val artId = cursor.getLong(albumId)
            val durationMs = cursor.getLong(duration)
            val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, rowId).toString()
            val songTitle = cursor.getString(title).cleanTag()?.removeAudioExtension()
                ?: name.substringBeforeLast('.').takeIf { it.isNotBlank() }
                ?: "Track $rowId"
            val trackNumber = if (track >= 0 && !cursor.isNull(track)) {
                trackNumberFromMediaStore(cursor.getInt(track))
            } else {
                null
            }
            return Song(
                videoId = videoIdByUri[contentUri] ?: contentUri,
                title = songTitle,
                artist = cursor.getString(artist).cleanTag() ?: "Unknown Artist",
                thumbnailUrl = if (android.os.Build.VERSION.SDK_INT >= 29) {
                    trackArtworkUrl(contentUri)
                } else if (artId > 0) {
                    ContentUris.withAppendedId(ALBUM_ART_URI, artId).toString()
                } else null,
                durationText = durationMs.takeIf { it > 0 }?.let { formatDuration(it) },
                albumName = cursor.getString(album).cleanTag(),
                localUri = contentUri,
                localPath = cursor.getString(data),
                localDateAddedSeconds = cursor.getLong(dateAdded),
                localDateModifiedSeconds = cursor.getLong(dateModified),
                trackNumber = trackNumber,
            )
        }
    }

    // Lazy so loading this object doesn't touch the framework: unit tests of
    // the pure helpers here run against a stub Uri.parse that returns null.
    private val ALBUM_ART_URI: Uri by lazy { Uri.parse("content://media/external/audio/albumart") }

    /** Per-track embedded artwork URI, adapted from BitChord (GPL-3.0). */
    internal fun trackArtworkUrl(contentUri: String): String = "$contentUri/albumart"

    /**
     * Which of [songs] still have a file behind them, in their order — for an
     * offline playlist, whose record outlives a file deleted from under it.
     *
     * One MediaStore query for every row it indexes, by id, rather than a
     * listing of the whole device; a `file://` row is asked of the disk. Rows
     * this can't check — another provider's, or every row while the storage
     * permission is missing — are kept: hiding a track because it couldn't be
     * looked at would empty a playlist over a permission prompt.
     */
    suspend fun present(context: Context, songs: List<Song>): List<Song> = withContext(Dispatchers.IO) {
        val mediaIds = songs.mapNotNull { it.localUri?.mediaStoreAudioId() }
        val existing = HashSet<Long>()
        val canAsk = mediaIds.isNotEmpty() && runCatching {
            mediaIds.distinct().chunked(500).forEach { chunk ->
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media._ID} IN (${chunk.joinToString(",")})",
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) existing += cursor.getLong(0)
                }
            }
        }.isSuccess
        // MediaStore only answers for files this app may see. Without the
        // permission its silence is not an answer, except for this app's own
        // downloads, which it always sees.
        val trustMissing = canAsk && hasStoragePermission(context)
        songs.filter { song ->
            val uri = song.localUri ?: return@filter false
            val id = uri.mediaStoreAudioId()
            when {
                id != null -> id in existing || !trustMissing
                uri.startsWith("file://") -> Uri.parse(uri).path?.let { File(it).exists() } != false
                else -> true
            }
        }
    }

    /** The row id of a `content://media/…/audio/media/<id>` uri, else null. */
    private fun String.mediaStoreAudioId(): Long? {
        if (!startsWith("content://media/")) return null
        val uri = Uri.parse(this)
        val segments = uri.pathSegments
        if (segments.size < 2 || segments[segments.size - 2] != "media" || "audio" !in segments) return null
        return segments.last().toLongOrNull()
    }

    /**
     * A file another app handed over to be played — "Open with" from a file
     * manager, a tap on an attachment.
     *
     * Read as Local Music would read it whenever MediaStore indexes it, so a
     * heart or a playlist entry made from here is the same entry the Local
     * Music folder shows; otherwise off the file's own tags, under the name
     * the sending app gave it.
     */
    suspend fun songFromUri(context: Context, uri: Uri): Song = withContext(Dispatchers.IO) {
        mediaStoreRow(context, uri)?.let { return@withContext it }
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio"
        buildSongFromUri(context, uri.toString(), name)
    }

    /** The MediaStore row behind [uri], when there is one this app may read. */
    private fun mediaStoreRow(context: Context, uri: Uri): Song? = runCatching {
        val resolver = context.contentResolver
        val (target, selection, args) = when {
            uri.scheme == "file" -> {
                val path = uri.path ?: return@runCatching null
                Triple(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "${MediaStore.Audio.Media.DATA} = ?", arrayOf(path))
            }
            uri.authority == MediaStore.AUTHORITY -> Triple(uri, null, null)
            // A documents-provider uri (most file managers) names the same
            // file MediaStore does under another id; API 29 can translate.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && DocumentsContract.isDocumentUri(context, uri) ->
                Triple(MediaStore.getMediaUri(context, uri) ?: return@runCatching null, null, null)
            else -> return@runCatching null
        }
        resolver.query(target, AUDIO_PROJECTION, selection, args, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val videoIdByUri = Downloads.saved.value.entries.associate { (id, saved) -> saved to id }
            AudioColumns(cursor).song(cursor, videoIdByUri)
        }
    }.getOrNull()

    /** Human-readable path for the folder setting without exposing provider internals. */
    fun selectedFolderLabel(treeUri: String): String? = selectedFolder(treeUri)?.label

    internal fun isInSelectedFolder(path: String?, treeUri: String): Boolean {
        if (treeUri.isBlank()) return true
        return isInFolder(path, selectedFolder(treeUri))
    }

    private fun isInFolder(path: String?, folder: SelectedFolder?): Boolean {
        if (folder == null) return false
        val candidate = path?.normalizedPath() ?: return false
        return candidate == folder.absolutePath || candidate.startsWith("${folder.absolutePath}/")
    }

    private data class SelectedFolder(val absolutePath: String, val label: String)

    private fun selectedFolder(treeUri: String): SelectedFolder? = runCatching {
        val documentId = DocumentsContract.getTreeDocumentId(Uri.parse(treeUri))
        if (documentId.startsWith("raw:")) {
            val path = documentId.removePrefix("raw:").normalizedPath()
            return@runCatching SelectedFolder(path, path.substringAfterLast('/'))
        }
        val volume = documentId.substringBefore(':')
        val relative = documentId.substringAfter(':', "").trim('/')
        val volumeRoot = if (volume.equals("primary", ignoreCase = true)) {
            "/storage/emulated/0"
        } else {
            "/storage/$volume"
        }
        SelectedFolder(
            absolutePath = listOf(volumeRoot, relative).filter { it.isNotBlank() }.joinToString("/").normalizedPath(),
            label = relative.ifBlank { volume },
        )
    }.getOrNull()

    private fun String.normalizedPath(): String =
        replace('\\', '/').trimEnd('/').lowercase(Locale.ROOT)

    /**
     * MediaStore's `IS_MUSIC` flag is advisory and often includes notification
     * sounds, voice notes and recorder output. Keep this second gate independent
     * of scanner metadata so the same bad rows stay out across Android vendors.
     */
    internal fun isAppDownloadPath(path: String?): Boolean {
        val normalized = path?.replace('\\', '/')?.lowercase(Locale.ROOT) ?: return false
        val folder = DownloadStore.FOLDER.lowercase(Locale.ROOT)
        return normalized.contains("/music/$folder/") ||
            normalized.endsWith("/music/$folder") ||
            normalized.contains("/music/aurelis/") ||
            normalized.endsWith("/music/aurelis")
    }

    internal fun isEligibleLocalMusic(durationMs: Long, displayName: String, path: String?): Boolean {
        if (durationMs in 1 until MIN_LOCAL_MUSIC_DURATION_MS) return false

        val fileName = path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: displayName
        val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extension !in localMusicExtensions) return false

        val normalizedPath = path
            ?.replace('\\', '/')
            ?.lowercase(Locale.ROOT)
            ?: return true
        return nonMusicPathSegments.none(normalizedPath::contains)
    }

    private fun String.removeAudioExtension(): String {
        val extension = substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (extension in localMusicExtensions || extension == "wav") {
            substringBeforeLast('.').ifBlank { this }
        } else {
            this
        }
    }

    private fun isAudioFileName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".mp3") || lower.endsWith(".m4a") ||
            lower.endsWith(".flac") || lower.endsWith(".wav") ||
            lower.endsWith(".ogg") || lower.endsWith(".opus") ||
            lower.endsWith(".aac") || lower.endsWith(".webm") ||
            lower.endsWith(".3gp")
    }

    /**
     * A song built from a file in the downloads folder the app has no record of
     * — one copied in by hand, or left behind by an install whose record is
     * gone. The file's own tags are the only thing there is to go on; [scanned]
     * fills in what the retriever couldn't read, since the media scanner and
     * `MediaMetadataRetriever` do not agree on every container.
     */
    private fun buildSongFromUri(
        context: Context,
        uriStr: String,
        fileName: String,
        scanned: ScannedTags? = null,
    ): Song {
        var title = fileName.substringBeforeLast(".")
        var artist = "Unknown Artist"
        var albumName: String? = null
        var durationText: String? = null
        var trackNumber: Int? = null

        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uriStr))
                val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                val metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                val metaAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                val metaDur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                val metaTrack = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)

                if (!metaTitle.isNullOrBlank()) title = metaTitle
                if (!metaArtist.isNullOrBlank()) artist = metaArtist
                albumName = metaAlbum.cleanTag()
                if (metaDur != null && metaDur > 0) durationText = formatDuration(metaDur)
                trackNumber = trackNumberFromTag(metaTrack)
            } finally {
                retriever.release()
            }
        }

        return Song(
            videoId = uriStr,
            title = title,
            artist = artist,
            thumbnailUrl = scanned?.artworkUrl,
            durationText = durationText,
            albumName = albumName ?: scanned?.albumName,
            localUri = uriStr,
            localDateAddedSeconds = scanned?.dateAddedSeconds,
            localDateModifiedSeconds = scanned?.dateModifiedSeconds,
            trackNumber = trackNumber,
        )
    }

    /**
     * MediaStore packs the disc into the same int (`disc * 1000 + track`), so
     * 1003 is disc 1 track 3 rather than track 1003. Unpacks it; null when the
     * scanner wrote nothing usable.
     */
    internal fun trackNumberFromMediaStore(raw: Int?): Int? {
        if (raw == null || raw <= 0) return null
        val track = if (raw >= 1000) raw % 1000 else raw
        return track.takeIf { it in 1..999 }
    }

    /**
     * `CD_TRACK_NUMBER` arrives as `"3"` or `"3/12"`. Takes the head; null when
     * it isn't a number.
     */
    internal fun trackNumberFromTag(raw: String?): Int? {
        val head = raw?.substringBefore('/')?.trim() ?: return null
        return head.toIntOrNull()?.takeIf { it in 1..999 }
    }

    private fun formatDuration(ms: Long): String {
        val totalSecs = ms / 1000
        val minutes = totalSecs / 60
        val secs = totalSecs % 60
        return String.format(Locale.ROOT, "%d:%02d", minutes, secs)
    }

    /** Prefix for device `.m3u` / `.m3u8` playlist pages opened in [DetailScreen]. */
    const val M3U_PLAYLIST_PREFIX = "local:m3u:"

    private val losslessAudioExtensions = setOf(
        "flac", "wav", "alac", "aiff", "aif", "dsf", "dff", "ape", "wv",
    )

    /** A parsed `.m3u` / `.m3u8` playlist resolved against the device's indexed local songs. */
    data class LocalM3uPlaylist(
        val path: String,
        val title: String,
        val songs: List<Song>,
    ) {
        val browseId: String get() = LocalGroups.m3uPageId("local:all", path)
    }

    fun m3uBrowseId(path: String): String = "$M3U_PLAYLIST_PREFIX$path"

    fun m3uPathOf(browseId: String?): String? =
        browseId?.takeIf { it.startsWith(M3U_PLAYLIST_PREFIX) }
            ?.removePrefix(M3U_PLAYLIST_PREFIX)
            ?.takeIf { it.isNotBlank() }

    /** Uppercase audio format badge derived from a local track's path or URI (e.g. `FLAC`, `ALAC`, `MP3`). */
    fun audioFormatLabel(song: Song): String? {
        val raw = song.localPath ?: song.localUri ?: return null
        val ext = raw.substringAfterLast('/', raw)
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        return when (ext) {
            "flac" -> "FLAC"
            "wav" -> "WAV"
            "alac" -> "ALAC"
            "aiff", "aif" -> "AIFF"
            "dsf", "dff" -> "DSD"
            "ape" -> "APE"
            "wv" -> "WV"
            "mp3" -> "MP3"
            "m4a", "mp4" -> if (raw.lowercase(Locale.ROOT).contains("alac")) "ALAC" else "M4A"
            "opus" -> "OPUS"
            "ogg" -> "OGG"
            "aac" -> "AAC"
            "webm" -> "WEBM"
            else -> null
        }
    }

    /** True when [song] is a local lossless or hi-res audio file (FLAC, WAV, ALAC, AIFF, DSD, APE, WV). */
    fun isLossless(song: Song): Boolean {
        val raw = song.localPath ?: song.localUri ?: return false
        val ext = raw.substringAfterLast('/', raw)
            .substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
        if (ext in losslessAudioExtensions) return true
        return (ext == "m4a" || ext == "mp4") && raw.lowercase(Locale.ROOT).contains("alac")
    }

    /** Human-readable storage footprint (e.g. `6.4 GB`, `420 MB`). */
    fun formatStorageSize(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.getDefault(), "%.1f GB", mb / 1024.0)
        } else if (mb >= 10.0) {
            String.format(Locale.getDefault(), "%.0f MB", mb)
        } else {
            String.format(Locale.getDefault(), "%.1f MB", mb.coerceAtLeast(0.1))
        }
    }

    /**
     * Computes the total on-disk size in bytes of [songs], reading MediaStore's `SIZE` column
     * in a single query and falling back to [File.length] when needed.
     */
    suspend fun computeLocalStorageBytes(context: Context, songs: List<Song>): Long = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext 0L
        val sizeByUri = HashMap<String, Long>(songs.size)
        if (hasStoragePermission(context)) {
            runCatching {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.SIZE,
                )
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                    if (idCol >= 0 && sizeCol >= 0) {
                        while (cursor.moveToNext()) {
                            ensureActive()
                            val rowId = cursor.getLong(idCol)
                            val size = cursor.getLong(sizeCol)
                            if (size > 0L) {
                                val uri = ContentUris.withAppendedId(
                                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                    rowId,
                                ).toString()
                                sizeByUri[uri] = size
                            }
                        }
                    }
                }
            }
        }
        var total = 0L
        for (song in songs) {
            ensureActive()
            val fromStore = song.localUri?.let { sizeByUri[it] } ?: 0L
            if (fromStore > 0L) {
                total += fromStore
            } else {
                val path = song.localPath
                if (!path.isNullOrBlank()) {
                    val len = runCatching { File(path).length() }.getOrDefault(0L)
                    if (len > 0L) total += len
                }
            }
        }
        total
    }

    /**
     * Scans device storage for `.m3u` / `.m3u8` playlists and resolves their entries
     * against [deviceSongs].
     */
    suspend fun scanM3uPlaylists(context: Context, deviceSongs: List<Song>): List<LocalM3uPlaylist> =
        withContext(Dispatchers.IO) {
            if (!hasStoragePermission(context) || deviceSongs.isEmpty()) return@withContext emptyList()
            val candidateFiles = LinkedHashMap<String, File>()

            // 1. Query MediaStore.Files for any indexed .m3u / .m3u8 files.
            runCatching {
                val filesUri = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
                val selection = "${MediaStore.Files.FileColumns.DATA} LIKE ? OR ${MediaStore.Files.FileColumns.DATA} LIKE ?"
                val args = arrayOf("%.m3u", "%.m3u8")
                context.contentResolver.query(filesUri, projection, selection, args, null)?.use { cursor ->
                    val dataCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    if (dataCol >= 0) {
                        while (cursor.moveToNext()) {
                            ensureActive()
                            val path = cursor.getString(dataCol) ?: continue
                            val file = File(path)
                            if (file.isFile && file.canRead()) {
                                val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                                candidateFiles.putIfAbsent(key, file)
                            }
                        }
                    }
                }
            }

            // 2. Also inspect directories containing local audio (and their parent directory).
            val dirs = LinkedHashSet<File>()
            for (song in deviceSongs) {
                val path = song.localPath ?: continue
                val parent = File(path).parentFile ?: continue
                dirs.add(parent)
                parent.parentFile?.let { grandParent ->
                    if (grandParent.name.equals("Music", ignoreCase = true) ||
                        grandParent.name.equals("Playlists", ignoreCase = true)
                    ) {
                        dirs.add(grandParent)
                    }
                }
            }
            for (dir in dirs) {
                ensureActive()
                val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
                for (child in children) {
                    if (!child.isFile || !child.canRead()) continue
                    val lower = child.name.lowercase(Locale.ROOT)
                    if (lower.endsWith(".m3u") || lower.endsWith(".m3u8")) {
                        val key = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                        candidateFiles.putIfAbsent(key, child)
                    }
                }
            }

            if (candidateFiles.isEmpty()) return@withContext emptyList()

            val byPath = HashMap<String, Song>(deviceSongs.size)
            val byFileName = HashMap<String, MutableList<Song>>(deviceSongs.size)
            for (song in deviceSongs) {
                val path = song.localPath ?: continue
                val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
                byPath[normalized] = song
                val fileName = normalized.substringAfterLast('/')
                byFileName.getOrPut(fileName) { mutableListOf() }.add(song)
            }

            candidateFiles.values.mapNotNull { file ->
                ensureActive()
                val resolved = resolveM3uFile(file, byPath, byFileName)
                if (resolved.isEmpty()) null else LocalM3uPlaylist(
                    path = file.absolutePath,
                    title = file.nameWithoutExtension.ifBlank { file.name },
                    songs = resolved,
                )
            }.sortedBy { it.title.lowercase(Locale.ROOT) }
        }

    /** Reads a single `.m3u` / `.m3u8` playlist file and resolves its tracks against [deviceSongs]. */
    fun readM3uPlaylistSongs(m3uPath: String, deviceSongs: List<Song>): List<Song> {
        if (m3uPath.isBlank() || deviceSongs.isEmpty()) return emptyList()
        val file = File(m3uPath)
        if (!file.isFile || !file.canRead()) return emptyList()
        val byPath = HashMap<String, Song>(deviceSongs.size)
        val byFileName = HashMap<String, MutableList<Song>>(deviceSongs.size)
        for (song in deviceSongs) {
            val path = song.localPath ?: continue
            val normalized = path.replace('\\', '/').lowercase(Locale.ROOT)
            byPath[normalized] = song
            val fileName = normalized.substringAfterLast('/')
            byFileName.getOrPut(fileName) { mutableListOf() }.add(song)
        }
        return resolveM3uFile(file, byPath, byFileName)
    }

    private fun resolveM3uFile(
        file: File,
        byPath: Map<String, Song>,
        byFileName: Map<String, List<Song>>,
    ): List<Song> {
        val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        val baseDir = file.parentFile
        val resolved = ArrayList<Song>()
        val seen = HashSet<String>()
        for (rawLine in lines) {
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty() || line.startsWith("#")) continue
            val cleaned = line.removePrefix("file://").replace('\\', '/')
            val candidatePaths = buildList {
                add(cleaned.lowercase(Locale.ROOT))
                if (baseDir != null && !cleaned.startsWith("/")) {
                    val joined = runCatching { File(baseDir, cleaned).canonicalPath }
                        .getOrDefault(File(baseDir, cleaned).absolutePath)
                    add(joined.replace('\\', '/').lowercase(Locale.ROOT))
                }
            }
            var match: Song? = null
            for (candidate in candidatePaths) {
                match = byPath[candidate]
                if (match != null) break
            }
            if (match == null) {
                val fileName = cleaned.substringAfterLast('/').lowercase(Locale.ROOT)
                val hits = byFileName[fileName]
                if (hits != null && hits.size == 1) {
                    match = hits.first()
                }
            }
            if (match != null && seen.add(match.videoId)) {
                resolved.add(match)
            }
        }
        return resolved
    }
}
