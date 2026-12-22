// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.ui.components.IosSwitch

/**
 * Compact unified control panel for Aurelis Intelligence built from the same components as Settings > Appearance.
 *
 * Consolidates AutoMix, AutoPlay, on-device AI engine/destinations, collapsible technical
 * diagnostics, and Reset into a single Settings card.
 */
@Composable
internal fun AnthropicControlPanel(
    enabled: Boolean,
    autoplayEnabled: Boolean,
    mixingEnabled: Boolean,
    automixPerformanceLabel: String,
    clearing: Boolean,
    canClear: Boolean,
    visible: Boolean,
    reduceMotion: Boolean,
    onOpenAutomixPerformance: () -> Unit,
    onClear: () -> Unit,
) {
    val arm32Locked = Aui2RuntimeState.isArm32Locked
    val aiActive = enabled && !arm32Locked

    val autoMixArtwork by AppSettings.autoMixArtworkEnabled.collectAsStateWithLifecycle()
    val autoMixMiniArtwork by AppSettings.autoMixMiniArtworkEnabled.collectAsStateWithLifecycle()
    val autoPlayOnBt by AppSettings.autoPlayOnBluetoothConnection.collectAsStateWithLifecycle()
    val autoplayTaste by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()

    var showTechnicalDetails by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Same card, rows, dividers and switches as Settings > Appearance.
        SettingsGroup {
            PanelSwitchRow(
                icon = Icons.Rounded.Shuffle,
                title = stringResource(R.string.smart_mix_title),
                subtitle = stringResource(
                    if (mixingEnabled) R.string.automix_enabled_subtitle else R.string.automix_disabled_subtitle,
                ),
                checked = mixingEnabled,
                onCheckedChange = AppSettings::setSmartFadeEnabled,
            )
            AnimatedVisibility(
                visible = mixingEnabled,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    RowDivider()
                    PanelSwitchRow(
                        icon = Icons.Rounded.Image,
                        title = stringResource(R.string.automix_artwork_transition),
                        checked = autoMixArtwork,
                        onCheckedChange = AppSettings::setAutoMixArtworkEnabled,
                    )
                    RowDivider()
                    PanelSwitchRow(
                        icon = Icons.Rounded.Tune,
                        title = stringResource(R.string.automix_mini_artwork_transition),
                        checked = autoMixMiniArtwork,
                        onCheckedChange = AppSettings::setAutoMixMiniArtworkEnabled,
                    )
                }
            }
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.automix_performance),
                subtitle = stringResource(R.string.automix_performance_subtitle),
                value = automixPerformanceLabel,
                onClick = onOpenAutomixPerformance,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.PlaylistPlay,
                title = stringResource(R.string.ai_panel_general_autoplay_title),
                subtitle = stringResource(R.string.ai_panel_general_autoplay_subtitle),
                checked = autoplayEnabled,
                onCheckedChange = AppSettings::setAutoplay,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.FavoriteBorder,
                title = stringResource(R.string.studio_panel_queue_tastes),
                subtitle = stringResource(R.string.studio_panel_queue_note),
                checked = autoplayTaste && !arm32Locked,
                enabled = aiActive && autoplayEnabled,
                onCheckedChange = AppSettings::setIntelligenceAutoplay,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.BluetoothAudio,
                title = stringResource(R.string.auto_play_on_bluetooth_connection),
                checked = autoPlayOnBt,
                onCheckedChange = AppSettings::setAutoPlayOnBluetoothConnection,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.ai_panel_engine_model),
                subtitle = when {
                    arm32Locked -> stringResource(R.string.ai_panel_arm32_only_64bit_title)
                    !enabled -> stringResource(R.string.ai_panel_paused_note)
                    else -> null
                },
                checked = aiActive,
                enabled = !arm32Locked,
                onCheckedChange = AppSettings::setIntelligenceEnabled,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.Home,
                title = stringResource(R.string.studio_panel_home),
                checked = home && !arm32Locked,
                enabled = aiActive,
                onCheckedChange = AppSettings::setIntelligenceHome,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.LibraryMusic,
                title = stringResource(R.string.studio_panel_library),
                checked = library && !arm32Locked,
                enabled = aiActive,
                onCheckedChange = AppSettings::setIntelligenceLibrary,
            )
            RowDivider()
            PanelSwitchRow(
                icon = Icons.Rounded.Language,
                title = stringResource(R.string.studio_panel_online),
                subtitle = stringResource(R.string.studio_panel_online_note),
                checked = online && !arm32Locked,
                enabled = aiActive,
                onCheckedChange = AppSettings::setIntelligenceOnlineDiscovery,
            )
            RowDivider()
            val canClearNow = canClear && !clearing
            SettingsRow(
                icon = Icons.Rounded.DeleteSweep,
                title = stringResource(R.string.studio_panel_clear),
                enabled = canClearNow,
                iconTint = MaterialTheme.colorScheme.error,
                onClick = if (canClearNow) onClear else null,
            )
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.Memory,
                title = stringResource(R.string.studio_model_technical),
                onClick = { showTechnicalDetails = !showTechnicalDetails },
                trailing = {
                    Icon(
                        imageVector = if (showTechnicalDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )
        }

        AnimatedVisibility(
            visible = showTechnicalDetails,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioAuditPanel(reduceMotion = reduceMotion, initiallyExpanded = false)
                StudioResourcePanel(visible = visible && showTechnicalDetails, reduceMotion = reduceMotion)
                StreamIntelligenceStatusCard(reduceMotion = reduceMotion)
            }
        }
    }
}

@Composable
private fun PanelSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    SettingsRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        checked = checked,
        onClick = { onCheckedChange(!checked) },
        // The row handles the toggle and dims itself when disabled.
        trailing = { IosSwitch(checked = checked, onCheckedChange = null) },
    )
}
