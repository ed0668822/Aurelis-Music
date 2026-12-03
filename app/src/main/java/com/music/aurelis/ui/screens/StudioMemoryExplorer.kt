// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun StudioMemoryExplorer(snapshot: IntelligenceSnapshot) {
    var open by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            title = stringResource(R.string.studio_memory_explore),
            value = snapshot.tracks.size.toString(),
            onClick = { open = true },
        )
    }
    if (!open) return

    val selected = selectedId?.let(snapshot.tracks::get)
    val rows = remember(snapshot.tracks, query) {
        val search = query.trim()
        snapshot.tracks.entries.asSequence()
            .filter { (_, track) ->
                search.isEmpty() || track.title?.contains(search, ignoreCase = true) == true ||
                    track.artist.contains(search, ignoreCase = true) ||
                    track.album?.contains(search, ignoreCase = true) == true
            }
            .sortedByDescending { it.value.last }.toList()
    }
    fun edit(rating: Int?) {
        val id = selectedId ?: return
        busy = true
        failed = false
        scope.launch {
            failed = !withContext(Dispatchers.IO) { IntelligenceMemory.editRememberedTrack(id, rating) }
            busy = false
            selectedId = null
        }
    }
    AlertDialog(
        onDismissRequest = {
            if (!busy) {
                if (selectedId != null) selectedId = null else open = false
            }
        },
        title = { Text(selected?.title ?: stringResource(R.string.studio_memory_explore)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failed) Text(stringResource(R.string.intelligence_storage_error))
                if (selected == null) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.search)) },
                        singleLine = true,
                    )
                    if (rows.isEmpty()) Text(stringResource(R.string.intelligence_no_data))
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(rows, key = { it.key }) { (id, track) ->
                            SettingsRow(
                                title = track.title ?: track.artist,
                                subtitle = listOfNotNull(track.artist.takeIf { track.title != null }, track.album)
                                    .joinToString(" · ").takeIf { it.isNotBlank() },
                                value = when (track.rating) {
                                    1 -> stringResource(R.string.like)
                                    -1 -> stringResource(R.string.dislike)
                                    else -> null
                                },
                                onClick = { selectedId = id },
                            )
                        }
                    }
                } else {
                    Text(listOfNotNull(selected.artist, selected.album).joinToString(" · "))
                    SettingsRow(
                        title = stringResource(R.string.like),
                        enabled = !busy && selected.rating != 1,
                        onClick = { edit(1) },
                    )
                    SettingsRow(
                        title = stringResource(R.string.dislike),
                        enabled = !busy && selected.rating != -1,
                        onClick = { edit(-1) },
                    )
                    if (selected.rating != 0) SettingsRow(
                        title = stringResource(R.string.clear),
                        enabled = !busy,
                        onClick = { edit(0) },
                    )
                }
            }
        },
        confirmButton = {
            if (selected != null) TextButton(onClick = { edit(null) }, enabled = !busy) {
                Text(stringResource(R.string.delete))
            } else TextButton(onClick = { open = false }, enabled = !busy) {
                Text(stringResource(R.string.close))
            }
        },
        dismissButton = {
            if (selected != null) TextButton(onClick = { selectedId = null }, enabled = !busy) {
                Text(stringResource(R.string.back))
            }
        },
    )
}
