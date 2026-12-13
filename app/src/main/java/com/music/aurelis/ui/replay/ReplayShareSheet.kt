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
        )
    }

    pendingShare?.let { intent ->
        AlertDialog(
            onDismissRequest = { pendingShare = null },
            title = { Text(stringResource(R.string.replay2_video_audio_title)) },
            text = { Text(stringResource(R.string.replay2_partial_audio, coverage.first, coverage.second)) },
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

    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
    ) {
        Text(
            text = stringResource(R.string.share_my_replay),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.W800,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Text(
            text = if (page == null) {
                stringResource(R.string.replay_share_summary_description)
            } else {
                stringResource(R.string.replay_share_card_description)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        // Small enough that the row of apps under it is on screen with it. A
        // preview that pushes the share targets below the fold is a preview
        // nobody scrolls past, and the targets are the point of the sheet.
        Box(
            Modifier
                .fillMaxWidth(0.42f)
                .align(Alignment.CenterHorizontally)
                .aspectRatio(9f / 16f)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val image = poster
            when {
                image != null -> Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = stringResource(R.string.your_replay),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(),
                )
                failed -> Text(
                    text = stringResource(R.string.couldnt_draw_picture),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                else -> CircularProgressIndicator()
            }
        }

        // Spotify Wrapped-style 4-colorway poster switcher for summary & full-video exports
        if (page == null || page == ReplayStoryPage.SUMMARY) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReplaySummaryTheme.entries.forEach { theme ->
                    val isSelected = theme == selectedTheme
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 34.dp else 28.dp)
                            .clip(CircleShape)
                            .background(Color(theme.card))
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

        Spacer(Modifier.height(20.dp))

        // Disabled rather than hidden while the poster renders: buttons that
        // appear a second after the sheet does are buttons that get tapped at
        // exactly the moment they move.
        val ready = poster != null && !exporting
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareAction(
                label = if (saved) stringResource(R.string.saved) else stringResource(R.string.save),
                icon = Icons.Rounded.Download,
                accent = false,
                enabled = ready && !saved,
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
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    .border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .padding(vertical = 8.dp, horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.replay_export_fps_30_fixed),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.W700,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (includeAudioInVideo) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                    )
                    .border(
                        width = 1.dp,
                        color = if (includeAudioInVideo) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .clickable(enabled = !exporting) {
                        includeAudioInVideo = !includeAudioInVideo
                        haptics.play(if (includeAudioInVideo) Haptic.ToggleOn else Haptic.ToggleOff)
                    }
                    .padding(vertical = 8.dp, horizontal = 12.dp),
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
        Spacer(Modifier.height(10.dp))
        ShareAction(
            label = stringResource(R.string.replay2_share_video),
            icon = Icons.Rounded.Videocam,
            accent = true,
            enabled = !exporting,
            modifier = Modifier.fillMaxWidth(),
        ) { shareVideo(withSummary = false) }
        Spacer(Modifier.height(8.dp))
        ShareAction(
            label = stringResource(R.string.save) + " · " + stringResource(R.string.replay2_share_video),
            icon = Icons.Rounded.Download,
            accent = false,
            enabled = !exporting && !videoSaved,
            saved = videoSaved,
            savedLabel = stringResource(R.string.saved),
            modifier = Modifier.fillMaxWidth(),
        ) { saveVideo() }
        Spacer(Modifier.height(8.dp))
        ShareAction(
            label = stringResource(R.string.replay2_share_both),
            icon = Icons.Rounded.IosShare,
            accent = false,
            enabled = !exporting,
            modifier = Modifier.fillMaxWidth(),
        ) { shareVideo(withSummary = true) }
        if (exporting) {
            Spacer(Modifier.height(12.dp))
            val stageText = when {
                exportProgress < 12 -> stringResource(R.string.replay_export_stage_audio)
                exportProgress < 95 -> stringResource(R.string.replay_export_stage_video, REPLAY_EXPORT_FPS)
                else -> stringResource(R.string.replay_export_stage_mux)
            }
            LinearProgressIndicator(progress = { exportProgress / 100f }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text(
                text = "$stageText · " + stringResource(R.string.replay2_video_progress, exportProgress),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.replay_export_background_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (exportFailed) {
            Text(stringResource(R.string.replay2_video_failure),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val foreground = when {
        accent -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(background.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(targetState = saved, label = "shareAction") { isSaved ->
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isSaved) Icons.Rounded.Check else icon,
                    contentDescription = null,
                    tint = foreground,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (isSaved) (savedLabel ?: label) else label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.W700,
                    color = foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun sendIntent(uri: Uri) = Intent(Intent.ACTION_SEND)
    .setType(MIME)
    .putExtra(Intent.EXTRA_STREAM, uri)
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

internal suspend fun cacheForSharing(
    context: Context,
    bitmap: Bitmap,
): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val folder = File(context.cacheDir, SHARE_FOLDER).apply { mkdirs() }
        folder.listFiles()?.filter { it.name.startsWith("replay-") && System.currentTimeMillis() - it.lastModified() > 172_800_000L }
            ?.forEach { it.delete() }
        val file = File(folder, "replay-" + java.util.UUID.randomUUID().toString() + ".png")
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
