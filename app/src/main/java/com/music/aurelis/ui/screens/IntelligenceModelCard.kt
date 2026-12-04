// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import android.app.ActivityManager
import android.os.Build
import android.os.PowerManager
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.intelligence.model.BundledIntelligenceModel
import com.music.aurelis.intelligence.model.IntelligenceModelAudit
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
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
    val blue = palette.primary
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
    var importing by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<Boolean?>(null) }
    val chooseRanker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                importing = true
                try {
                    imported = ApprovedRankingStore.install(context.applicationContext, uri)
                } finally {
                    importing = false
                }
            }
        }
    }
    var auditing by remember { mutableStateOf(false) }
    var audit by remember { mutableStateOf<IntelligenceModelAudit?>(null) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    SettingsGroup(header = stringResource(R.string.studio_model_technical), topSpacing = 12.dp) {
        SettingsRow(title = stringResource(R.string.studio_model_parameters),
            value = NumberFormat.getIntegerInstance().format(BundledIntelligenceModel.PARAMETERS))
        RowDivider()
        SettingsRow(title = stringResource(R.string.intelligence_dashboard_model_name),
            subtitle = bundledIntelligenceModelLabel())
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.choose_file),
            subtitle = "ONNX FP32 · v${ApprovedRankingStore.VERSION} · ${ApprovedRankingStore.PARAMETERS}",
            enabled = !importing,
            value = imported?.let { stringResource(if (it) R.string.done else R.string.failed) },
            onClick = { chooseRanker.launch(arrayOf("application/octet-stream", "application/onnx", "*/*")) },
        )
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_model_integrity),
            value = stringResource(when {
                auditing -> R.string.testing
                failed -> R.string.failed
                audit == null -> R.string.intelligence_no_data
                audit?.assetValid == true -> R.string.done
                else -> R.string.failed
            }))
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.test),
            subtitle = stringResource(R.string.intelligence_dashboard_diagnostics),
            enabled = !auditing,
            value = if (auditing) stringResource(R.string.testing) else null,
            onClick = {
                auditing = true
                failed = false
                audit = null
                scope.launch {
                    try {
                        audit = IntelligenceModelAudit.inspect(context.applicationContext)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        auditing = false
                    }
                }
            },
        )
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_model_technical),
            value = stringResource(if (expanded) R.string.less else R.string.more),
            onClick = { expanded = !expanded })
        if (expanded) {
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_model_metrics),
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
                value = result.runtimeVersion ?: stringResource(R.string.intelligence_no_data),
            )
            RowDivider()
            SettingsRow(title = stringResource(R.string.intelligence_dashboard_model_included),
                value = result.installedBytes?.let { Formatter.formatShortFileSize(context, it) }
                    ?: stringResource(R.string.intelligence_no_data))
        }
        }
    }
}

/** Presentation-only copy of the current device resource restrictions; never changes the budget. */
@Composable
internal fun StudioModelPerformance() {
    val context = LocalContext.current
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val mode by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reason by produceState<Int?>(null, enabled, mode, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val activity = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? ActivityManager
                val power = context.getSystemService(android.content.Context.POWER_SERVICE) as? PowerManager
                val memory = ActivityManager.MemoryInfo()
                activity?.getMemoryInfo(memory)
                value = when {
                    !enabled -> R.string.intelligence_profile_training_paused
                    memory.lowMemory -> R.string.studio_pause_memory
                    power?.isPowerSaveMode == true -> R.string.studio_pause_battery
                    Build.VERSION.SDK_INT >= 29 &&
                        (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE -> R.string.studio_pause_thermal
                    mode == IntelligencePerformanceMode.REDUCED ||
                        (mode == IntelligencePerformanceMode.AUTO && activity?.isLowRamDevice != false) -> R.string.intelligence_profile_training_limited
                    else -> null
                }
                kotlinx.coroutines.delay(2000)
            }
        }
    }
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(title = stringResource(R.string.intelligence_performance),
            subtitle = stringResource(reason ?: R.string.studio_model_conditions),
            subtitleMaxLines = Int.MAX_VALUE)
    }
}

