// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.ui.replay.v2.ReplayTimeline
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.nativeCanvas
import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import com.music.aurelis.ui.replay.v2.replayZoom
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import android.content.Context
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.aurelis.R
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.durationMillis
import com.music.aurelis.ui.replay.v2.audio.AmbientAudioSource
import com.music.aurelis.ui.replay.v2.audio.ReplayBestPart
import com.music.aurelis.ui.replay.v2.audio.ReplayBestPartStart
import com.music.aurelis.ui.replay.v2.audio.ReplayBestParts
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
import com.music.aurelis.ui.replay.v2.render.ReplaySceneAudioClip
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Fullscreen Experimental Aurelis export preview sheet backed by the exact same
 * [ReplayRenderPlan], scene-aligned 1.0x audio clips, and [AndroidReplayFrameRenderer]
 * used by [ReplayExportWorker].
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
    plannedClips: Map<ReplaySceneKind, Song?> = emptyMap(),
    bestPartStarts: Map<String, ReplayBestPartStart> = emptyMap(),
    audioMuted: Boolean = false,
    reduceMotion: Boolean = false,
    reduceDynamicBlur: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var singleScene by rememberSaveable { mutableStateOf(false) }
    var format by rememberSaveable { mutableStateOf(ReplayExportFormat.PNG) }
    var aspect by rememberSaveable { mutableStateOf(ReplayExportAspect.PORTRAIT_9_16) }
    var selectedSceneId by rememberSaveable(scenes, initialSceneId) {
        mutableStateOf(initialSceneId?.takeIf { id -> scenes.any { it.id == id } } ?: scenes.firstOrNull()?.id)
    }
    var hideTotals by rememberSaveable { mutableStateOf(false) }
    var hideTopTracks by rememberSaveable { mutableStateOf(false) }
    var includeSceneAudio by rememberSaveable(audioMuted) { mutableStateOf(!audioMuted) }
    var activeRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    var savedToGallery by rememberSaveable { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewImage by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewCover by remember { mutableStateOf<Bitmap?>(null) }
    val renderer = remember(context) { AndroidReplayFrameRenderer(context.applicationContext) }

    val copy = remember(snapshot, insight, context) {
        buildRenderCopy(context, snapshot, insight)
    }

    fun clipForExport(song: Song, revealAtMs: Long): ReplaySceneAudioClip {
        val duration = song.durationText.durationMillis()
        val best = bestPartStarts[song.videoId] ?: ReplayBestParts.known(song.videoId)
            ?: ReplayBestPartStart(ReplayBestPart.fallbackMs(duration), ReplayBestPartStart.Source.FALLBACK)
        return ReplaySceneAudioClip(
            videoId = song.videoId,
            localUri = song.localUri,
            startMs = ReplayBestPart.clipSeekMs(best, revealAtMs),
            trackDurationMs = duration,
            playbackSpeed = ReplayExportAudioTimeline.NORMAL_PLAYBACK_SPEED,
        )
    }

    fun songForArtist(title: String): Song? {
        val preferred = plannedClips[ReplaySceneKind.ARTIST]
        return (listOfNotNull(preferred) + snapshot.playableTracks.mapNotNull { it.song }).firstOrNull { song ->
            song.artist.trim().equals(title.trim(), ignoreCase = true) ||
                ListeningStats.primaryArtist(song.artist)?.trim().equals(title.trim(), ignoreCase = true)
        }
    }

    val sceneAudioClips = remember(scenes, plannedClips, bestPartStarts, snapshot) {
        buildMap {
            scenes.forEach { spec ->
                // A live fallback can be unrelated to the item named in the exported frame.
                val planned = plannedClips[spec.kind]
                val song = when (spec.kind) {
                    ReplaySceneKind.TRACK -> snapshot.tracks.firstOrNull()?.song
                    ReplaySceneKind.ARTIST -> snapshot.artists.firstOrNull()?.let { songForArtist(it.title) }
                    ReplaySceneKind.ALBUM -> snapshot.albums.firstOrNull()?.let { album ->
                        (listOfNotNull(planned) + snapshot.playableTracks.mapNotNull { it.song })
                            .firstOrNull { it.albumName?.trim().equals(album.title.trim(), ignoreCase = true) }
                    }
                    ReplaySceneKind.COMEBACK -> planned?.takeIf { it.videoId == snapshot.comeback.value?.trackId }
                    else -> planned
                } ?: return@forEach
                put(spec.kind, clipForExport(song, spec.kind.revealAtMs))
            }
        }
    }

    val basePlan = remember(
        snapshot,
        scenes,
        selectedSceneId,
        singleScene,
        format,
        aspect,
        palette,
        copy,
        hideTotals,
        hideTopTracks,
        sceneAudioClips,
        reduceMotion,
        reduceDynamicBlur,
    ) {
        ReplayRenderPlanBuilder.build(
            planId = "preview_${snapshot.signature.take(12)}_${format.name}_${aspect.name}",
            snapshot = snapshot,
            availableScenes = scenes,
            selectedSceneIds = listOfNotNull(selectedSceneId).takeIf { format == ReplayExportFormat.PNG || singleScene }.orEmpty(),
            format = format,
            aspect = aspect,
            palette = palette,
            copy = copy,
            hideTotals = hideTotals,
            hideTopTracks = hideTopTracks,
            sceneAudioClips = sceneAudioClips,
            reduceMotion = reduceMotion,
            reduceDynamicBlur = reduceDynamicBlur,
        )
    }

    val plan = remember(basePlan, snapshot, bestPartStarts, plannedClips) {
        if (basePlan.format == ReplayExportFormat.PNG) basePlan
        else basePlan.copy(scenes = basePlan.scenes.map { scene ->
            if (!scene.hasCountdown) return@map scene
            val songs = if (scene.kindName == ReplaySceneKind.TRACK.name) {
                snapshot.tracks.take(5).map { it.song }
            } else {
                snapshot.artists.take(5).map { songForArtist(it.title) }
            }
            // Reverse without dropping missing rows. The mixer resolves permitted sources.
            scene.copy(rankAudio = songs.asReversed().map { song -> song?.let { clipForExport(it, 240L) } })
        })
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

    // Render live preview using the exact same renderer and artwork URLs used by the worker.
    LaunchedEffect(plan, selectedSceneId) {
        previewImage = null
        previewCover = null
        val scene = plan.scenes.firstOrNull { it.sceneId == selectedSceneId }
            ?: plan.scenes.firstOrNull()
            ?: return@LaunchedEffect
        val previewW = if (aspect == ReplayExportAspect.PORTRAIT_9_16) 432 else 480
        val previewH = if (aspect == ReplayExportAspect.PORTRAIT_9_16) 768 else 480
        val appContext = context.applicationContext
        val (rendered, cover) = withContext(Dispatchers.Default) {
            val urls = buildList {
                scene.artworkUrl?.takeIf(String::isNotBlank)?.let(::add)
                scene.extraArtworkUrls.forEach { if (it.isNotBlank()) add(it) }
            }.distinct().take(9)
            val loadedArt = HashMap<String, Bitmap>(urls.size)
            if (urls.isNotEmpty()) {
                val loader = SingletonImageLoader.get(appContext)
                withContext(Dispatchers.IO) {
                    urls.forEach { url ->
                        val bmp = withTimeoutOrNull(PREVIEW_ARTWORK_TIMEOUT_MS) {
                            runCatching {
                                val req = ImageRequest.Builder(appContext)
                                    .data(url)
                                    .size(640)
                                    .allowHardware(false)
                                    .build()
                                (loader.execute(req) as? SuccessResult)?.image?.toBitmap()
                            }.getOrNull()
                        }
                        if (bmp != null && !bmp.isRecycled) loadedArt[url] = bmp
                    }
                }
            }
            renderer.renderSceneToBitmap(plan, scene, previewW, previewH, inMemoryArtworks = loadedArt) to
                scene.artworkUrl?.let { loadedArt[it] }
        }
        val old = previewBitmap
        previewCover = cover
        previewBitmap = rendered
        previewImage = rendered.asImageBitmap()
        if (old != null && !old.isRecycled && old !== rendered) old.recycle()
    }

    val verifiedAmbient = ambientSource as? AmbientAudioSource.VerifiedAsset
    val aspectRatio = if (aspect == ReplayExportAspect.PORTRAIT_9_16) 9f / 16f else 1f
    val hasSceneClips = plan.scenes.any { it.audioClip != null || it.rankAudio.any { rank -> rank != null } }
    val useSceneAudio = format == ReplayExportFormat.MP4 && includeSceneAudio && hasSceneClips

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
                    modifier = Modifier.weight(1f),
                    color = palette.primaryInk,
                    fontFamily = ReplayTypographyTokens.DisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                IconButton(
                    onClick = {
                        if (isRunning) {
                            activeRequestId?.let { exportEngine.cancel(it) }
                            activeRequestId = null
                        }
                        onDismiss()
                    },
                    modifier = Modifier.size(ReplayLayoutTokens.MinTouchTarget),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.replay_v2_export_cancel),
                        tint = palette.primaryInk,
                    )
                }
            }

            Text(
                text = plan.periodLabel + " · " + format.name,
                color = ReplayBrand.Rose,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontWeight = FontWeight.Bold,
            )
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
                    val previewScene = plan.scenes.firstOrNull { it.sceneId == selectedSceneId }
                    val zoomTime = remember(img) { Animatable(0f) }
                    LaunchedEffect(img, format, reduceMotion, isRunning, previewScene) {
                        zoomTime.snapTo(0f)
                        if (format == ReplayExportFormat.MP4 && !isRunning && previewScene != null &&
                            (!reduceMotion || previewScene.hasCountdown)) {
                            zoomTime.animateTo(previewScene.durationMs.toFloat(),
                                tween(previewScene.durationMs.toInt(), easing = LinearEasing))
                        }
                    }
                    Image(
                        bitmap = img,
                        contentDescription = stringResource(R.string.replay_v2_export_ready_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            if (previewScene != null && !reduceMotion && format == ReplayExportFormat.MP4) {
                                val kind = ReplaySceneKind.fromStableId(previewScene.kindName) ?: ReplaySceneKind.INTRO
                                val zoom = replayZoom(kind, zoomTime.value, previewScene.durationMs)
                                scaleX = zoom
                                scaleY = zoom
                            }
                        }.drawWithContent {
                            val elapsed = zoomTime.value
                            if (format == ReplayExportFormat.MP4 && previewScene != null &&
                                previewScene.hasCountdown && elapsed >= ReplayTimeline.LIST_MS) {
                                renderer.drawCountdown(plan, previewScene, drawContext.canvas.nativeCanvas,
                                    elapsed, previewCover, size.width, size.height)
                            } else drawContent()
                        },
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

            if (format == ReplayExportFormat.MP4 && scenes.size > 1) {
                FilterChip(
                    selected = singleScene,
                    enabled = !isRunning,
                    onClick = {
                        singleScene = !singleScene
                        savedToGallery = false
                        activeRequestId = null
                    },
                    label = { Text(stringResource(if (singleScene) R.string.premium_replay_single else R.string.premium_replay_full)) },
                )
            }
            if (scenes.size > 1) {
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
                                if (format == ReplayExportFormat.PNG || singleScene) {
                                    savedToGallery = false
                                    activeRequestId = null
                                }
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

            // Audio toggle for MP4 scene tracks, or disclosure pill otherwise.
            if (format == ReplayExportFormat.MP4 && (hasSceneClips || verifiedAmbient != null)) {
                PrivacyToggleRow(
                    label = when {
                        !includeSceneAudio -> stringResource(R.string.replay_v2_export_audio_silent)
                        hasSceneClips -> stringResource(R.string.replay_v2_export_audio_tracks) + " · 1.0×"
                        else -> stringResource(R.string.replay_v2_export_audio_ambient)
                    },
                    checked = includeSceneAudio,
                    enabled = !isRunning,
                    palette = palette,
                    onCheckedChange = {
                        includeSceneAudio = it
                        savedToGallery = false
                        activeRequestId = null
                    },
                )
            } else {
                Text(
                    text = stringResource(R.string.replay_v2_export_audio_silent),
                    color = palette.secondaryInk,
                    fontFamily = ReplayTypographyTokens.BodyFamily,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }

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
                                    plan = if (useSceneAudio) plan else plan.copy(
                                        scenes = plan.scenes.map { it.copy(audioClip = null, rankAudio = emptyList()) },
                                    ),
                                    attachVerifiedAmbientAudio = format == ReplayExportFormat.MP4 &&
                                        includeSceneAudio && !useSceneAudio && verifiedAmbient != null,
                                    ambientAssetPath = verifiedAmbient?.assetPath,
                                    includeSceneAudio = useSceneAudio,
                                ),
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ReplayBrand.Crimson,
                            contentColor = Color.White,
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
                        ReplayExportErrorReason.AUDIO_UNAVAILABLE -> R.string.replay_export_audio_unavailable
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
    context: Context,
    snapshot: ReplaySnapshot,
    insight: ReplayEditorialInsight?,
): ReplayRenderCopy {
    val activeDays = snapshot.days.value?.values?.count { it > 0L } ?: 0
    val totalMs = (snapshot.totalMs.value ?: 0L).coerceAtLeast(0L)
    val totalMinutes = totalMs / 60_000L
    val qualifiedMs = snapshot.qualifiedMs.value ?: 0L
    val plays = (snapshot.plays.value ?: 0L).toInt()
    val discoveryCount = snapshot.discovery.value?.newArtistCount ?: 0
    val streak = snapshot.streak.value
    val streakDays = streak?.days ?: 0
    val comeback = snapshot.comeback.value
    val comebackDays = comeback?.gapDays ?: 0
    val source = snapshot.source.value
    val localPercent = source?.let {
        (100.0 * it.localMs / it.totalMs.coerceAtLeast(1L) + 0.5).toInt().coerceIn(0, 100)
    } ?: 0
    val peakEvolution = snapshot.evolution.value?.maxByOrNull { it.ms }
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
            context.resources.getQuantityString(
                R.plurals.replay_v2_artists_count,
                discoveryCount.coerceAtLeast(1),
                ReplayFormatters.formatCount(discoveryCount.toLong()),
            )
        } else {
            null
        },
        archetypeText = insight?.let { ReplayFormatters.formatArchetype(context, it.archetypeKey) },
        introSubtitle = context.getString(R.string.replay_listening_highlights),
        timeHeroText = if (totalMs >= 60_000L) {
            context.getString(R.string.replay_v2_duration_minutes, totalMinutes.toInt())
        } else {
            context.getString(R.string.replay_v2_duration_seconds, (totalMs / 1_000L).toInt())
        },
        timeQualifiedNote = if (qualifiedMs in 1L until totalMs) {
            context.getString(R.string.replay_v2_qualified_time_note, ReplayFormatters.formatDuration(context, qualifiedMs))
        } else {
            null
        },
        activeDaysHeroText = ReplayFormatters.formatCount(activeDays.toLong()),
        busiestDayTitle = snapshot.busiestDay?.let { context.getString(R.string.replay_v2_moment_top_day) },
        busiestDayValue = snapshot.busiestDay?.let {
            "${ReplayFormatters.formatShortDate(it)} · ${ReplayFormatters.formatDuration(context, snapshot.busiestDayMs)}"
        },
        topArtistDetail = snapshot.artists.firstOrNull()?.let { artist ->
            val pText = context.resources.getQuantityString(
                R.plurals.replay_v2_plays_count,
                artist.plays.coerceAtLeast(1),
                ReplayFormatters.formatCount(artist.plays.toLong()),
            )
            "$pText · ${ReplayFormatters.formatDuration(context, artist.ms)}"
        },
        topTrackDetail = snapshot.tracks.firstOrNull()?.let { track ->
            val pText = context.resources.getQuantityString(
                R.plurals.replay_v2_plays_count,
                track.plays.coerceAtLeast(1),
                ReplayFormatters.formatCount(track.plays.toLong()),
            )
            "$pText · ${ReplayFormatters.formatDuration(context, track.ms)}"
        },
        topAlbumDurationText = snapshot.albums.firstOrNull()?.let { ReplayFormatters.formatDuration(context, it.ms) },
        peakHourSubtitle = snapshot.peakHour?.let { context.getString(R.string.replay_v2_moment_peak_hour) },
        hoursTotalDurationText = snapshot.hours.value?.let { ReplayFormatters.formatDuration(context, it.sum()) },
        evolutionPeakTitle = peakEvolution?.key,
        evolutionPeakValue = peakEvolution?.let { ReplayFormatters.formatDuration(context, it.ms) },
        discoveryHeroText = if (discoveryCount > 0) ReplayFormatters.formatCount(discoveryCount.toLong()) else null,
        comebackDateRange = comeback?.let {
            "${ReplayFormatters.formatShortDate(it.previousDate)} → ${ReplayFormatters.formatShortDate(it.returnDate)}"
        },
        streakHeroText = if (streakDays > 0) ReplayFormatters.formatCount(streakDays.toLong()) else null,
        streakDateRange = streak?.let {
            "${ReplayFormatters.formatShortDate(it.startDate)} – ${ReplayFormatters.formatShortDate(it.endDate)}"
        },
        sourceLocalLabel = source?.let { context.getString(R.string.replay_v2_receipt_source_local) },
        sourceLocalValue = source?.let {
            "${ReplayFormatters.formatDuration(context, it.localMs)} · $localPercent%"
        },
        sourceStreamingLabel = source?.let { context.getString(R.string.replay_v2_receipt_source_streaming) },
        sourceStreamingValue = source?.let {
            "${ReplayFormatters.formatDuration(context, it.streamingMs)} · ${100 - localPercent}%"
        },
        sourceHybridNote = source?.takeIf { it.hasHybridClassification }?.let {
            context.getString(R.string.replay_v2_source_hybrid_note)
        },
        personalitySubtitle = insight?.let {
            context.getString(
                if (it.isLocalRuleFallback) R.string.replay_v2_profile_local_rules else R.string.replay_v2_profile_local_aui,
            )
        },
        personalityEvidenceLabel = context.getString(R.string.replay_v2_profile_evidence_label),
        personalityEvidenceValue = context.getString(
            R.string.replay_v2_profile_signals_count,
            snapshot.personalitySignals.size,
        ),
        finalTopArtistsHeading = context.getString(R.string.replay_v2_section_top_artists),
        finalTopTracksHeading = context.getString(R.string.replay_v2_section_top_tracks),
    )
}

private const val PREVIEW_ARTWORK_TIMEOUT_MS = 4_000L
