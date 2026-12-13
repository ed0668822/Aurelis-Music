// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.spotify

import android.content.Context
import android.content.SharedPreferences
import com.music.aurelis.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LocalPlaylist(
    val id: String,
    val title: String,
    val songs: List<Song>,
) {
    val browseId: String get() = "local:playlist:$id"
}

object LocalPlaylistStore {
    private const val PREF_NAME = "aurelis_local_playlists"
    private const val KEY_PLAYLISTS = "playlists_json"
    const val GUEST_LIKED_ID = "guest_liked"
    const val GUEST_LIKED_BROWSE_ID = "local:playlist:guest_liked"

    private lateinit var prefs: SharedPreferences

    private val _playlists = MutableStateFlow<List<LocalPlaylist>>(emptyList())
    val playlists = _playlists.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        load()
    }

    private fun load() {
        if (!this::prefs.isInitialized) return
        val raw = prefs.getString(KEY_PLAYLISTS, null) ?: return
        runCatching {
            val list = mutableListOf<LocalPlaylist>()
            val jsonArray = JSONArray(raw)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.getString("id")
                val title = obj.getString("title")
                val songsArray = obj.getJSONArray("songs")
                val songs = mutableListOf<Song>()
                for (j in 0 until songsArray.length()) {
                    val sObj = songsArray.getJSONObject(j)
                    val song = Song(
                        videoId = sObj.optString("videoId", ""),
                        title = sObj.optString("title", ""),
                        artist = sObj.optString("artist", ""),
                        thumbnailUrl = sObj.optString("thumbnailUrl", null).takeIf { !it.isNullOrBlank() && it != "null" },
                        durationText = sObj.optString("durationText", null).takeIf { !it.isNullOrBlank() && it != "null" },
                        artistId = sObj.optString("artistId", null).takeIf { !it.isNullOrBlank() && it != "null" },
                        albumId = sObj.optString("albumId", null).takeIf { !it.isNullOrBlank() && it != "null" },
                        albumName = sObj.optString("albumName", null).takeIf { !it.isNullOrBlank() && it != "null" },
                        isVideo = sObj.optBoolean("isVideo", false),
                    )
                    songs.add(song)
                }
                list.add(LocalPlaylist(id, title, songs))
            }
            _playlists.value = list
        }
    }

    /** A device-only rating for catalogue tracks, independent of YouTube accounts. */
    @Synchronized
    fun toggleGuestLike(song: Song, title: String) {
        if (song.localUri != null || song.videoId.isBlank()) return
        val current = _playlists.value
        val liked = current.firstOrNull { it.id == GUEST_LIKED_ID }?.songs.orEmpty()
        val remaining = liked.filterNot { it.videoId == song.videoId }
        val stored = Song(
            videoId = song.videoId,
            title = song.title,
            artist = song.artist,
            thumbnailUrl = song.thumbnailUrl,
            durationText = song.durationText,
            artistId = song.artistId,
            albumId = song.albumId,
            albumName = song.albumName,
            isVideo = song.isVideo,
        )
        val updatedSongs = if (remaining.size != liked.size) remaining else listOf(stored) + remaining
        val updated = listOf(LocalPlaylist(GUEST_LIKED_ID, title, updatedSongs)) +
            current.filterNot { it.id == GUEST_LIKED_ID }
        _playlists.value = updated
        persist(updated)
    }

    fun savePlaylist(title: String, songs: List<Song>): LocalPlaylist {
        val id = "sp_local_" + System.currentTimeMillis()
        val playlist = LocalPlaylist(id = id, title = title, songs = songs)
        val updated = listOf(playlist) + _playlists.value.filterNot { it.id == id }
        _playlists.value = updated
        persist(updated)
        return playlist
    }

    fun deletePlaylist(id: String) {
        if (id == GUEST_LIKED_ID || id == GUEST_LIKED_BROWSE_ID) return
        val updated = _playlists.value.filterNot { it.id == id || it.browseId == id || it.id == id.removePrefix("local:playlist:") }
        _playlists.value = updated
        persist(updated)
    }

    fun renamePlaylist(id: String, newTitle: String) {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        if (cleanId == GUEST_LIKED_ID) return
        val updated = _playlists.value.map {
            if (it.id == cleanId || it.id == id || it.browseId == id) {
                it.copy(title = newTitle)
            } else it
        }
        _playlists.value = updated
        persist(updated)
    }

    /** Remove one matching entry, preserving order and the protected guest likes list. */
    @Synchronized
    fun removeSong(browseId: String, song: Song) {
        val cleanId = browseId.removePrefix("local:playlist:").removePrefix("VL")
        if (cleanId == GUEST_LIKED_ID) return
        val updated = _playlists.value.map { playlist ->
            if (playlist.id != cleanId) playlist else {
                val index = playlist.songs.indexOfFirst { it.videoId == song.videoId }
                if (index < 0) playlist else playlist.copy(songs = playlist.songs.filterIndexed { i, _ -> i != index })
            }
        }
        _playlists.value = updated
        persist(updated)
    }

    fun getPlaylist(id: String): LocalPlaylist? {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        return _playlists.value.firstOrNull { it.id == cleanId || it.id == id || it.browseId == id }
    }

    /** Portable JSON snapshot for encrypted backups; null when uninitialized or empty. */
    fun exportRawJson(): String? {
        if (!this::prefs.isInitialized) return null
        return prefs.getString(KEY_PLAYLISTS, null)?.takeIf { it.isNotBlank() }
    }

    /** Replaces stored local/guest playlists from a validated backup and reloads state. */
    @Synchronized
    fun importRawJson(context: Context, rawJson: String?) {
        if (rawJson.isNullOrBlank()) return
        val parsed = runCatching { JSONArray(rawJson) }.getOrNull() ?: return
        val store = if (this::prefs.isInitialized) prefs else {
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).also { prefs = it }
        }
        store.edit().putString(KEY_PLAYLISTS, parsed.toString()).commit()
        load()
    }

    private fun persist(list: List<LocalPlaylist>) {
        if (!this::prefs.isInitialized) return
        runCatching {
            val jsonArray = JSONArray()
            for (playlist in list) {
                val pObj = JSONObject()
                pObj.put("id", playlist.id)
                pObj.put("title", playlist.title)
                val songsArray = JSONArray()
                for (song in playlist.songs) {
                    val sObj = JSONObject()
                    sObj.put("videoId", song.videoId)
                    sObj.put("title", song.title)
                    sObj.put("artist", song.artist)
                    sObj.put("thumbnailUrl", song.thumbnailUrl)
                    sObj.put("durationText", song.durationText)
                    sObj.put("artistId", song.artistId)
                    sObj.put("albumId", song.albumId)
                    sObj.put("albumName", song.albumName)
                    sObj.put("isVideo", song.isVideo)
                    songsArray.put(sObj)
                }
                pObj.put("songs", songsArray)
                jsonArray.put(pObj)
            }
            prefs.edit().putString(KEY_PLAYLISTS, jsonArray.toString()).apply()
        }
    }
}
