package com.music.aurelis.ui.player

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import android.graphics.Bitmap
import com.music.aurelis.ui.screens.SegmentedControl
import java.io.File
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The picked lines, drawn, with the two things you can do to the picture.
 *
 * Built on [PlayerDrawer] rather than on a `ModalBottomSheet` for the same reason
 * as every other sheet in this package: it is inside the player, which is itself
 * already a modal sheet, and nesting the two leaves the inner one with nothing
 * to be modal over. It also means this drawer gets the player's own frosted
 * material, the drag-to-dismiss gesture and the scrim fade for free.
 *
 * The render happens on a background dispatcher and the preview is a plain
 * `Image` of the result — no second layout pass, no offscreen Compose, and the
 * identical pixels that the Save and Share buttons then write to disk.
 */
@Composable
internal fun AndroidLyricsShareSheet(
    hazeState: HazeState,
    request: LyricsShareRequest,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shareYourLyrics = stringResource(R.string.share_your_lyrics)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()

    var image by remember(request) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(request) { mutableStateOf(false) }
    var saved by remember(request) { mutableStateOf(false) }
    // The 9:16 story is what these are mostly made for, so it is where the
    // sheet opens; the card cut to its lines is one tap away.
    var story by remember(request) { mutableStateOf(true) }

    // Synced lines carry where they are sung: the share becomes a video of
    // that stretch of the song, each line lighting up as the vocal reaches it.
    val timeline = remember(request) { shareTimeline(request.lines) }
    var asVideo by remember(request) { mutableStateOf(timeline != null) }
    val stillFits = remember(request) { fitsStaticLyrics(context, request.lines) }
    val videoPossible = timeline != null || (stillFits && request.lines.none { it.startMs != null })
    val isVideo = asVideo && videoPossible
    val moving = isVideo && timeline != null
    var selectedAudio by remember(request) { mutableStateOf<android.net.Uri?>(null) }
    var problem by remember(request) { mutableStateOf<Int?>(null) }
    val chooseAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedAudio = uri
            saved = false
            failed = false
            problem = null
        }
    }
    // Saving runs from the tap until the file is in the gallery: the export,
    // then the copy. "Saved!" only once both are done.
    var saving by remember(request) { mutableStateOf(false) }

    // The card laid out once and drawable at any moment of the song: the
    // preview runs it on the song's own clock, so what is shared is what was
    // seen. [image] is the still card, for the frame's shape and for a PNG.
    var painter by remember(request) { mutableStateOf<LyricsCardPainter?>(null) }
    LaunchedEffect(request, story, asVideo) {
        image = null
        painter = null
        failed = false
        saved = false
        runCatching {
            val paint = lyricsCardPainter(context, request, story, showLogo = true, moving = moving)
            image = withContext(Dispatchers.Default) { paint.render(if (isVideo) timeline?.trackMsAt(0L) else null) }
            painter = paint
        }.onFailure { failed = true }
    }

    // One export per look, reused by Save and Share alike.
    var exporting by remember(request) { mutableStateOf(false) }
    var exportProgress by remember(request) { mutableStateOf<Int?>(null) }
    var exported by remember(request, selectedAudio) { mutableStateOf<Pair<Boolean, File>?>(null) }
    suspend fun videoFile(): File? {
        val look = story
        failed = false
        problem = null
        exported?.takeIf { it.first == look && it.second.exists() }?.let { return it.second }
        exporting = true
        exportProgress = 0
        return try {
            val overlay = lyricsCardPainter(context, request, story, showLogo = true, transparent = true, moving = moving)
            exportLyricsVideo(context, request, overlay, selectedAudio) { progress ->
                exportProgress = progress
            }.also { file ->
                if (file != null) exported = look to file else problem = R.string.lyric_encode_failed
            }
        } catch (_: MissingLyricsAudio) {
            problem = R.string.lyric_audio_missing
            null
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            problem = R.string.lyric_encode_failed
            null
        } finally {
            exporting = false
            exportProgress = null
        }
    }

    PlayerDrawer(
        hazeState = hazeState,
        title = stringResource(R.string.lyrics_share_title),
        onDismiss = onDismiss,
        modifier = modifier,
        titleGap = 2.dp,
        // Tall enough that Save and Share are on screen without a scroll.
        maxHeight = (LocalConfiguration.current.screenHeightDp * DRAWER_SCREEN_SHARE).dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isVideo && timeline != null) {
                    stringResource(R.string.lyrics_motion_length, (timeline.durationMs + 999L) / 1000L)
                } else if (isVideo) {
                    stringResource(R.string.lyric_static_length, STATIC_CLIP_MS / 1000L)
                } else stringResource(R.string.lyrics_share_description),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
            )

            SegmentedControl(
                options = listOf(
                    stringResource(R.string.lyrics_share_video),
                    stringResource(R.string.lyrics_share_image),
                ),
                selectedIndex = if (asVideo && videoPossible) 0 else 1,
                onSelect = {
                    haptics.play(Haptic.Tap)
                    if (!saving && !exporting) asVideo = it == 0
                },
                disabled = when { !videoPossible -> setOf(0); !stillFits -> setOf(1); else -> emptySet() },
            )

            val bitmap = image
            // The card is only as tall as its lines, so the frame follows it:
            // a strip comes out wide, a full verse narrow. Sized off the
            // screen's height so the whole drawer, actions and all, fits.
            val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: (9f / 16f)
            val previewH = (LocalConfiguration.current.screenHeightDp * PREVIEW_SCREEN_SHARE).dp
            val preview = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentWidth()
                .height(previewH)
                .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(18.dp))
            if (bitmap == null) {
                Box(
                    modifier = preview
                        .background(Color.White.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White.copy(alpha = 0.75f),
                    )
                }
            } else {
                Box(modifier = preview, contentAlignment = Alignment.Center) {
                    CardPreview(painter, bitmap, timeline.takeIf { isVideo }, Modifier.matchParentSize())
                    if (exporting) ExportSpinner(exportProgress)
                }
            }

            // Opens as a story; this switches between the two shapes.
            ShareAction(
                label = stringResource(if (story) R.string.lyrics_share_story_revert else R.string.lyrics_share_story),
                icon = if (story) Icons.Rounded.Image else ImageVector.vectorResource(R.drawable.ic_instagram),
                accent = false,
                enabled = image != null && !saving && !exporting,
                plainFill = PlainFill,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    haptics.play(Haptic.Tap)
                    story = !story
                },
            )

            if (isVideo && (failed || selectedAudio != null)) {
                Text(
                    text = stringResource(if (selectedAudio == null) R.string.lyric_pick_audio else R.string.lyric_change_audio),
                    color = Color.White,
                    modifier = Modifier.clickable(enabled = !saving && !exporting) {
                        chooseAudio.launch(arrayOf("audio/*"))
                    }.padding(6.dp),
                )
            }
            if (failed) {
                Text(
                    text = stringResource(if (isVideo) (problem ?: R.string.lyric_output_failed) else R.string.couldnt_draw_picture),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ShareAction(
                    label = stringResource(R.string.save),
                    icon = Icons.Rounded.Download,
                    accent = false,
                    enabled = image != null && !exporting && !saving,
                    plainFill = PlainFill,
                    modifier = Modifier.weight(1f),
                    // Once the file is in the gallery the button says so
                    // itself — a check and "Saved!" — so the line under the
                    // card does not have to. Until then it says it's working.
                    saved = saved,
                    savedLabel = stringResource(R.string.saved_bang),
                    busy = saving,
                    busyLabel = if (exportProgress != null && exportProgress!! > 0) {
                        stringResource(R.string.save)
                    } else {
                        stringResource(R.string.lyrics_share_saving)
                    },
                    progress = if (saving) exportProgress else null,
                    onClick = {
                        val drawn = image
                        if (drawn != null) {
                            haptics.play(Haptic.Tap)
                            saved = false
                            saving = true
                            scope.launch {
                                val done = try {
                                    if (isVideo) {
                                        val video = videoFile()
                                        video != null && saveVideoToGallery(context, video, request.song.title)
                                    } else {
                                        saveToGallery(context, drawn, request.song.title, LYRICS_FILE_PREFIX)
                                    }
                                } finally {
                                    saving = false
                                }
                                if (!done) failed = true
                                saved = done
                            }
                        }
                    },
                )
                ShareAction(
                    label = stringResource(R.string.share),
                    icon = Icons.Rounded.IosShare,
                    accent = true,
                    enabled = image != null && !exporting && !saving,
                    modifier = Modifier.weight(1f),
                    busy = exporting && !saving,
                    busyLabel = if (exportProgress != null && exportProgress!! > 0) {
                        stringResource(R.string.share)
                    } else {
                        stringResource(R.string.lyrics_share_saving)
                    },
                    progress = if (exporting && !saving) exportProgress else null,
                    onClick = {
                        val drawn = image
                        if (drawn != null) {
                            haptics.play(Haptic.Tap)
                            scope.launch {
                                val send = if (isVideo) {
                                    videoFile()?.let { shareVideoIntent(context, it) }
                                } else {
                                    cacheForSharing(context, drawn, LYRICS_FILE_NAME)?.let(::sendIntent)
                                }
                                if (send == null) {
                                    failed = true
                                    saved = false
                                } else {
                                    try {
                                        context.startActivity(Intent.createChooser(send, shareYourLyrics))
                                    } catch (_: android.content.ActivityNotFoundException) {
                                        failed = true
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * Two names, deliberately not the Replay's.
 *
 * The cache name so a replay share and a lyrics share cannot overwrite each
 * other while the receiving app is still reading the first, and the gallery
 * prefix so a saved card in the pictures folder says which feature produced it.
 */
private const val LYRICS_FILE_NAME = "lyrics.png"

/** Over the preview while the video is being made. */
@Composable
private fun ExportSpinner(progress: Int? = null) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        if (progress != null && progress > 0) {
            CircularProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.size(36.dp),
                strokeWidth = 3.dp,
                color = Color.White,
            )
            Text(
                text = "$progress%",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 2.5.dp,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

/**
 * The card as the video will play it: [painter] drawn every frame at the
 * moment of the song the loop has reached — the syllable sweep, the lifts and
 * the held words, as in the player. The still [card] when there's no vocal to
 * follow, or until the painter is ready.
 */
@Composable
private fun CardPreview(
    painter: LyricsCardPainter?,
    card: Bitmap,
    timeline: ShareTimeline?,
    modifier: Modifier,
) {
    val description = stringResource(R.string.your_lyrics_card)
    if (painter == null || timeline == null) {
        Image(bitmap = card.asImageBitmap(), contentDescription = description, modifier = modifier)
        return
    }
    var elapsedNanos by remember(painter, timeline) { mutableLongStateOf(0L) }
    LaunchedEffect(painter, timeline) {
        val start = withFrameNanos { it }
        val lengthNanos = ((timeline.durationMs + PREVIEW_REST_MS).coerceAtLeast(1L)) * 1_000_000L
        while (true) withFrameNanos { elapsedNanos = (it - start) % lengthNanos }
    }
    val previewBitmap = remember(painter) {
        Bitmap.createBitmap(painter.width, painter.height, Bitmap.Config.ARGB_8888)
    }
    Canvas(modifier.semantics { contentDescription = description }) {
        val elapsedUs = elapsedNanos / 1000L
        val at = timeline.trackMsAt(elapsedUs)
        painter.render(at, previewBitmap)
        drawImage(
            image = previewBitmap.asImageBitmap(),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}

/** How much of the screen the drawer may take: enough for every control. */
private const val DRAWER_SCREEN_SHARE = 0.92f

/** The preview's height, as a share of the screen's. */
private const val PREVIEW_SCREEN_SHARE = 0.3f

/** A beat on the finished verse before the preview loops back to the start. */
private const val PREVIEW_REST_MS = 1_200L

private val PlainFill = Color.White.copy(alpha = 0.10f)
private const val LYRICS_FILE_PREFIX = "aurelis-lyrics"
