// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import com.music.aurelis.R

import android.content.ContentValues
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * The picture, and the apps that can take it.
 *
 * Deliberately not the system chooser on its own. A chooser is a modal list of
 * app names with no sight of what is about to be sent, and what is about to be
 * sent here is the entire point — nobody shares a Replay they have not looked
 * at. So the image is the sheet, full size, and the apps sit under it as a row
 * of icons the way every story-sharing surface does.
 *
 * "More" still opens the chooser, because the row is only ever the handful that
 * fit and the right app is sometimes the twelfth one.
 */
@Composable
fun ReplayShareSheet(
    summary: ReplaySummary,
    holder: String,
    memberSince: String?,
    /** The card being sent, or null for the whole Replay. */
    page: ReplayStoryPage?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    var selectedTheme by remember { mutableStateOf(ReplayThemeState.selectedSummaryTheme) }
    var poster by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val bgExport by ReplayBackgroundExporter.state.collectAsStateWithLifecycle()
    val videoSaved = bgExport.savedToGallery
    val exporting = bgExport.running
    val exportProgress = bgExport.progress
    val exportFailed = bgExport.failed
    var includeAudioInVideo by remember { mutableStateOf(true) }
    var selectedQuality by remember { mutableStateOf(ReplayExportQuality.STANDARD_720P) }
    var selectedMode by remember { mutableStateOf(ReplayExportMode.REEL_45S) }
    val silentVideoNotice = bgExport.silentVideoNotice
    var pendingShare by remember { mutableStateOf<Intent?>(null) }
    var coverage by remember { mutableStateOf(0 to 0) }

    fun sendReplay(intent: Intent) {
        context.startActivity(Intent.createChooser(intent, uiResources.getString(R.string.share_your_replay)))
        onDismiss()
    }

    LaunchedEffect(bgExport.shareIntent) {
        val intent = bgExport.shareIntent ?: return@LaunchedEffect
        val partial = bgExport.partialCoverage
        ReplayBackgroundExporter.consumeShareIntent()
        haptics.play(Haptic.ExportComplete)
        if (partial != null) {
            coverage = partial
            pendingShare = intent
        } else {
            sendReplay(intent)
        }
    }

    fun saveVideo() {
        haptics.play(Haptic.Resume)
        ReplayBackgroundExporter.startSaveToGallery(
            context = context,
            summary = summary,
            holder = holder,
            summaryTheme = selectedTheme,
            includeAudio = includeAudioInVideo,
            quality = selectedQuality,
            mode = selectedMode,
        )
    }

    fun shareVideo(withSummary: Boolean) {
        haptics.play(Haptic.Resume)
        ReplayBackgroundExporter.startShareVideo(
            context = context,
            summary = summary,
            holder = holder,
            memberSince = memberSince,
            summaryTheme = selectedTheme,
            includeAudio = includeAudioInVideo,
            withSummary = withSummary,
            quality = selectedQuality,
            mode = selectedMode,
        )
    }

    pendingShare?.let { intent ->
        AlertDialog(
            onDismissRequest = { pendingShare = null },
            title = { Text(stringResource(R.string.replay2_video_audio_title)) },
            text = {
                Text(
                    if (coverage.first <= 0) {
                        stringResource(R.string.replay2_video_audio_description)
                    } else {
                        stringResource(R.string.replay2_partial_audio, coverage.first, coverage.second)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { pendingShare = null; sendReplay(intent) }) {
                    Text(stringResource(R.string.share))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingShare = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    LaunchedEffect(summary.period, summary.label) {
        saved = false
        ReplayBackgroundExporter.resetSavedState()
    }

    LaunchedEffect(summary, page, selectedTheme) {
        failed = false
        poster = runCatching {
            renderReplayPoster(
                context = context,
                summary = summary,
                holder = holder,
                memberSince = memberSince,
                page = page,
                summaryTheme = selectedTheme,
            )
        }
            .onFailure { failed = true }
            .getOrNull()
    }

    var selectedFormat by remember { mutableStateOf(0) } // 0 = Photo, 1 = Video

    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 22.dp),
    ) {
        // Header row with title + free close action (never cancels background export)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.share_my_replay),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.W800,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (page == null) {
                        stringResource(R.string.replay_share_summary_description)
                    } else {
                        stringResource(R.string.replay_share_card_description)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.done),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // Segmented Photo / Video mode selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                0 to stringResource(R.string.replay_share_format_photo),
                1 to stringResource(R.string.replay_share_format_video),
            ).forEach { (tabIndex, tabLabel) ->
                val active = selectedFormat == tabIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.surface
                            else Color.Transparent,
                        )
                        .clickable {
                            if (selectedFormat != tabIndex) {
                                haptics.play(Haptic.Tick)
                                selectedFormat = tabIndex
                            }
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tabLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        // Refined 9:16 preview card with subtle frame
        Box(
            Modifier
                .fillMaxWidth(0.46f)
                .align(Alignment.CenterHorizontally)
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val image = poster
            when {
                image != null -> Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = stringResource(R.string.your_replay),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth(),
                )
                failed -> Text(
                    text = stringResource(R.string.couldnt_draw_picture),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp),
                )
                else -> CircularProgressIndicator(strokeWidth = 2.5.dp)
            }
        }

        // Spotify Wrapped-style 4-colorway poster switcher for summary & full-video exports
        if (page == null || page == ReplayStoryPage.SUMMARY) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReplaySummaryTheme.entries.forEach { theme ->
                    val isSelected = theme == selectedTheme
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 30.dp else 24.dp)
                            .clip(CircleShape)
                            .background(Color(theme.accent))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.onBackground
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                shape = CircleShape,
                            )
                            .clickable(enabled = !exporting) {
                                if (selectedTheme != theme) {
                                    haptics.play(Haptic.Tick)
                                    selectedTheme = theme
                                    ReplayThemeState.selectedSummaryTheme = theme
                                    saved = false
                                }
                            },
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Live background export progress card (visible across both tabs while exporting)
        if (exporting) {
            val stageText = when {
                exportProgress < REPLAY_EXPORT_RENDER_PROGRESS_MAX ->
                    stringResource(R.string.replay_export_stage_video, selectedQuality.fps)
                exportProgress < 95 -> stringResource(R.string.replay_export_stage_audio)
                else -> stringResource(R.string.replay_export_stage_mux)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stageText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.replay2_video_progress, exportProgress),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { (exportProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.replay_export_background_hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { ReplayBackgroundExporter.cancelExport(context) },
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (selectedFormat == 0) {
            // Photo actions
            val ready = poster != null
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShareAction(
                    label = if (saved) stringResource(R.string.saved) else stringResource(R.string.save),
                    icon = Icons.Rounded.Download,
                    accent = false,
                    enabled = ready && !saved,
                    saved = saved,
                    savedLabel = stringResource(R.string.saved),
                    modifier = Modifier.weight(1f),
                ) {
                    val image = poster ?: return@ShareAction
                    scope.launch {
                        saved = saveToGallery(context, image, summary.label)
                        if (saved) haptics.play(Haptic.SnapDetent)
                    }
                }
                ShareAction(
                    label = stringResource(R.string.share),
                    icon = Icons.Rounded.IosShare,
                    accent = true,
                    enabled = ready,
                    modifier = Modifier.weight(1f),
                ) {
                    val image = poster ?: return@ShareAction
                    scope.launch {
                        val uri = cacheForSharing(context, image) ?: return@launch
                        context.startActivity(
                            Intent.createChooser(sendIntent(uri), uiResources.getString(R.string.share_your_replay)),
                        )
                        onDismiss()
                    }
                }
            }
        } else {
            // Video options: quality (720p / 1080p), duration (~15s / ~45s), audio toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReplayExportQuality.entries.forEach { qualityOption ->
                    val active = selectedQuality == qualityOption
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .border(
                                width = 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(enabled = !exporting) {
                                if (selectedQuality != qualityOption) {
                                    selectedQuality = qualityOption
                                    haptics.play(Haptic.Tick)
                                }
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${qualityOption.shortLabel} · 30fps",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.W700,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                ReplayExportMode.entries.forEach { modeOption ->
                    val active = selectedMode == modeOption
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant,
                            )
                            .border(
                                width = 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(enabled = !exporting) {
                                if (selectedMode != modeOption) {
                                    selectedMode = modeOption
                                    haptics.play(Haptic.Tick)
                                }
                            }
                            .padding(vertical = 10.dp, horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = modeOption.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.W700,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (includeAudioInVideo) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                        )
                        .border(
                            width = 1.dp,
                            color = if (includeAudioInVideo) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable(enabled = !exporting) {
                            includeAudioInVideo = !includeAudioInVideo
                            haptics.play(if (includeAudioInVideo) Haptic.ToggleOn else Haptic.ToggleOff)
                        }
                        .padding(vertical = 9.dp, horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (includeAudioInVideo) "♪ ON" else "♪ OFF",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.W800,
                        color = if (includeAudioInVideo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            ShareAction(
                label = stringResource(R.string.replay2_share_video),
                icon = Icons.Rounded.Videocam,
                accent = true,
                enabled = !exporting,
                modifier = Modifier.fillMaxWidth(),
            ) { shareVideo(withSummary = false) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ShareAction(
                    label = stringResource(R.string.save),
                    icon = Icons.Rounded.Download,
                    accent = false,
                    enabled = !exporting && !videoSaved,
                    saved = videoSaved,
                    savedLabel = stringResource(R.string.saved),
                    modifier = Modifier.weight(1f),
                ) { saveVideo() }
                ShareAction(
                    label = stringResource(R.string.replay2_share_both),
                    icon = Icons.Rounded.IosShare,
                    accent = false,
                    enabled = !exporting,
                    modifier = Modifier.weight(1f),
                ) { shareVideo(withSummary = true) }
            }
        }
        if (silentVideoNotice && !exporting) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.replay2_video_audio_description),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (exportFailed) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.replay2_video_failure),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
internal fun ShareAction(
    label: String,
    icon: ImageVector,
    /** The one that sends it, which is the one that should be reached for. */
    accent: Boolean,
    enabled: Boolean,
    /** Optional translucent fill for dark player drawers. */
    plainFill: Color? = null,
    /** True while an export is running in the background. */
    busy: Boolean = false,
    /** Label shown while [busy]; falls back to [label] when null. */
    busyLabel: String? = null,
    /** Optional 0..100 export progress percentage while [busy]. */
    progress: Int? = null,
    /**
     * The picture has been written out: the button turns into a check and says
     * so, rather than sitting there offering to do it again.
     */
    saved: Boolean = false,
    /** What it says once [saved]; falls back to [label] when null. */
    savedLabel: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = when {
        accent -> MaterialTheme.colorScheme.primary
        plainFill != null -> plainFill
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val foreground = when {
        accent -> MaterialTheme.colorScheme.onPrimary
        plainFill != null -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (plainFill != null && !accent) {
                    background.copy(alpha = background.alpha * if (enabled) 1f else 0.4f)
                } else {
                    background.copy(alpha = if (enabled) 1f else 0.4f)
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val state = when {
            busy -> ShareActionState.BUSY
            saved -> ShareActionState.SAVED
            else -> ShareActionState.IDLE
        }
        Crossfade(targetState = state, label = "shareAction") { now ->
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (now == ShareActionState.BUSY) {
                    if (progress != null && progress > 0) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier.size(17.dp),
                            strokeWidth = 2.dp,
                            color = foreground,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(17.dp),
                            strokeWidth = 2.dp,
                            color = foreground,
                        )
                    }
                } else {
                    Icon(
                        imageVector = if (now == ShareActionState.SAVED) Icons.Rounded.Check else icon,
                        contentDescription = null,
                        tint = foreground,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when (now) {
                        ShareActionState.BUSY -> busyLabel ?: label
                        ShareActionState.SAVED -> savedLabel ?: label
                        ShareActionState.IDLE -> label
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.W700,
                    color = foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (now == ShareActionState.BUSY && progress != null && progress > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "$progress%",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = foreground,
                    )
                }
            }
        }
    }
}

private enum class ShareActionState { IDLE, BUSY, SAVED }

internal fun sendIntent(uri: Uri) = Intent(Intent.ACTION_SEND)
    .setType(MIME)
    .putExtra(Intent.EXTRA_STREAM, uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

internal suspend fun cacheForSharing(
    context: Context,
    bitmap: Bitmap,
    fileName: String? = null,
): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val folder = File(context.cacheDir, SHARE_FOLDER).apply { mkdirs() }
        folder.listFiles()?.filter { it.name.startsWith("replay-") && System.currentTimeMillis() - it.lastModified() > 172_800_000L }
            ?.forEach { it.delete() }
        val targetName = fileName ?: ("replay-" + java.util.UUID.randomUUID().toString() + ".png")
        val file = File(folder, targetName)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}

internal suspend fun saveToGallery(
    context: Context,
    bitmap: Bitmap,
    label: String,
    prefix: String = "aurelis-replay",
): Boolean = withContext(Dispatchers.IO) {
    val safeLabel = label.replace(Regex("[/\\\\ ]+"), "-").take(100).lowercase(Locale.ROOT)
    val name = "$prefix-$safeLabel.png"
    val resolver = context.contentResolver
    runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, MIME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/Aurelis",
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("no row")
        try {
            val written = resolver.openOutputStream(uri)?.use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            check(written == true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                check(resolver.update(uri, published, null, null) == 1)
            }
            true
        } catch (failure: Exception) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }.getOrDefault(false)
}

internal suspend fun saveVideoToGallery(
    context: Context,
    sourceUri: Uri,
    label: String,
    prefix: String = "aurelis-replay",
): Boolean = withContext(Dispatchers.IO) {
    val safeLabel = label.replace(Regex("[/\\\\ ]+"), "-").take(100).lowercase(Locale.ROOT)
    val name = "$prefix-$safeLabel.mp4"
    val resolver = context.contentResolver
    runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/Aurelis",
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val destUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("no video row")
        try {
            resolver.openInputStream(sourceUri)?.use { input ->
                resolver.openOutputStream(destUri)?.use { output ->
                    input.copyTo(output)
                } ?: error("no video output stream")
            } ?: error("no video input stream")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val published = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                check(resolver.update(destUri, published, null, null) == 1)
            }
            true
        } catch (failure: Exception) {
            resolver.delete(destUri, null, null)
            throw failure
        }
    }.getOrDefault(false)
}

private const val MIME = "image/png"
private const val SHARE_FOLDER = "shared"
