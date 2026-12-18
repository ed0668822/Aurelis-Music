// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.lyrics.LyricsSource
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.HealthEvent
import com.music.aurelis.intelligence.HealthInputs
import com.music.aurelis.intelligence.HealthKind
import com.music.aurelis.intelligence.HealthLevel
import com.music.aurelis.intelligence.HealthProviderStat
import com.music.aurelis.intelligence.HealthReport
import com.music.aurelis.intelligence.IntelligenceHealth
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.intelligence.model.ModelDownloadWorker
import com.music.aurelis.intelligence.unified.Aui2CatalogSummary
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2RemoteModelDownloader
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.unified.UnifiedExecutionPath
import com.music.aurelis.playback.AutoMixVisualFeed
import com.music.aurelis.playback.PlayerState
import com.music.aurelis.playback.StudioCompletedMix
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.playback.rememberPlayerState
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.streamintelligence.routing.ProviderRouteSnapshot
import com.music.aurelis.ui.LyricsProviderState
import com.music.aurelis.ui.components.Aui2TelemetryStatusCard
import com.music.aurelis.ui.components.IosSwitch
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.text.NumberFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Filter requested by a tap on the Overview health counters (0 all, 1 worked, 2 review, 3 failed). */
internal object ActivityFilterState {
    var pending by mutableIntStateOf(0)
}

private data class HealthColors(
    val ok: Color,
    val okContainer: Color,
    val onOkContainer: Color,
    val review: Color,
    val reviewContainer: Color,
    val onReviewContainer: Color,
    val fail: Color,
    val failContainer: Color,
    val onFailContainer: Color,
) {
    fun of(level: HealthLevel): Color = when (level) {
        HealthLevel.SUCCESS -> ok
        HealthLevel.REVIEW -> review
        HealthLevel.FAILURE -> fail
    }
}

@Composable
private fun healthColors(): HealthColors {
    val exec = rememberExecutivePalette()
    return HealthColors(
        ok = exec.ok,
        okContainer = exec.okContainer,
        onOkContainer = exec.onOkContainer,
        review = exec.review,
        reviewContainer = exec.reviewContainer,
        onReviewContainer = exec.onReviewContainer,
        fail = exec.fail,
        failContainer = exec.failContainer,
        onFailContainer = exec.onFailContainer,
    )
}

@Composable
private fun rememberHealthReport(enabled: Boolean, storageError: Boolean): HealthReport {
    val context = LocalContext.current
    LaunchedEffect(context.applicationContext) { AsiDiagnostics.initialize(context.applicationContext) }
    val installation by AndroidFusionCore.state.collectAsStateWithLifecycle()
    val runtime by AndroidFusionCore.onnxState.collectAsStateWithLifecycle()
    val diagnostics by IntelligenceMemory.diagnostics.collectAsStateWithLifecycle()
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val stream by AsiDiagnostics.state.collectAsStateWithLifecycle()
    val routes = remember { mutableStateOf(AurelisUnifiedIntelligence.providerRouteSnapshots()) }
    DisposableEffect(Unit) {
        val observer: (Map<String, ProviderRouteSnapshot>) -> Unit = { routes.value = it }
        AurelisUnifiedIntelligence.addProviderRouteObserver(observer)
        onDispose { AurelisUnifiedIntelligence.removeProviderRouteObserver(observer) }
    }
    return remember(enabled, storageError, installation, runtime, diagnostics, mixes, stream, routes.value) {
        if (!enabled) return@remember HealthReport(emptyList())
        val failed = installation.failed || runtime.initializationFailure != null || runtime.inferenceFailure != null
        val checking = installation.checking || runtime.checking
        IntelligenceHealth.build(
            HealthInputs(
                activity = diagnostics.activity,
                mixTimestamps = mixes.map { it.timestamp },
                storageError = storageError || diagnostics.storageError,
                modelFailed = failed,
                modelUnverified = !failed && !checking && !installation.verifiedCurrent,
                providers = routes.value.entries
                    .filter { (key, _) -> !key.startsWith("lyrics_") }
                    .map { (key, stats) ->
                        HealthProviderStat(formatProviderRouteName(key), stats.attempts, stats.successes, stats.latencyEwmaMs)
                    },
                bufferingEntries = if (stream.enabled) stream.bufferingEntries.toLong() else 0L,
                playbackErrors = if (stream.enabled) stream.playbackErrors.toLong() else 0L,
            ),
            System.currentTimeMillis(),
        )
    }
}

@Composable
private fun healthEventText(event: HealthEvent): Pair<String, String?> = when (event.kind) {
    HealthKind.RECOMMENDATION_HOME -> stringResource(R.string.ai_panel_ev_home, event.first.toInt()) to null
    HealthKind.RECOMMENDATION_AUTOPLAY -> stringResource(R.string.ai_panel_ev_autoplay, event.first.toInt()) to null
    HealthKind.MIX -> stringResource(R.string.ai_panel_ev_mix) to null
    HealthKind.MODEL_FAILED -> stringResource(R.string.ai_panel_ev_model_failed) to stringResource(R.string.ai_panel_ev_model_failed_hint)
    HealthKind.MODEL_UNVERIFIED -> stringResource(R.string.ai_panel_ev_model_unverified) to stringResource(R.string.ai_panel_ev_model_unverified_hint)
    HealthKind.STORAGE -> stringResource(R.string.ai_panel_ev_storage) to stringResource(R.string.ai_panel_ev_storage_hint)
    HealthKind.PROVIDER_SLOW -> stringResource(R.string.ai_panel_ev_slow, event.subject) to stringResource(R.string.ai_panel_ev_slow_hint, event.first.toInt())
    HealthKind.PROVIDER_FAILING -> stringResource(R.string.ai_panel_ev_failing, event.subject) to
        stringResource(R.string.ai_panel_ev_failing_hint, event.first.toInt(), event.second.toInt())
    HealthKind.BUFFERING -> stringResource(R.string.ai_panel_ev_buffering, event.first.toInt()) to stringResource(R.string.ai_panel_ev_buffering_hint)
    HealthKind.PLAYBACK_ERRORS -> stringResource(R.string.ai_panel_ev_errors, event.first.toInt()) to stringResource(R.string.ai_panel_ev_errors_hint)
}

@Composable
private fun HealthEventRow(event: HealthEvent, time: DateFormat, palette: HealthColors) {
    val colors = MaterialTheme.colorScheme
    val (title, hint) = healthEventText(event)
    val levelColor = palette.of(event.level)
    val badgeBg = when (event.level) {
        HealthLevel.SUCCESS -> palette.okContainer
        HealthLevel.REVIEW -> palette.reviewContainer
        HealthLevel.FAILURE -> palette.failContainer
    }
    val badgeText = when (event.level) {
        HealthLevel.SUCCESS -> null
        HealthLevel.REVIEW -> stringResource(R.string.ai_panel_health_review)
        HealthLevel.FAILURE -> stringResource(R.string.ai_panel_health_fail)
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(levelColor))
            Text(
                title,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badgeText != null) {
                Box(
                    Modifier.clip(CircleShape)
                        .background(badgeBg)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = levelColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            if (event.timestamp > 0L) {
                Text(
                    time.format(Date(event.timestamp)),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 15.dp),
            )
        }
    }
}

