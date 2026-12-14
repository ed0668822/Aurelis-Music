// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import java.util.Date
import java.text.DateFormat
import java.io.File
import com.music.aurelis.playback.smart.AcousticRankingActivity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import android.text.format.Formatter
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
import androidx.compose.material3.TextButton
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
import com.music.aurelis.intelligence.model.IntelligenceModelAudit
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun bundledIntelligenceModelLabel(): String = stringResource(
    R.string.intelligence_model_bundled_candidate,
    2,
    Formatter.formatShortFileSize(LocalContext.current, Aui2RuntimeState.catalogState.value.summary?.verifiedBytes ?: Aui2ModelCatalog.TOTAL_APPROX_BYTES),
)

@Composable
internal fun IntelligenceModelCard(modelReady: Boolean, state: Int) {
    val palette = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()
    // The app bar already carries the brand name. Use this card for the state,
    // and reserve motion for real analysis rather than making an idle model look busy.
    SettingsGroup(topSpacing = 12.dp) {
        Column(
            Modifier.fillMaxWidth().background(
                Brush.linearGradient(
                    listOf(exec.heroStart, exec.heroEnd),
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
                        .background(Brush.linearGradient(listOf(exec.accent, exec.secondary))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White)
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
internal fun StudioAuditPanel(reduceMotion: Boolean, initiallyExpanded: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rankingReady by ApprovedRankingStore.verifiedInstallation.collectAsStateWithLifecycle()
    val catalogState by Aui2RuntimeState.catalogState.collectAsStateWithLifecycle()
    val processing by Aui2RuntimeState.isProcessing.collectAsStateWithLifecycle()
    val onnx by Aui2RuntimeState.onnxState.collectAsStateWithLifecycle()
    val ranking by AcousticRankingActivity.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val time = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, locale) }
    var auditing by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<Boolean?>(null) }
    val unknown = stringResource(R.string.song_info_unavailable)
    val summary = catalogState.summary
    val status = when {
        processing -> R.string.studio_refine_processing
        catalogState.checking -> R.string.testing
        catalogState.verifiedCurrent -> R.string.studio_refine_verified
        catalogState.failed -> R.string.failed
        else -> R.string.song_info_unavailable
    }
    val filesStatus = when {
        catalogState.verifiedCurrent -> R.string.studio_refine_verified
        catalogState.checking -> R.string.testing
        catalogState.failed -> R.string.failed
        else -> R.string.song_info_unavailable
    }
    val onnxStatus = when {
        onnx.checking -> R.string.testing
        onnx.initializationFailure != null -> R.string.failed
        onnx.version != null -> R.string.studio_refine_ready
        else -> R.string.song_info_unavailable
    }

    StudioEngineCard(
        title = stringResource(R.string.studio_refine_fusion),
        reduceMotion = reduceMotion,
        initiallyExpanded = initiallyExpanded,
        status = stringResource(status),
    ) {
        val verifiedBytes = summary?.verifiedBytes ?: Aui2ModelCatalog.TOTAL_APPROX_BYTES
        SettingsRow(
            title = stringResource(R.string.studio_aip_parameters),
            value = number.format(Aui2ModelCatalog.TOTAL_PARAMETERS),
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_package_size),
            value = Formatter.formatShortFileSize(context, verifiedBytes),
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_model_integrity),
            value = stringResource(filesStatus),
            subtitle = when {
                catalogState.verifiedCurrent && catalogState.pendingReverification ->
                    stringResource(R.string.aui2_verification_update_pending)
                catalogState.verifiedCurrent && summary != null ->
                    "${summary.verifiedCount}/${summary.totalCount} AUI 2.0 · ${stringResource(R.string.aui2_verification_verified_seal)}"
                summary != null -> "${summary.verifiedCount}/${summary.totalCount} AUI 2.0"
                else -> null
            },
        )
        catalogState.failure?.let { StudioAui2Failure(it) }
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_precision),
            value = "INT8 + FP32",
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_onnx_runtime),
            value = stringResource(onnxStatus),
            subtitle = onnx.version,
        )
        onnx.initializationFailure?.let { StudioAui2Failure(it) }
        RowDivider()
        val sessionStatus = when {
            processing || onnx.checking -> R.string.testing
            onnx.initializationFailure != null -> R.string.failed
            onnx.sessionReady -> R.string.studio_refine_ready
            catalogState.verifiedCurrent -> R.string.studio_refine_verified
            else -> R.string.song_info_unavailable
        }
        SettingsRow(
            title = stringResource(R.string.studio_aip_onnx_session),
            value = stringResource(sessionStatus),
            subtitle = onnx.deferred?.let { reason ->
                stringResource(when (reason) {
                    Aui2RuntimeState.Deferred.PACKAGE -> R.string.studio_aip_bundle_integrity
                    Aui2RuntimeState.Deferred.PLAYBACK -> R.string.playback
                    Aui2RuntimeState.Deferred.POWER -> R.string.studio_pause_battery
                    Aui2RuntimeState.Deferred.THERMAL -> R.string.studio_pause_thermal
                    Aui2RuntimeState.Deferred.WORKERS, Aui2RuntimeState.Deferred.BUSY -> R.string.studio_reserved_slots
                    Aui2RuntimeState.Deferred.TIMEOUT -> R.string.failed
                })
            },
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_last_inference),
            value = onnx.lastInferenceMs?.let { time.format(Date(it)) } ?: unknown,
        )
        onnx.inferenceFailure?.let { StudioAui2Failure(it) }
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_model_capabilities),
            subtitle = stringResource(R.string.studio_model_capabilities_note),
            subtitleMaxLines = Int.MAX_VALUE,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.aui2_reverify_action),
            enabled = !auditing && !catalogState.checking,
            value = when {
                auditing || catalogState.checking -> stringResource(R.string.testing)
                probeResult == true -> stringResource(R.string.studio_refine_verified)
                probeResult == false -> stringResource(R.string.failed)
                else -> null
            },
            onClick = {
                auditing = true
                probeResult = null
                scope.launch {
                    try {
                        val state = Aui2RuntimeState.reverifyWithVercel(context.applicationContext)
                        if (state.verifiedCurrent) {
                            // Keep verification green even if ONNX warmup probe is deferred by playback.
                            val probeOk = AurelisUnifiedIntelligence.runReadinessProbe(context.applicationContext)
                            probeResult = probeOk || Aui2RuntimeState.onnxState.value.deferred != null
                        } else {
                            probeResult = false
                        }
                    } finally {
                        auditing = false
                    }
                }
            },
        )
    }

    StudioEngineCard(
        title = stringResource(R.string.studio_refine_ranker),
        reduceMotion = reduceMotion,
        status = if (rankingReady) stringResource(R.string.studio_refine_verified) else unknown,
    ) {
        val installedBytes by produceState<Long?>(null, rankingReady, catalogState.rankerFile) {
            value = if (rankingReady) withContext(Dispatchers.IO) {
                ApprovedRankingStore.file(context).length().takeIf { it > 0L }
            } else null
        }
        SettingsRow(
            title = stringResource(R.string.studio_aip_parameters),
            value = number.format(ApprovedRankingStore.PARAMETERS),
        )
        RowDivider()
        SettingsRow(title = stringResource(R.string.studio_refine_precision), value = stringResource(R.string.studio_refine_fp32))
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_refine_package_size),
            value = installedBytes?.let { Formatter.formatShortFileSize(context, it) } ?: unknown,
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.intelligence_profile_updated),
            value = ranking.lastAnalysis?.let { time.format(Date(it.finishedAtMs)) } ?: unknown,
        )
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.studio_model_capabilities),
            subtitle = stringResource(R.string.studio_refine_acoustic_ranking),
        )
    }
}

