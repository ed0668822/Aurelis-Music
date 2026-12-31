// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story

import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.music.aurelis.ui.replay.v2.ReplayCurtain
import androidx.compose.ui.graphics.Brush
import com.music.aurelis.ui.replay.v2.replayZoom
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import com.music.aurelis.ui.replay.v2.design.rememberReplayPalette
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.DisposableEffect
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.replay.v2.audio.ReplayAudioUiState
import com.music.aurelis.ui.replay.v2.data.ReplayPeriodSpec
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.motion.HapticBeats
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.ReplayHapticPriority
import com.music.aurelis.ui.replay.v2.motion.ReplayHapticsCoalescer
import com.music.aurelis.ui.replay.v2.motion.ReplayPerformanceState
import com.music.aurelis.ui.replay.v2.motion.ReplaySceneClock
import com.music.aurelis.ui.replay.v2.motion.SlideClock
import com.music.aurelis.ui.replay.v2.motion.toReplayHapticPriority
import com.music.aurelis.ui.replay.v2.navigation.ReplayError
import com.music.aurelis.ui.replay.v2.navigation.ReplayIntent
import com.music.aurelis.ui.replay.v2.navigation.ReplayUiState
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayOrbitBackdrop
import com.music.aurelis.ui.replay.v2.story.scenes.ReplaySceneContent
import kotlinx.coroutines.delay

/**
 * Fullscreen Experimental Aurelis Stories shell driven by a single monotonic [ReplaySceneClock].
 *
 * The clock drives progress bars, scene motion layers, haptic beats, hold-to-pause, and audio sync
 * together while keeping per-frame ticks inside [elapsedUsState] (never semantic StateFlow).
 */
