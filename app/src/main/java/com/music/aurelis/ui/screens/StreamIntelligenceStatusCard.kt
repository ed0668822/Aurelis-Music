// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.streamintelligence.android.AsiExperimentalModel
import kotlinx.coroutines.launch
import java.text.NumberFormat
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.streamintelligence.StreamIntelligenceBoundary
import com.music.aurelis.streamintelligence.providers.AllProviderCandidates

@Composable
internal fun StreamIntelligenceStatusCard(reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    LaunchedEffect(context) { AsiDiagnostics.initialize(context) }
    val diagnostics by AsiDiagnostics.state.collectAsStateWithLifecycle()
    val number = remember { NumberFormat.getIntegerInstance() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<AsiExperimentalModel.Result?>(null) }
    val details: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.asi_lab_model), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.asi_lab_limit), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            TextButton(enabled = !testing, onClick = {
                testing = true
                testResult = null
                scope.launch {
                    try { testResult = AsiExperimentalModel.selfTest(context.applicationContext) }
                    finally { testing = false }
                }
            }) {
                Text(stringResource(if (testing) R.string.asi_lab_testing else R.string.asi_lab_test))
            }
            testResult?.let { result ->
                Text(stringResource(if (result == AsiExperimentalModel.Result.PASSED)
                    R.string.asi_lab_passed else R.string.asi_lab_failed))
            }
            if (diagnostics.enabled) {
                Text(stringResource(R.string.asi_audio_events, number.format(diagnostics.audioAdvances)))
                Text(stringResource(R.string.asi_buffer_events, number.format(diagnostics.bufferingEntries)))
                Text(stringResource(R.string.asi_error_events, number.format(diagnostics.playbackErrors)))
                Text(stringResource(R.string.asi_session_only), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
                TextButton(onClick = { AsiDiagnostics.reset() }) {
                    Text(stringResource(R.string.asi_reset_events))
                }
            } else Text(stringResource(R.string.asi_no_measurements), color = colors.onSurfaceVariant)
            Text(stringResource(R.string.asi_providers_count,
                AllProviderCandidates.approvedIds.size, AllProviderCandidates.candidates.size))
            Text("64 → 128 → 80 → 8 · FP32 · 19,288", style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.asi_neural_unavailable), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
        }
    }
    SettingsGroup(topSpacing = 12.dp) {
        Column(Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                    .background(colors.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = colors.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text("Stream Intelligence", style = MaterialTheme.typography.titleMedium)
                    Text("Beta · " + StreamIntelligenceBoundary.ENGINE_VERSION,
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.asi_diagnostics_mode), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(when {
                        !diagnostics.enabled -> R.string.asi_diagnostics_off
                        diagnostics.attached -> R.string.asi_diagnostics_on
                        else -> R.string.asi_diagnostics_wait
                    }), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Switch(checked = diagnostics.enabled, onCheckedChange = AsiDiagnostics::setEnabled)
            }
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.asi_hide_details else R.string.asi_show_details))
            }
            if (reduceMotion) { if (expanded) details() }
            else AnimatedVisibility(visible = expanded) { details() }
        }
    }
}
