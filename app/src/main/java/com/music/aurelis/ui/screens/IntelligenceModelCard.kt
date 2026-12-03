// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.intelligence.model.BundledIntelligenceModel
import com.music.aurelis.intelligence.model.IntelligenceModelAudit
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun bundledIntelligenceModelLabel(): String = stringResource(
    R.string.intelligence_model_bundled_candidate,
    BundledIntelligenceModel.VERSION,
    Formatter.formatShortFileSize(LocalContext.current, BundledIntelligenceModel.SIZE_BYTES),
)

@Composable
internal fun IntelligenceModelCard(modelReady: Boolean, state: Int) {
    val palette = MaterialTheme.colorScheme
    val blue = Color(0xFF478BE8)
    // The app bar already carries the brand name. Use this card for the state,
    // and reserve motion for real analysis rather than making an idle model look busy.
    SettingsGroup(topSpacing = 12.dp) {
        Column(
            Modifier.fillMaxWidth().background(
                Brush.linearGradient(
                    listOf(blue.copy(alpha = 0.19f).compositeOver(palette.surface), palette.surfaceContainer),
                ),
            ).padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(blue.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = palette.onSurface)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(if (modelReady) state else R.string.intelligence_dashboard_model_included),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (!modelReady) {
                        Text(
                            stringResource(R.string.intelligence_model_bundled_inactive),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.intelligence_model_bundled_description),
                style = MaterialTheme.typography.bodySmall,
                color = palette.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun StudioAuditPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var auditing by remember { mutableStateOf(false) }
    var audit by remember { mutableStateOf<IntelligenceModelAudit?>(null) }
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.test),
            subtitle = stringResource(R.string.intelligence_dashboard_diagnostics),
            enabled = !auditing,
            value = if (auditing) stringResource(R.string.testing) else null,
            onClick = {
                auditing = true
                scope.launch {
                    try {
                        audit = IntelligenceModelAudit.inspect(context.applicationContext)
                    } finally {
                        auditing = false
                    }
                }
            },
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_model_parameters),
            value = NumberFormat.getIntegerInstance().format(BundledIntelligenceModel.PARAMETERS),
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_model_metrics),
            subtitle = stringResource(R.string.intelligence_model_bundled_inactive),
            value = stringResource(R.string.intelligence_no_data),
        )
        audit?.let { result ->
            RowDivider()
            SettingsRow(
                title = "SHA-256",
                subtitle = result.sha256 ?: stringResource(R.string.intelligence_no_data),
                value = stringResource(if (result.assetValid) R.string.done else R.string.failed),
                subtitleMaxLines = Int.MAX_VALUE,
            )
            RowDivider()
            SettingsRow(
                title = "ONNX Runtime",
                value = result.runtimeVersion ?: stringResource(R.string.failed),
            )
        }
    }
}
