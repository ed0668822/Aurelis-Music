// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.aurelis.R
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun StudioMemoryExplorer(snapshot: IntelligenceSnapshot) {
    var open by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<IntelligenceMemory.MemoryUndo?>(null) }
    var pending by remember { mutableStateOf<Pair<Set<String>, Long>?>(null) }
    val number = remember { NumberFormat.getIntegerInstance() }
    val scope = rememberCoroutineScope()

    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(title = stringResource(R.string.studio_memory_explore),
            value = snapshot.tracks.size.toString(), onClick = { open = true })
    }
    if (!open) return
    val selected = selectedId?.let(snapshot.tracks::get)
    val rows = remember(snapshot.tracks, query, filter) {
        val search = query.trim()
        val matching = snapshot.tracks.entries.filter { (_, track) ->
            (search.isEmpty() || track.title?.contains(search, ignoreCase = true) == true ||
                track.artist.contains(search, ignoreCase = true) ||
                track.album?.contains(search, ignoreCase = true) == true) &&
                when (filter) {
                    1 -> track.rating == 1
                    2 -> track.rating == -1
                    3 -> track.skips > 0
                    4 -> track.plays > 0
                    5 -> track.acoustic != null
                    else -> true
                }
        }
        if (filter == 4) matching.sortedByDescending { it.value.plays }
        else matching.sortedByDescending { it.value.last }
    }
    fun edit(keys: Set<String>, rating: Int?, expectedRevision: Long = snapshot.revision) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            undo = withContext(Dispatchers.IO) { IntelligenceMemory.editSelection(keys, rating, expectedRevision) }
            failed = undo == null
            busy = false
            selectedId = null
            pending = null
        }
    }
    fun close() {
        if (!busy) {
            if (selectedId != null) selectedId = null else {
                open = false
                undo = null
                pending = null
                failed = false
            }
        }
    }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.studio_memory_explore), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { close() }, enabled = !busy) {
                        Text(stringResource(if (selected != null) R.string.back else R.string.close))
                    }
                }
                Text(stringResource(R.string.intelligence_clear_description), style = MaterialTheme.typography.bodySmall)
                if (failed) Text(stringResource(R.string.studio_edit_failed), color = MaterialTheme.colorScheme.error)
                undo?.let { token ->
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            failed = !withContext(Dispatchers.IO) { IntelligenceMemory.undoSelection(token) }
                            undo = null
                            busy = false
                        }
                    }) { Text(stringResource(R.string.queue_undo_action)) }
                }
                if (selected == null) {
                    OutlinedTextField(value = query, onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.search)) },
                        singleLine = true)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(R.string.show_all, R.string.like, R.string.dislike,
                            R.string.studio_memory_skipped, R.string.studio_memory_most_played,
                            R.string.intelligence_v2_acoustic).forEachIndexed { i, label ->
                            FilterChip(selected = filter == i, onClick = { filter = i },
                                label = { Text(stringResource(label)) })
                        }
                    }
                    Text("${number.format(rows.size)} / ${number.format(snapshot.tracks.size)}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (rows.isEmpty()) Text(stringResource(R.string.intelligence_no_data))
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(rows, key = { it.key }) { (id, track) ->
                            SettingsRow(title = track.title ?: track.artist,
                                subtitle = listOfNotNull(track.artist.takeIf { track.title != null }, track.album)
                                    .joinToString(" · "),
                                value = when (track.rating) {
                                    1 -> stringResource(R.string.like)
                                    -1 -> stringResource(R.string.dislike)
                                    else -> null
                                }, enabled = !busy, onClick = { selectedId = id })
                        }
                    }
                } else {
                    val id = selectedId
                    Text(selected.title ?: selected.artist, style = MaterialTheme.typography.headlineSmall)
                    Text(listOfNotNull(selected.artist, selected.album).joinToString(" · "))
                    Text(stringResource(R.string.studio_memory_counts, selected.plays, selected.skips))
                    if (selected.last > 0L) {
                        SettingsRow(title = stringResource(R.string.intelligence_profile_updated),
                            value = DateFormat.getDateTimeInstance().format(Date(selected.last)))
                    }
                    SettingsRow(title = stringResource(R.string.intelligence_v2_acoustic),
                        value = stringResource(if (selected.acoustic != null) R.string.enabled else R.string.intelligence_no_data))
                    SettingsRow(title = stringResource(R.string.like), enabled = !busy && selected.rating != 1,
                        onClick = { id?.let { edit(setOf(it), 1) } })
                    SettingsRow(title = stringResource(R.string.dislike), enabled = !busy && selected.rating != -1,
                        onClick = { id?.let { edit(setOf(it), -1) } })
                    SettingsRow(title = stringResource(R.string.clear), enabled = !busy && selected.rating != 0,
                        onClick = { id?.let { edit(setOf(it), 0) } })
                    SettingsRow(title = stringResource(R.string.studio_forget), enabled = !busy,
                        onClick = { id?.let { pending = setOf(it) to snapshot.revision } })
                    if (selected.artist.isNotBlank()) SettingsRow(title = stringResource(R.string.studio_forget_artist),
                        subtitle = selected.artist, enabled = !busy,
                        onClick = { pending = snapshot.tracks.filterValues { it.artist.equals(selected.artist, true) }.keys.toSet() to snapshot.revision })
                    if (!selected.album.isNullOrBlank()) SettingsRow(title = stringResource(R.string.studio_forget_album),
                        subtitle = selected.album, enabled = !busy,
                        onClick = { pending = snapshot.tracks.filterValues {
                            it.artist.equals(selected.artist, true) && it.album.equals(selected.album, true)
                        }.keys.toSet() to snapshot.revision })
                }
            }
        }
    }
    pending?.let { (keys, revision) ->
        AlertDialog(onDismissRequest = { if (!busy) pending = null },
            title = { Text(stringResource(R.string.studio_forget)) },
            text = { Text(stringResource(R.string.studio_forget_confirm, keys.size)) },
            confirmButton = { TextButton(enabled = !busy, onClick = { edit(keys, null, revision) }) {
                Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(enabled = !busy, onClick = { pending = null }) {
                Text(stringResource(R.string.cancel)) } })
    }
}
