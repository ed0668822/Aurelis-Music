// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.ui.theme.AccentRed

/**
 * Minimalist Anthropic-inspired control panel styled with the classic solid Settings theme.
 *
 * Groups every real playback and on-device intelligence control into four quiet, scannable sections:
 * 1. AutoMix
 * 2. AutoPlay
 * 3. Engines & AI Models (with collapsible technical diagnostics)
 * 4. Features & Reset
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
        // ---- 1. AutoMix ----
        ControlSection(title = stringResource(R.string.smart_mix_title)) {
            ControlSwitchRow(
                icon = Icons.Rounded.Shuffle,
                title = stringResource(R.string.smart_mix_title),
                subtitle = stringResource(
                    if (mixingEnabled) R.string.automix_enabled_subtitle else R.string.automix_disabled_subtitle,
                ),
                checked = mixingEnabled,
                onCheckedChange = AppSettings::setSmartFadeEnabled,
            )
            if (mixingEnabled) {
                ControlHairline()
                ControlSwitchRow(
                    icon = Icons.Rounded.Image,
                    title = stringResource(R.string.automix_artwork_transition),
                    subtitle = stringResource(R.string.automix_artwork_transition_subtitle),
                    checked = autoMixArtwork,
                    onCheckedChange = AppSettings::setAutoMixArtworkEnabled,
                )
                ControlHairline()
                ControlSwitchRow(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.automix_mini_artwork_transition),
                    subtitle = stringResource(R.string.automix_mini_artwork_transition_subtitle),
                    checked = autoMixMiniArtwork,
                    onCheckedChange = AppSettings::setAutoMixMiniArtworkEnabled,
                )
            }
            ControlHairline()
            ControlNavRow(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.automix_performance),
                subtitle = stringResource(R.string.automix_performance_subtitle),
                trailingValue = automixPerformanceLabel,
                onClick = onOpenAutomixPerformance,
            )
        }

        // ---- 2. AutoPlay ----
        ControlSection(title = stringResource(R.string.studio_panel_playback)) {
            ControlSwitchRow(
                icon = Icons.Rounded.PlaylistPlay,
                title = stringResource(R.string.ai_panel_general_autoplay_title),
                subtitle = stringResource(R.string.ai_panel_general_autoplay_subtitle),
                checked = autoplayEnabled,
                onCheckedChange = AppSettings::setAutoplay,
            )
            ControlHairline()
            ControlSwitchRow(
                icon = Icons.Rounded.FavoriteBorder,
                title = stringResource(R.string.studio_panel_queue_tastes),
                subtitle = stringResource(R.string.studio_panel_queue_note),
                checked = autoplayTaste && !arm32Locked,
                enabled = aiActive && autoplayEnabled,
                onCheckedChange = AppSettings::setIntelligenceAutoplay,
            )
            ControlHairline()
            ControlSwitchRow(
                icon = Icons.Rounded.BluetoothAudio,
                title = stringResource(R.string.auto_play_on_bluetooth_connection),
                checked = autoPlayOnBt,
                onCheckedChange = AppSettings::setAutoPlayOnBluetoothConnection,
            )
        }

        // ---- 3. Engines & AI Models ----
        ControlSection(title = stringResource(R.string.ai_panel_engine_model)) {
            ControlSwitchRow(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.intelligence_title),
                subtitle = when {
                    arm32Locked -> stringResource(R.string.ai_panel_arm32_only_64bit_title)
                    !enabled -> stringResource(R.string.ai_panel_paused_note)
                    else -> null
                },
                checked = aiActive,
                enabled = !arm32Locked,
                onCheckedChange = AppSettings::setIntelligenceEnabled,
            )
            ControlHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(role = Role.Button) { showTechnicalDetails = !showTechnicalDetails }
                    .padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ICON_GAP),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(ICON_SIZE),
                )
                Text(
                    text = stringResource(R.string.studio_model_technical),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = if (showTechnicalDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            AnimatedVisibility(
                visible = showTechnicalDetails,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ControlHairline()
                    StudioAuditPanel(reduceMotion = reduceMotion, initiallyExpanded = false)
                    StudioResourcePanel(visible = visible && showTechnicalDetails, reduceMotion = reduceMotion)
                    StreamIntelligenceStatusCard(reduceMotion = reduceMotion)
                }
            }
        }

        // ---- 4. Features & Reset ----
        ControlSection(title = stringResource(R.string.ai_panel_group_where)) {
            ControlSwitchRow(
                icon = Icons.Rounded.Home,
                title = stringResource(R.string.studio_panel_home),
                checked = home && !arm32Locked,
                enabled = aiActive,
                onCheckedChange = AppSettings::setIntelligenceHome,
            )
            ControlHairline()
            ControlSwitchRow(
                icon = Icons.Rounded.LibraryMusic,
                title = stringResource(R.string.studio_panel_library),
                checked = library && !arm32Locked,
                enabled = aiActive,
                onCheckedChange = AppSettings::setIntelligenceLibrary,
            )
            ControlHairline()
            ControlSwitchRow(
                icon = Icons.Rounded.Language,
                title = stringResource(R.string.studio_panel_online),
                subtitle = stringResource(R.string.studio_panel_online_note),
                checked = online && !arm32Locked,
                enabled = aiActive,
                onCheckedChange = AppSettings::setIntelligenceOnlineDiscovery,
            )
            ControlHairline()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(enabled = canClear && !clearing, role = Role.Button, onClick = onClear)
                    .padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ICON_GAP),
            ) {
                val destructiveColor = if (canClear) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                }
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    tint = destructiveColor,
                    modifier = Modifier.size(ICON_SIZE),
                )
                Text(
                    text = stringResource(R.string.studio_panel_clear),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = destructiveColor,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = destructiveColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ControlSection(
    title: String,
    content: @Composable () -> Unit,
) {
    val studio = LocalStudioSettings.current
    val sheetStyle = LocalSettingsSheetStyle.current
    val cardShape = if (sheetStyle) SettingsCardShape else GroupShape
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GROUP_INSET)
            .semantics { isTraversalGroup = true },
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = 4.dp,
                top = if (studio) 14.dp else 26.dp,
                bottom = if (studio) 6.dp else 8.dp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            content()
        }
    }
}

@Composable
private fun ControlHairline() {
    val sheetStyle = LocalSettingsSheetStyle.current
    HorizontalDivider(
        modifier = Modifier.padding(start = TEXT_INSET, end = if (sheetStyle) 16.dp else 0.dp),
        thickness = if (sheetStyle) 1.dp else 0.5.dp,
        color = MaterialTheme.colorScheme.outline,
    )
}

@Composable
private fun ControlSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val alpha = if (enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = ROW_INSET, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ICON_GAP),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = alpha),
            modifier = Modifier.size(ICON_SIZE),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentRed,
            ),
        )
    }
}

@Composable
private fun ControlNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    trailingValue: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ROW_INSET, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ICON_GAP),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(ICON_SIZE),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = trailingValue,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
}
