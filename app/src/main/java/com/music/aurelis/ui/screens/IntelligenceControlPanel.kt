// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.IntelligenceCore
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.playback.smart.AcousticRankingActivity
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.ui.components.IosSwitch
import com.music.aurelis.ui.components.lightweightLiquidGlass
import com.music.aurelis.ui.icons.SfIcons
import java.text.NumberFormat
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun IntelligenceOverview(
    snapshot: IntelligenceSnapshot,
    enabled: Boolean,
    modelReady: Boolean,
    reduceMotion: Boolean,
    onProfile: () -> Unit,
    onActivity: () -> Unit,
    onResources: () -> Unit,
    onModel: () -> Unit,
) {
    val prepared by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val packageState by AndroidFusionCore.state.collectAsStateWithLifecycle()
    val processing by AndroidFusionCore.isProcessing.collectAsStateWithLifecycle()
    val ranking by AcousticRankingActivity.state.collectAsStateWithLifecycle()
    val decisions by IntelligenceCore.activity.collectAsStateWithLifecycle()
    val tracks = snapshot.tracks
    val acoustic = if (tracks.isEmpty()) 0L else key(snapshot.resetEpoch) {
        val count by produceState<Long?>(null, tracks) {
            value = withContext(Dispatchers.Default) { tracks.values.count { it.acoustic != null }.toLong() }
        }
        count
    }
    val examples = prepared?.takeIf { it.epoch == snapshot.resetEpoch }?.neural?.examples
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val decimal = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    val modelStatus = when {
        packageState.checking -> R.string.testing
        packageState.failed -> R.string.failed
        modelReady -> R.string.studio_refine_verified
        else -> R.string.song_info_unavailable
    }
    val engineStatus = when {
        !enabled -> R.string.intelligence_paused
        processing -> R.string.studio_refine_processing
        modelReady && packageState.verifiedCurrent -> R.string.studio_refine_ready
        else -> modelStatus
    }
    val colors = MaterialTheme.colorScheme

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .lightweightLiquidGlass(RoundedCornerShape(18.dp), colors.surfaceVariant)
                .toggleable(value = enabled, role = Role.Switch, onValueChange = AppSettings::setIntelligenceEnabled)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IntelligenceEmblem(enabled, reduceMotion = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringResource(R.string.intelligence_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Badge(stringResource(R.string.intelligence_beta))
                Text(
                    stringResource(engineStatus),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (engineStatus == R.string.failed) colors.error else colors.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            NeuralWave(active = enabled && processing, reduceMotion = reduceMotion)
            IosSwitch(checked = enabled, onCheckedChange = null)
        }

        BoxWithConstraints {
            val stacked = maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.25f
            val analyzedLabel = stringResource(R.string.studio_refine_analyzed)
            val examplesLabel = stringResource(R.string.intelligence_v2_examples)
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverviewCount(analyzedLabel, acoustic, number, reduceMotion, onProfile, Modifier.fillMaxWidth())
                    OverviewCount(examplesLabel, examples?.toLong(), number, reduceMotion, onProfile, Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OverviewCount(analyzedLabel, acoustic, number, reduceMotion, onProfile, Modifier.weight(1f))
                    OverviewCount(examplesLabel, examples?.toLong(), number, reduceMotion, onProfile, Modifier.weight(1f))
                }
            }
        }
    }

    SettingsGroup(header = stringResource(R.string.activity)) {
        val decisionCount = decisions[IntelligenceWorker.AUTOMIX] ?: 0L
        SettingsRow(
            title = stringResource(R.string.studio_refine_mix_decisions),
            subtitle = stringResource(R.string.studio_refine_process_scope),
            value = number.format(decisionCount),
            onClick = onActivity,
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_acoustic_duration),
            value = ranking.lastAnalysis?.let { stringResource(R.string.studio_refine_milliseconds, decimal.format(it.durationMs)) }
                ?: stringResource(R.string.song_info_unavailable),
            onClick = onResources,
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_ai_ram),
            value = stringResource(R.string.song_info_unavailable),
            onClick = onResources,
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_home_model_status),
            value = stringResource(modelStatus),
            onClick = onModel,
        )
    }
}

