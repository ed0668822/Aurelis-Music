// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import com.music.aurelis.streamintelligence.android.AsiPilot
import com.music.aurelis.ui.components.IosSwitch
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.streamintelligence.android.AsiExperimentalModel
import com.music.aurelis.streamintelligence.providers.AllProviderCandidates
import java.io.IOException
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

@Composable
internal fun StreamIntelligenceStatusCard(reduceMotion: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<AsiExperimentalModel.Result?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    StudioEngineCard(
        title = stringResource(R.string.studio_refine_asi),
        reduceMotion = reduceMotion,
        status = stringResource(R.string.asi_lab_model),
    ) {
        val metadata by produceState<JSONObject?>(null, context.applicationContext) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.assets.open("aurelis_stream_intelligence/asi_lab_manifest.json").bufferedReader().use {
                        JSONObject(it.readText())
                    }
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    null
                }
            }
        }
        val unknown = stringResource(R.string.song_info_unavailable)
        SettingsRow(title = stringResource(R.string.studio_aip_parameters),
            value = metadata?.optInt("parameters")?.takeIf { it > 0 }?.let { number.format(it) } ?: unknown)
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_refine_precision),
            value = metadata?.optString("precision")?.takeIf { it.isNotBlank() } ?: unknown)
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_refine_package_size),
            value = Formatter.formatShortFileSize(context, AsiExperimentalModel.ASSET_BYTES.toLong()))
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_model_capabilities),
            subtitle = stringResource(R.string.asi_neural_unavailable), subtitleMaxLines = Int.MAX_VALUE)
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.asi_lab_test),
            subtitle = stringResource(R.string.asi_lab_limit),
            subtitleMaxLines = Int.MAX_VALUE,
            enabled = !testing,
            value = when {
                testing -> stringResource(R.string.asi_lab_testing)
                testResult == AsiExperimentalModel.Result.PASSED -> stringResource(R.string.asi_lab_passed)
                testResult == AsiExperimentalModel.Result.FAILED -> stringResource(R.string.asi_lab_failed)
                else -> unknown
            },
            onClick = {
                testing = true
                testResult = null
                scope.launch {
                    try {
                        testResult = AurelisUnifiedIntelligence.runAsiSelfTest(context.applicationContext)
                    } finally {
                        testing = false
                    }
                }
            },
        )
    }
}

@Composable
internal fun StudioStreamActivity(reduceMotion: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(context.applicationContext) { AsiDiagnostics.initialize(context.applicationContext) }
    val diagnostics by AsiDiagnostics.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val status = when {
        !diagnostics.enabled -> R.string.asi_diagnostics_off
        diagnostics.attached -> R.string.asi_diagnostics_on
        else -> R.string.asi_diagnostics_wait
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(context.applicationContext) { AsiPilot.initialize(context.applicationContext) }
    val pilot by AsiPilot.state.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var exported by remember { mutableStateOf<Boolean?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        if (uri != null) scope.launch {
            exported = try { AsiPilot.export(context, uri) } catch (_: IOException) { false }
        }
    }
    StudioEngineCard(
        title = stringResource(R.string.studio_refine_asi),
        reduceMotion = reduceMotion,
        status = stringResource(status),
    ) {
        if (diagnostics.enabled) {
            SettingsRow(title = stringResource(R.string.asi_audio_events, number.format(diagnostics.audioAdvances)))
            RowDivider()
            SettingsRow(title = stringResource(R.string.asi_buffer_events, number.format(diagnostics.bufferingEntries)))
            RowDivider()
            SettingsRow(title = stringResource(R.string.asi_error_events, number.format(diagnostics.playbackErrors)))
            RowDivider()
            SettingsRow(title = stringResource(R.string.asi_reset_events),
                subtitle = stringResource(R.string.asi_session_only), onClick = AsiDiagnostics::reset)
        } else {
            SettingsRow(title = stringResource(R.string.asi_no_measurements))
        }
        RowDivider()
        SettingsRow(title = stringResource(R.string.asi_providers_count,
            AllProviderCandidates.approvedIds.size, AllProviderCandidates.candidates.size), subtitleMaxLines = Int.MAX_VALUE)
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.asi_pilot_capture),
            checked = pilot.enabled,
            trailing = { IosSwitch(checked = pilot.enabled, onCheckedChange = null) },
            onClick = { scope.launch { AsiPilot.setEnabled(!pilot.enabled) } },
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.asi_pilot_export),
            enabled = pilot.enabled && pilot.drafts > 0,
            subtitle = number.format(pilot.drafts),
            value = exported?.let { stringResource(if (it) R.string.done else R.string.failed) },
            onClick = { export.launch("asi-pilot-draft.jsonl") },
        )
        RowDivider()
        SettingsRow(title = stringResource(R.string.asi_pilot_clear), onClick = { confirmClear = true })
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.asi_pilot_clear)) },
        text = { Text(stringResource(R.string.asi_pilot_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch { AsiPilot.clear(confirmed = true) }
            }) { Text(stringResource(R.string.clear)) }
        },
        dismissButton = {
            TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