@Composable
private fun StudioAui2Failure(failure: Aui2RuntimeState.Failure) {
    SettingsRow(title = failure.type, subtitle = failure.detail, subtitleMaxLines = Int.MAX_VALUE)
}

@Composable
internal fun StudioEngineCard(
    title: String,
    status: String,
    reduceMotion: Boolean,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    SettingsGroup(topSpacing = 10.dp) {
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = title,
            subtitle = status,
            value = stringResource(if (expanded) R.string.less else R.string.more),
            onClick = { expanded = !expanded },
        )
        if (reduceMotion) {
            if (expanded) {
                RowDivider()
                content()
            }
        } else {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(200)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
            ) {
                Column {
                    RowDivider()
                    content()
                }
            }
        }
    }
}

/** Presentation-only copy of the current device resource restrictions; never changes the budget. */
@Composable
internal fun StudioModelPerformance(visible: Boolean) {
    val context = LocalContext.current
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val mode by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reason by produceState<Int?>(null, enabled, mode, lifecycle, visible) {
        if (!visible) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = withContext(Dispatchers.IO) {
                    val activity = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? ActivityManager
                    val power = context.getSystemService(android.content.Context.POWER_SERVICE) as? PowerManager
                    val memory = ActivityManager.MemoryInfo()
                    activity?.getMemoryInfo(memory)
                    when {
                        !enabled -> R.string.intelligence_profile_training_paused
                        memory.lowMemory -> R.string.studio_pause_memory
                        power?.isPowerSaveMode == true -> R.string.studio_pause_battery
                        Build.VERSION.SDK_INT >= 29 &&
                            (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE -> R.string.studio_pause_thermal
                        mode == IntelligencePerformanceMode.REDUCED ||
                            (mode == IntelligencePerformanceMode.AUTO && activity?.isLowRamDevice != false) -> R.string.intelligence_profile_training_limited
                        else -> null
                    }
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

private data class StudioResourceSample(
    val slots: Int,
    val slotLimit: Int,
    val cpuCores: Double?,
    val pssBytes: Long?,
    val processThreads: Int?,
)

/** Shared compute reservations and separately labelled whole-process usage, sampled only while visible. */
@Composable
internal fun StudioResourcePanel(visible: Boolean, reduceMotion: Boolean = true) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val processing by Aui2RuntimeState.isProcessing.collectAsStateWithLifecycle()
    val duration by Aui2RuntimeState.latencyMs.collectAsStateWithLifecycle()
    val ranking by AcousticRankingActivity.state.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    val decimal = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    var inViewport by remember { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var window by rememberSaveable { mutableStateOf(0) }
    val samples by produceState<List<StudioResourceSample>>(emptyList(), lifecycle, visible, inViewport, paused) {
        if (paused) return@produceState
        if (!visible || !inViewport) { value = emptyList(); return@produceState }
        value = emptyList()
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
                    val measured = withContext(Dispatchers.IO) {
                        val pss = runCatching { Debug.getPss() }.getOrNull()?.takeIf { it > 0L }?.times(1024L)
                        val threads = runCatching {
                            File("/proc/self/status").useLines { lines ->
                                lines.firstOrNull { it.startsWith("Threads:") }
                                    ?.substringAfter(':')?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                            }
                        }.getOrNull()
                        StudioResourceSample(IntelligenceComputeBudget.reservedSlots(),
                            IntelligenceComputeBudget.workerLimit(), cpu, pss, threads)
                    }
                    value = (value + measured).takeLast(60)
                    kotlinx.coroutines.delay(3000)
                }
            } finally {
                // Keep the last sample available during a user-requested pause.
            }
        }
    }
    val sample = samples.lastOrNull()
    val displayedSamples = samples.takeLast(if (window == 0) 20 else 60)
    val unknown = stringResource(R.string.song_info_unavailable)
    val inMilliseconds: @Composable (Double?) -> String = { milliseconds ->
        milliseconds?.let { stringResource(R.string.studio_refine_milliseconds, decimal.format(it)) } ?: unknown
    }
    Column(Modifier.onGloballyPositioned { inViewport = it.boundsInWindow().height > 0f }) {
        EnterprisePanel(Modifier.fillMaxWidth().padding(horizontal = GROUP_INSET, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.studio_resources), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { paused = !paused }) { Text(stringResource(if (paused) R.string.play else R.string.pause)) }
            }
            SegmentedControl(options = listOf("1 min", "3 min"), selectedIndex = window, onSelect = { window = it }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.studio_resource_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = GROUP_INSET, vertical = 10.dp)) {
            val columns = if (maxWidth < 280.dp || LocalDensity.current.fontScale >= 1.3f) 1 else 2
            val metrics = listOf(
                stringResource(R.string.studio_process_cpu) to (sample?.cpuCores?.let { percent.format(it) } ?: unknown),
                stringResource(R.string.studio_process_ram) to (sample?.pssBytes?.let { Formatter.formatShortFileSize(context, it) } ?: unknown),
                stringResource(R.string.studio_reserved_slots) to (sample?.let {
                    val base = stringResource(R.string.studio_refine_slots, number.format(it.slots), number.format(it.slotLimit))
                    if (it.slots == 0) "$base · En espera" else base
                } ?: unknown),
                stringResource(R.string.studio_refine_fusion_duration) to inMilliseconds(duration),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.chunked(columns).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { (label, value) ->
                            EnterprisePanel(Modifier.weight(1f)) {
                                Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                EnterpriseAnimatedValue(value, reduceMotion, size = 24)
                            }
                        }
                    }
                }
            }
        }
        SettingsGroup(header = stringResource(R.string.intelligence_studio_engine_status)) {
            SettingsRow(title = stringResource(R.string.studio_refine_fusion),
                value = stringResource(if (processing) R.string.studio_refine_processing else R.string.studio_refine_ready))
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_refine_fusion_duration), value = inMilliseconds(duration))
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_refine_acoustic_duration), value = inMilliseconds(ranking.lastAnalysis?.durationMs))
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_refine_ranker_latency), value = unknown)
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_refine_ai_ram), value = unknown)
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_reserved_slots),
                value = sample?.let {
                    stringResource(R.string.studio_refine_slots, number.format(it.slots), number.format(it.slotLimit))
                } ?: unknown)
        }
        SettingsGroup(header = stringResource(R.string.studio_resources)) {
            val cpuValues = displayedSamples.map { it.cpuCores }
            val cpuScale = maxOf(1.0, cpuValues.filterNotNull().maxOrNull() ?: 0.0)
            SettingsRow(title = stringResource(R.string.studio_process_cpu),
                value = sample?.cpuCores?.let { percent.format(it) } ?: unknown)
            StudioResourceTrend(cpuValues, cpuScale, percent.format(cpuScale), stringResource(R.string.studio_process_cpu))
            RowDivider()
            val ramValues = displayedSamples.map { it.pssBytes?.toDouble() }
            val ramScale = maxOf(1.0, ramValues.filterNotNull().maxOrNull() ?: 0.0)
            SettingsRow(title = stringResource(R.string.studio_process_ram),
                value = sample?.pssBytes?.let { Formatter.formatShortFileSize(context, it) } ?: unknown)
            StudioResourceTrend(ramValues, ramScale, Formatter.formatShortFileSize(context, ramScale.toLong()), stringResource(R.string.studio_process_ram))
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_refine_process_threads),
                value = sample?.processThreads?.let { number.format(it) } ?: unknown)
            RowDivider()
            SettingsRow(title = stringResource(R.string.studio_resource_note), subtitleMaxLines = Int.MAX_VALUE)
        }
    }
}

@Composable
private fun StudioResourceTrend(values: List<Double?>, scale: Double, ceilingLabel: String, label: String) {
    if (values.count { it != null } < 2) return
    val colors = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(ceilingLabel, style = MaterialTheme.typography.labelSmall, color = exec.accent, fontWeight = FontWeight.SemiBold)
        }
        ExecutiveSmoothAreaChart(
            values = values,
            scaleMax = scale,
            lineColor = exec.accent,
            modifier = Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = label },
        )
    }
}