@Composable
private fun NeuralWave(active: Boolean, reduceMotion: Boolean) {
    val palette = MaterialTheme.colorScheme
    val ink = if (active) palette.primary else palette.onSurfaceVariant
    var visible by remember { mutableStateOf(false) }
    val phase = remember { Animatable(0f) }
    LaunchedEffect(active, reduceMotion, visible) {
        phase.snapTo(0f)
        if (active && visible && !reduceMotion) {
            phase.animateTo(1f, infiniteRepeatable(tween(920, easing = LinearEasing)))
        }
    }
    Canvas(Modifier.width(22.dp).height(18.dp).onGloballyPositioned { coordinates ->
        visible = coordinates.boundsInWindow().height > 0f
    }) {
        val wave = Path()
        for (step in 0..24) {
            val progress = step / 24f
            val envelope = sin(progress * PI).toFloat()
            val height = if (active) size.height * 0.34f else size.height * 0.12f
            val angle = (progress * 2f - phase.value) * 2.0 * PI
            val y = center.y + height * envelope * sin(angle).toFloat()
            if (step == 0) wave.moveTo(0f, y) else wave.lineTo(size.width * progress, y)
        }
        drawPath(wave, ink, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun OverviewCount(
    label: String,
    value: Long?,
    number: NumberFormat,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.lightweightLiquidGlass(RoundedCornerShape(14.dp), colors.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        if (value == null) {
            Text(stringResource(R.string.song_info_unavailable), style = MaterialTheme.typography.bodyMedium)
        } else {
            StudioAnimatedCount(value, reduceMotion, number)
        }
    }
}

@Composable
internal fun IntelligenceControlPanel(
    enabled: Boolean,
    autoplayEnabled: Boolean,
) {
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val personalizedAutoplay by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val mixing by AppSettings.smartMixInProgress.collectAsStateWithLifecycle()
    val mixView by AppSettings.smartMixView.collectAsStateWithLifecycle()
    val bitPerfectReady by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(context) { AsiDiagnostics.initialize(context) }
    val stream by AsiDiagnostics.state.collectAsStateWithLifecycle()

    SettingsGroup(header = stringResource(R.string.intelligence_personalization)) {
        StudioToggleRow(R.string.intelligence_home, Icons.Rounded.AutoAwesome, home, AppSettings::setIntelligenceHome, enabled)
        RowDivider()
        StudioToggleRow(R.string.intelligence_library_order, Icons.Rounded.LibraryMusic, library, AppSettings::setIntelligenceLibrary, enabled)
        RowDivider()
        StudioToggleRow(R.string.intelligence_autoplay, Icons.Rounded.PlaylistPlay, personalizedAutoplay,
            AppSettings::setIntelligenceAutoplay, enabled && autoplayEnabled,
            subtitle = stringResource(R.string.intelligence_autoplay_description))
        RowDivider()
        StudioToggleRow(R.string.intelligence_online, Icons.Rounded.Language, online,
            AppSettings::setIntelligenceOnlineDiscovery, enabled)
    }
    SettingsGroup(header = stringResource(R.string.intelligence_dashboard_playback)) {
        StudioToggleRow(R.string.intelligence_autoplay_title, Icons.Rounded.PlaylistPlay, autoplayEnabled, AppSettings::setAutoplay)
        RowDivider()
        val liveMix = mixView.takeIf { mixing && smartFade && !bitPerfectReady }
        StudioToggleRow(
            R.string.smart_mix_title, SfIcons.Waves, smartFade, AppSettings::setSmartFadeEnabled,
            subtitle = when {
                liveMix != null -> stringResource(R.string.studio_refine_transition, liveMix.outgoing.title, liveMix.incoming.title)
                bitPerfectReady && smartFade -> stringResource(R.string.bit_perfect_bypassed_footer)
                else -> null
            },
        )
        RowDivider()
        StudioToggleRow(R.string.asi_diagnostics_mode, Icons.Rounded.GraphicEq, stream.enabled, AsiDiagnostics::setEnabled)
    }

    val modes = listOf(
        stringResource(R.string.intelligence_mode_auto),
        stringResource(R.string.intelligence_mode_reduced),
        stringResource(R.string.intelligence_mode_balanced),
        stringResource(R.string.intelligence_mode_maximum),
    )
    val selectMode: (Int) -> Unit = { AppSettings.setIntelligencePerformance(IntelligencePerformanceMode.entries[it]) }
    SettingsGroup(header = stringResource(R.string.intelligence_performance)) {
        if (LocalDensity.current.fontScale >= 1.25f || LocalConfiguration.current.screenWidthDp < 360) {
            Column(Modifier.selectableGroup()) {
                modes.forEachIndexed { index, label ->
                    if (index > 0) RowDivider()
                    val selected = index == performance.ordinal
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton) { selectMode(index) }
                            .padding(horizontal = ROW_INSET, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = selected, onClick = null, enabled = enabled)
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        } else {
            SegmentedControl(
                options = modes,
                selectedIndex = performance.ordinal,
                onSelect = selectMode,
                enabled = enabled,
                modifier = Modifier.padding(horizontal = ROW_INSET, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun StudioToggleRow(
    title: Int,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    subtitle: String? = null,
) {
    SettingsRow(
        icon = icon,
        title = stringResource(title),
        subtitle = subtitle,
        enabled = enabled,
        checked = checked,
        trailing = { IosSwitch(checked = checked, enabled = enabled, onCheckedChange = null) },
        onClick = { onCheckedChange(!checked) },
    )
}
