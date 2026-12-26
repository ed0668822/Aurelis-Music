// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.audio.AmbientAudioSource
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.render.AndroidReplayFrameRenderer
import com.music.aurelis.ui.replay.v2.render.ReplayExportAspect
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import com.music.aurelis.ui.replay.v2.render.ReplayRenderCopy
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlanBuilder
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Fullscreen Experimental Aurelis export preview sheet backed by the exact same
 * [ReplayRenderPlan] and [AndroidReplayFrameRenderer] used by [ReplayExportWorker].
 */
@Composable
fun ReplayShareScreen(
    snapshot: ReplaySnapshot,
    scenes: List<SceneSpec>,
    initialSceneId: String?,
    palette: ReplayPalette,
    insight: ReplayEditorialInsight?,
    ambientSource: AmbientAudioSource,
    exportEngine: ReplayExportEngine,
    onExportActiveChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var format by remember { mutableStateOf(ReplayExportFormat.PNG) }
    var aspect by remember { mutableStateOf(ReplayExportAspect.PORTRAIT_9_16) }
    var selectedSceneId by remember(scenes, initialSceneId) {
        mutableStateOf(initialSceneId?.takeIf { id -> scenes.any { it.id == id } } ?: scenes.firstOrNull()?.id)
    }
    var hideTotals by remember { mutableStateOf(false) }
    var hideTopTracks by remember { mutableStateOf(false) }
    var activeRequestId by remember { mutableStateOf<String?>(null) }
    var savedToGallery by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewImage by remember { mutableStateOf<ImageBitmap?>(null) }

    val copy = remember(snapshot, insight, context) {
        buildRenderCopy(context, snapshot, insight)
    }

    val plan = remember(
        snapshot,
        scenes,
        selectedSceneId,
        format,
        aspect,
        palette,
        copy,
        hideTotals,
        hideTopTracks,
    ) {
        ReplayRenderPlanBuilder.build(
            planId = "preview_${snapshot.signature.take(12)}_${format.name}_${aspect.name}",
            snapshot = snapshot,
            availableScenes = scenes,
            selectedSceneIds = listOfNotNull(selectedSceneId).takeIf { format == ReplayExportFormat.PNG }.orEmpty(),
            format = format,
            aspect = aspect,
            palette = palette,
            copy = copy,
            hideTotals = hideTotals,
            hideTopTracks = hideTopTracks,
        )
    }

    val exportState by remember(activeRequestId, exportEngine) {
        val id = activeRequestId
        if (id != null) exportEngine.observe(id) else flowOf(ReplayExportState.Idle)
    }.collectAsState(initial = ReplayExportState.Idle)

    val isRunning = exportState is ReplayExportState.Queued ||
        exportState is ReplayExportState.Preparing ||
        exportState is ReplayExportState.Processing

    LaunchedEffect(isRunning) {
        onExportActiveChange(isRunning)
    }
    DisposableEffect(Unit) {
        onDispose {
            onExportActiveChange(false)
            previewImage = null
            previewBitmap?.let { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            previewBitmap = null
        }
    }

    // Render live preview using the exact same renderer used by the background worker.
    LaunchedEffect(plan) {
        val scene = plan.scenes.firstOrNull() ?: return@LaunchedEffect
        val previewW = if (aspect == ReplayExportAspect.PORTRAIT_9_16) 432 else 480
        val previewH = if (aspect == ReplayExportAspect.PORTRAIT_9_16) 768 else 480
        val rendered = withContext(Dispatchers.Default) {
            AndroidReplayFrameRenderer(context.applicationContext)
                .renderSceneToBitmap(plan, scene, previewW, previewH)
        }
        val old = previewBitmap
        previewBitmap = rendered
        previewImage = rendered.asImageBitmap()
        if (old != null && !old.isRecycled && old !== rendered) old.recycle()
    }

    val verifiedAmbient = ambientSource as? AmbientAudioSource.VerifiedAsset
    val aspectRatio = if (aspect == ReplayExportAspect.PORTRAIT_9_16) 9f / 16f else 1f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ReplayLayoutTokens.PhoneMargin, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.replay_v2_export_title),
                    color = palette.primaryInk,
                    fontFamily = ReplayTypographyTokens.DisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(ReplayLayoutTokens.MinTouchTarget),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.replay_v2_export_cancel),
                        tint = palette.primaryInk,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Preview card.
            Box(
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .fillMaxWidth(0.76f)
                    .aspectRatio(aspectRatio)
                    .clip(RoundedCornerShape(ReplayLayoutTokens.CardRadius))
                    .background(palette.surface)
                    .border(1.dp, palette.divider, RoundedCornerShape(ReplayLayoutTokens.CardRadius)),
                contentAlignment = Alignment.Center,
            ) {
                val img = previewImage
                if (img != null) {
                    Image(
                        bitmap = img,
                        contentDescription = stringResource(R.string.replay_v2_export_ready_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator(color = palette.accent, modifier = Modifier.size(28.dp))
                }
            }

            Spacer(Modifier.height(16.dp))

            // Format & Aspect selectors.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChoiceChip(
                    label = stringResource(R.string.replay_v2_export_format_png),
                    selected = format == ReplayExportFormat.PNG,
                    palette = palette,
                    enabled = !isRunning,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        format = ReplayExportFormat.PNG
                        savedToGallery = false
                        activeRequestId = null
                    },
                )
                ChoiceChip(
                    label = stringResource(R.string.replay_v2_export_format_mp4),
                    selected = format == ReplayExportFormat.MP4,
                    palette = palette,
                    enabled = !isRunning,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        format = ReplayExportFormat.MP4
                        savedToGallery = false
                        activeRequestId = null
                    },
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChoiceChip(
                    label = stringResource(R.string.replay_v2_export_aspect_portrait),
                    selected = aspect == ReplayExportAspect.PORTRAIT_9_16,
                    palette = palette,
                    enabled = !isRunning,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        aspect = ReplayExportAspect.PORTRAIT_9_16
                        savedToGallery = false
                        activeRequestId = null
                    },
                )
                ChoiceChip(
                    label = stringResource(R.string.replay_v2_export_aspect_square),
                    selected = aspect == ReplayExportAspect.SQUARE_1_1,
                    palette = palette,
                    enabled = !isRunning,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        aspect = ReplayExportAspect.SQUARE_1_1
                        savedToGallery = false
                        activeRequestId = null
                    },
                )
            }

            // Scene selector for PNG single-card export.
            if (format == ReplayExportFormat.PNG && scenes.size > 1) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    scenes.forEach { scene ->
                        val label = copy.kickersByKind[scene.kind] ?: scene.kind.name
                        FilterChip(
                            selected = selectedSceneId == scene.id,
                            onClick = {
                                selectedSceneId = scene.id
                                savedToGallery = false
                                activeRequestId = null
                            },
                            enabled = !isRunning,
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = ReplayTypographyTokens.BodyFamily,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = palette.accent,
                                selectedLabelColor = palette.accentInk,
                                labelColor = palette.primaryInk,
                            ),
                            modifier = Modifier.heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Audio disclosure pill (silent by default until verified original ambient exists).
            Text(
                text = stringResource(
                    if (format == ReplayExportFormat.MP4 && verifiedAmbient != null) {
                        R.string.replay_v2_export_audio_ambient
                    } else {
                        R.string.replay_v2_export_audio_silent
                    },
                ),
                color = palette.secondaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )

            Spacer(Modifier.height(10.dp))

            // Privacy toggles.
            PrivacyToggleRow(
                label = stringResource(R.string.replay_v2_export_hide_totals),
                checked = hideTotals,
                enabled = !isRunning,
                palette = palette,
                onCheckedChange = {
                    hideTotals = it
                    savedToGallery = false
                    activeRequestId = null
                },
            )
            PrivacyToggleRow(
                label = stringResource(R.string.replay_v2_export_hide_top_tracks),
                checked = hideTopTracks,
                enabled = !isRunning,
                palette = palette,
                onCheckedChange = {
                    hideTopTracks = it
                    savedToGallery = false
                    activeRequestId = null
                },
            )

            Spacer(Modifier.height(16.dp))

            // Export state actions.
            when (val st = exportState) {
                is ReplayExportState.Idle,
                is ReplayExportState.Cancelled,
                -> {
                    Button(
                        onClick = {
                            savedToGallery = false
                            val reqId = "exp_${UUID.randomUUID()}"
                            activeRequestId = reqId
                            exportEngine.enqueue(
                                ReplayExportRequest(
                                    requestId = reqId,
                                    plan = plan,
                                    attachVerifiedAmbientAudio = format == ReplayExportFormat.MP4 && verifiedAmbient != null,
                                    ambientAssetPath = verifiedAmbient?.assetPath,
                                ),
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.accentInk,
                        ),
                        shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                    ) {
                        Text(
                            text = stringResource(R.string.replay_v2_export_generate),
                            fontFamily = ReplayTypographyTokens.BodyFamily,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                is ReplayExportState.Queued,
                is ReplayExportState.Preparing,
                is ReplayExportState.Processing,
                -> {
                    val statusLabel = stringResource(
                        if (st is ReplayExportState.Processing) {
                            R.string.replay_v2_export_processing
                        } else {
                            R.string.replay_v2_export_preparing
                        },
                    )
                    val pct = (st as? ReplayExportState.Processing)?.progress
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (pct != null) "$statusLabel $pct%" else statusLabel,
                            color = palette.primaryInk,
                            fontFamily = ReplayTypographyTokens.BodyFamily,
                            fontSize = 14.sp,
                        )
                        if (pct != null) {
                            LinearProgressIndicator(
                                progress = { (pct / 100f).coerceIn(0f, 1f) },
                                color = palette.accent,
                                trackColor = palette.surfaceElevated,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(
                                color = palette.accent,
                                trackColor = palette.surfaceElevated,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val id = activeRequestId ?: return@OutlinedButton
                                exportEngine.cancel(id)
                                activeRequestId = null
                            },
                            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.replay_v2_export_cancel),
                                color = palette.primaryInk,
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                            )
                        }
                    }
                }
                is ReplayExportState.Failed -> {
                    val errorRes = when (st.reason) {
                        ReplayExportErrorReason.INSUFFICIENT_STORAGE -> R.string.replay_v2_export_failed_storage
                        ReplayExportErrorReason.JOB_QUOTA_EXCEEDED -> R.string.replay_v2_export_failed_quota
                        ReplayExportErrorReason.CODEC_UNSUPPORTED -> R.string.replay_v2_export_failed_codec
                        else -> R.string.replay_v2_export_failed_generic
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(errorRes),
                            color = palette.primaryInk,
                            fontFamily = ReplayTypographyTokens.BodyFamily,
                            fontSize = 14.sp,
                        )
                        Button(
                            onClick = { exportEngine.retry(st.requestId) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.accentInk,
                            ),
                            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.replay_v2_action_retry),
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                is ReplayExportState.Ready -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (st.usedFallback720p) {
                            Text(
                                text = stringResource(R.string.replay_v2_export_fallback_720),
                                color = palette.secondaryInk,
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                                fontSize = 13.sp,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val uri = exportEngine.publishToGallery(st)
                                        savedToGallery = uri != null
                                    }
                                },
                                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                            ) {
                                Icon(
                                    imageVector = if (savedToGallery) Icons.Rounded.Check else Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = palette.primaryInk,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = stringResource(
                                        if (savedToGallery) R.string.replay_v2_export_saved else R.string.replay_v2_export_save_gallery,
                                    ),
                                    color = palette.primaryInk,
                                    fontFamily = ReplayTypographyTokens.BodyFamily,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val shareChooserTitle = stringResource(R.string.replay_v2_export_share)
                            Button(
                                onClick = {
                                    scope.launch {
                                        val intent = exportEngine.createShareIntent(st) ?: return@launch
                                        try {
                                            context.startActivity(
                                                android.content.Intent.createChooser(
                                                    intent,
                                                    shareChooserTitle,
                                                ),
                                            )
                                        } catch (_: Throwable) {
                                            // No compatible share target available.
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = palette.accentInk,
                                ),
                                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                            ) {
                                Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = stringResource(R.string.replay_v2_export_share),
                                    fontFamily = ReplayTypographyTokens.BodyFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    palette: ReplayPalette,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (selected) palette.accent else palette.surface
    val fg = if (selected) palette.accentInk else palette.primaryInk
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = bg,
            contentColor = fg,
            disabledContainerColor = bg.copy(alpha = 0.5f),
            disabledContentColor = fg.copy(alpha = 0.5f),
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.heightIn(min = ReplayLayoutTokens.MinTouchTarget),
    ) {
        Text(
            text = label,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = Color.Unspecified,
        )
    }
}

@Composable
private fun PrivacyToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    palette: ReplayPalette,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

private fun buildRenderCopy(
    context: android.content.Context,
    snapshot: ReplaySnapshot,
    insight: ReplayEditorialInsight?,
): ReplayRenderCopy {
    val activeDays = snapshot.days.value?.values?.count { it > 0L } ?: 0
    val totalMs = snapshot.totalMs.value ?: 0L
    val plays = (snapshot.plays.value ?: 0L).toInt()
    val discoveryCount = snapshot.discovery.value?.newArtistCount ?: 0
    val streakDays = snapshot.streak.value?.days ?: 0
    val comebackDays = snapshot.comeback.value?.gapDays ?: 0
    val source = snapshot.source.value
    val kickers = mapOf(
        ReplaySceneKind.INTRO to context.getString(R.string.replay_v2_editorial_brand),
        ReplaySceneKind.TIME to context.getString(R.string.replay_v2_scene_time_kicker),
        ReplaySceneKind.ACTIVITY to context.getString(R.string.replay_v2_scene_activity_kicker),
        ReplaySceneKind.ARTIST to context.getString(R.string.replay_v2_scene_artist_kicker),
        ReplaySceneKind.TRACK to context.getString(R.string.replay_v2_scene_track_kicker),
        ReplaySceneKind.ALBUM to context.getString(R.string.replay_v2_scene_album_kicker),
        ReplaySceneKind.GENRES to context.getString(R.string.replay_v2_scene_genres_kicker),
        ReplaySceneKind.HOURS to context.getString(R.string.replay_v2_scene_hours_kicker),
        ReplaySceneKind.EVOLUTION to context.getString(R.string.replay_v2_scene_evolution_kicker),
        ReplaySceneKind.DISCOVERY to context.getString(R.string.replay_v2_lens_discovery),
        ReplaySceneKind.COMEBACK to context.getString(R.string.replay_v2_lens_comeback),
        ReplaySceneKind.STREAK to context.getString(R.string.replay_v2_moment_best_streak),
        ReplaySceneKind.SOURCE to context.getString(R.string.replay_v2_receipt_sources_heading),
        ReplaySceneKind.PERSONALITY to context.getString(R.string.replay_v2_scene_profile_kicker),
        ReplaySceneKind.FINAL to context.getString(R.string.replay_v2_scene_final_title),
    )
    return ReplayRenderCopy(
        periodLabel = ReplayFormatters.formatPeriodLabel(context, snapshot.period),
        kickersByKind = kickers,
        totalDurationText = ReplayFormatters.formatDuration(context, totalMs),
        playsText = if (plays > 0) {
            context.resources.getQuantityString(R.plurals.replay_v2_plays_count, plays, ReplayFormatters.formatCount(plays.toLong()))
        } else {
            context.getString(R.string.replay_v2_recorded_only_note)
        },
        activeDaysText = context.resources.getQuantityString(
            R.plurals.replay_v2_days_count,
            activeDays.coerceAtLeast(1),
            activeDays,
        ),
        finalHeadline = context.getString(R.string.replay_v2_scene_final_title),
        hiddenLabel = "—",
        sourceLocalText = source?.let {
            context.getString(R.string.replay_v2_receipt_source_local) + " · " + ReplayFormatters.formatDuration(context, it.localMs)
        },
        sourceStreamingText = source?.let {
            context.getString(R.string.replay_v2_receipt_source_streaming) + " · " + ReplayFormatters.formatDuration(context, it.streamingMs)
        },
        streakText = if (streakDays > 0) {
            context.resources.getQuantityString(R.plurals.replay_v2_days_count, streakDays, streakDays)
        } else {
            null
        },
        comebackText = if (comebackDays > 0) {
            context.getString(R.string.replay_v2_comeback_days, ReplayFormatters.formatCount(comebackDays.toLong()))
        } else {
            null
        },
        discoveryText = if (discoveryCount > 0) {
            context.resources.getQuantityString(R.plurals.replay_v2_artists_count, discoveryCount, discoveryCount)
        } else {
            null
        },
        archetypeText = insight?.let { ReplayFormatters.formatArchetype(context, it.archetypeKey) },
    )
}
