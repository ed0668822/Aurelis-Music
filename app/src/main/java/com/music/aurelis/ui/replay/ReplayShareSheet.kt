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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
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
    val scope = rememberCoroutineScope()
    var poster by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf(0) }
    var exportFailed by remember { mutableStateOf(false) }
    var pendingVideo by remember { mutableStateOf<Boolean?>(null) }
    var pendingShare by remember { mutableStateOf<Intent?>(null) }
    var coverage by remember { mutableStateOf(0 to 0) }

    fun sendReplay(intent: Intent) {
        context.startActivity(Intent.createChooser(intent, uiResources.getString(R.string.share_your_replay)))
        onDismiss()
    }

    fun shareVideo(withSummary: Boolean, includeAudio: Boolean) {
        exporting = true
        exportFailed = false
        exportProgress = 0
        scope.launch {
            try {
                val result = exportReplayVideo(context, summary, includeAudio) { progress ->
                    scope.launch { exportProgress = progress }
                }
                val intent = if (withSummary) {
                    val finalPoster = renderReplayPoster(context, summary, holder, memberSince, ReplayStoryPage.SUMMARY)
                    val imageUri = cacheForSharing(context, finalPoster) ?: error("Replay PNG not available")
                    val uris = arrayListOf(result.uri, imageUri)
                    Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        .apply {
                            clipData = ClipData.newUri(context.contentResolver, "Aurelis Replay", uris[0]).apply {
                                addItem(ClipData.Item(uris[1]))
                            }
                        }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } else {
                    Intent(Intent.ACTION_SEND).setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, result.uri)
                        .apply { clipData = ClipData.newUri(context.contentResolver, "Aurelis Replay", result.uri) }
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                if (includeAudio && result.audibleSections < result.totalSections) {
                    coverage = result.audibleSections to result.totalSections
                    pendingShare = intent
                } else sendReplay(intent)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                exportFailed = true
            } finally {
                exporting = false
            }
        }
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

    pendingVideo?.let { withSummary ->
        AlertDialog(
            onDismissRequest = { pendingVideo = null },
            title = { Text(stringResource(R.string.replay2_video_audio_title)) },
            text = { Text(stringResource(R.string.replay2_video_audio_description)) },
            confirmButton = {
                TextButton(onClick = { pendingVideo = null; shareVideo(withSummary, true) }) {
                    Text(stringResource(R.string.replay2_video_audio_allowed))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingVideo = null; shareVideo(withSummary, false) }) {
                    Text(stringResource(R.string.replay2_video_silent))
                }
            },
        )
    }

    LaunchedEffect(summary, page) {
        poster = runCatching { renderReplayPoster(context, summary, holder, memberSince, page) }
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

        Spacer(Modifier.height(22.dp))

        // Two buttons, not a row of app icons.
        //
        // Resolving the apps that accept an image and drawing their launcher
        // icons was the first version. It looked like a share sheet because it
        // was imitating one — and the system already has a share sheet, kept up
        // to date, ordered by what this user actually shares to, and reachable
        // in one tap. Reimplementing it meant asking the package manager for
        // every app on the device, loading five icons out of other APKs, and
        // still showing a worse list than the one Android would have shown.
        //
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
                scope.launch { saved = saveToGallery(context, image, summary.label) }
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
        Spacer(Modifier.height(10.dp))
        ShareAction(
            label = stringResource(R.string.replay2_share_video),
            icon = Icons.Rounded.Videocam,
            accent = true,
            enabled = !exporting,
            modifier = Modifier.fillMaxWidth(),
        ) { pendingVideo = false }
        Spacer(Modifier.height(8.dp))
        ShareAction(
            label = stringResource(R.string.replay2_share_both),
            icon = Icons.Rounded.IosShare,
            accent = false,
            enabled = !exporting,
            modifier = Modifier.fillMaxWidth(),
        ) { pendingVideo = true }
        if (exporting) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = { exportProgress / 100f }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.replay2_video_progress, exportProgress),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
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
            // The sides carried nothing but the label's own advance, so the
            // words sat against the pill's edges; the vertical rhythm is the
            // one the Replay's buttons use.
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The icon and the word crossfade rather than swap on a frame, so the
        // change reads as the button settling into its new state instead of
        // flickering between two unrelated ones.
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

/**
 * Writes the poster somewhere another app can read it.
 *
 * The app's own cache, exposed through a [FileProvider] rather than by handing
 * out a `file://` path: that has been illegal since API 24, and a content URI is
 * what lets the read grant travel with the intent and expire with it — the other
 * app gets this one picture and nothing else in the folder.
 */
private suspend fun cacheForSharing(
    context: Context,
    bitmap: Bitmap,
): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val folder = File(context.cacheDir, SHARE_FOLDER).apply { mkdirs() }
        // One name, overwritten: the folder is a hand-off point, not an album,
        // and a file per share would accumulate megabytes nobody ever looks at.
        folder.listFiles()?.filter { it.name.startsWith("replay-") && System.currentTimeMillis() - it.lastModified() > 172_800_000L }
            ?.forEach { it.delete() }
        val file = File(folder, "replay-" + java.util.UUID.randomUUID().toString() + ".png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}

/**
 * Saves the poster to the device's pictures, where a gallery will find it.
 *
 * Through MediaStore, which from API 29 needs no permission at all for a row the
 * app created. Below that it writes into the public Pictures folder directly,
 * which is why the legacy branch exists — and why saving is offered rather than
 * assumed: on an older device it can fail on a permission this app doesn't ask
 * for until a download is started.
 */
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

private const val MIME = "image/png"
private const val SHARE_FOLDER = "shared"
