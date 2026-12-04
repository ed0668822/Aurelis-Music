// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.util.Date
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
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
    val diagnostics by IntelligenceMemory.diagnostics.collectAsStateWithLifecycle()
    val duration by AndroidFusionCore.latencyMs.collectAsStateWithLifecycle()
    var selectedPeriod by rememberSaveable { mutableStateOf(0) }
    var selectedBucket by rememberSaveable { mutableStateOf(-1) }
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
    val intervals = listOf(24L * 60 * 60 * 1000, 7L * 24 * 60 * 60 * 1000, 30L * 24 * 60 * 60 * 1000)
    val periodLabels = listOf(
        "24 h",
        stringResource(R.string.rewind_days, number.format(7)),
        stringResource(R.string.rewind_days, number.format(30)),
    )
    val now = remember(diagnostics.activity, selectedPeriod) { System.currentTimeMillis() }
    val interval = intervals[selectedPeriod]
    val windowStart = now - interval
    val events = diagnostics.activity.filter { it.timestamp in windowStart..now }
    val bucketCount = 7
    val buckets = List(bucketCount) { i ->
        events.count { event ->
            ((event.timestamp - windowStart) * bucketCount / interval).toInt().coerceIn(0, bucketCount - 1) == i
        }
    }
    val highest = buckets.maxOrNull()?.coerceAtLeast(1) ?: 1
    val axis = remember(locale, selectedPeriod) {
        if (selectedPeriod == 0) java.text.SimpleDateFormat("HH:mm", locale)
        else java.text.SimpleDateFormat("d MMM", locale)
    }
    val metrics = listOf(
        EnterpriseMetric(R.string.activity, number.format(decisions.filterKeys { it in setOf(IntelligenceWorker.HOME, IntelligenceWorker.DISCOVERY, IntelligenceWorker.SEARCH, IntelligenceWorker.AUTOPLAY, IntelligenceWorker.AUTOMIX, IntelligenceWorker.LYRICS) }.values.sum()), Icons.Rounded.BarChart, onActivity),
        EnterpriseMetric(R.string.intelligence_v2_remembered, number.format(tracks.size), Icons.Rounded.Memory, onProfile),
        EnterpriseMetric(R.string.studio_refine_analyzed, acoustic?.let { number.format(it) } ?: unknown, Icons.Rounded.LibraryMusic, onProfile),
        EnterpriseMetric(R.string.studio_refine_fusion_duration,
            duration?.let { stringResource(R.string.studio_refine_milliseconds, decimal.format(it)) } ?: unknown,
            Icons.Rounded.GraphicEq, onResources),
    )

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(colors.primaryContainer),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = colors.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.intelligence_title), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                Text("ENTERPRISE CONSOLE", fontSize = 11.sp, letterSpacing = 1.sp, color = colors.onSurfaceVariant)
            }
            IosSwitch(checked = enabled, onCheckedChange = AppSettings::setIntelligenceEnabled)
        }
        HorizontalDivider(color = colors.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.status).uppercase(locale), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            Text(stringResource(engineStatus), fontSize = 25.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusTint))
                val label = stringResource(R.string.studio_home_model_status)
                Text(label + " · " + stringResource(modelStatus),
                    color = statusTint, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onModel)
                        .semantics { contentDescription = label })
            }
        }
        BoxWithConstraints {
            val columns = if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.3f) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { metric ->
                            EnterprisePanel(Modifier.weight(1f).heightIn(min = 108.dp)
                                .clickable(role = Role.Button, onClick = metric.action)) {
                                Icon(metric.icon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(19.dp))
                                Text(stringResource(metric.label), style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant)
                                EnterpriseAnimatedValue(metric.value, reduceMotion)
                            }
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.studio_refine_process_scope), style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant)
        EnterprisePanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.studio_home_recent_evaluations), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            SegmentedControl(options = periodLabels, selectedIndex = selectedPeriod, onSelect = { selectedPeriod = it; selectedBucket = -1 },
                modifier = Modifier.fillMaxWidth())
            Text(number.format(events.size) + " / " + number.format(diagnostics.activity.size),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (events.isEmpty()) {
                Text(stringResource(R.string.studio_home_no_evaluations), color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            } else {
                Box(Modifier.fillMaxWidth().height(138.dp)) {
                    Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                        for (i in 0..4) {
                            val y = size.height * i / 4f
                            drawLine(colors.outlineVariant, androidx.compose.ui.geometry.Offset(0f, y),
                                androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 1.dp.toPx())
                        }
                    }
                    Row(Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.Bottom) {
                        buckets.forEachIndexed { index, count ->
                            val height by animateFloatAsState(92f * count / highest,
                                animationSpec = if (reduceMotion) snap() else tween(220), label = "activity bar")
                            Column(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { selectedBucket = index }, verticalArrangement = Arrangement.Bottom,
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(number.format(count), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                Box(Modifier.fillMaxWidth(.72f).height(height.dp)
                                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                    .background(if (index == selectedBucket || (selectedBucket < 0 && index == bucketCount - 1)) colors.primary else colors.primary.copy(alpha = .45f)))
                                Text(axis.format(Date(windowStart + interval * index / bucketCount)),
                                    fontSize = 9.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1,
                                    modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
            if (selectedBucket in buckets.indices) {
                Text(axis.format(Date(windowStart + interval * selectedBucket / bucketCount)) + " · " + number.format(buckets[selectedBucket]),
                    style = MaterialTheme.typography.titleSmall, color = colors.primary)
            }
            TextButton(onClick = onActivity) { Text(stringResource(R.string.more)) }
        }
        EnterprisePanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.intelligence_studio_engine_status),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            EnterpriseValue(stringResource(R.string.studio_home_model_status), stringResource(modelStatus), onModel)
            EnterpriseValue(stringResource(R.string.intelligence_v2_examples), examples?.let { number.format(it) } ?: unknown)
            EnterpriseValue(stringResource(R.string.studio_refine_acoustic_duration),
                ranking.lastAnalysis?.let { stringResource(R.string.studio_refine_milliseconds, decimal.format(it.durationMs)) } ?: unknown)
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onResources, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.studio_resources)) }
                TextButton(onClick = onModel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.studio_model_technical)) }
            }
        }
    }

}

private data class EnterpriseMetric(val label: Int, val value: String, val icon: ImageVector, val action: () -> Unit)

@Composable
internal fun EnterprisePanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant)
        .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
internal fun EnterpriseAnimatedValue(value: String, reduceMotion: Boolean, size: Int = 26) {
    if (reduceMotion) Text(value, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
    else AnimatedContent(targetState = value, transitionSpec = {
        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
    }, label = "enterprise metric") { current ->
        Text(current, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EnterpriseValue(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier
        .heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label } else Modifier),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.titleSmall)
        if (onClick != null) Icon(Icons.Rounded.ChevronRight, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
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
