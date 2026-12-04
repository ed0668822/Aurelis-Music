// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceCore
import com.music.aurelis.intelligence.IntelligenceDiagnostics
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.ui.components.IosSwitch
import com.music.aurelis.ui.icons.SfIcons
import java.text.NumberFormat

/**
 * The Studio home: one compact control panel for every Aurelis Intelligence
 * function. Each row is a real switch on the setting that function reads, so
 * nothing here is decorative. Rows that have a detail page open it on tap;
 * the switch itself toggles without leaving the panel. Counters come from the
 * existing memory snapshot and the process-local worker counts; no inference
 * is started to fill the panel.
 */
@Composable
internal fun IntelligenceControlPanel(
    snapshot: IntelligenceSnapshot,
    diagnostics: IntelligenceDiagnostics,
    state: Int,
    modelReady: Boolean,
    enabled: Boolean,
    autoplayEnabled: Boolean,
    reduceMotion: Boolean,
    onMemory: () -> Unit,
    onActivity: () -> Unit,
    onAutoPlay: () -> Unit,
    onAutoMix: () -> Unit,
    onModel: () -> Unit,
    onPrivacy: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val personalizedAutoplay by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val mixing by AppSettings.smartMixInProgress.collectAsStateWithLifecycle()
    val mixView by AppSettings.smartMixView.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val workerActivity by IntelligenceCore.activity.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(context) { AsiDiagnostics.initialize(context) }
    val stream by AsiDiagnostics.state.collectAsStateWithLifecycle()

    val storageError = diagnostics.storageError
    val statusColor = when (state) {
        R.string.intelligence_storage_error -> colors.error
        R.string.intelligence_profile_ready -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val number = remember { NumberFormat.getIntegerInstance() }
    val acoustic = remember(snapshot.tracks) { snapshot.tracks.values.count { it.acoustic != null } }
    val stacked = LocalDensity.current.fontScale >= 1.3f

    // Master switch and state, in a single row.
    SettingsGroup(topSpacing = 8.dp) {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = enabled, role = Role.Switch, onValueChange = AppSettings::setIntelligenceEnabled)
                .padding(horizontal = ROW_INSET, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IntelligenceEmblem(enabled && !storageError, reduceMotion)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(R.string.intelligence_title),
                        modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Badge(stringResource(R.string.intelligence_beta))
                }
                Row(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                    Text(
                        stringResource(state),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            IosSwitch(checked = enabled, onCheckedChange = null)
        }
    }

    // What the assistant has learned, at a glance.
    val stats = listOf(
        PanelStat(R.string.intelligence_v2_remembered, snapshot.tracks.size.toLong(), onMemory),
        PanelStat(R.string.intelligence_v2_acoustic, acoustic.toLong(), onMemory),
    )
    if (stacked) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            stats.forEach { PanelStatCard(it, number, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            stats.forEach { PanelStatCard(it, number, Modifier.weight(1f)) }
        }
    }

    // Every function, one switch each.
    SettingsGroup(topSpacing = 4.dp) {
        SettingsRow(
            icon = Icons.Rounded.AutoAwesome,
            title = stringResource(R.string.intelligence_home),
            enabled = enabled,
            trailing = {
                IosSwitch(checked = home, enabled = enabled, onCheckedChange = AppSettings::setIntelligenceHome)
            },
            onClick = { AppSettings.setIntelligenceHome(!home) },
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.LibraryMusic,
            title = stringResource(R.string.intelligence_library_order),
            enabled = enabled,
            trailing = {
                IosSwitch(checked = library, enabled = enabled, onCheckedChange = AppSettings::setIntelligenceLibrary)
            },
            onClick = { AppSettings.setIntelligenceLibrary(!library) },
        )
        RowDivider()
        val autoplayAvailable = enabled && autoplayEnabled
        SettingsRow(
            icon = Icons.Rounded.PlaylistPlay,
            title = stringResource(R.string.intelligence_autoplay_title),
            subtitle = stringResource(R.string.off).takeIf { !autoplayEnabled },
            trailing = {
                IosSwitch(
                    checked = personalizedAutoplay && autoplayAvailable,
                    enabled = autoplayAvailable,
                    onCheckedChange = AppSettings::setIntelligenceAutoplay,
                )
            },
            onClick = onAutoPlay,
        )
        RowDivider()
        val liveMix = mixView.takeIf { mixing && smartFade && !bitPerfectReady }
        SettingsRow(
            icon = SfIcons.Waves,
            title = stringResource(R.string.smart_mix_title),
            badge = stringResource(R.string.studio_mix_live).takeIf { liveMix != null },
            subtitle = when {
                liveMix != null -> "${liveMix.outgoing.title} → ${liveMix.incoming.title}"
                bitPerfectReady && smartFade -> stringResource(R.string.bit_perfect_bypassed_footer)
                else -> null
            },
            subtitleMaxLines = 2,
            trailing = {
                IosSwitch(checked = smartFade, onCheckedChange = AppSettings::setSmartFadeEnabled)
            },
            onClick = onAutoMix,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.Language,
            title = stringResource(R.string.intelligence_online),
            enabled = enabled,
            trailing = {
                IosSwitch(
                    checked = online,
                    enabled = enabled,
                    onCheckedChange = AppSettings::setIntelligenceOnlineDiscovery,
                )
            },
            onClick = { AppSettings.setIntelligenceOnlineDiscovery(!online) },
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = "Stream Intelligence",
            trailing = {
                IosSwitch(checked = stream.enabled, onCheckedChange = AsiDiagnostics::setEnabled)
            },
            onClick = onModel,
        )
    }

    // Resource use, as one segmented control.
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            icon = Icons.Rounded.Tune,
            title = stringResource(R.string.intelligence_performance),
            enabled = enabled,
        )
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
    }

    // Live decisions per function; the same counters the Activity page lists.
    val functions = listOf(
        R.string.home to IntelligenceWorker.HOME,
        R.string.search to IntelligenceWorker.SEARCH,
        R.string.explore to IntelligenceWorker.DISCOVERY,
        R.string.intelligence_autoplay_title to IntelligenceWorker.AUTOPLAY,
        R.string.smart_mix_title to IntelligenceWorker.AUTOMIX,
        R.string.settings_lyrics to IntelligenceWorker.LYRICS,
    )
    SettingsGroup(header = stringResource(R.string.activity)) {
        Column(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClick = onActivity)
                .padding(horizontal = ROW_INSET, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            functions.chunked(3).forEach { rowItems ->
                Row(Modifier.fillMaxWidth()) {
                    rowItems.forEach { (label, worker) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                number.format(workerActivity[worker] ?: 0L),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                stringResource(label),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }

    // Model availability and local processing.
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            icon = Icons.Rounded.Info,
            title = stringResource(R.string.studio_home_model_status),
            value = stringResource(R.string.intelligence_profile_ready).takeIf { modelReady },
            subtitle = stringResource(R.string.intelligence_model_bundled_inactive).takeIf { !modelReady },
            subtitleMaxLines = 2,
            onClick = onModel,
        )
        RowDivider()
        if (storageError) {
            SettingsRow(
                icon = Icons.Rounded.Warning,
                title = stringResource(R.string.intelligence_storage_error),
                iconTint = colors.error,
                onClick = onPrivacy,
            )
        } else {
            SettingsRow(
                icon = Icons.Rounded.Lock,
                title = stringResource(R.string.intelligence_privacy),
                onClick = onPrivacy,
            )
        }
    }
}

private class PanelStat(val label: Int, val value: Long, val onClick: () -> Unit)

@Composable
private fun PanelStatCard(stat: PanelStat, number: NumberFormat, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant)
            .clickable(role = Role.Button, onClick = stat.onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(number.format(stat.value), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(stat.label),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