@Composable
private fun HealthTile(
    count: Int,
    label: String,
    color: Color,
    modifier: Modifier,
    reduceMotion: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (count > 0) color.copy(alpha = 0.35f) else exec.cardBorder
    Column(
        modifier
            .heightIn(min = 84.dp)
            .clip(shape)
            .background(exec.cardInner)
            .border(1.dp, borderColor, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        ExecutiveAnimatedCounter(
            value = count.toString(),
            color = if (count > 0) color else colors.onSurfaceVariant,
            reduceMotion = reduceMotion,
            fontSizeSp = 26,
        )
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun IntelligenceOverview(
    enabled: Boolean,
    storageError: Boolean,
    reduceMotion: Boolean,
    visible: Boolean,
    onOpenActivity: (Int) -> Unit,
) {
    val installation by AndroidFusionCore.state.collectAsStateWithLifecycle()
    val runtime by AndroidFusionCore.onnxState.collectAsStateWithLifecycle()
    val processing by AndroidFusionCore.isProcessing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val meteredConnection by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val downloadProgress by Aui2RemoteModelDownloader.progress.collectAsStateWithLifecycle()
    val catalogSummary = installation.summary
    LaunchedEffect(enabled, installation.summary, installation.checking, downloadProgress.stage) {
        if (enabled && installation.summary == null && !installation.checking) {
            withContext(Dispatchers.IO) {
                Aui2RuntimeState.refresh(context.applicationContext)
            }
        }
    }
    var mobilePromptHandled by remember(enabled) { mutableStateOf(false) }
    var showCellularDownloadPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(
        visible,
        enabled,
        meteredConnection,
        installation.verifiedCurrent,
        catalogSummary?.missingModelIds,
        mobilePromptHandled,
    ) {
        if (!enabled) mobilePromptHandled = false
        val needsModels = !installation.verifiedCurrent || (catalogSummary?.missingModelIds?.isNotEmpty() == true)
        showCellularDownloadPrompt =
            visible && enabled && meteredConnection == true && needsModels && !mobilePromptHandled
    }
    val learning by IntelligenceMemory.isLearning.collectAsStateWithLifecycle()
    val diagnostics by IntelligenceMemory.diagnostics.collectAsStateWithLifecycle()
    val report = rememberHealthReport(enabled, storageError)
    val palette = healthColors()
    val colors = MaterialTheme.colorScheme
    val time = rememberStudioTimeFormat()
    val masterLabel = stringResource(R.string.intelligence_personalization)
    val attention = enabled && (report.failures > 0 || report.reviews > 0)
    val statusColor = when {
        !enabled -> colors.outline
        report.failures > 0 -> palette.fail
        attention -> palette.review
        else -> palette.ok
    }
    val checking = installation.checking || runtime.checking
    val failed = installation.failed || runtime.initializationFailure != null || runtime.inferenceFailure != null
    val working = enabled && !storageError && (checking || processing || learning)
    val workLabel = when {
        !enabled -> R.string.studio_panel_paused
        storageError -> R.string.studio_panel_save_failed
        checking -> R.string.checking
        processing -> R.string.studio_refine_processing
        learning -> R.string.studio_v2_learning
        failed -> R.string.failed
        !installation.verifiedCurrent -> R.string.song_info_unavailable
        else -> R.string.studio_refine_ready
    }
    val latestTimestamp = remember(report, diagnostics) {
        maxOf(report.events.firstOrNull()?.timestamp ?: 0L, diagnostics.lastRun)
    }
    val unifiedSnapshot = remember(enabled, installation, runtime) {
        AurelisUnifiedIntelligence.snapshot()
    }
    val engine = when (unifiedSnapshot.activePath) {
        UnifiedExecutionPath.UNIFIED_NEURAL, UnifiedExecutionPath.APPROVED_FALLBACK -> R.string.ai_panel_engine_model
        UnifiedExecutionPath.ASI_WRAPPED, UnifiedExecutionPath.DETERMINISTIC_RULES -> R.string.ai_panel_engine_rules
        UnifiedExecutionPath.DEFERRED -> R.string.ai_panel_engine_waiting
    }
    val modelsBadge = catalogSummary?.let {
        stringResource(R.string.aui2_models_count_short, it.verifiedCount, it.totalCount)
    } ?: "4/4 ONNX"

    val exec = rememberExecutivePalette()

    // 1. Compact Hero Status + AUI 2.0 readiness strip.
    ExecutiveStagger(index = 0, reduceMotion = reduceMotion) {
        ExecutiveCard(accentBorder = enabled, heroGradient = true) {
            val corePulse = if (working && !reduceMotion) {
                rememberInfiniteTransition(label = "ai core pulse").animateFloat(
                    initialValue = 0.94f,
                    targetValue = 1.12f,
                    animationSpec = infiniteRepeatable(tween(1350, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "core scale",
                ).value
            } else 1f
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                val badgeBrush = if (enabled) {
                    Brush.linearGradient(listOf(exec.accent, exec.secondary))
                } else {
                    Brush.linearGradient(listOf(exec.cardInner, exec.cardInner))
                }
                Box(
                    Modifier.size(50.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(badgeBrush)
                        .border(1.dp, if (enabled) exec.secondary.copy(alpha = 0.45f) else exec.cardBorder, RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    IntelligenceProcessorGlyph(
                        tint = if (enabled) Color.White else colors.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                        coreScale = corePulse,
                    )
                }
                Column(
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val arm32Locked = Aui2RuntimeState.isArm32Locked
                    val aiActive = enabled && !arm32Locked
                    Text(
                        stringResource(
                            when {
                                arm32Locked -> R.string.ai_panel_arm32_only_64bit_title
                                !aiActive -> R.string.ai_panel_status_paused
                                attention -> R.string.ai_panel_status_attention
                                else -> R.string.ai_panel_status_active
                            },
                        ),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (arm32Locked) colors.onSurfaceVariant else colors.onSurface,
                    )
                    Text(
                        stringResource(
                            when {
                                arm32Locked -> R.string.ai_panel_arm32_only_64bit_body
                                !aiActive -> R.string.ai_panel_sub_paused
                                attention -> R.string.ai_panel_sub_attention
                                else -> R.string.ai_panel_sub_active
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                val arm32LockedSwitch = Aui2RuntimeState.isArm32Locked
                V3Switch(
                    checked = enabled && !arm32LockedSwitch,
                    enabled = !arm32LockedSwitch,
                    label = masterLabel,
                    reduceMotion = reduceMotion,
                    large = true,
                    onChange = AppSettings::setIntelligenceEnabled,
                )
            }
            V3Thinking(
                working = working,
                enabled = enabled,
                label = workLabel,
                dotColor = statusColor,
                timestamp = latestTimestamp.takeIf { it > 0L }?.let { time.format(Date(it)) },
                reduceMotion = reduceMotion,
            )
            // Compact AUI 2.0 pill strip
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(exec.cardInner)
                    .border(1.dp, exec.cardBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = if (enabled) exec.accent else colors.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "${stringResource(R.string.ai_exec_command_badge)} · ${formatExecutionPathLabel(unifiedSnapshot.activePath)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (enabled) exec.accentContainer else exec.trackBg)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = modelsBadge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) exec.onAccentContainer else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showCellularDownloadPrompt) {
        AlertDialog(
            onDismissRequest = {
                mobilePromptHandled = true
                showCellularDownloadPrompt = false
            },
            title = { Text(stringResource(R.string.ai_model_cellular_download_title)) },
            text = { Text(stringResource(R.string.ai_model_cellular_download_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        mobilePromptHandled = true
                        showCellularDownloadPrompt = false
                        ModelDownloadWorker.enqueue(
                            context.applicationContext,
                            allowMetered = true,
                        )
                    },
                ) {
                    Text(stringResource(R.string.ai_model_cellular_download_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        mobilePromptHandled = true
                        showCellularDownloadPrompt = false
                    },
                ) {
                    Text(stringResource(R.string.ai_model_cellular_download_wifi))
                }
            },
        )
    }

    // 2. Compact 2-column AutoMix & AutoPlay quick toggles.
    val overviewAutoplay by AppSettings.autoplay.collectAsStateWithLifecycle()
    val overviewSmartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    ExecutiveStagger(index = 1, reduceMotion = reduceMotion) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val tileShape = RoundedCornerShape(20.dp)
            Column(
                Modifier.weight(1f)
                    .clip(tileShape)
                    .background(exec.cardTop)
                    .border(1.dp, if (overviewSmartFade) exec.accent.copy(alpha = 0.35f) else exec.cardBorder, tileShape)
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(exec.accentContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = exec.accent, modifier = Modifier.size(18.dp))
                    }
                    V3Switch(
                        checked = overviewSmartFade,
                        enabled = true,
                        label = stringResource(R.string.smart_mix_title),
                        reduceMotion = reduceMotion,
                        onChange = AppSettings::setSmartFadeEnabled,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.smart_mix_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(
                            if (overviewSmartFade) R.string.automix_enabled_subtitle
                            else R.string.automix_disabled_subtitle,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(
                Modifier.weight(1f)
                    .clip(tileShape)
                    .background(exec.cardTop)
                    .border(1.dp, if (overviewAutoplay) exec.secondary.copy(alpha = 0.35f) else exec.cardBorder, tileShape)
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(exec.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlaylistPlay, contentDescription = null, tint = exec.secondary, modifier = Modifier.size(19.dp))
                    }
                    V3Switch(
                        checked = overviewAutoplay,
                        enabled = true,
                        label = "AutoPlay",
                        reduceMotion = reduceMotion,
                        onChange = AppSettings::setAutoplay,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "AutoPlay",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.studio_panel_upcoming),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    // 3. Executive Assistant Health & Reliability Score Ring + 3 semantic KPI tiles.
    ExecutiveStagger(index = 2, reduceMotion = reduceMotion) {
        V2Panel {
            val total = report.successes + report.reviews + report.failures
            val lowSampleCalibration = total in 1..4 && report.failures <= 1
            val reliabilityRatio = if (total > 0) report.successes.toFloat() / total.toFloat() else null
            val healthStatusRes = when {
                !enabled -> R.string.ai_exec_health_paused
                total == 0 || lowSampleCalibration -> R.string.ai_exec_health_idle
                report.failures > 0 || (reliabilityRatio != null && reliabilityRatio < 0.75f) -> R.string.ai_exec_health_attention
                reliabilityRatio != null && reliabilityRatio >= 0.92f -> R.string.ai_exec_health_optimal
                else -> R.string.ai_exec_health_good
            }
            val pillColors = when {
                !enabled || total == 0 || lowSampleCalibration -> Triple(colors.outline, exec.cardInner, colors.onSurfaceVariant)
                report.failures > 0 -> Triple(exec.fail, exec.failContainer, exec.onFailContainer)
                report.reviews > 0 -> Triple(exec.review, exec.reviewContainer, exec.onReviewContainer)
                else -> Triple(exec.ok, exec.okContainer, exec.onOkContainer)
            }
            V2Heading(
                value = stringResource(R.string.ai_panel_health_title),
                icon = Icons.Rounded.TaskAlt,
                iconTint = exec.accent,
                trailing = {
                    ExecutiveStatusPill(
                        label = stringResource(healthStatusRes),
                        dotColor = pillColors.first,
                        containerColor = pillColors.second,
                        contentColor = pillColors.third,
                        pulse = working && enabled,
                        reduceMotion = reduceMotion,
                    )
                },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(exec.cardInner)
                    .border(1.dp, exec.cardBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ExecutiveScoreRingChart(
                    ratio = if (enabled) reliabilityRatio else 0f,
                    centerValue = if (!enabled || reliabilityRatio == null) "—" else "${(reliabilityRatio * 100f).roundToInt()}%",
                    centerLabel = stringResource(R.string.ai_exec_health_score_label),
                    ringColor = if (lowSampleCalibration) exec.accent else if (report.failures > 0) exec.fail else if (report.reviews > 0) exec.review else exec.ok,
                    secondaryColor = exec.secondary,
                    reduceMotion = reduceMotion,
                    size = 94.dp,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(
                            when {
                                !enabled -> R.string.ai_panel_sub_paused
                                attention -> R.string.ai_panel_sub_attention
                                total == 0 -> R.string.ai_panel_empty_activity
                                else -> R.string.studio_v2_your_music_profile_stays_on_this_device
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                    )
                    Box(
                        Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(exec.trackBg),
                    ) {
                        if (total > 0) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (report.successes > 0) {
                                    Box(Modifier.fillMaxHeight().weight(report.successes.toFloat()).background(palette.ok))
                                }
                                if (report.reviews > 0) {
                                    Box(Modifier.fillMaxHeight().weight(report.reviews.toFloat()).background(palette.review))
                                }
                                if (report.failures > 0) {
                                    Box(Modifier.fillMaxHeight().weight(report.failures.toFloat()).background(palette.fail))
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HealthTile(report.successes, stringResource(R.string.ai_panel_health_ok), palette.ok, Modifier.weight(1f), reduceMotion) { onOpenActivity(1) }
                HealthTile(report.reviews, stringResource(R.string.ai_panel_health_review), palette.review, Modifier.weight(1f), reduceMotion) { onOpenActivity(2) }
                HealthTile(report.failures, stringResource(R.string.ai_panel_health_fail), palette.fail, Modifier.weight(1f), reduceMotion) { onOpenActivity(3) }
            }
        }
    }

    // 4. Read-only 2-column "Where it helps" board (ON/OFF status badges, no accidental taps).
    val homeEnabled by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val libraryEnabled by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val autoplayEnabled by AppSettings.autoplay.collectAsStateWithLifecycle()
    val autoplayTaste by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val areas = listOf(
        stringResource(R.string.home) to homeEnabled,
        stringResource(R.string.explore) to true,
        stringResource(R.string.search) to true,
        stringResource(R.string.library) to libraryEnabled,
        "AutoPlay" to (autoplayEnabled && autoplayTaste),
        "AutoMix" to smartFade,
        stringResource(R.string.settings_lyrics) to syncedLyrics,
        "Audio / EQ" to true,
    )
    val onLabel = stringResource(R.string.ai_exec_active_mode_on)
    val offLabel = stringResource(R.string.ai_exec_active_mode_off)
    ExecutiveStagger(index = 3, reduceMotion = reduceMotion) {
        V2Panel {
            V2Heading(stringResource(R.string.ai_panel_where_title), Icons.Rounded.AutoAwesome, iconTint = exec.accent)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                areas.chunked(2).forEach { pair ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { (areaTitle, on) ->
                            val isActive = enabled && on
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(exec.cardInner)
                                    .border(
                                        1.dp,
                                        if (isActive) exec.accent.copy(alpha = 0.28f) else exec.cardBorder,
                                        RoundedCornerShape(14.dp),
                                    )
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = areaTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isActive) colors.onSurface else colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                                )
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (isActive) exec.okContainer else exec.trackBg)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (isActive) onLabel else offLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = if (isActive) exec.ok else colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    // 5. Animated "How it works" pipeline + real technical execution summary.
    ExecutiveStagger(index = 4, reduceMotion = reduceMotion) {
        V2Panel {
            V2Heading(stringResource(R.string.ai_panel_how_title), Icons.Rounded.Tune, iconTint = exec.accent)
            ExecutiveHowItWorksFlow(
                labels = listOf(
                    stringResource(R.string.ai_panel_step_listen),
                    stringResource(R.string.ai_panel_step_learn),
                    stringResource(R.string.ai_panel_step_decide),
                    stringResource(R.string.ai_panel_step_recommend),
                ),
                enabled = enabled,
                learning = learning,
                processing = processing,
                reduceMotion = reduceMotion,
            )
            Text(
                stringResource(if (enabled) engine else R.string.studio_panel_paused),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            // Real technical execution summary block
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(exec.cardInner)
                    .border(1.dp, exec.cardBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatExecutionPathLabel(unifiedSnapshot.activePath),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) exec.accent else colors.onSurfaceVariant,
                    )
                    Text(
                        text = modelsBadge,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = exec.ok,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.ai_exec_local_processing),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun formatExecutionPathLabel(path: UnifiedExecutionPath): String = when (path) {
    UnifiedExecutionPath.UNIFIED_NEURAL -> "Unified Neural · ONNX"
    UnifiedExecutionPath.APPROVED_FALLBACK -> "Approved ONNX"
    UnifiedExecutionPath.ASI_WRAPPED -> "Stream Intelligence"
    UnifiedExecutionPath.DETERMINISTIC_RULES -> "Local Rules"
    UnifiedExecutionPath.DEFERRED -> "Standby"
}

private fun formatProviderRouteName(routeKey: String): String = when {
    routeKey == "innertubex" -> "InnerTubeX"
    routeKey == "newpipe" -> "NewPipe"
    routeKey.startsWith("source_") -> routeKey.removePrefix("source_").replace('_', ' ').replaceFirstChar { it.uppercase() }
    routeKey.startsWith("lyrics_") -> routeKey.removePrefix("lyrics_").replace('_', ' ').replaceFirstChar { it.uppercase() }
    else -> routeKey
}

@Composable
internal fun IntelligenceActivityPanel(
    onUpcoming: () -> Unit,
    onMixes: () -> Unit,
    lyricsProviderStates: StateFlow<Map<LyricsSource, LyricsProviderState>>?,
    lyricsSource: StateFlow<LyricsSource?>?,
    reduceMotion: Boolean,
    enabled: Boolean = true,
    storageError: Boolean = false,
) {
    val report = rememberHealthReport(enabled, storageError)
    val palette = healthColors()
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val numberFmt = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val exec = rememberExecutivePalette()

    // 1. Executive Animated Weekly Activity Chart with Category Filters, Average Benchmark & Per-Day Breakdown.
    var chartMetric by rememberSaveable { mutableIntStateOf(0) } // 0: All, 1: Home, 2: AutoPlay, 3: AutoMix
    var chartReplayKey by remember { mutableIntStateOf(0) }
    val weeklyBreakdown = remember(report) {
        val all = IntArray(7)
        val home = IntArray(7)
        val autoplay = IntArray(7)
        val mix = IntArray(7)
        val cal = Calendar.getInstance()
        val weekAgo = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
        report.events.forEach { event ->
            if (event.timestamp >= weekAgo) {
                cal.timeInMillis = event.timestamp
                val mondayBased = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                all[mondayBased] += 1
                when (event.kind) {
                    HealthKind.RECOMMENDATION_HOME -> home[mondayBased] += 1
                    HealthKind.RECOMMENDATION_AUTOPLAY -> autoplay[mondayBased] += 1
                    HealthKind.MIX -> mix[mondayBased] += 1
                    else -> Unit
                }
            }
        }
        listOf(all.toList(), home.toList(), autoplay.toList(), mix.toList())
    }
    val weeklyCounts = weeklyBreakdown[chartMetric.coerceIn(0, 3)]
    val dayShortLabels = remember(locale) {
        val short = DateFormatSymbols(locale).shortWeekdays
        listOf(
            short[Calendar.MONDAY],
            short[Calendar.TUESDAY],
            short[Calendar.WEDNESDAY],
            short[Calendar.THURSDAY],
            short[Calendar.FRIDAY],
            short[Calendar.SATURDAY],
            short[Calendar.SUNDAY],
        ).map { it.take(3).replaceFirstChar { c -> c.uppercase(locale) } }
    }
    val dayFullLabels = remember(locale) {
        val full = DateFormatSymbols(locale).weekdays
        listOf(
            full[Calendar.MONDAY],
            full[Calendar.TUESDAY],
            full[Calendar.WEDNESDAY],
            full[Calendar.THURSDAY],
            full[Calendar.FRIDAY],
            full[Calendar.SATURDAY],
            full[Calendar.SUNDAY],
        ).map { it.replaceFirstChar { c -> c.uppercase(locale) } }
    }
    val todayIndex = remember { (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7 }
    var selectedDay by rememberSaveable { mutableIntStateOf(todayIndex) }
    val weeklyTotal = remember(weeklyCounts) { weeklyCounts.sum() }
    val metricAccent = when (chartMetric) {
        1 -> exec.accent
        2 -> exec.secondary
        3 -> exec.ok
        else -> exec.accent
    }
    val metricSecondary = when (chartMetric) {
        1 -> exec.secondary
        2 -> exec.accent
        3 -> exec.secondary
        else -> exec.secondary
    }

    Aui2TelemetryStatusCard(reduceMotion = reduceMotion)

    ExecutiveStagger(index = 0, reduceMotion = reduceMotion) {
        V2Panel {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.studio_v2_recent_activity),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Text(
                        stringResource(R.string.ai_exec_weekly_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.clip(CircleShape)
                            .background(exec.accentContainer)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        MonoStat(
                            value = stringResource(R.string.ai_exec_weekly_actions, numberFmt.format(weeklyTotal)),
                            color = exec.onAccentContainer,
                        )
                    }
                    Box(
                        Modifier.size(30.dp)
                            .clip(CircleShape)
                            .background(exec.cardInner)
                            .border(1.dp, exec.cardBorder, CircleShape)
                            .clickable(role = Role.Button) { chartReplayKey += 1 },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = metricSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            V3Segments(
                options = listOf(
                    stringResource(R.string.ai_panel_filter_all),
                    stringResource(R.string.home),
                    "AutoPlay",
                    "AutoMix",
                ),
                selected = chartMetric,
            ) { nextMetric ->
                chartMetric = nextMetric
                chartReplayKey += 1
            }

            V2Inner {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            dayFullLabels.getOrElse(selectedDay) { "" },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        val avgText = numberFmt.format((weeklyTotal / 7f).roundToInt())
                        Text(
                            stringResource(R.string.ai_exec_daily_average, avgText),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Box(
                        Modifier.clip(CircleShape)
                            .background(exec.secondaryContainer)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        MonoStat(
                            value = stringResource(R.string.ai_exec_weekly_actions, numberFmt.format(weeklyCounts.getOrElse(selectedDay) { 0 })),
                            color = exec.onSecondaryContainer,
                        )
                    }
                }
                ExecutiveWeeklyInsightChart(
                    counts = weeklyCounts,
                    selectedIndex = selectedDay,
                    reduceMotion = reduceMotion,
                    accentColor = metricAccent,
                    secondaryColor = metricSecondary,
                    replayKey = chartReplayKey,
                    onSelectIndex = { selectedDay = it },
                    modifier = Modifier.fillMaxWidth().height(148.dp).padding(vertical = 4.dp),
                )
                // Proportional breakdown bar for the selected day
                val dayHome = weeklyBreakdown[1].getOrElse(selectedDay) { 0 }
                val dayAutoplay = weeklyBreakdown[2].getOrElse(selectedDay) { 0 }
                val dayMix = weeklyBreakdown[3].getOrElse(selectedDay) { 0 }
                val daySum = dayHome + dayAutoplay + dayMix
                if (daySum > 0) {
                    Box(
                        Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(exec.trackBg),
                    ) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (dayHome > 0) Box(Modifier.fillMaxHeight().weight(dayHome.toFloat()).background(exec.accent))
                            if (dayAutoplay > 0) Box(Modifier.fillMaxHeight().weight(dayAutoplay.toFloat()).background(exec.secondary))
                            if (dayMix > 0) Box(Modifier.fillMaxHeight().weight(dayMix.toFloat()).background(exec.ok))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val breakdownItems = listOf(
                        Triple(stringResource(R.string.home), dayHome, exec.accent),
                        Triple("AutoPlay", dayAutoplay, exec.secondary),
                        Triple("AutoMix", dayMix, exec.ok),
                    )
                    breakdownItems.forEach { (label, countVal, tint) ->
                        Column(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(exec.cardTop)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                numberFmt.format(countVal),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = tint,
                            )
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    dayShortLabels.forEachIndexed { idx, shortName ->
                        val isSelected = idx == selectedDay
                        Box(
                            Modifier.weight(1f)
                                .heightIn(min = 30.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) exec.accentContainer else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (isSelected) metricAccent.copy(alpha = 0.45f) else Color.Transparent,
                                    CircleShape,
                                )
                                .selectable(selected = isSelected, role = Role.Tab, onClick = { selectedDay = idx }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                shortName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) exec.onAccentContainer else colors.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }

    // 2. Filterable Event Timeline (All / Worked / Review / Failed).
    var filter by rememberSaveable { mutableIntStateOf(ActivityFilterState.pending) }
    LaunchedEffect(Unit) { ActivityFilterState.pending = 0 }
    val levels = listOf<HealthLevel?>(null, HealthLevel.SUCCESS, HealthLevel.REVIEW, HealthLevel.FAILURE)
    ExecutiveStagger(index = 1, reduceMotion = reduceMotion) {
        V2Panel {
            V3Segments(
                options = listOf(
                    stringResource(R.string.ai_panel_filter_all),
                    stringResource(R.string.ai_panel_health_ok),
                    stringResource(R.string.ai_panel_health_review),
                    stringResource(R.string.ai_panel_health_fail),
                ),
                selected = filter,
            ) { filter = it }
            val shown = report.only(levels[filter.coerceIn(0, 3)]).take(30)
            if (shown.isEmpty()) {
                V3Empty(Icons.Rounded.AccessTime, stringResource(R.string.ai_panel_empty_activity))
            } else {
                val time = rememberStudioTimeFormat()
                Column {
                    shown.forEachIndexed { index, event ->
                        if (index > 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                        HealthEventRow(event, time, palette)
                    }
                }
            }
        }
    }

    // 3. Compact Device Resource Monitor (CPU & RAM).
    ExecutiveStagger(index = 2, reduceMotion = reduceMotion) {
        V2Resources(visible = true, reduceMotion = reduceMotion)
    }

    // 4. Stream Intelligence technical disclosure.
    val context = LocalContext.current
    LaunchedEffect(context.applicationContext) { AsiDiagnostics.initialize(context.applicationContext) }
    val stream by AsiDiagnostics.state.collectAsStateWithLifecycle()
    val routeStats = remember { mutableStateOf(AurelisUnifiedIntelligence.providerRouteSnapshots()) }
    DisposableEffect(Unit) {
        val observer: (Map<String, ProviderRouteSnapshot>) -> Unit = { routeStats.value = it }
        AurelisUnifiedIntelligence.addProviderRouteObserver(observer)
        onDispose { AurelisUnifiedIntelligence.removeProviderRouteObserver(observer) }
    }
    ExecutiveStagger(index = 3, reduceMotion = reduceMotion) {
        V2Disclosure(stringResource(R.string.ai_panel_tech_title), "Stream Intelligence", reduceMotion) {
            if (stream.enabled) {
                V2Caption(stringResource(R.string.asi_audio_events, numberFmt.format(stream.audioAdvances)))
                V2Caption(stringResource(R.string.asi_buffer_events, numberFmt.format(stream.bufferingEntries)))
            }
            val musicKeys = (listOf("innertubex", "newpipe") + routeStats.value.keys.filter { it.startsWith("source_") })
                .distinct()
                .sortedByDescending { AurelisUnifiedIntelligence.scoreProviderRoute(it).value }
            val decimalFmt = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 0 } }
            musicKeys.forEachIndexed { idx, providerId ->
                if (idx > 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                val stats = routeStats.value[providerId]
                val label = formatProviderRouteName(providerId)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                        V2Caption(
                            if (stats == null) stringResource(R.string.asi_route_no_samples)
                            else stringResource(
                                R.string.asi_route_success_rate,
                                numberFmt.format(stats.successes),
                                numberFmt.format(stats.attempts),
                            ),
                        )
                    }
                    Text(
                        stats?.latencyEwmaMs?.takeIf { stats.attempts > 0 }?.let {
                            stringResource(R.string.studio_refine_milliseconds, decimalFmt.format(it))
                        } ?: "—",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = exec.accent,
                    )
                }
            }
        }
    }
}

private data class ControlPanelStudioQueueEntry(val index: Int, val song: Song)

@Composable
private fun rememberControlPanelStudioUpcoming(player: PlayerState): List<ControlPanelStudioQueueEntry> {
    return remember(player.queue, player.song) {
        val currentIdx = player.song?.let { current ->
            player.queue.indexOfFirst { it.videoId == current.videoId }
        } ?: -1
        val start = if (currentIdx >= 0) currentIdx + 1 else 0
        player.queue.drop(start).mapIndexed { offset, song -> ControlPanelStudioQueueEntry(start + offset, song) }
    }
}

@Composable
internal fun IntelligenceUpcomingPanel(reduceMotion: Boolean) {
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val songs = rememberControlPanelStudioUpcoming(player)
    V2Panel {
        if (songs.isEmpty()) {
            V3Empty(Icons.Rounded.PlaylistPlay, stringResource(R.string.studio_panel_no_upcoming))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                songs.forEachIndexed { idx, entry ->
                    key(entry.index, entry.song.videoId) {
                        V2SongRow(
                            song = entry.song,
                            highlighted = idx == 0,
                            onClick = controller?.let { c ->
                                {
                                    if (entry.index in 0 until c.mediaItemCount) {
                                        c.seekToDefaultPosition(entry.index)
                                        c.prepare()
                                        c.play()
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun IntelligenceMixesPanel(reduceMotion: Boolean) {
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    V2Panel {
        if (mixes.isEmpty()) {
            V3Empty(Icons.Rounded.Shuffle, stringResource(R.string.studio_panel_no_mixes))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                mixes.forEach { mix ->
                    key(mix.timestamp, mix.outgoingTitle, mix.incomingTitle) {
                        StudioMixRow(mix, reduceMotion)
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioMixRow(mix: StudioCompletedMix, reduceMotion: Boolean) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val time = rememberStudioTimeFormat()
    val colors = MaterialTheme.colorScheme
    V2Inner {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.studio_panel_mix_pair, mix.outgoingTitle, mix.incomingTitle),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                V2Caption(time.format(Date(mix.timestamp)))
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(if (expanded) R.string.less else R.string.more),
                tint = colors.primary,
            )
        }
        V2Expand(expanded, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                V2Caption(stringResource(R.string.studio_v2_transition_completed))
                val duration = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
                Text(
                    "${duration.format(mix.durationSeconds)} s",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurface,
                )
            }
        }
    }
}

@Composable
internal fun IntelligenceTastesPanel(
    snapshot: IntelligenceSnapshot,
    reduceMotion: Boolean,
    onReplay: () -> Unit,
    accountName: String? = null,
    accountPhoto: String? = null,
) {
    val localName by LocalProfile.displayName.collectAsStateWithLifecycle()
    val localPhoto by LocalProfile.photoUri.collectAsStateWithLifecycle()
    val cachedAccountName by LocalProfile.cachedAccountName.collectAsStateWithLifecycle()
    val cachedAccountPhoto by LocalProfile.cachedAccountPhotoUri.collectAsStateWithLifecycle()
    val summary by produceState<ReplaySummary?>(null, snapshot.revision) {
        value = try {
            withContext(Dispatchers.IO) {
                ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = true)
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }
    val tasteSummary by produceState<IntelligenceTasteSummary?>(null, snapshot.revision) {
        value = withContext(Dispatchers.Default) {
            IntelligenceTasteSummary.from(snapshot.tracks.values, snapshot.model())
        }
    }
    val tracks = snapshot.tracks.values
    val learnedArtistCount = remember(snapshot) { tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().size }
    val colors = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()
    val locale = LocalConfiguration.current.locales[0]
    val numberFmt = remember(locale) { NumberFormat.getIntegerInstance(locale) }

    val resolvedAccountName = accountName?.takeIf { it.isNotBlank() }
        ?: cachedAccountName.takeIf { it.isNotBlank() && accountName != null }
    val isSignedInProfile = !resolvedAccountName.isNullOrBlank()
    val name = resolvedAccountName ?: localName
    val resolvedPhoto = if (isSignedInProfile) (accountPhoto ?: cachedAccountPhoto) else localPhoto

    // 1. Expanded Executive Profile Identity Card (no edit button — managed in Accounts).
    ExecutiveStagger(index = 0, reduceMotion = reduceMotion) {
        ExecutiveCard(accentBorder = isSignedInProfile, heroGradient = true) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier.size(64.dp)
                        .clip(CircleShape)
                        .border(
                            2.dp,
                            if (isSignedInProfile) Brush.linearGradient(listOf(exec.accent, exec.secondary))
                            else Brush.linearGradient(listOf(exec.cardBorder, exec.cardBorder)),
                            CircleShape,
                        )
                        .padding(3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!resolvedPhoto.isNullOrBlank() || isSignedInProfile) {
                        V2Art(resolvedPhoto, name.ifBlank { "?" }, 58, round = true)
                    } else {
                        Box(
                            Modifier.fillMaxSize().clip(CircleShape).background(exec.accentContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Headphones,
                                contentDescription = null,
                                tint = exec.accent,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            name.ifBlank { stringResource(R.string.studio_v2_user) },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isSignedInProfile) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = exec.secondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        stringResource(
                            if (isSignedInProfile) R.string.studio_v2_your_personalized_music_profile
                            else R.string.studio_v2_your_music_profile_stays_on_this_device,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.clip(CircleShape)
                                .background(if (isSignedInProfile) exec.secondaryContainer else exec.cardInner)
                                .border(
                                    1.dp,
                                    if (isSignedInProfile) exec.secondary.copy(alpha = 0.32f) else exec.cardBorder,
                                    CircleShape,
                                )
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text(
                                stringResource(if (isSignedInProfile) R.string.signed_in else R.string.studio_panel_tastes),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isSignedInProfile) exec.onSecondaryContainer else colors.onSurfaceVariant,
                            )
                        }
                        Box(
                            Modifier.clip(CircleShape)
                                .background(exec.cardInner)
                                .border(1.dp, exec.cardBorder, CircleShape)
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text(
                                stringResource(R.string.ai_exec_profile_managed_in_accounts),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.55f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2Metric(
                    label = stringResource(R.string.songs),
                    value = numberFmt.format(summary?.distinctSongs ?: tracks.size),
                    modifier = Modifier.weight(1f),
                    reduceMotion = reduceMotion,
                    accentColor = exec.accent,
                )
                V2Metric(
                    label = stringResource(R.string.artists),
                    value = numberFmt.format(summary?.distinctArtists ?: learnedArtistCount),
                    modifier = Modifier.weight(1f),
                    reduceMotion = reduceMotion,
                    accentColor = exec.secondary,
                )
                V2Metric(
                    label = stringResource(R.string.studio_v2_preferences),
                    value = numberFmt.format(tasteSummary?.preferred?.size ?: 0),
                    modifier = Modifier.weight(1f),
                    reduceMotion = reduceMotion,
                    accentColor = exec.ok,
                )
            }
        }
    }

    // 2. Genre Donut + Affinity Bars.
    ExecutiveStagger(index = 1, reduceMotion = reduceMotion) {
        V2Panel {
            V2Heading(stringResource(R.string.studio_v2_your_music_genres), Icons.Rounded.Equalizer, iconTint = exec.accent)
            val genres = summary?.genres.orEmpty()
            val fallbackTagWeights = remember(snapshot) {
                val counts = linkedMapOf<String, Float>()
                snapshot.tracks.values.forEach { track ->
                    val weight = track.plays.coerceAtLeast(1).toFloat()
                    track.acoustic?.tagLabels.orEmpty()
                        .map { it.trim() }
                        .filter { it.length >= 2 }
                        .forEach { tag ->
                            val label = tag.replaceFirstChar { c -> c.uppercase() }
                            counts[label] = (counts[label] ?: 0f) + weight
                        }
                }
                counts.entries.sortedByDescending { it.value }.take(5)
            }
            val topGenres: List<Pair<String, Float>> = when {
                genres.isNotEmpty() -> {
                    val total = genres.sumOf { it.ms }.coerceAtLeast(1)
                    genres.take(5).map { it.title to (it.ms.toFloat() / total) }
                }
                fallbackTagWeights.isNotEmpty() -> {
                    val total = fallbackTagWeights.sumOf { it.value.toDouble() }.toFloat().coerceAtLeast(1f)
                    fallbackTagWeights.map { it.key to (it.value / total) }
                }
                else -> emptyList()
            }
            if (topGenres.isEmpty()) {
                V3Empty(Icons.Rounded.Headphones, stringResource(R.string.genres_pending))
            } else {
                V2Inner {
                    ExecutiveGenreDonutChart(
                        items = topGenres,
                        centerTitle = topGenres.firstOrNull()?.first?.take(10).orEmpty(),
                        centerSubtitle = stringResource(R.string.ai_exec_genre_distribution),
                        reduceMotion = reduceMotion,
                    )
                }
                ExecutiveAffinityBars(items = topGenres, reduceMotion = reduceMotion)
            }
        }
    }

    // 3. Taste Signal Balance + 7-Day Learning Pace Sparkline.
    val likedCount = remember(snapshot) { tracks.count { it.rating == 1 } }
    val playedCount = remember(snapshot) { tracks.count { it.plays > 0 } }
    val skippedCount = remember(snapshot) { tracks.count { it.skips > 0 } }
    val learningPaceCounts = remember(snapshot) {
        val bins = IntArray(7)
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        tracks.forEach { track ->
            if (track.last > 0L) {
                val daysAgo = ((now - track.last) / dayMs).toInt()
                if (daysAgo in 0..6) {
                    bins[6 - daysAgo] += 1
                }
            }
        }
        bins.toList()
    }
    if (tracks.isNotEmpty()) {
        ExecutiveStagger(index = 2, reduceMotion = reduceMotion) {
            V2Panel {
                V2Heading(
                    value = stringResource(R.string.ai_exec_taste_balance),
                    icon = Icons.Rounded.TrendingUp,
                    iconTint = exec.violet,
                    trailing = {
                        MonoStat(
                            value = stringResource(R.string.ai_exec_taste_total_tracks, numberFmt.format(tracks.size)),
                            color = exec.accent,
                        )
                    },
                )
                ExecutiveTasteBalanceBar(
                    likedCount = likedCount,
                    playedCount = playedCount,
                    skippedCount = skippedCount,
                    likedLabel = stringResource(R.string.ai_exec_taste_liked),
                    playedLabel = stringResource(R.string.ai_exec_taste_played),
                    skippedLabel = stringResource(R.string.ai_exec_taste_skipped),
                    reduceMotion = reduceMotion,
                )
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.ai_exec_learning_pace),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    MonoStat(
                        value = numberFmt.format(learningPaceCounts.sum()),
                        color = exec.secondary,
                    )
                }
                ExecutiveLearningPaceSparkline(
                    dailyCounts = learningPaceCounts,
                    reduceMotion = reduceMotion,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                )
            }
        }
    }

    // 4. Acoustic Signature & Top Artist Affinities.
    val acousticTracks = tasteSummary?.acousticTracks ?: 0
    val meanBpm = tasteSummary?.meanBpm
    val topArtistAffinities = remember(summary, snapshot) {
        val replayArtists = summary?.artists.orEmpty()
        if (replayArtists.isNotEmpty()) {
            val topPlays = replayArtists.maxOf { it.plays }.coerceAtLeast(1).toFloat()
            replayArtists.sortedByDescending { it.plays }.take(4).map { it.title to (it.plays / topPlays) }
        } else {
            val grouped = tracks.filter { it.artist.isNotBlank() }
                .groupBy { it.artist }
                .mapValues { (_, list) -> list.sumOf { it.plays.coerceAtLeast(1) } }
                .entries.sortedByDescending { it.value }.take(4)
            val maxVal = grouped.firstOrNull()?.value?.coerceAtLeast(1)?.toFloat() ?: 1f
            grouped.map { it.key to (it.value / maxVal) }
        }
    }
    if (tracks.isNotEmpty() || topArtistAffinities.isNotEmpty()) {
        ExecutiveStagger(index = 3, reduceMotion = reduceMotion) {
            V2Panel {
                V2Heading(stringResource(R.string.ai_exec_acoustic_signature), Icons.Rounded.GraphicEq, iconTint = exec.secondary)
                val coverageRatio = if (tracks.isNotEmpty()) acousticTracks.toFloat() / tracks.size else 0f
                val positiveRatio = if (likedCount + skippedCount > 0) {
                    likedCount.toFloat() / (likedCount + skippedCount)
                } else if (tracks.isNotEmpty()) 0.5f else 0f
                val bpmRatio = meanBpm?.let { ((it - 50f) / 140f).coerceIn(0.15f, 1f) } ?: 0f
                ExecutiveAcousticSignatureChart(
                    metrics = listOf(
                        Triple(
                            "BPM",
                            meanBpm?.let { "$it BPM" } ?: "—",
                            bpmRatio,
                        ),
                        Triple(
                            stringResource(R.string.intelligence_v2_coverage),
                            "${(coverageRatio * 100f).roundToInt()}%",
                            coverageRatio,
                        ),
                        Triple(
                            stringResource(R.string.ai_exec_taste_liked),
                            "${(positiveRatio * 100f).roundToInt()}%",
                            positiveRatio,
                        ),
                    ),
                    reduceMotion = reduceMotion,
                )
                if (topArtistAffinities.isNotEmpty()) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    Text(
                        stringResource(R.string.ai_exec_top_affinities),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    ExecutiveAffinityBars(items = topArtistAffinities, reduceMotion = reduceMotion)
                }
            }
        }
    }

    // 5. StudioMemoryExplorer & Replay entry.
    ExecutiveStagger(index = 4, reduceMotion = reduceMotion) {
        V2Panel {
            StudioMemoryExplorer(snapshot)
        }
    }
    ExecutiveStagger(index = 5, reduceMotion = reduceMotion) {
        V2Panel {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(exec.accentContainer, exec.cardInner)))
                    .border(1.dp, exec.accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button, onClick = onReplay)
                    .padding(13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(exec.accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AccessTime, contentDescription = null, tint = exec.accent, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Aurelis Replay",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    V2Caption(stringResource(R.string.replay_subtitle))
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = exec.accent)
            }
        }
    }
}

@Composable
internal fun IntelligenceControlPanel(
    enabled: Boolean,
    autoplayEnabled: Boolean,
    mixingEnabled: Boolean,
    clearing: Boolean,
    canClear: Boolean,
    reduceMotion: Boolean,
    onClear: () -> Unit,
) {
    val arm32Locked = Aui2RuntimeState.isArm32Locked
    val aiEnabled = enabled && !arm32Locked
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val autoplayTaste by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()

    if (arm32Locked) {
        ExecutiveCard(accentBorder = false) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.ai_panel_arm32_only_64bit_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Text(
                    stringResource(R.string.ai_panel_arm32_only_64bit_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    } else if (!enabled) {
        ExecutiveCard(accentBorder = false) {
            Text(
                stringResource(R.string.ai_panel_paused_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }

    // 1. AUI 2.0 Brain & Model Download status card aligned to Settings palette.
    Aui2TelemetryStatusCard(reduceMotion = reduceMotion)

    // 2. Where it personalizes (greyed out & locked on 32-bit APKs).
    StitchSectionLabel(stringResource(R.string.ai_panel_group_where))
    StitchGroupedCard {
        StitchGroupedSwitchRow(
            icon = Icons.Rounded.Home,
            title = stringResource(R.string.studio_panel_home),
            checked = home && !arm32Locked,
            enabled = aiEnabled,
            onCheckedChange = AppSettings::setIntelligenceHome,
        )
        StitchGroupedDivider()
        StitchGroupedSwitchRow(
            icon = Icons.Rounded.LibraryMusic,
            title = stringResource(R.string.studio_panel_library),
            checked = library && !arm32Locked,
            enabled = aiEnabled,
            onCheckedChange = AppSettings::setIntelligenceLibrary,
        )
        StitchGroupedDivider()
        StitchGroupedSwitchRow(
            icon = Icons.Rounded.Language,
            title = stringResource(R.string.studio_panel_online),
            subtitle = stringResource(R.string.studio_panel_online_note),
            checked = online && !arm32Locked,
            enabled = aiEnabled,
            onCheckedChange = AppSettings::setIntelligenceOnlineDiscovery,
        )
    }

    // 3. Playback controls: general AutoPlay and AutoMix remain active on 32-bit without AI.
    StitchSectionLabel(stringResource(R.string.studio_panel_playback))
    StitchGroupedCard {
        StitchGroupedSwitchRow(
            icon = Icons.Rounded.PlaylistPlay,
            title = stringResource(R.string.ai_panel_general_autoplay_title),
            subtitle = stringResource(R.string.ai_panel_general_autoplay_subtitle),
            checked = autoplayEnabled,
            enabled = true,
            onCheckedChange = AppSettings::setAutoplay,
        )
        StitchGroupedDivider()
        StitchGroupedSwitchRow(
            icon = Icons.Rounded.FavoriteBorder,
            title = stringResource(R.string.studio_panel_queue_tastes),
            subtitle = stringResource(R.string.studio_panel_queue_note),
            checked = autoplayTaste && !arm32Locked,
            enabled = aiEnabled && autoplayEnabled,
            onCheckedChange = AppSettings::setIntelligenceAutoplay,
        )
        StitchGroupedDivider()
        StitchGroupedSwitchRow(
            icon = Icons.Rounded.Shuffle,
            title = stringResource(R.string.studio_panel_mix),
            checked = mixingEnabled,
            enabled = true,
            onCheckedChange = AppSettings::setSmartFadeEnabled,
        )
    }

    // 4. Clear learned tastes.
    Spacer(Modifier.height(8.dp))
    val clearShape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(clearShape)
            .background(exec.cardTop)
            .border(1.dp, if (canClear) exec.fail.copy(alpha = 0.35f) else exec.cardBorder, clearShape)
            .clickable(enabled = canClear && !clearing, role = Role.Button, onClick = onClear)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(exec.failContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.DeleteSweep,
                contentDescription = null,
                tint = if (canClear) exec.fail else colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = stringResource(R.string.studio_panel_clear),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (canClear) exec.fail else colors.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = if (canClear) exec.fail.copy(alpha = 0.8f) else colors.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun rememberStudioTimeFormat(): DateFormat {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { android.text.format.DateFormat.getTimeFormat(context) }
}

@Composable
private fun V2Panel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ExecutiveCard(modifier = modifier, content = content)
}

@Composable
private fun V2Inner(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val exec = rememberExecutivePalette()
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(exec.cardInner)
            .border(1.dp, exec.cardBorder, shape)
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        content = content,
    )
}

@Composable
private fun V2Heading(
    value: String,
    icon: ImageVector,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun V2Caption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun MonoStat(value: String, color: Color) {
    Text(
        text = value,
        style = MaterialTheme.typography.labelMedium.copy(
            fontFamily = FontFamily.Monospace,
            fontFeatureSettings = "tnum",
        ),
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
    )
}

@Composable
private fun V2Metric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(exec.cardInner)
            .border(1.dp, exec.cardBorder, shape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ExecutiveAnimatedCounter(
            value = value,
            color = accentColor,
            reduceMotion = reduceMotion,
            fontSizeSp = 20,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun V2Art(
    url: String?,
    fallbackText: String,
    sizeDp: Int,
    round: Boolean = false,
) {
    val exec = rememberExecutivePalette()
    val shape = if (round) CircleShape else RoundedCornerShape(10.dp)
    Box(
        Modifier.size(sizeDp.dp).clip(shape).background(exec.accentContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = fallbackText.trim().take(1).uppercase().ifBlank { "♪" },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = exec.accent,
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun V2SongRow(
    song: Song,
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (highlighted) exec.accentContainer else exec.cardInner)
            .border(1.dp, if (highlighted) exec.accent.copy(alpha = 0.35f) else exec.cardBorder, shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        V2Art(song.thumbnailUrl, song.title, 40)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                song.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (song.artist.isNotBlank()) {
                Text(
                    song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun V2Expand(
    visible: Boolean,
    reduceMotion: Boolean,
    content: @Composable () -> Unit,
) {
    if (reduceMotion) {
        if (visible) content()
    } else {
        AnimatedVisibility(
            visible = visible,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
        ) {
            content()
        }
    }
}

@Composable
private fun V2Disclosure(
    title: String,
    subtitle: String,
    reduceMotion: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()
    V2Panel {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable(role = Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(exec.accentContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = exec.accent, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(if (expanded) R.string.less else R.string.more),
                tint = exec.accent,
            )
        }
        V2Expand(expanded, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

private data class ResourceModuleRow(
    val id: String,
    val name: String,
    val shareCpuPct: Double,
    val memBytes: Long,
    val dotColor: Color,
)

@Composable
private fun V2Resources(
    visible: Boolean,
    reduceMotion: Boolean,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val cores = remember { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }
    var currentRamBytes by remember { mutableStateOf(0L) }
    var nativePssBytes by remember { mutableStateOf(0L) }
    var dalvikPssBytes by remember { mutableStateOf(0L) }
    var otherPssBytes by remember { mutableStateOf(0L) }
    var currentCpuPct by remember { mutableStateOf<Double?>(null) }

    LaunchedEffect(visible, lifecycle) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastCpu = Process.getElapsedCpuTime()
            var lastWall = SystemClock.elapsedRealtime()
            while (true) {
                val memInfo = Debug.MemoryInfo()
                Debug.getMemoryInfo(memInfo)
                val pssBytes = memInfo.totalPss.toLong() * 1024L
                val nativeBytes = memInfo.nativePss.toLong().coerceAtLeast(0L) * 1024L
                val dalvikBytes = memInfo.dalvikPss.toLong().coerceAtLeast(0L) * 1024L
                val otherBytes = (pssBytes - nativeBytes - dalvikBytes).coerceAtLeast(0L)
                val nowCpu = Process.getElapsedCpuTime()
                val nowWall = SystemClock.elapsedRealtime()
                val dWall = (nowWall - lastWall).coerceAtLeast(1L)
                val dCpu = (nowCpu - lastCpu).coerceAtLeast(0L)
                val cpuPct = ((dCpu.toDouble() / (dWall.toDouble() * cores)) * 100.0).coerceIn(0.0, 100.0)
                lastCpu = nowCpu
                lastWall = nowWall

                currentRamBytes = pssBytes
                nativePssBytes = nativeBytes
                dalvikPssBytes = dalvikBytes
                otherPssBytes = otherBytes
                currentCpuPct = cpuPct
                delay(2_000L)
            }
        }
    }

    val cpuVal = currentCpuPct ?: 0.0
    val ramMb = currentRamBytes / (1024.0 * 1024.0)
    val ramProgress = (ramMb / 2048.0).toFloat().coerceIn(0.03f, 1.0f)
    val cpuProgress = (cpuVal / 100.0).toFloat().coerceIn(0.03f, 1.0f)
    val totalSafe = currentRamBytes.coerceAtLeast(1L).toDouble()

    val moduleRows = remember(nativePssBytes, dalvikPssBytes, otherPssBytes, cpuVal, exec) {
        listOf(
            ResourceModuleRow(
                id = "AUI",
                name = "AUI 2.0 · Native",
                shareCpuPct = cpuVal * (nativePssBytes / totalSafe),
                memBytes = nativePssBytes,
                dotColor = exec.accent,
            ),
            ResourceModuleRow(
                id = "APP",
                name = "Runtime · Dalvik",
                shareCpuPct = cpuVal * (dalvikPssBytes / totalSafe),
                memBytes = dalvikPssBytes,
                dotColor = exec.ok,
            ),
            ResourceModuleRow(
                id = "SYS",
                name = "Audio & Graphics",
                shareCpuPct = cpuVal * (otherPssBytes / totalSafe),
                memBytes = otherPssBytes,
                dotColor = exec.secondary,
            ),
        ).sortedByDescending { it.memBytes }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Section Eyebrow matching Linux resource monitor reference
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.ai_panel_res_section).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurfaceVariant,
            )
        }

        V2Panel {
            // Card Header: Blue rounded icon box + Title/Subtitle + LIVE pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(exec.accent.copy(alpha = 0.14f))
                            .border(1.dp, exec.accent.copy(alpha = 0.32f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = exec.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.ai_panel_monitor_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.ai_panel_res_active_modules, moduleRows.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                ExecutiveStatusPill(
                    label = stringResource(R.string.ai_panel_res_live),
                    dotColor = exec.ok,
                    containerColor = exec.okContainer,
                    contentColor = exec.ok,
                    pulse = !reduceMotion,
                    reduceMotion = reduceMotion,
                )
            }

            // Two side-by-side metric cards: RAM (blue) & CPU Usage (green)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // RAM Card
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(exec.cardInner)
                        .border(1.dp, exec.cardBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = exec.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "RAM",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(exec.accent.copy(alpha = 0.18f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "RAM",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = exec.accent,
                            )
                        }
                    }
                    Text(
                        text = if (currentRamBytes > 0L) Formatter.formatShortFileSize(context, currentRamBytes) else "—",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(colors.onSurface.copy(alpha = 0.10f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ramProgress)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(exec.accent),
                        )
                    }
                    Text(
                        text = stringResource(R.string.ai_panel_res_ram_limit, (ramProgress * 100).roundToInt()),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // CPU Card
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(exec.cardInner)
                        .border(1.dp, exec.cardBorder, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = exec.ok,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.ai_panel_res_cpu_usage),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(exec.ok.copy(alpha = 0.18f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "${cores}C",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = exec.ok,
                            )
                        }
                    }
                    Text(
                        text = currentCpuPct?.let { String.format(java.util.Locale.ROOT, "%.1f%%", it) } ?: "—",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = exec.ok,
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(colors.onSurface.copy(alpha = 0.10f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(cpuProgress)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(exec.ok),
                        )
                    }
                    Text(
                        text = stringResource(R.string.ai_panel_res_active_cores, cores),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Compact Subsystem Table (modeled after PID | PROCESS | CPU | MEM ↓)
            HorizontalDivider(thickness = 0.5.dp, color = exec.cardBorder)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "ID",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.width(38.dp),
                    )
                    Text(
                        text = stringResource(R.string.ai_panel_res_col_module).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "CPU",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(46.dp),
                    )
                    Text(
                        text = "${stringResource(R.string.ai_panel_res_col_mem).uppercase()} ↓",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = exec.accent,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(68.dp),
                    )
                }
                moduleRows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.id,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.width(38.dp),
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(row.dotColor),
                            )
                            Text(
                                text = row.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = String.format(java.util.Locale.ROOT, "%.1f%%", row.shareCpuPct),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(46.dp),
                        )
                        Text(
                            text = if (row.memBytes > 0L) Formatter.formatShortFileSize(context, row.memBytes) else "—",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurface,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(68.dp),
                        )
                    }
                }
            }

            V2Caption(stringResource(R.string.ai_panel_monitor_note))
        }
    }
}

@Composable
private fun V3Switch(
    checked: Boolean,
    enabled: Boolean,
    label: String,
    reduceMotion: Boolean,
    large: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    Box(
        Modifier.semantics { contentDescription = label },
    ) {
        IosSwitch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun V3Thinking(
    working: Boolean,
    enabled: Boolean,
    @StringRes label: Int,
    dotColor: Color,
    timestamp: String?,
    reduceMotion: Boolean,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val dotAlpha = if (working && !reduceMotion) {
        rememberInfiniteTransition(label = "v3 thinking dot").animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "dot alpha",
        ).value
    } else 1f
    val animatedDot by animateColorAsState(
        targetValue = if (enabled) dotColor else colors.onSurfaceVariant,
        label = "v3 thinking color",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(exec.cardInner)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(animatedDot.copy(alpha = dotAlpha)))
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (timestamp != null) {
            Text(
                text = timestamp,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun V3Segments(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(exec.cardInner)
            .border(1.dp, exec.cardBorder, RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val isSelected = idx == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) exec.accentContainer else Color.Transparent)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(idx) })
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) exec.onAccentContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun V3Empty(icon: ImageVector, message: String) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(exec.cardInner)
            .border(1.dp, exec.cardBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(exec.accentContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = exec.accent, modifier = Modifier.size(20.dp))
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StitchSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun StitchGroupedCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    val exec = rememberExecutivePalette()
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(shape)
            .background(exec.cardTop)
            .border(1.dp, exec.cardBorder, shape),
        content = content,
    )
}

@Composable
private fun StitchGroupedDivider() {
    val exec = rememberExecutivePalette()
    HorizontalDivider(
        modifier = Modifier.padding(start = 58.dp, end = 14.dp),
        thickness = 0.5.dp,
        color = exec.cardBorder,
    )
}

@Composable
private fun StitchGroupedSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val exec = rememberExecutivePalette()
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            // Keep the row exposed as one labelled, checkable accessibility control.
            // This lets TalkBack and instrumented tests read its Switch role and state.
            .semantics(mergeDescendants = true) { contentDescription = title }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (checked && enabled) exec.accentContainer else exec.cardInner),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (checked && enabled) exec.accent else colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        IosSwitch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}
