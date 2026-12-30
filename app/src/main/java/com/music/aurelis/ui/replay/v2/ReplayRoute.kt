// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2

import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.util.Locale
import com.music.aurelis.data.stats.ListeningStats
import androidx.compose.runtime.produceState
import com.music.aurelis.ui.replay.v2.export.ReplayExportAudioTimeline
import com.music.aurelis.data.stats.ReplayPeriod
import androidx.compose.runtime.saveable.rememberSaveable
import android.widget.Toast
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.graphics.Color
import com.music.aurelis.ui.replay.v2.design.ReplayContrast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.music.aurelis.R
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.durationMillis
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.replay.v2.audio.ReplayAudioController
import com.music.aurelis.ui.replay.v2.audio.ReplayBestPart
import com.music.aurelis.ui.replay.v2.audio.ReplayBestPartStart
import com.music.aurelis.ui.replay.v2.audio.ReplayBestParts
import com.music.aurelis.ui.replay.v2.audio.SilentAmbientAssetProvider
import com.music.aurelis.ui.replay.v2.audio.planSceneClips
import com.music.aurelis.ui.replay.v2.dashboard.ReplayDashboard
import com.music.aurelis.ui.replay.v2.data.ReplayPlaylistPartition
import com.music.aurelis.ui.replay.v2.data.ReplayPlaylistSaveChoice
import com.music.aurelis.ui.replay.v2.data.ReplayPlaylistSaver
import com.music.aurelis.ui.replay.v2.data.partitionReplayPlaylistTracks
import com.music.aurelis.ui.replay.v2.design.ArtworkPaletteResolver
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.design.rememberReplayPalette
import com.music.aurelis.ui.replay.v2.export.ReplayExportEngine
import com.music.aurelis.ui.replay.v2.export.ReplayShareScreen
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAIIntegration
import com.music.aurelis.ui.replay.v2.motion.rememberReplayPerformanceState
import com.music.aurelis.ui.replay.v2.navigation.ReplayActionErrorReason
import com.music.aurelis.ui.replay.v2.navigation.ReplayEffect
import com.music.aurelis.ui.replay.v2.navigation.ReplayIntent
import com.music.aurelis.ui.replay.v2.navigation.ReplayModal
import com.music.aurelis.ui.replay.v2.navigation.ReplaySurface
import com.music.aurelis.ui.replay.v2.navigation.ReplayViewModel
import com.music.aurelis.ui.replay.v2.story.ReplayStoryScreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Single unified entrypoint for `AppRoute.Replay`.
 *
 * Owns the [ReplayViewModel], Experimental Aurelis palette, adaptive performance policy,
 * strictly read-only [ReplayAIIntegration], isolated dual-deck [ReplayAudioController],
 * unified [ReplayExportEngine] preview/worker UI, and provenance-preserving mixed-playlist saving.
 */
