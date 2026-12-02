// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.intelligence.model.BetaDownloadControls
import com.music.aurelis.intelligence.model.BetaDownloadStatus
import com.music.aurelis.intelligence.model.ModelDownloadWorker

@Composable
internal fun IntelligenceModelCard() {
    val context = LocalContext.current.applicationContext
    val download by BetaDownloadControls.status.collectAsStateWithLifecycle()
    val downloaded by ModelDownloadWorker.downloadedVersion.collectAsStateWithLifecycle()
    var confirmMetered by rememberSaveable { mutableStateOf(false) }

    // Like AutoMix, this card renders a snapshot. Opening the screen never
    // initializes the scheduler or starts network or disk work.
    val running = download is BetaDownloadStatus.Running
    val busy = running || download == BetaDownloadStatus.Queued || download == BetaDownloadStatus.Starting
    val percent = (download as? BetaDownloadStatus.Running)?.percent ?: -1
    val failure = download as? BetaDownloadStatus.Failed
    val configured = ModelDownloadWorker.catalogConfigured
    val status = when {
        !configured -> stringResource(R.string.intelligence_model_failed_empty)
        running && percent == 100 -> stringResource(R.string.intelligence_model_download_verify)
        running && percent >= 0 -> stringResource(R.string.intelligence_model_download_progress, percent)
        running || download == BetaDownloadStatus.Starting -> stringResource(R.string.checking)
        busy -> stringResource(R.string.intelligence_model_download_queued)
        failure != null -> stringResource(when (failure.reason) {
            ModelDownloadWorker.ERROR_NETWORK -> R.string.intelligence_model_failed_network
            ModelDownloadWorker.ERROR_SECURITY -> R.string.intelligence_model_failed_security
            ModelDownloadWorker.ERROR_STORAGE -> R.string.intelligence_model_failed_storage
            ModelDownloadWorker.ERROR_EMPTY -> R.string.intelligence_model_failed_empty
            else -> R.string.intelligence_model_failed_generic
        })
        else -> null
    }
    val action = when {
        failure != null -> R.string.retry
        downloaded != null -> R.string.intelligence_model_beta_check
        else -> R.string.download_now
    }

    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.intelligence_model_card_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(
                stringResource(R.string.intelligence_model_card_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            downloaded?.let {
                Text(stringResource(R.string.intelligence_model_candidate_version, it), style = MaterialTheme.typography.bodyMedium)
            }
            status?.let {
                Text(
                    it,
                    modifier = if (running && percent >= 0) Modifier else Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (running) {
                if (percent in 0..99) {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            if (busy && download != BetaDownloadStatus.Starting) {
                TextButton(onClick = { BetaDownloadControls.cancel(context) }) { Text(stringResource(R.string.cancel)) }
            } else if (!busy) {
                Button(
                    enabled = configured,
                    onClick = {
                        if (ModelDownloadWorker.activeNetworkIsMetered(context)) confirmMetered = true
                        else BetaDownloadControls.download(context)
                    },
                ) { Text(stringResource(action)) }
            }
        }
    }
    if (confirmMetered) {
        AlertDialog(
            onDismissRequest = { confirmMetered = false },
            title = { Text(stringResource(R.string.intelligence_model_metered_title)) },
            text = { Text(stringResource(R.string.intelligence_model_metered_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmMetered = false
                    BetaDownloadControls.download(context, allowMetered = true)
                }) { Text(stringResource(R.string.download_now)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmMetered = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
