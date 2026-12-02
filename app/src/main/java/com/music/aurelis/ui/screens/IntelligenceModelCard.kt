// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.intelligence.model.BundledIntelligenceModel

@Composable
internal fun bundledIntelligenceModelLabel(): String = stringResource(
    R.string.intelligence_model_bundled_candidate,
    BundledIntelligenceModel.VERSION,
    Formatter.formatShortFileSize(LocalContext.current, BundledIntelligenceModel.SIZE_BYTES),
)

@Composable
internal fun IntelligenceModelCard() {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.intelligence_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(
                stringResource(R.string.intelligence_model_bundled_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(bundledIntelligenceModelLabel(), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.intelligence_model_bundled_inactive),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
