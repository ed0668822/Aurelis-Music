// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import com.music.aurelis.data.model.SearchHistoryEntity
import com.music.aurelis.data.model.withCorrectedType

/**
 * What's been searched for lately, kept on this device only.
 *
 * Catalogue ([recent]), local library ([localRecent]), and addon ([addonRecent])
 * histories are stored under separate keys so offline/device queries never leak
 * into online catalogue history or vice versa.
 */
object SearchHistory {

    /** Deep enough to be useful, shallow enough that the list stays scannable. */
    private const val MAX_ENTRIES = 20

    private lateinit var prefs: SharedPreferences
    private val json = Json
    private val serializer = ListSerializer(SearchHistoryEntity.serializer())
    private val textSerializer = ListSerializer(String.serializer())

    private val _recent = MutableStateFlow<List<SearchHistoryEntity>>(emptyList())

    /** Most recent catalogue entities first. */
    val recent: StateFlow<List<SearchHistoryEntity>> = _recent.asStateFlow()

    private val _localRecent = MutableStateFlow<List<String>>(emptyList())

    /** Most recent local-library queries first, strictly isolated from online history. */
    val localRecent: StateFlow<List<String>> = _localRecent.asStateFlow()

    private val _addonRecent = MutableStateFlow<List<String>>(emptyList())

    /**
     * What was typed into the Addons search, most recent first. Text only: an
     * addon search has no entity worth remembering, and re-running the words
     * is what a tap on it should do.
     */
    val addonRecent: StateFlow<List<String>> = _addonRecent.asStateFlow()

    fun recordLocalQuery(query: String) {
        val text = query.trim()
        if (text.isEmpty()) return
        saveLocal((listOf(text) + _localRecent.value.filterNot { it.equals(text, ignoreCase = true) }).take(MAX_ENTRIES))
    }

    fun removeLocalQuery(query: String) =
        saveLocal(_localRecent.value.filterNot { it.equals(query, ignoreCase = true) })

    fun clearLocalQueries() = saveLocal(emptyList())

    private fun saveLocal(value: List<String>) {
        _localRecent.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_LOCAL_HISTORY, json.encodeToString(textSerializer, value)).apply()
        }
    }

    fun recordAddonQuery(query: String) {
        val text = query.trim()
        if (text.isEmpty()) return
        saveAddon((listOf(text) + _addonRecent.value.filterNot { it.equals(text, ignoreCase = true) }).take(MAX_ENTRIES))
    }

    fun removeAddonQuery(query: String) = saveAddon(_addonRecent.value.filterNot { it == query })

    fun clearAddonQueries() = saveAddon(emptyList())

    private fun saveAddon(value: List<String>) {
        _addonRecent.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_ADDON_HISTORY, json.encodeToString(textSerializer, value)).apply()
        }
    }

    fun init(context: Context) {
        prefs = context.getSharedPreferences("aurelis_settings", Context.MODE_PRIVATE)
        reload()
    }

    /**
     * Re-reads the lists off disk.
     *
     * This shares its preference file with [AppSettings], so an import replaces
     * what is stored here without ever calling [record] — and the flows above
     * would otherwise go on serving the list the old device had.
     */
    fun reload() {
        if (!this::prefs.isInitialized) return
        _recent.value = runCatching {
            json.decodeFromString(serializer, prefs.getString(KEY_HISTORY, null) ?: "[]")
                .map { it.withCorrectedType() }
        }.getOrDefault(emptyList())
        _localRecent.value = runCatching {
            json.decodeFromString(textSerializer, prefs.getString(KEY_LOCAL_HISTORY, null) ?: "[]")
        }.getOrDefault(emptyList())
        _addonRecent.value = runCatching {
            json.decodeFromString(textSerializer, prefs.getString(KEY_ADDON_HISTORY, null) ?: "[]")
        }.getOrDefault(emptyList())
    }

    /**
     * Records [entity], or moves it back to the top if it's already there.
     * Matching is by id so re-tapping an existing entity updates its timestamp.
     */
    fun record(entity: SearchHistoryEntity) {
        val deduped = _recent.value.filterNot { it.id.equals(entity.id, ignoreCase = true) }
        save((listOf(entity) + deduped).take(MAX_ENTRIES))
    }

    fun remove(id: String) {
        save(_recent.value.filterNot { it.id.equals(id, ignoreCase = true) })
    }

    fun clear() = save(emptyList())

    private fun save(value: List<SearchHistoryEntity>) {
        _recent.value = value
        if (this::prefs.isInitialized) {
            prefs.edit().putString(KEY_HISTORY, json.encodeToString(serializer, value)).apply()
        }
    }

    private const val KEY_HISTORY = "search_history"
    private const val KEY_LOCAL_HISTORY = "local_search_history"
    private const val KEY_ADDON_HISTORY = "addon_search_history"
}
