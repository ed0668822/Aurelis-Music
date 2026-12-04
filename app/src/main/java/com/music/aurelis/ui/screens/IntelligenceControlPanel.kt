// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import com.music.aurelis.ui.icons.SfIcons
import java.text.NumberFormat
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A scoped enterprise palette; the rest of the application keeps its own theme. */
@Composable
internal fun enterpriseIntelligenceColors(): androidx.compose.material3.ColorScheme {
    val original = MaterialTheme.colorScheme
    val dark = original.surface.luminance() < 0.5f
    val black = dark && original.surface.luminance() < 0.005f
    val background = if (black) Color.Black else if (dark) Color(0xFF0F172A) else Color(0xFFF1F5F9)
    val panel = if (black) Color(0xFF111827) else if (dark) Color(0xFF1E293B) else Color.White
    val ink = if (dark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val secondary = if (dark) Color(0xFF94A3B8) else Color(0xFF475569)
    val blue = if (dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    return original.copy(
        primary = blue, onPrimary = if (dark) Color(0xFF0F172A) else Color.White,
        primaryContainer = if (dark) Color(0xFF243B53) else Color(0xFFDBEAFE),
        onPrimaryContainer = ink,
        background = background, onBackground = ink,
        surface = background, onSurface = ink, onSurfaceVariant = secondary,
        surfaceVariant = panel, surfaceContainer = panel, surfaceContainerLow = panel,
        surfaceContainerLowest = background, surfaceContainerHigh = panel,
        surfaceContainerHighest = panel,
        outline = if (dark) Color(0xFF64748B) else Color(0xFF64748B),
        outlineVariant = if (dark) Color(0xFF334155) else Color(0xFFCBD5E1),
        error = if (dark) Color(0xFFF87171) else Color(0xFFB91C1C),
    )
}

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
        packageState.failed -> R.string.failed
        packageState.checking -> R.string.testing
        processing -> R.string.studio_refine_processing
        modelReady && packageState.verifiedCurrent -> R.string.studio_refine_ready
        else -> modelStatus
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val statusTint = when (engineStatus) {
        R.string.failed -> colors.error
        R.string.studio_refine_ready -> if (dark) Color(0xFF34D399) else Color(0xFF047857)
        R.string.testing, R.string.studio_refine_processing -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val unknown = stringResource(R.string.song_info_unavailable)
    val workers = listOf(
        IntelligenceWorker.HOME to R.string.home,
        IntelligenceWorker.DISCOVERY to R.string.studio_refine_recommendations,
        IntelligenceWorker.SEARCH to R.string.search,
        IntelligenceWorker.AUTOPLAY to R.string.intelligence_autoplay_title,
        IntelligenceWorker.AUTOMIX to R.string.smart_mix_title,
        IntelligenceWorker.LYRICS to R.string.lyrics_sources,
    )
    val counts = workers.map { (worker, label) -> label to (decisions[worker] ?: 0L).coerceAtLeast(0L) }
    val maximum = counts.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L

    Column(Modifier.fillMaxWidth().padding(horizontal = GROUP_INSET, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        EnterprisePanel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(R.string.intelligence_title), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() })
                    Text("ENTERPRISE CONSOLE", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    Badge(stringResource(R.string.intelligence_beta))
                }
                IosSwitch(checked = enabled, onCheckedChange = AppSettings::setIntelligenceEnabled)
            }
            HorizontalDivider(color = colors.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(statusTint))
                Text(stringResource(engineStatus), color = statusTint, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Text(stringResource(R.string.studio_home_model_status) + " · " + stringResource(modelStatus),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.clickable(role = Role.Button, onClick = onModel).heightIn(min = 48.dp))
        }

        Text(stringResource(R.string.intelligence_knowledge), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        BoxWithConstraints {
            val columns = if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.25f) 1 else 2
            val metrics = listOf(
                Triple(R.string.intelligence_v2_remembered, tracks.size.toLong(), onProfile),
                Triple(R.string.studio_refine_analyzed, acoustic, onProfile),
                Triple(R.string.intelligence_v2_examples, examples?.toLong(), onProfile),
                Triple(R.string.studio_refine_mix_decisions, decisions[IntelligenceWorker.AUTOMIX] ?: 0L, onActivity),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, value, action) ->
                            EnterprisePanel(Modifier.weight(1f).clickable(role = Role.Button, onClick = action)) {
                                Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant)
                                if (value == null) Text(unknown, style = MaterialTheme.typography.bodyMedium)
                                else StudioAnimatedCount(value, reduceMotion, number)
                            }
                        }
                    }
                }
            }
        }

        EnterprisePanel {
            Text(stringResource(R.string.activity), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.studio_refine_process_scope), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            counts.forEach { (label, count) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(number.format(count), style = MaterialTheme.typography.titleSmall)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(colors.outlineVariant)) {
                    Box(Modifier.fillMaxWidth((count.toDouble() / maximum).toFloat().coerceIn(0f, 1f))
                        .height(6.dp).background(colors.primary))
                }
            }
            TextButton(onClick = onActivity) { Text(stringResource(R.string.more)) }
        }

        EnterprisePanel {
            Text(stringResource(R.string.intelligence_studio_engine_status),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            EnterpriseValue(stringResource(R.string.studio_refine_acoustic_duration),
                ranking.lastAnalysis?.let { stringResource(R.string.studio_refine_milliseconds, decimal.format(it.durationMs)) } ?: unknown)
            EnterpriseValue(stringResource(R.string.studio_refine_ai_ram), unknown)
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onResources, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.studio_resources)) }
                TextButton(onClick = onModel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.studio_model_technical)) }
            }
        }
    }
}

@Composable
internal fun EnterprisePanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant)
        .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
private fun EnterpriseValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.titleSmall)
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
