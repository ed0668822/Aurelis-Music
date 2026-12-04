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
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.streamintelligence.StreamIntelligenceBoundary
import com.music.aurelis.streamintelligence.providers.AllProviderCandidates

@Composable
internal fun StreamIntelligenceStatusCard(reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(false) }
    val details: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.asi_pending_model), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.asi_no_measurements), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            Text(stringResource(R.string.asi_providers_count,
                AllProviderCandidates.approvedIds.size, AllProviderCandidates.candidates.size))
            Text("64 → 128 → 80 → 8 · FP32 · 19,288", style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stream Intelligence", Modifier.weight(1f))
                Switch(checked = false, onCheckedChange = null, enabled = false)
            }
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
            Text(stringResource(R.string.asi_inactive), color = colors.onSurfaceVariant)
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.asi_hide_details else R.string.asi_show_details))
            }
            if (reduceMotion) { if (expanded) details() }
            else AnimatedVisibility(visible = expanded) { details() }
        }
    }
}
