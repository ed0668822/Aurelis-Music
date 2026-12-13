// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.LocalPlaylistM3uFiles
import com.music.aurelis.data.OfflinePlaylist
import com.music.aurelis.data.OfflinePlaylists
import kotlinx.coroutines.launch

/**
 * B05/B06: SAF picker, conflict/missing-file preview and portable M3U8 export.
 * The user's music is never touched; confirmation creates an offline playlist.
 */
@Composable
internal fun PlaylistFileActions() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val available by OfflinePlaylists.playlists.collectAsStateWithLifecycle()
    var preview by remember { mutableStateOf<LocalPlaylistM3uFiles.Preview?>(null) }
    var choosingExport by remember { mutableStateOf(false) }
    var toExport by remember { mutableStateOf<OfflinePlaylist?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                runCatching { LocalPlaylistM3uFiles.read(context, uri) }
                    .onSuccess { preview = it }
                    .onFailure {
                        val reason = it.message ?: resources.getString(R.string.playlist_file_invalid_file)
                        notice = resources.getString(R.string.playlist_file_import_error, reason)
                    }
                busy = false
            }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        val selected = toExport
        toExport = null
        if (uri != null && selected != null) {
            scope.launch {
                busy = true
                runCatching { LocalPlaylistM3uFiles.write(context, uri, selected.songs) }
                    .onSuccess {
                        notice = resources.getString(R.string.playlist_file_exported_notice, selected.songs.size)
                    }
                    .onFailure {
                        val reason = it.message ?: resources.getString(R.string.playlist_file_write_failed)
                        notice = resources.getString(R.string.playlist_file_export_error, reason)
                    }
                busy = false
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(enabled = !busy, onClick = {
            importPicker.launch(arrayOf("*/*"))
        }) { Text(stringResource(R.string.playlist_file_import_action)) }
        TextButton(enabled = !busy, onClick = { choosingExport = true }) {
            Text(stringResource(R.string.playlist_file_export_action))
        }
    }
    if (choosingExport) {
        AlertDialog(
            onDismissRequest = { choosingExport = false },
            title = { Text(stringResource(R.string.playlist_file_export_dialog_title)) },
            text = {
                Column {
                    available.forEach { playlist ->
                        TextButton(onClick = {
                            choosingExport = false
                            toExport = playlist
                            val safe = playlist.title.replace(Regex("[^a-zA-Z0-9 _.-]"), "_").take(60)
                                .ifBlank { "Aurelis playlist" }
                            exportPicker.launch(safe + ".m3u8")
                        }) { Text(playlist.title + " (" + playlist.songs.size + ")") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingExport = false }) { Text(stringResource(R.string.close)) }
            },
        )
    }
    preview?.let { pending ->
        val result = pending.result
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(stringResource(R.string.playlist_file_import_dialog_title, pending.title)) },
            text = {
                Column {
                    Text(stringResource(R.string.playlist_file_found_tracks, result.songs.size))
                    Text(
                        stringResource(
                            R.string.playlist_file_preview_summary,
                            result.missing.size,
                            result.ambiguous.size,
                            result.repeated,
                        )
                    )
                    (result.missing + result.ambiguous).take(5).forEach { path ->
                        Text(path.take(120), style = MaterialTheme.typography.bodySmall)
                    }
                    if (result.missing.isNotEmpty() || result.ambiguous.isNotEmpty()) {
                        Text(stringResource(R.string.playlist_file_preview_note))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = result.songs.isNotEmpty(), onClick = {
                    OfflinePlaylists.create(pending.title, result.songs)
                    notice = resources.getString(
                        R.string.playlist_file_imported_notice,
                        result.songs.size,
                        pending.title,
                    )
                    preview = null
                }) { Text(stringResource(R.string.playlist_file_import_confirm, result.songs.size)) }
            },
            dismissButton = {
                TextButton(onClick = { preview = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    notice?.let { message ->
        AlertDialog(
            onDismissRequest = { notice = null },
            title = { Text(stringResource(R.string.playlist_action)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { notice = null }) { Text(stringResource(R.string.playlist_file_ok)) }
            },
        )
    }
}
