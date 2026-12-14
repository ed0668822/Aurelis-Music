// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.components

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.unified.Aui2BrainExecutionState
import com.music.aurelis.intelligence.unified.Aui2BrainRuntimeTelemetry
import com.music.aurelis.intelligence.unified.Aui2DownloadErrorKind
import com.music.aurelis.intelligence.unified.Aui2DownloadStage
import com.music.aurelis.intelligence.unified.Aui2RemoteModelDownloader
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.intelligence.unified.Aui2TelemetryCollector
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Native Settings-aligned AUI 2.0 status and model download card for Intelligence settings.
 * Surfaces autonomous brain readiness (5/5 ONNX including SmolLM2-135M), persistent Vercel
 * verification status, live download progress, actionable error banners, and manual re-verify.
 */
@Composable
internal fun Aui2TelemetryStatusCard(
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
) {
    if (Aui2RuntimeState.isArm32Locked) {
        val colors = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = colors.surfaceContainer,
            border = BorderStroke(width = 1.dp, color = colors.outlineVariant),
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 5.dp)
                .alpha(0.55f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceContainerHighest,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.aui2_brain_card_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = colors.surfaceContainerHighest,
                    ) {
                        Text(
                            text = stringResource(R.string.ai_panel_arm32_only_64bit_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.ai_panel_arm32_only_64bit_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val schedulerState by AurelisUnifiedIntelligence.scheduler.state.collectAsStateWithLifecycle()
    val intelligenceEnabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val threadBudget by IntelligenceComputeBudget.snapshot.collectAsStateWithLifecycle()
    val brainStatus by Aui2BrainRuntimeTelemetry.status.collectAsStateWithLifecycle()
    val downloadProgress by Aui2RemoteModelDownloader.progress.collectAsStateWithLifecycle()
    val catalogState by Aui2RuntimeState.catalogState.collectAsStateWithLifecycle()
    var reverifying by remember { mutableStateOf(false) }
    val telemetry = Aui2TelemetryCollector.captureFrom(
        scheduler = schedulerState,
        router = AurelisUnifiedIntelligence.routerMetrics(),
        adaptiveEqPreset = AurelisUnifiedIntelligence.adaptiveEqPreset,
    )
    LaunchedEffect(intelligenceEnabled, catalogState.summary, catalogState.checking) {
        if (intelligenceEnabled && catalogState.summary == null && !catalogState.checking) {
            withContext(Dispatchers.IO) {
                Aui2RuntimeState.refresh(context.applicationContext)
            }
        }
    }
    val catalogSummary = catalogState.summary

    val isDownloading = downloadProgress.stage == Aui2DownloadStage.DOWNLOADING
    val isCheckingOrVerifying =
        downloadProgress.stage == Aui2DownloadStage.CHECKING_MANIFEST ||
            downloadProgress.stage == Aui2DownloadStage.VERIFYING ||
            catalogState.checking ||
            reverifying
    val isActiveTransfer = isDownloading || isCheckingOrVerifying
    val isDownloadError =
        downloadProgress.stage == Aui2DownloadStage.FAILED ||
            downloadProgress.stage == Aui2DownloadStage.UNCONFIGURED
    val isIntegrityError = catalogState.failed && catalogState.failure != null
    val isError = isDownloadError || isIntegrityError
    val missingModels = intelligenceEnabled &&
        !catalogState.verifiedCurrent &&
        !isIntegrityError &&
        (catalogSummary == null || catalogSummary.missingModelIds.isNotEmpty())
    val allReady = catalogState.verifiedCurrent && !isActiveTransfer && !isError

    val colors = MaterialTheme.colorScheme
    val animatedFraction by animateFloatAsState(
        targetValue = downloadProgress.fraction,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 220),
        label = "aui2_download_fraction",
    )

    val badgeContainer = when {
        isError -> colors.errorContainer
        isActiveTransfer -> colors.primaryContainer
        allReady -> colors.primaryContainer
        else -> colors.surfaceContainerHighest
    }
    val badgeContent = when {
        isError -> colors.onErrorContainer
        isActiveTransfer -> colors.onPrimaryContainer
        allReady -> colors.onPrimaryContainer
        else -> colors.onSurfaceVariant
    }
    val badgeLabel = when {
        downloadProgress.stage == Aui2DownloadStage.DOWNLOADING ->
            stringResource(R.string.aui2_download_badge_pct, (downloadProgress.fraction * 100f).roundToInt())
        downloadProgress.stage == Aui2DownloadStage.CHECKING_MANIFEST ->
            stringResource(R.string.aui2_download_checking)
        downloadProgress.stage == Aui2DownloadStage.VERIFYING || catalogState.checking || reverifying ->
            stringResource(R.string.aui2_download_verifying)
        isError ->
            stringResource(R.string.aui2_download_badge_error)
        catalogState.verifiedCurrent ->
            stringResource(R.string.studio_refine_verified)
        !intelligenceEnabled ->
            stringResource(R.string.studio_panel_paused)
        else -> catalogSummary?.let {
            if (it.missingModelIds.isEmpty()) {
                stringResource(R.string.aui2_download_badge_ready)
            } else {
                stringResource(R.string.aui2_models_count_short, it.verifiedCount, it.totalCount)
            }
        } ?: "…"
    }

    val startDownload: () -> Unit = {
        scope.launch {
            Aui2RemoteModelDownloader.downloadMissing(context.applicationContext)
        }
    }
    val startReverify: () -> Unit = {
        if (!reverifying && !catalogState.checking && !isDownloading) {
            reverifying = true
            scope.launch {
                try {
                    Aui2RuntimeState.reverifyWithVercel(context.applicationContext)
                } finally {
                    reverifying = false
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = colors.surfaceContainer,
            border = BorderStroke(
                width = 1.dp,
                color = if (isError) colors.error.copy(alpha = 0.45f) else colors.outlineVariant,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 5.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isError) colors.errorContainer else colors.primaryContainer,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = when {
                                    isError -> Icons.Rounded.ErrorOutline
                                    allReady -> Icons.Rounded.CheckCircle
                                    else -> Icons.Rounded.Memory
                                },
                                contentDescription = null,
                                tint = if (isError) colors.onErrorContainer else colors.onPrimaryContainer,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.aui2_brain_card_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val countSubtitle = catalogSummary?.let {
                                stringResource(R.string.aui2_brain_models_subtitle, it.verifiedCount, it.totalCount)
                            } ?: stringResource(R.string.aui2_download_checking)
                            Text(
                                text = countSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeContainer,
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeContent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                AnimatedVisibility(
                    visible = isActiveTransfer,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isDownloading) {
                            LinearProgressIndicator(
                                progress = { animatedFraction },
                                color = colors.primary,
                                trackColor = colors.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                strokeCap = StrokeCap.Round,
                            )
                        } else {
                            LinearProgressIndicator(
                                color = colors.primary,
                                trackColor = colors.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                strokeCap = StrokeCap.Round,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val statusLine = when (downloadProgress.stage) {
                                Aui2DownloadStage.CHECKING_MANIFEST ->
                                    stringResource(R.string.aui2_download_checking)
                                Aui2DownloadStage.VERIFYING ->
                                    downloadProgress.currentFile?.let {
                                        stringResource(R.string.aui2_download_verifying_file, it)
                                    } ?: stringResource(R.string.aui2_download_verifying)
                                else -> downloadProgress.currentFile?.let { file ->
                                    stringResource(
                                        R.string.aui2_download_file_step,
                                        file,
                                        downloadProgress.completedFiles + 1,
                                        downloadProgress.totalFiles.coerceAtLeast(1),
                                    )
                                } ?: stringResource(R.string.aui2_download_in_progress)
                            }
                            Text(
                                text = statusLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isDownloading && downloadProgress.totalBytes > 0L) {
                                Spacer(Modifier.width(8.dp))
                                val dl = Formatter.formatShortFileSize(context, downloadProgress.downloadedBytes)
                                val total = Formatter.formatShortFileSize(context, downloadProgress.totalBytes)
                                Text(
                                    text = "$dl / $total",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = isError,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val headlineRes = when {
                                isIntegrityError -> R.string.aui2_verification_integrity_failed
                                downloadProgress.errorKind == Aui2DownloadErrorKind.UNCONFIGURED -> R.string.aui2_download_err_unconfigured
                                downloadProgress.errorKind == Aui2DownloadErrorKind.NETWORK -> R.string.aui2_download_err_network
                                downloadProgress.errorKind == Aui2DownloadErrorKind.HTTP -> R.string.aui2_download_err_server
                                downloadProgress.errorKind == Aui2DownloadErrorKind.INTEGRITY -> R.string.aui2_download_err_integrity
                                downloadProgress.errorKind == Aui2DownloadErrorKind.STORAGE -> R.string.aui2_download_err_storage
                                else -> R.string.aui2_download_err_generic
                            }
                            Text(
                                text = stringResource(headlineRes),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onErrorContainer,
                            )
                            val errorDetail = if (isIntegrityError) {
                                catalogState.failure?.let { "${it.type}: ${it.detail}" }
                            } else {
                                downloadProgress.error
                            }
                            errorDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onErrorContainer.copy(alpha = 0.85f),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(
                                onClick = if (isIntegrityError) startReverify else startDownload,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.error,
                                    contentColor = colors.onError,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(
                                        if (isIntegrityError) R.string.aui2_reverify_action else R.string.aui2_download_retry,
                                    ),
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = missingModels && !isActiveTransfer && !isError,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.aui2_download_pending_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        FilledTonalButton(
                            onClick = startDownload,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.primaryContainer,
                                contentColor = colors.primary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(text = stringResource(R.string.aui2_download_action))
                        }
                    }
                }

                val showVerifiedSealRow = intelligenceEnabled && catalogState.verifiedCurrent && !isActiveTransfer && !isError
                val verifiedSealRow: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val sealNote = stringResource(
                            if (catalogState.pendingReverification) {
                                R.string.aui2_verification_update_pending
                            } else {
                                R.string.aui2_verification_verified_seal
                            },
                        )
                        Text(
                            text = sealNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = startReverify,
                            enabled = !reverifying && !catalogState.checking,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.surfaceContainerHighest,
                                contentColor = colors.onSurface,
                            ),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.aui2_reverify_action),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
                if (reduceMotion) {
                    if (showVerifiedSealRow) verifiedSealRow()
                } else {
                    AnimatedVisibility(
                        visible = showVerifiedSealRow,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        verifiedSealRow()
                    }
                }

                val brainStateLabel = when (brainStatus.state) {
                    Aui2BrainExecutionState.RUNNING -> "Running (${brainStatus.backend})"
                    Aui2BrainExecutionState.THROTTLED_AUTOMIX -> "Coexist · Throttled (${brainStatus.activeThreads}T)"
                    Aui2BrainExecutionState.LOADING -> "Loading ONNX…"
                    Aui2BrainExecutionState.READY_IDLE -> if (brainStatus.modelLoaded) "Warm · ${brainStatus.backend}" else "Standby"
                    Aui2BrainExecutionState.NOT_DOWNLOADED -> "Not downloaded"
                    Aui2BrainExecutionState.ERROR -> "Error"
                    Aui2BrainExecutionState.ARM32_UNSUPPORTED -> "64-bit only"
                    Aui2BrainExecutionState.DISABLED -> "Disabled"
                }
                val latencyPart = brainStatus.lastLatencyMs?.let { " · ${it.roundToInt()} ms" } ?: ""
                val runsPart = if (brainStatus.totalInferences > 0L) " · ${brainStatus.totalInferences} runs" else ""
                Text(
                    text = "SmolLM2-135M: $brainStateLabel$latencyPart$runsPart",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val ramLabel = telemetry.scheduler.availableRamMb?.let { "${it} MB" } ?: "N/A"
                val autoMixLabel = when {
                    telemetry.scheduler.autoMixBoostActive &&
                        (telemetry.scheduler.availableRamMb == null || telemetry.scheduler.availableRamMb >= 768L) ->
                        " · AutoMix Coexist"
                    telemetry.scheduler.autoMixBoostActive -> " · AutoMix Priority"
                    else -> ""
                }
                Text(
                    text = stringResource(
                        R.string.ai_exec_threads_counter_short,
                        threadBudget.totalActive,
                        threadBudget.totalLimit,
                    ) + " · Thermal ${telemetry.scheduler.thermalTier.name} · RAM $ramLabel$autoMixLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        IntelligenceThreadBudgetCard(
            enabled = intelligenceEnabled && !Aui2RuntimeState.isArm32Locked,
            reduceMotion = reduceMotion,
        )
    }
}