@Composable
fun ReplayRoute(
    landing: ReplaySection = ReplaySection.SUMMARY,
    entryPeriod: ReplayPeriod? = null,
    owner: String? = null,
    isMainPlaybackActive: Boolean,
    reduceMotion: Boolean,
    onPlayTracks: (List<Song>) -> Unit,
    onPlaySongRadio: (Song) -> Unit,
    onOpenArtist: (id: String?, name: String) -> Unit,
    onOpenAlbum: (id: String?, title: String, artist: String?, art: String?) -> Unit,
    onSearchGenre: (String) -> Unit,
    onExit: () -> Unit,
    onPauseMainPlayback: () -> Unit = {},
    onRestoreMainPlayback: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** Play the animated story straight away, and leave when it closes instead of showing the dashboard. */
    storyOnly: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val viewModel: ReplayViewModel = viewModel(
        factory = remember(context) { ReplayViewModel.factory(context) },
    )
    val state by viewModel.state.collectAsState()

    val aiIntegration = remember { ReplayAIIntegration() }
    val ambientProvider = remember { SilentAmbientAssetProvider }
    val audioController = remember(context, scope) {
        ReplayAudioController(
            context = context,
            scope = scope,
            ambientProvider = ambientProvider,
        )
    }
    val audioState by audioController.state.collectAsState()
    val exportEngine = remember(context) { ReplayExportEngine(context) }

    var isExporting by remember { mutableStateOf(false) }
    var isHoldingToPause by remember { mutableStateOf(false) }
    var resumeNonce by remember { mutableIntStateOf(0) }
    var pendingPartition by remember { mutableStateOf<ReplayPlaylistPartition?>(null) }
    var pendingPlaylistTitle by remember { mutableStateOf("") }
    val latestMainPlaybackActive by rememberUpdatedState(isMainPlaybackActive)
    val latestExporting by rememberUpdatedState(isExporting)
    val latestOnPauseMainPlayback by rememberUpdatedState(onPauseMainPlayback)
    val latestOnExit by rememberUpdatedState(onExit)
    val restoreMain by rememberUpdatedState(onRestoreMainPlayback)
    LaunchedEffect(state.surface) {
        if (state.surface == ReplaySurface.DASHBOARD) {
            isHoldingToPause = false
            restoreMain()
        }
    }

    val snapshot = state.snapshot
    val insight = remember(snapshot) {
        snapshot?.let { aiIntegration.resolve(it) }
    }
    val palette = rememberReplayPalette(
        artworkUrl = when (state.activeScene?.kind) {
            ReplaySceneKind.TRACK -> snapshot?.tracks?.firstOrNull()?.artworkUrl
            ReplaySceneKind.ARTIST -> snapshot?.artists?.firstOrNull()?.artworkUrl
            ReplaySceneKind.ALBUM -> snapshot?.albums?.firstOrNull()?.artworkUrl
            else -> null
        }?.takeIf { it.isNotBlank() }
            ?: snapshot?.hero?.artworkUrl?.takeIf { it.isNotBlank() }
            ?: snapshot?.tracks?.firstOrNull { !it.artworkUrl.isNullOrBlank() }?.artworkUrl,
        revision = snapshot?.revisionKey ?: "v1",
    )
    val dashboardPalette = rememberReplayPalette(
        artworkUrl = snapshot?.tracks?.firstOrNull()?.artworkUrl ?: snapshot?.hero?.artworkUrl,
        revision = snapshot?.revisionKey ?: "v1",
    )
    val dashboardAccent = if (dashboardPalette.derivedFromArtwork) dashboardPalette.accent
        else ReplayContrast.ensureMinContrast(ReplayBrand.Rose, dashboardPalette.background)
    ReplayImmersiveMode(state.surface == ReplaySurface.STORIES && state.modal == ReplayModal.NONE && state.query != null)
    val perf = rememberReplayPerformanceState(
        userReducedMotion = reduceMotion,
        exporting = isExporting,
    )

    val plannedClips = remember(snapshot?.signature, state.scenes) {
        if (snapshot != null) planSceneClips(snapshot, state.scenes) else emptyMap()
    }
    val bestPartStarts = remember(snapshot?.signature) {
        mutableStateMapOf<String, ReplayBestPartStart>()
    }

    val resources = LocalResources.current
    val noPlayableLabel = stringResource(R.string.replay_v2_local_unavailable)
    val playlistSaveFailedLabel = stringResource(R.string.replay_v2_playlist_save_failed)
    val streamingSuffixLabel = stringResource(R.string.replay_v2_playlist_suffix_streaming)
    val localSuffixLabel = stringResource(R.string.replay_v2_playlist_suffix_local)
    val periodLabel = stringResource(
        when (state.selectedPeriod) {
            com.music.aurelis.data.stats.ReplayPeriod.TODAY -> R.string.replay_v2_period_today
            com.music.aurelis.data.stats.ReplayPeriod.THIS_WEEK -> R.string.replay_v2_period_week
            com.music.aurelis.data.stats.ReplayPeriod.THIS_MONTH -> R.string.replay_v2_period_month
            com.music.aurelis.data.stats.ReplayPeriod.THIS_YEAR -> R.string.replay_v2_period_year
            com.music.aurelis.data.stats.ReplayPeriod.ALL_TIME -> R.string.replay_v2_period_all_time
        },
    )
    val playlistTitleTemplate = stringResource(R.string.replay_v2_playlist_title, periodLabel)
    val savedSingleTemplate = stringResource(R.string.replay_v2_playlist_saved, playlistTitleTemplate)

    fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun executePlaylistSave(
        partition: ReplayPlaylistPartition,
        title: String,
        choice: ReplayPlaylistSaveChoice,
    ) {
        scope.launch {
            val result = ReplayPlaylistSaver.save(
                context = context,
                baseTitle = title,
                streamingSuffix = streamingSuffixLabel,
                localSuffix = localSuffixLabel,
                partition = partition,
                choice = choice,
            )
            if (!result.succeeded) {
                showToast(playlistSaveFailedLabel)
            } else {
                val msg = when {
                    result.savedStreamingCount > 0 && result.savedLocalM3uCount > 0 ->
                        resources.getString(
                            R.string.replay_v2_playlist_saved_split,
                            result.savedStreamingCount,
                            result.savedLocalM3uCount,
                        )
                    result.savedLocalM3uCount > 0 ->
                        resources.getString(
                            R.string.replay_v2_playlist_saved_local,
                            result.savedLocalM3uCount,
                            result.localM3uName.orEmpty(),
                        )
                    else -> savedSingleTemplate
                }
                showToast(msg)
            }
        }
    }

    // Keep normal playback running while browsing statistics.
    var entered by rememberSaveable { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf(landing) }
    LaunchedEffect(viewModel) {
        if (!entered || viewModel.state.value.query == null) {
            viewModel.controller.enterDashboard(entryPeriod)
            entered = true
            if (storyOnly) {
                viewModel.state.first { !it.loading }
                latestOnPauseMainPlayback()
                viewModel.controller.handleIntent(ReplayIntent.StartStory)
            }
        }
        if (storyOnly) {
            // Every way out of the story lands on the dashboard state; here that means close.
            viewModel.state.first {
                !it.loading && it.surface == ReplaySurface.DASHBOARD && it.modal == ReplayModal.NONE
            }
            restoreMain()
            latestOnExit()
        }
    }
    fun navigateBack() {
        when {
            state.modal != ReplayModal.NONE -> viewModel.dispatch(ReplayIntent.BackPressed)
            state.surface == ReplaySurface.DASHBOARD -> viewModel.dispatch(ReplayIntent.Close)
            else -> viewModel.dispatch(ReplayIntent.OpenDashboard)
        }
    }

    LaunchedEffect(isMainPlaybackActive, isExporting) {
        audioController.updateEnvironment(
            mainPlaybackActive = isMainPlaybackActive,
            screenVisible = true,
            exporting = isExporting,
        )
    }

    // Resolve best-part offsets (heatmap -> synced lyrics -> fallback) in bounded concurrency.
    LaunchedEffect(plannedClips, state.surface, state.modal) {
        if (state.surface == ReplaySurface.DASHBOARD && state.modal == ReplayModal.NONE) return@LaunchedEffect
        if (plannedClips.isEmpty()) return@LaunchedEffect
        val orderedSongs = (plannedClips.values.filterNotNull() + snapshot?.playableTracks.orEmpty().take(5).mapNotNull { it.song }).distinctBy { it.videoId }
        val gate = Semaphore(3)
        orderedSongs.forEach { song ->
            ReplayBestParts.known(song.videoId)?.let { bestPartStarts[song.videoId] = it }
            launch {
                if (song.videoId in bestPartStarts) return@launch
                gate.withPermit {
                    bestPartStarts[song.videoId] = ReplayBestParts.startFor(context.applicationContext, song)
                }
            }
        }
    }

    // Drive three-deck crossfading and next-scene preloading off active scene transitions.
    LaunchedEffect(
        state.activeScene?.id,
        state.sceneTransitionNonce,
        state.surface,
        state.modal,
        isMainPlaybackActive,
        plannedClips,
        resumeNonce,
    ) {
        val activeScene = state.activeScene
        if (state.surface != ReplaySurface.STORIES ||
            state.modal != ReplayModal.NONE ||
            activeScene == null ||
            isMainPlaybackActive
        ) {
            audioController.stopStory()
            return@LaunchedEffect
        }
        fun clip(scene: com.music.aurelis.ui.replay.v2.story.SceneSpec, song: Song, rank: Boolean = false): Pair<Song, Long> {
            val duration = song.durationText.durationMillis()
            val best = bestPartStarts[song.videoId] ?: ReplayBestParts.known(song.videoId)
                ?: ReplayBestPartStart(ReplayBestPart.fallbackMs(duration), ReplayBestPartStart.Source.FALLBACK)
            return song to ReplayExportAudioTimeline.clampClipStartMs(
                ReplayBestPart.clipSeekMs(best, if (rank) 240L else scene.kind.revealAtMs), if (rank) ReplayTimeline.STEP_MS else scene.durationMs, duration,
            )
        }
        val preferred = plannedClips[activeScene.kind]
        if (preferred != null && preferred.videoId !in bestPartStarts) {
            kotlinx.coroutines.withTimeoutOrNull(240L) {
                while (preferred.videoId !in bestPartStarts) delay(20L)
            }
        }
        val options = (listOfNotNull(preferred) + snapshot?.playableTracks.orEmpty().mapNotNull { it.song })
            .distinctBy { it.videoId }
        val ahead = state.scenes.drop(state.activeSceneIndex + 1).mapNotNull { scene ->
            plannedClips[scene.kind]?.let { clip(scene, it) }
        }.distinctBy { it.first.videoId }.take(2)
        val rankSongs = when (activeScene.kind) {
            com.music.aurelis.ui.replay.v2.story.ReplaySceneKind.TRACK -> snapshot?.tracks.orEmpty().take(5).map { it.song }
            com.music.aurelis.ui.replay.v2.story.ReplaySceneKind.ARTIST -> snapshot?.artists.orEmpty().take(5).map { row ->
                options.firstOrNull { it.artist.equals(row.title, ignoreCase = true) }
            }
            else -> emptyList()
        }
        val cues = rankSongs.reversed().takeIf { it.size > 1 }.orEmpty().mapIndexedNotNull { i, song ->
            song?.let { ReplayTimeline.cue(i) to it }
        }
        fun elapsed() = viewModel.sceneClock.elapsedUs / 1000L
        var playing: kotlinx.coroutines.Job? = null
        for ((cue, song) in listOf(0L to preferred) + cues) {
            while (elapsed() < cue || isHoldingToPause) delay(25L)
            if (cues.any { it.first > cue && it.first <= elapsed() }) continue
            playing?.cancelAndJoin()
            val next = cues.filter { it.first > cue }.take(2).map { clip(activeScene, it.second, true) }
            val choices = (listOfNotNull(song) + options).distinctBy { it.videoId }
            playing = launch {
                audioController.playStory(choices.map { clip(activeScene, it, cue > 0L) }, (next + ahead).take(2),
                    elapsedMs = { (elapsed() - cue).coerceAtLeast(0L) },
                    frozen = { isHoldingToPause })
            }
        }
        playing?.join()
    }

    LaunchedEffect(state.paused, state.surface, state.modal, isExporting) {
        val shouldHold = state.paused ||
            state.surface != ReplaySurface.STORIES ||
            state.modal != ReplayModal.NONE ||
            isExporting
        audioController.setHeldOrPaused(shouldHold)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ReplayEffect.PlayTracks -> onPlayTracks(effect.songs)
                is ReplayEffect.SavePlaylistRequested -> {
                    val activeSnapshot = viewModel.state.value.snapshot ?: return@collect
                    val partition = partitionReplayPlaylistTracks(activeSnapshot)
                    if (!partition.hasAnySaveable) {
                        showToast(noPlayableLabel)
                    } else if (partition.isMixed) {
                        pendingPlaylistTitle = playlistTitleTemplate
                        pendingPartition = partition
                    } else {
                        val choice = if (partition.streamingSongs.isNotEmpty()) {
                            ReplayPlaylistSaveChoice.STREAMING_ONLY
                        } else {
                            ReplayPlaylistSaveChoice.LOCAL_M3U_ONLY
                        }
                        executePlaylistSave(partition, playlistTitleTemplate, choice)
                    }
                }
                is ReplayEffect.OpenExportRequested -> Unit
                is ReplayEffect.ActionRejected -> {
                    if (effect.reason == ReplayActionErrorReason.NO_PLAYABLE_TRACKS) {
                        showToast(noPlayableLabel)
                    }
                }
                ReplayEffect.NavigateBack -> { restoreMain(); onExit() }
            }
        }
    }

    DisposableEffect(lifecycleOwner, audioController) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    viewModel.dispatch(ReplayIntent.OnAppBackgrounded)
                    audioController.updateEnvironment(screenVisible = false)
                    audioController.release()
                }
                Lifecycle.Event.ON_START -> {
                    audioController.updateEnvironment(
                        mainPlaybackActive = latestMainPlaybackActive,
                        screenVisible = true,
                        exporting = latestExporting,
                    )
                    resumeNonce += 1
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.dispatch(ReplayIntent.OnAppBackgrounded)
            audioController.release()
            ArtworkPaletteResolver.clearCache()
        }
    }

    BackHandler(enabled = true) {
        if (pendingPartition != null) {
            pendingPartition = null
        } else {
            navigateBack()
        }
    }

    when {
        state.modal == ReplayModal.EXPORT_PREVIEW && snapshot != null -> {
            val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
            ReplayShareScreen(
                snapshot = snapshot,
                scenes = state.scenes,
                initialSceneId = state.sceneId,
                palette = palette,
                insight = insight,
                ambientSource = ambientProvider.resolve(),
                exportEngine = exportEngine,
                onExportActiveChange = { active -> isExporting = active },
                onDismiss = { viewModel.dispatch(ReplayIntent.CloseExport) },
                plannedClips = plannedClips,
                bestPartStarts = bestPartStarts.toMap(),
                audioMuted = audioState.muted,
                reduceMotion = perf.reducedMotion,
                reduceDynamicBlur = reduceDynamicBlur,
                modifier = modifier.fillMaxSize(),
            )
        }
        storyOnly && state.surface == ReplaySurface.DASHBOARD && state.error == null && !state.loading -> Unit
        state.surface == ReplaySurface.DASHBOARD && state.error == null && !state.loading -> {
            ReplayDashboard(
                owner = owner,
                landing = destination,
                reducedMotion = perf.reducedMotion,
                onLandingHandled = { destination = ReplaySection.SUMMARY },
                state = state,
                palette = dashboardPalette.copy(
                    accent = dashboardAccent,
                    accentInk = ReplayContrast.bestInkOn(dashboardAccent),
                ),
                insight = insight,
                onIntent = { intent ->
                    if (intent == ReplayIntent.StartStory || intent == ReplayIntent.CloseDashboard) {
                        latestOnPauseMainPlayback()
                    }
                    if (intent == ReplayIntent.CloseDashboard) viewModel.dispatch(ReplayIntent.Resume)
                    viewModel.dispatch(intent)
                },
                onPlaySong = onPlaySongRadio,
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum,
                onSearchGenre = onSearchGenre,
                modifier = modifier.fillMaxSize(),
            )
        }
        else -> {
            val memberSince by produceState<String?>(initialValue = null) {
                value = withContext(Dispatchers.IO) {
                    ListeningStats.months().minOrNull()?.let {
                        "%02d/%02d".format(Locale.ROOT, it.monthValue, it.year % 100)
                    }
                }
            }
            ReplayStoryScreen(
                holder = owner.orEmpty(),
                memberSince = memberSince,
                state = state,
                palette = palette,
                insight = insight,
                perf = perf,
                audioState = audioState,
                sceneClock = viewModel.sceneClock,
                onIntent = { intent ->
                    if (intent == ReplayIntent.Close) navigateBack() else viewModel.dispatch(intent)
                },
                onToggleMute = { audioController.toggleMute() },
                onHoldingChange = { isHoldingToPause = it },
                sceneArtworkUrl = state.activeScene?.let { plannedClips[it.kind]?.thumbnailUrl },
                modifier = modifier.fillMaxSize(),
            )
        }
    }

    val partitionToConfirm = pendingPartition
    if (partitionToConfirm != null) {
        ReplayMixedPlaylistDialog(
            partition = partitionToConfirm,
            palette = palette,
            onChoice = { choice ->
                val title = pendingPlaylistTitle
                pendingPartition = null
                executePlaylistSave(partitionToConfirm, title, choice)
            },
            onDismiss = { pendingPartition = null },
        )
    }
}