private data class StudioResourceSample(val slots: Int, val cpuCores: Double?, val pssBytes: Long?)

/** Shared compute reservations and separately labelled whole-process usage, sampled only while visible. */
@Composable
internal fun StudioResourcePanel() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val samples by produceState<List<StudioResourceSample>>(emptyList(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previousWall = SystemClock.elapsedRealtime()
            var previousCpu = Process.getElapsedCpuTime()
            var first = true
            try {
                while (true) {
                    val nowWall = SystemClock.elapsedRealtime()
                    val nowCpu = Process.getElapsedCpuTime()
                    val elapsed = nowWall - previousWall
                    val cpu = if (!first && elapsed > 0 && nowCpu >= previousCpu)
                        (nowCpu - previousCpu).toDouble() / elapsed else null
                    first = false
                    previousWall = nowWall
                    previousCpu = nowCpu
                    val pss = withContext(Dispatchers.Default) {
                        Debug.getPss().takeIf { it > 0L }?.times(1024L)
                    }
                    value = (value + StudioResourceSample(IntelligenceComputeBudget.reservedSlots(), cpu, pss)).takeLast(20)
                    kotlinx.coroutines.delay(3000)
                }
            } finally {
                value = emptyList()
            }
        }
    }
    val sample = samples.lastOrNull()
    val unknown = stringResource(R.string.intelligence_no_data)
    SettingsGroup(header = stringResource(R.string.studio_resources), topSpacing = 12.dp) {
        SettingsRow(title = stringResource(R.string.studio_reserved_slots),
            value = sample?.let { "${it.slots} / ${IntelligenceComputeBudget.MAX_THREADS}" } ?: unknown)
        RowDivider()
        val cpuValues = samples.map { it.cpuCores }
        val cpuScale = maxOf(1.0, cpuValues.filterNotNull().maxOrNull() ?: 0.0)
        SettingsRow(title = stringResource(R.string.studio_process_cpu),
            value = sample?.cpuCores?.let { NumberFormat.getPercentInstance().format(it) } ?: unknown)
        StudioResourceTrend(cpuValues, cpuScale, NumberFormat.getPercentInstance().format(cpuScale), stringResource(R.string.studio_process_cpu))
        RowDivider()
        val ramValues = samples.map { it.pssBytes?.toDouble() }
        val ramScale = maxOf(1.0, ramValues.filterNotNull().maxOrNull() ?: 0.0)
        SettingsRow(title = stringResource(R.string.studio_process_ram),
            value = sample?.pssBytes?.let { Formatter.formatShortFileSize(context, it) } ?: unknown)
        StudioResourceTrend(ramValues, ramScale, Formatter.formatShortFileSize(context, ramScale.toLong()), stringResource(R.string.studio_process_ram))
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_resource_note), subtitleMaxLines = Int.MAX_VALUE)
    }
}

/** A bounded, in-memory history of actual foreground samples; missing points are not interpolated. */
@Composable
private fun StudioResourceTrend(values: List<Double?>, scale: Double, ceilingLabel: String, label: String) {
    if (values.count { it != null } < 2) return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(ceilingLabel, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(52.dp).semantics { contentDescription = label }) {
            drawLine(colors.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height))
            for (i in 1 until values.size) {
                val previous = values[i - 1] ?: continue
                val current = values[i] ?: continue
                val x1 = size.width * (i - 1) / (values.size - 1)
                val x2 = size.width * i / (values.size - 1)
                val y1 = size.height * (1f - (previous / scale).toFloat().coerceIn(0f, 1f))
                val y2 = size.height * (1f - (current / scale).toFloat().coerceIn(0f, 1f))
                drawLine(colors.primary, Offset(x1, y1), Offset(x2, y2),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}