@Composable
fun ReplayStoryScreen(
    state: ReplayUiState,
    palette: ReplayPalette,
    insight: ReplayEditorialInsight?,
    perf: ReplayPerformanceState,
    audioState: ReplayAudioUiState,
    sceneClock: ReplaySceneClock,
    onIntent: (ReplayIntent) -> Unit,
    onToggleMute: () -> Unit,
    onHoldingChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    sceneArtworkUrl: String? = null,
    holder: String = "",
    memberSince: String? = null,
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val viewConfig = LocalViewConfiguration.current
    val haptics = rememberHaptics()
    val coalescer = remember { ReplayHapticsCoalescer() }
    val elapsedUsState = remember(state.activeScene?.id, state.sceneTransitionNonce) {
        mutableLongStateOf(sceneClock.elapsedUs)
    }

    var isHolding by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(false) }
    var rate by remember(sceneClock) { mutableStateOf(1f) }
    SideEffect { sceneClock.setStoryRate(rate) }
    val accessibility = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var exploring by remember(accessibility) { mutableStateOf(accessibility?.isTouchExplorationEnabled == true) }
    DisposableEffect(accessibility) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { exploring = it }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        onDispose { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }
    val reducedMotion = perf.reducedMotion || exploring
    val showTools = controls || state.paused || exploring
    LaunchedEffect(controls, state.paused, state.activeSceneIndex, isHolding) {
        if (controls && !state.paused && !isHolding) {
            delay(3200L)
            controls = false
        }
    }
    val latestPaused by rememberUpdatedState(state.paused)
    val latestOnIntent by rememberUpdatedState(onIntent)
    val latestOnHoldingChange by rememberUpdatedState(onHoldingChange)

    val activeScene = state.activeScene
    val activeDurationUs = (activeScene?.durationMs ?: 0L) * 1_000L
    val binding = LocalReplayRank.current
    val globalRank = binding?.takeIf { it.signature.isNotBlank() && it.signature == state.snapshot?.signature }
        ?.let { replayGlobalRank(it.scope, it.result) }
    val beats = remember(activeScene?.id, state.sceneTransitionNonce, reducedMotion) { HapticBeats() }

    var lastSceneIndex by remember { mutableIntStateOf(state.activeSceneIndex.coerceAtLeast(0)) }
    val forward = state.activeSceneIndex >= lastSceneIndex
    SideEffect {
        if (state.activeSceneIndex >= 0) {
            lastSceneIndex = state.activeSceneIndex
        }
    }

    // Hold freezes visual time and upcoming cues, leaving the current track playing.
    LaunchedEffect(isHolding, state.paused) {
        latestOnHoldingChange(isHolding)
        if (isHolding) {
            sceneClock.pause()
        }
    }

    LaunchedEffect(activeScene?.id, state.sceneTransitionNonce, reducedMotion, state.paused, isHolding, state.loading, state.empty, perf.targetFps) {
        elapsedUsState.longValue = sceneClock.elapsedUs
        if (activeScene == null || state.loading || state.empty || state.paused || isHolding) return@LaunchedEffect
        // Reconcile the clock after a reload even if paused/holding did not change.
        // The old effect could resume before reset(), leaving a live frame loop on a paused clock.
        sceneClock.resume()
        val minFrameStepNs = if (perf.targetFps <= 30) 32_000_000L else 0L
        var lastDispatchNs = 0L
        var lastBeatMs = if (sceneClock.elapsedUs <= 0L) -1f else sceneClock.elapsedUs / 1_000f
        while (true) {
            val frameNs = withFrameNanos { it }
            if (minFrameStepNs > 0L && lastDispatchNs != 0L && frameNs - lastDispatchNs < minFrameStepNs) {
                continue
            }
            lastDispatchNs = frameNs
            val updated = sceneClock.onFrame(frameNs)
            elapsedUsState.longValue = updated
            val nowMs = updated / 1_000f
            val hit = beats.strongestBetween(lastBeatMs, nowMs)
            lastBeatMs = nowMs
            if (hit != null) {
                coalescer.enqueue(
                    priority = hit.toReplayHapticPriority(),
                    haptic = hit,
                    reducedMotion = reducedMotion,
                )
                coalescer.flushFrame(System.currentTimeMillis(), haptics)
            }
            if (sceneClock.isCompleted) {
                if (activeScene.autoAdvance) {
                    latestOnIntent(ReplayIntent.Next)
                } else if (activeScene.kind == ReplaySceneKind.FINAL) {
                    // Keep the landed summary and share CTA visible, without extending the exported video.
                    // Pause, hold, export and backgrounding cancel this countdown; on return the user
                    // receives a fresh uninterrupted minute.
                    delay(FINAL_SHARE_HOLD_MS)
                    if (!latestPaused && !isHolding) latestOnIntent(ReplayIntent.OpenDashboard)
                }
                break
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(palette.background)) {
        val musicArtwork = sceneArtworkUrl ?: state.snapshot?.hero?.artworkUrl
        val musicPalette = rememberReplayPalette(musicArtwork)
        ReplayOrbitBackdrop(
            palette = if (musicPalette.derivedFromArtwork) musicPalette else palette,
            profile = perf.profile,
            reducedMotion = reducedMotion,
            elapsedUsProvider = { elapsedUsState.longValue },
            durationUs = activeDurationUs,
            kind = activeScene?.kind,
            peakHour = state.snapshot?.peakHour,
        )
        ReplayMusicBackdrop(
            artworkUrl = musicArtwork,
            scrim = palette.background,
            reducedMotion = reducedMotion,
            elapsedUsProvider = { elapsedUsState.longValue },
        )

        if (activeScene?.kind == ReplaySceneKind.FINAL) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(ReplayBrand.Ink, Color(0xF5401428), ReplayBrand.Ink),
                    ),
                ),
            )
        }

        when {
            state.loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                    ReplayCloseButton(
                        palette = palette,
                        onClick = { onIntent(ReplayIntent.Close) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(16.dp),
                    )
                }
            }
            state.error is ReplayError.DataLoadFailed -> {
                ReplayErrorState(
                    message = stringResource(R.string.replay_v2_error_load_body),
                    palette = palette,
                    onRetry = { onIntent(ReplayIntent.Retry) },
                    onBack = { onIntent(ReplayIntent.Close) },
                )
            }
            state.empty || state.snapshot == null || activeScene == null || insight == null -> {
                ReplayEmptyState(
                    selectedPeriod = state.selectedPeriod,
                    palette = palette,
                    onSelectPeriod = { onIntent(ReplayIntent.SelectPeriod(it)) },
                    onBack = { onIntent(ReplayIntent.Close) },
                )
            }
            else -> {
                val touchSlopPx = viewConfig.touchSlop
                val scroll = androidx.compose.runtime.key(activeScene.id, state.sceneTransitionNonce) {
                    rememberScrollState()
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(layoutDirection, activeScene.id, state.sceneTransitionNonce, reducedMotion) {
                            detectTapGestures(
                                onPress = {
                                    isHolding = true
                                    sceneClock.pause()
                                    latestOnHoldingChange(true)
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        isHolding = false
                                        latestOnHoldingChange(false)
                                        if (!latestPaused) sceneClock.resume()
                                    }
                                },
                                onLongPress = {
                                    // Haptic cue only: releasing automatically resumes playback.
                                    coalescer.enqueue(ReplayHapticPriority.TAP, Haptic.HoldPause, reducedMotion)
                                    coalescer.flushFrame(System.currentTimeMillis(), haptics)
                                },
                                onTap = { offset ->
                                    val isLeft = offset.x < size.width * 0.36f
                                    val isRight = offset.x > size.width * 0.64f
                                    val goPrevious = if (layoutDirection == LayoutDirection.Rtl) isRight else isLeft
                                    val goNext = if (layoutDirection == LayoutDirection.Rtl) isLeft else isRight
                                    if (goPrevious) {
                                        coalescer.enqueue(ReplayHapticPriority.TICK, Haptic.SkipPrevious, reducedMotion)
                                        coalescer.flushFrame(System.currentTimeMillis(), haptics)
                                        onIntent(ReplayIntent.Previous)
                                    } else if (goNext) {
                                        coalescer.enqueue(ReplayHapticPriority.TICK, Haptic.SkipNext, reducedMotion)
                                        coalescer.flushFrame(System.currentTimeMillis(), haptics)
                                        onIntent(ReplayIntent.Next)
                                    } else {
                                        controls = !controls
                                    }
                                },
                            )
                        }
                        .pointerInput(layoutDirection, touchSlopPx) {
                            var totalX = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { totalX = 0f },
                                onHorizontalDrag = { _, dragAmount -> totalX += dragAmount },
                                onDragEnd = {
                                    if (kotlin.math.abs(totalX) > touchSlopPx * 4f) {
                                        val forwardSwipe = if (layoutDirection == LayoutDirection.Rtl) totalX > 0f else totalX < 0f
                                        onIntent(if (forwardSwipe) ReplayIntent.Next else ReplayIntent.Previous)
                                    }
                                },
                            )
                        }
                        .pointerInput(scroll, touchSlopPx, exploring) {
                            if (exploring) return@pointerInput
                            // Observe without consuming. A drag starting below the top of the scene
                            // belongs to its scroll view, even if it reaches the top.
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                if (scroll.canScrollBackward || scroll.isScrollInProgress) return@awaitEachGesture
                                while (true) {
                                    val change = awaitPointerEvent(PointerEventPass.Initial)
                                        .changes.singleOrNull() ?: break
                                    val delta = change.position - down.position
                                    if (change.id != down.id || delta.y < -touchSlopPx ||
                                        (kotlin.math.abs(delta.x) > touchSlopPx && kotlin.math.abs(delta.x) > delta.y)
                                    ) break
                                    if (!change.pressed) {
                                        if (delta.y > touchSlopPx * 5f) latestOnIntent(ReplayIntent.OpenDashboard)
                                        break
                                    }
                                }
                            }
                        },
                ) {
                Box(Modifier.fillMaxSize()) {


                        // Fade-through transitions between scenes (crossfade under reduced motion).
                        Box(
                            modifier = Modifier
                                .fillMaxSize().statusBarsPadding().navigationBarsPadding().displayCutoutPadding()
                                .padding(
                                    top = 80.dp,
                                    bottom = when {
                                        showTools -> ReplayLayoutTokens.MinTouchTarget + 24.dp
                                        activeScene.kind == ReplaySceneKind.FINAL -> 0.dp
                                        else -> 64.dp
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                targetState = activeScene to state.sceneTransitionNonce,
                                contentKey = { (scene, nonce) -> scene.id to nonce },
                                transitionSpec = {
                                    replaySceneTransition(targetState.first.kind, forward, reducedMotion)
                                },
                                label = "replay-scene",
                            ) { (shownScene, nonce) ->
                                val isLive = shownScene.id == activeScene.id && nonce == state.sceneTransitionNonce
                                val sceneScroll = remember { scroll }
                                val slideClock = remember(isLive, reducedMotion, beats, shownScene.durationMs) {
                                    if (isLive && !reducedMotion) {
                                        SlideClock({ elapsedUsState.longValue / 1_000f }, reduceMotion = false, beats = beats)
                                    } else {
                                        // Static and outgoing scenes use the final frame without scheduling haptics.
                                        SlideClock({ shownScene.durationMs.toFloat() }, reducedMotion, null)
                                    }
                                }
                                val curtain = remember(shownScene.id) { ReplayCurtain() }
                                CompositionLocalProvider(LocalSlideClock provides slideClock) {
                                    ReplaySceneContent(
                                        scene = shownScene,
                                        scrollState = sceneScroll,
                                        modifier = Modifier.drawWithContent {
                                            drawContent()
                                            if (isLive && !slideClock.reduceMotion) {
                                                curtain.draw(drawContext.canvas.nativeCanvas, size.width, size.height,
                                                    shownScene.kind, slideClock.elapsed(), if (shownScene.autoAdvance) shownScene.durationMs else Long.MAX_VALUE,
                                                    palette.background.toArgb(), palette.accent.toArgb())
                                            }
                                        }.graphicsLayer {
                                            if (!slideClock.reduceMotion) {
                                                val zoom = replayZoom(shownScene.kind, slideClock.elapsed(), shownScene.durationMs)
                                                scaleX = zoom
                                                scaleY = zoom
                                            }
                                        },
                                        snapshot = state.snapshot,
                                        palette = palette,
                                        insight = insight,
                                        profile = perf.profile,
                                        reducedMotion = reducedMotion,
                                        elapsedUsProvider = { (slideClock.elapsed() * 1_000f).toLong() },
                                        onPlayTop = { onIntent(ReplayIntent.PlayTop) },
                                        onSavePlaylist = { onIntent(ReplayIntent.SavePlaylist) },
                                        onOpenDashboard = { onIntent(ReplayIntent.OpenDashboard) },
                                        onExport = { onIntent(ReplayIntent.Export) },
                                        holder = holder,
                                        memberSince = memberSince,
                                        globalRank = globalRank,
                                    )
                                }
                            }
                    }
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(top = 26.dp, start = 20.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = ReplayFormatters.formatPeriodLabel(context, state.selectedPeriod),
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (globalRank != null && activeScene.kind != ReplaySceneKind.FINAL) ReplayTopBadge(
                            rank = globalRank,
                            palette = palette,
                            reducedMotion = reducedMotion,
                        )
                        if (showTools) {
                            IconButton(
                                onClick = { rate = when (rate) { 1f -> 1.25f; 1.25f -> 0.75f; else -> 1f } },
                                modifier = Modifier.size(52.dp).background(Color.Black.copy(alpha = 0.68f), CircleShape),
                            ) {
                                Text(text = "${rate}×", color = Color.White, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        ReplayCloseButton(palette = palette, onClick = { onIntent(ReplayIntent.Close) })
                    }
                        Column(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                                .background(if (showTools) Color.Black.copy(alpha = 0.54f) else Color.Transparent)
                                .statusBarsPadding().displayCutoutPadding(),
                            horizontalAlignment = Alignment.End,
                        ) {
                        val progressDesc = stringResource(
                            R.string.replay_v2_progress_desc,
                            state.activeSceneIndex + 1,
                            state.scenes.size,
                        )
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .height(4.dp)
                                .semantics { contentDescription = progressDesc },
                        ) {
                            val count = state.scenes.size.coerceAtLeast(1)
                            val gap = 4.dp.toPx()
                            val segWidth = (size.width - gap * (count - 1)) / count
                            val activeIdx = state.activeSceneIndex
                            val activeProgress = if (activeDurationUs > 0L) {
                                (elapsedUsState.longValue.toFloat() / activeDurationUs.toFloat()).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                            for (i in 0 until count) {
                                val rtl = layoutDirection == LayoutDirection.Rtl
                                val left = (if (rtl) count - i - 1 else i) * (segWidth + gap)
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.24f),
                                    topLeft = Offset(left, 0f),
                                    size = Size(segWidth, size.height),
                                    cornerRadius = CornerRadius(size.height / 2f),
                                )
                                val fill = when {
                                    i < activeIdx -> 1f
                                    i == activeIdx -> activeProgress
                                    else -> 0f
                                }
                                if (fill > 0f) {
                                    drawRoundRect(
                                        color = if (i == activeIdx) ReplayBrand.Rose else Color.White,
                                        topLeft = Offset(if (rtl) left + segWidth * (1f - fill) else left, 0f),
                                        size = Size(segWidth * fill, size.height),
                                        cornerRadius = CornerRadius(size.height / 2f),
                                    )
                                }
                            }
                        }
                        }
                    if (!showTools && activeScene.kind != ReplaySceneKind.FINAL) {
                        Button(
                            onClick = { onIntent(ReplayIntent.Export) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ReplayBrand.Crimson,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                                .padding(bottom = 12.dp),
                        ) {
                            Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.replay_v2_action_export), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (showTools) {
                        Row(
                            modifier = Modifier.align(Alignment.BottomCenter)
                                .background(Color.Black.copy(alpha = 0.78f)).navigationBarsPadding()
                                .fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(
                                    onClick = { onIntent(ReplayIntent.Previous) },
                                    enabled = state.activeSceneIndex > 0,
                                    modifier = Modifier
                                        .size(ReplayLayoutTokens.MinTouchTarget)
                                        .clip(CircleShape)
                                        .background(palette.surface.copy(alpha = 0.80f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                        contentDescription = stringResource(R.string.replay_v2_action_previous),
                                        tint = palette.primaryInk,
                                    )
                                }
                                IconButton(
                                    onClick = { onIntent(if (state.paused) ReplayIntent.Resume else ReplayIntent.Pause) },
                                    modifier = Modifier
                                        .size(ReplayLayoutTokens.MinTouchTarget)
                                        .clip(CircleShape)
                                        .background(palette.surface.copy(alpha = 0.80f)),
                                ) {
                                    Icon(
                                        imageVector = if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        contentDescription = stringResource(
                                            if (state.paused) R.string.replay_v2_action_resume else R.string.replay_v2_action_pause,
                                        ),
                                        tint = palette.primaryInk,
                                    )
                                }
                                IconButton(
                                    onClick = { onIntent(ReplayIntent.Next) },
                                    enabled = state.activeSceneIndex < state.scenes.lastIndex,
                                    modifier = Modifier
                                        .size(ReplayLayoutTokens.MinTouchTarget)
                                        .clip(CircleShape)
                                        .background(palette.surface.copy(alpha = 0.80f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = stringResource(R.string.replay_v2_action_next),
                                        tint = palette.primaryInk,
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(
                                    onClick = onToggleMute,
                                    modifier = Modifier
                                        .size(ReplayLayoutTokens.MinTouchTarget)
                                        .clip(CircleShape)
                                        .background(palette.surface.copy(alpha = 0.80f)),
                                ) {
                                    Icon(
                                        imageVector = if (audioState.muted) {
                                            Icons.AutoMirrored.Rounded.VolumeOff
                                        } else {
                                            Icons.AutoMirrored.Rounded.VolumeUp
                                        },
                                        contentDescription = stringResource(
                                            if (audioState.muted) R.string.replay_v2_audio_unmute else R.string.replay_v2_audio_mute,
                                        ),
                                        tint = palette.primaryInk,
                                    )
                                }
                                if (activeScene.kind != ReplaySceneKind.FINAL) {
                                    IconButton(
                                        onClick = { onIntent(ReplayIntent.OpenDashboard) },
                                        modifier = Modifier
                                            .size(ReplayLayoutTokens.MinTouchTarget)
                                            .clip(CircleShape)
                                            .background(palette.surface.copy(alpha = 0.80f)),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Explore,
                                            contentDescription = stringResource(R.string.replay_v2_action_explore),
                                            tint = palette.primaryInk,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onIntent(ReplayIntent.Export) },
                                        modifier = Modifier
                                            .size(ReplayLayoutTokens.MinTouchTarget)
                                            .clip(CircleShape)
                                            .background(palette.surface.copy(alpha = 0.80f)),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.IosShare,
                                            contentDescription = stringResource(R.string.replay_v2_action_export),
                                            tint = palette.primaryInk,
                                        )
                                    }
                                }
                    }
                    }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Fade-through cuts: the old scene leaves first, then the new one settles in, so two sets of text
 * are never fully visible on top of each other. Falls back to a crossfade under reduced motion.
 */
internal fun replaySceneTransition(
    kind: ReplaySceneKind,
    forward: Boolean,
    reducedMotion: Boolean,
): ContentTransform {
    if (reducedMotion) return fadeIn(tween(200)) togetherWith fadeOut(tween(160))
    val enterMs = (kind.revealAtMs / 2L).toInt().coerceIn(380, 560)
    val exitMs = 180
    val overlapMs = 90
    val direction = if (forward) 1 else -1
    val fadeInSpec = tween<Float>(enterMs, delayMillis = overlapMs, easing = LinearOutSlowInEasing)
    val scaleInSpec = tween<Float>(enterMs, delayMillis = overlapMs, easing = SceneEasing)
    val slideInSpec = tween<IntOffset>(enterMs, delayMillis = overlapMs, easing = SceneEasing)
    val leave = fadeOut(tween(exitMs, easing = FastOutLinearInEasing)) +
        scaleOut(tween(exitMs), targetScale = if (forward) 1.05f else 0.95f)
    val enter = fadeIn(fadeInSpec) + when (kind) {
        ReplaySceneKind.TIME, ReplaySceneKind.ACTIVITY, ReplaySceneKind.HOURS, ReplaySceneKind.STREAK ->
            slideInVertically(slideInSpec) { direction * it / 8 }
        ReplaySceneKind.GENRES, ReplaySceneKind.EVOLUTION, ReplaySceneKind.DISCOVERY, ReplaySceneKind.SOURCE ->
            slideInHorizontally(slideInSpec) { direction * it / 6 }
        else -> scaleIn(scaleInSpec, initialScale = if (forward) 0.9f else 1.08f)
    }
    return enter togetherWith leave
}

private val SceneEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

@Composable
private fun ReplayCloseButton(
    palette: ReplayPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(ReplayLayoutTokens.MinTouchTarget)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.replay_v2_receipt_close),
            tint = Color.White,
        )
    }
}

@Composable
internal fun PeriodPill(
    label: String,
    selected: Boolean,
    palette: ReplayPalette,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) palette.accent else palette.surface.copy(alpha = 0.78f),
            contentColor = if (selected) palette.accentInk else palette.primaryInk,
        ),
        modifier = Modifier
            .heightIn(min = ReplayLayoutTokens.MinTouchTarget)
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else palette.divider,
                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            ),
    ) {
        Text(
            text = label,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ReplayEmptyState(
    selectedPeriod: ReplayPeriod,
    palette: ReplayPalette,
    onSelectPeriod: (ReplayPeriod) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(ReplayLayoutTokens.PhoneMargin),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReplayPeriodSpec.ALL_PERIODS.forEach { period ->
                PeriodPill(
                    label = ReplayFormatters.formatPeriodLabel(context, period),
                    selected = period == selectedPeriod,
                    palette = palette,
                    onClick = { onSelectPeriod(period) },
                )
            }
        }
        Spacer(Modifier.height(36.dp))
        Text(
            text = stringResource(R.string.replay_v2_empty_honest_title),
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.DisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.replay_v2_empty_honest_body),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onBack,
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_back_to_home), fontFamily = ReplayTypographyTokens.BodyFamily, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ReplayErrorState(
    message: String,
    palette: ReplayPalette,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(ReplayLayoutTokens.PhoneMargin),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(large = true),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onRetry,
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_retry), fontFamily = ReplayTypographyTokens.BodyFamily, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        IconButton(onClick = onBack, modifier = Modifier.size(ReplayLayoutTokens.MinTouchTarget)) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.replay_v2_receipt_close), tint = palette.primaryInk)
        }
    }
}

private const val FINAL_SHARE_HOLD_MS = 60_000L
