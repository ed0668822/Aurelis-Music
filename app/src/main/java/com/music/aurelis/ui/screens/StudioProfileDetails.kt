// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.data.stats.RankedSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Year

@Composable
internal fun StudioPersonalDetails() {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences("studio_personal_profile", 0)
    }
    var age by remember { mutableStateOf(prefs.getString("age", null).orEmpty()) }
    var gender by remember { mutableStateOf(prefs.getString("gender", null).orEmpty()) }
    var open by rememberSaveable { mutableStateOf(false) }
    var editedAge by rememberSaveable { mutableStateOf("") }
    var editedGender by rememberSaveable { mutableStateOf("") }
    val ageLabel = stringResource(R.string.studio_memory_age_optional)
    val genderLabel = stringResource(R.string.studio_memory_gender_optional)
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            title = stringResource(R.string.studio_memory_personal),
            subtitle = listOfNotNull(
                age.takeIf { it.isNotBlank() }?.let { "$ageLabel · $it" },
                gender.takeIf { it.isNotBlank() }?.let { "$genderLabel · $it" },
            ).joinToString("\n").takeIf { it.isNotBlank() },
            onClick = {
                editedAge = age
                editedGender = gender
                open = true
            },
        )
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.studio_memory_personal)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.studio_personal_note))
                OutlinedTextField(
                    value = editedAge,
                    onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) editedAge = it },
                    label = { Text(ageLabel) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = editedGender,
                    onValueChange = { if (it.length <= 80) editedGender = it },
                    label = { Text(genderLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            val years = editedAge.toIntOrNull()
            TextButton(
                enabled = editedAge.isBlank() || (years != null && years in 1..150),
                onClick = {
                    age = years?.toString().orEmpty()
                    gender = editedGender.trim()
                    prefs.edit().putString("age", age.ifBlank { null })
                        .putString("gender", gender.ifBlank { null }).apply()
                    open = false
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun StudioReleaseEra(songs: List<RankedSong>) {
    val context = LocalContext.current
    val currentYear = remember { Year.now().value }
    val era by produceState<IntArray?>(null, songs, currentYear) {
        value = withContext(Dispatchers.IO) {
            val measured = songs.asSequence()
                .filter { it.ms > 0 && it.song.localUri != null }
                .distinctBy { it.song.localUri }.take(32).mapNotNull { track ->
                    ensureActive()
                    val uri = Uri.parse(track.song.localUri ?: return@mapNotNull null)
                    val year = releaseYear(context.contentResolver, uri)?.takeIf { it in 1..currentYear }
                        ?: return@mapNotNull null
                    year to track.ms
                }.toList()
            val total = measured.sumOf { it.second }
            val weighted = if (total > 0) {
                var cumulative = 0L
                measured.sortedBy { it.first }.first { (_, millis) ->
                    cumulative += millis
                    cumulative >= total / 2 + total % 2
                }.first
            } else null
            weighted?.let { intArrayOf(currentYear - it, it, measured.size) } ?: intArrayOf()
        }
    }
    val estimate = era
    RowDivider()
    SettingsRow(
        title = stringResource(R.string.studio_memory_era),
        subtitle = when {
            estimate == null -> stringResource(R.string.checking)
            estimate.isEmpty() -> stringResource(R.string.intelligence_no_data)
            else -> stringResource(R.string.studio_memory_era_estimate, estimate[0], estimate[1], estimate[2])
        },
        subtitleMaxLines = Int.MAX_VALUE,
    )
}

private fun releaseYear(resolver: ContentResolver, uri: Uri): Int? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority != MediaStore.AUTHORITY) return null
    return try {
        resolver.query(uri, arrayOf(MediaStore.Audio.AudioColumns.YEAR), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) else null
        }
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