@Composable
private fun ReplayMixedPlaylistDialog(
    partition: ReplayPlaylistPartition,
    palette: com.music.aurelis.ui.replay.v2.design.ReplayPalette,
    onChoice: (ReplayPlaylistSaveChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfaceElevated,
        titleContentColor = palette.primaryInk,
        textContentColor = palette.secondaryInk,
        title = {
            Text(
                text = stringResource(R.string.replay_v2_playlist_mixed_title),
                fontFamily = ReplayTypographyTokens.DisplayFamily,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.replay_v2_playlist_mixed_body,
                        partition.streamingSongs.size,
                        partition.localSongs.size,
                    ),
                    fontFamily = ReplayTypographyTokens.BodyFamily,
                )
                if (partition.unresolvedLocalCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.replay_v2_playlist_unresolved_note,
                            partition.unresolvedLocalCount,
                        ),
                        fontFamily = ReplayTypographyTokens.BodyFamily,
                        color = palette.primaryInk,
                    )
                }
                Button(
                    onClick = { onChoice(ReplayPlaylistSaveChoice.BOTH_SEPARATED) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.accentInk,
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                ) {
                    Text(stringResource(R.string.replay_v2_playlist_save_both))
                }
                OutlinedButton(
                    onClick = { onChoice(ReplayPlaylistSaveChoice.STREAMING_ONLY) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                ) {
                    Text(stringResource(R.string.replay_v2_playlist_save_streaming), color = palette.primaryInk)
                }
                OutlinedButton(
                    onClick = { onChoice(ReplayPlaylistSaveChoice.LOCAL_M3U_ONLY) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                ) {
                    Text(stringResource(R.string.replay_v2_playlist_save_local), color = palette.primaryInk)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = ReplayLayoutTokens.MinTouchTarget),
            ) {
                Text(stringResource(R.string.replay_v2_export_cancel), color = palette.primaryInk)
            }
        },
    )
}



/** Scope immersive mode to the story; restore previous bar visibility for dashboard/export/exit. */
@Composable
private fun ReplayImmersiveMode(enabled: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    DisposableEffect(view, context, enabled) {
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()
        if (!enabled || activity == null) {
            onDispose { }
        } else {
            val controller = WindowCompat.getInsetsController(activity.window, view)
            val status = WindowInsetsCompat.Type.statusBars()
            val navigation = WindowInsetsCompat.Type.navigationBars()
            val currentInsets = ViewCompat.getRootWindowInsets(view)
            val statusVisible = currentInsets?.isVisible(status) ?: true
            val navigationVisible = currentInsets?.isVisible(navigation) ?: true
            val previousBehavior = controller.systemBarsBehavior
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(status or navigation)
            onDispose {
                controller.systemBarsBehavior = previousBehavior
                if (statusVisible) controller.show(status) else controller.hide(status)
                if (navigationVisible) controller.show(navigation) else controller.hide(navigation)
            }
        }
    }
}
