// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceDiagnostics
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.intelligence.NeuralPreferenceModel
import com.music.aurelis.ui.components.IosSwitch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class IntelligenceSettingsPage(val title: Int) {
    PROFILE(R.string.intelligence_profile_title),
    ADVANCED(R.string.intelligence_advanced_title),
    DIAGNOSTICS(R.string.intelligence_diagnostics),
}

@Composable
internal fun IntelligenceProfileContent(
    snapshot: IntelligenceSnapshot,
    clearing: Boolean,
    onClear: () -> Unit,
) {
    val rows = snapshot.tracks.values
    val empty = stringResource(R.string.intelligence_no_data)
    // Keying the calculation also clears a stale summary immediately after reset.
    val summary = key(snapshot) {
        val computed by produceState<IntelligenceTasteSummary?>(null) {
            if (rows.isNotEmpty()) {
                value = withContext(Dispatchers.Default) { IntelligenceTasteSummary.from(rows, snapshot.model()) }
            }
        }
        computed
    }

    SettingsGroup(topSpacing = 12.dp, footer = stringResource(R.string.intelligence_profile_private)) {
        SettingsRow(
            icon = Icons.Rounded.BarChart,
            title = stringResource(R.string.intelligence_knowledge),
            subtitleMaxLines = Int.MAX_VALUE,
            subtitle = if (rows.isEmpty()) empty else if (summary == null) {
                stringResource(R.string.intelligence_profile_summary, rows.size)
            } else {
                stringResource(
                    R.string.intelligence_learned_counts, rows.size, summary.artists,
                    rows.sumOf { it.plays }, rows.count { it.rating == 1 },
                    rows.sumOf { it.skips }, rows.count { it.rating == -1 },
                )
            },
        )
        summary?.updatedAt?.let {
            RowDivider()
            SettingsRow(title = stringResource(R.string.intelligence_profile_updated),
                subtitle = DateFormat.getDateTimeInstance().format(Date(it)))
        }
    }
    summary?.let {
        val tempo = it.meanBpm?.let { bpm -> stringResource(R.string.intelligence_bpm, bpm) } ?: empty
        SettingsGroup(header = stringResource(R.string.intelligence_personalization)) {
            SettingsRow(icon = Icons.Rounded.LibraryMusic, title = stringResource(R.string.intelligence_preferred),
                subtitle = it.preferred.joinToString("\n").ifEmpty { empty })
            RowDivider()
            SettingsRow(icon = Icons.Rounded.MusicOff, title = stringResource(R.string.intelligence_avoided),
                subtitle = it.lowerAffinity.joinToString("\n").ifEmpty { empty })
            RowDivider()
            SettingsRow(icon = Icons.Rounded.LibraryMusic, title = stringResource(R.string.intelligence_profile_albums),
                subtitle = it.albums.joinToString("\n") { (album, artist) -> "$album · $artist" }.ifEmpty { empty },
                subtitleMaxLines = Int.MAX_VALUE)
            RowDivider()
            SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_acoustic),
                subtitle = stringResource(R.string.intelligence_acoustic_counts, it.acousticTracks, tempo))
        }
    }
    SettingsGroup {
        SettingsRow(icon = Icons.Rounded.DeleteSweep, title = stringResource(R.string.intelligence_clear),
            subtitle = stringResource(R.string.intelligence_clear_description), enabled = !clearing,
            iconTint = MaterialTheme.colorScheme.error, onClick = onClear)
    }
}

@Composable
internal fun IntelligenceAdvancedContent(
    enabled: Boolean,
    online: Boolean,
    performance: IntelligencePerformanceMode,
    onDiagnostics: () -> Unit,
) {
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_performance),
            subtitle = stringResource(R.string.intelligence_performance_description), enabled = enabled)
        SegmentedControl(
            options = listOf(
                stringResource(R.string.intelligence_mode_auto),
                stringResource(R.string.intelligence_mode_reduced),
                stringResource(R.string.intelligence_mode_balanced),
                stringResource(R.string.intelligence_mode_maximum),
            ),
            selectedIndex = performance.ordinal,
            onSelect = { AppSettings.setIntelligencePerformance(IntelligencePerformanceMode.entries[it]) },
            enabled = enabled,
            modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
        )
        RowDivider()
        SettingsRow(icon = Icons.Rounded.AutoAwesome, title = stringResource(R.string.intelligence_online),
            subtitle = stringResource(R.string.intelligence_online_description), enabled = enabled,
            subtitleMaxLines = Int.MAX_VALUE,
            trailing = { IosSwitch(checked = online, onCheckedChange = { if (enabled) AppSettings.setIntelligenceOnlineDiscovery(it) }) },
            onClick = { if (enabled) AppSettings.setIntelligenceOnlineDiscovery(!online) })
    }
    SettingsGroup {
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_diagnostics), onClick = onDiagnostics)
    }
}

@Composable
internal fun IntelligenceDiagnosticsContent(
    snapshot: IntelligenceSnapshot,
    diagnostics: IntelligenceDiagnostics,
    state: Int,
) {
    val rows = snapshot.tracks.values
    val empty = stringResource(R.string.intelligence_no_data)
    val lastRun = diagnostics.lastRun.takeIf { it > 0L }?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: empty
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(icon = Icons.Rounded.BarChart, title = stringResource(state),
            subtitle = stringResource(R.string.intelligence_diagnostic_counts,
                diagnostics.homeRuns, diagnostics.autoplayRuns, diagnostics.lastCandidates, lastRun))
        RowDivider()
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_model),
            subtitle = stringResource(R.string.intelligence_model_description), subtitleMaxLines = Int.MAX_VALUE)
        RowDivider()
        val positives = rows.count { it.rating == 1 || (it.rating != -1 && it.plays > it.skips) }
        val negatives = rows.count { it.rating == -1 || (it.rating != 1 && it.skips >= 2 && it.skips > it.plays) }
        SettingsRow(icon = Icons.Rounded.BarChart, title = stringResource(R.string.intelligence_training_readiness),
            subtitle = stringResource(R.string.intelligence_training_readiness_description, positives, negatives),
            subtitleMaxLines = Int.MAX_VALUE)
        RowDivider()
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_neural),
            subtitle = stringResource(R.string.intelligence_neural_description, rows.count { it.acoustic?.neural != null }) +
                "\n" + stringResource(R.string.intelligence_neural_training, diagnostics.neuralExamples,
                    diagnostics.neuralLoss?.let { String.format(Locale.ROOT, "%.3f", it) } ?: empty) +
                "\n" + NeuralPreferenceModel.ARCHITECTURE,
            subtitleMaxLines = Int.MAX_VALUE)
    }
}
