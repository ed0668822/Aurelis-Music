// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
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
import com.music.aurelis.ui.replay.v2.motion.ReplayHapticPriority
import com.music.aurelis.ui.replay.v2.motion.ReplayHapticsCoalescer
import com.music.aurelis.ui.replay.v2.motion.ReplayPerformanceState
import com.music.aurelis.ui.replay.v2.motion.ReplaySceneClock
import com.music.aurelis.ui.replay.v2.navigation.ReplayError
import com.music.aurelis.ui.replay.v2.navigation.ReplayIntent
import com.music.aurelis.ui.replay.v2.navigation.ReplayUiState
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayOrbitBackdrop
import com.music.aurelis.ui.replay.v2.story.scenes.ReplaySceneContent

/**
 * Fullscreen Experimental Aurelis Stories shell driven by a single monotonic [ReplaySceneClock].
 *
 * Frame ticks stay inside [elapsedUsState] read exclusively by Canvas / graphicsLayer lambdas so
 * semantic [ReplayUiState] never recomposes on every frame.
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
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val viewConfig = LocalViewConfiguration.current
    val haptics = rememberHaptics()
    val coalescer = remember { ReplayHapticsCoalescer() }
    val elapsedUsState = remember { mutableLongStateOf(0L) }

    val activeScene = state.activeScene
    val activeDurationUs = (activeScene?.durationMs ?: 0L) * 1_000L

    LaunchedEffect(activeScene?.id, state.sceneTransitionNonce, state.paused, state.loading, state.empty) {
        elapsedUsState.longValue = sceneClock.elapsedUs
        if (activeScene == null || state.loading || state.empty || state.paused) return@LaunchedEffect
        val minFrameStepNs = if (perf.targetFps <= 30) 32_000_000L else 0L
        var lastDispatchNs = 0L
        while (true) {
            val frameNs = withFrameNanos { it }
            if (minFrameStepNs > 0L && lastDispatchNs != 0L && frameNs - lastDispatchNs < minFrameStepNs) {
                continue
            }
            lastDispatchNs = frameNs
            val updated = sceneClock.onFrame(frameNs)
            elapsedUsState.longValue = updated
            if (activeScene.autoAdvance && sceneClock.isCompleted) {
                onIntent(ReplayIntent.Next)
                break
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(palette.background)) {
        ReplayOrbitBackdrop(
            palette = palette,
            profile = perf.profile,
            reducedMotion = perf.reducedMotion,
            elapsedUsProvider = { elapsedUsState.longValue },
            durationUs = activeDurationUs,
        )

        when {
            state.loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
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
                // Gesture layer behind explicit 48dp accessible controls.
                val touchSlopPx = viewConfig.touchSlop
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(layoutDirection, state.paused, activeScene.id) {
                            detectTapGestures(
                                onLongPress = {
                                    coalescer.enqueue(ReplayHapticPriority.TAP, Haptic.HoldPause, perf.reducedMotion)
                                    coalescer.flushFrame(System.currentTimeMillis(), haptics)
                                    onIntent(if (state.paused) ReplayIntent.Resume else ReplayIntent.Pause)
                                },
                                onTap = { offset ->
                                    val isLeft = offset.x < size.width * 0.36f
                                    val isRight = offset.x > size.width * 0.64f
                                    val goPrevious = if (layoutDirection == LayoutDirection.Rtl) isRight else isLeft
                                    val goNext = if (layoutDirection == LayoutDirection.Rtl) isLeft else isRight
                                    if (goPrevious) {
                                        coalescer.enqueue(ReplayHapticPriority.TICK, Haptic.SkipPrevious, perf.reducedMotion)
                                        coalescer.flushFrame(System.currentTimeMillis(), haptics)
                                        onIntent(ReplayIntent.Previous)
                                    } else if (goNext) {
                                        coalescer.enqueue(ReplayHapticPriority.TICK, Haptic.SkipNext, perf.reducedMotion)
                                        coalescer.flushFrame(System.currentTimeMillis(), haptics)
                                        onIntent(ReplayIntent.Next)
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
                                        val forward = if (layoutDirection == LayoutDirection.Rtl) totalX > 0f else totalX < 0f
                                        onIntent(if (forward) ReplayIntent.Next else ReplayIntent.Previous)
                                    }
                                },
                            )
                        }
                        .pointerInput(touchSlopPx) {
                            var totalY = 0f
                            detectVerticalDragGestures(
                                onDragStart = { totalY = 0f },
                                onVerticalDrag = { _, dragAmount -> totalY += dragAmount },
                                onDragEnd = {
                                    if (totalY < -touchSlopPx * 5f) {
                                        onIntent(ReplayIntent.OpenDashboard)
                                    }
                                },
                            )
                        },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Top progress bars (drawn via Canvas reading elapsedUsState directly).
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
                                .height(3.dp)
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
                                val left = i * (segWidth + gap)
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
                                        color = palette.accent,
                                        topLeft = Offset(left, 0f),
                                        size = Size(segWidth * fill, size.height),
                                        cornerRadius = CornerRadius(size.height / 2f),
                                    )
                                }
                            }
                        }

                        // Compact glass chrome header (Liquid Glass strictly on control pills).
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ReplayPeriodSpec.ALL_PERIODS.forEach { period ->
                                    val selected = period == state.selectedPeriod
                                    PeriodPill(
                                        label = ReplayFormatters.formatPeriodLabel(context, period),
                                        selected = selected,
                                        palette = palette,
                                        onClick = { onIntent(ReplayIntent.SelectPeriod(period)) },
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onIntent(ReplayIntent.Close) },
                                modifier = Modifier
                                    .size(ReplayLayoutTokens.MinTouchTarget)
                                    .clip(CircleShape)
                                    .background(palette.surface.copy(alpha = 0.78f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.replay_v2_receipt_close),
                                    tint = palette.primaryInk,
                                )
                            }
                        }

                        // Main editorial scene viewport.
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            ReplaySceneContent(
                                scene = activeScene,
                                snapshot = state.snapshot,
                                palette = palette,
                                insight = insight,
                                profile = perf.profile,
                                reducedMotion = perf.reducedMotion,
                                elapsedUsProvider = { elapsedUsState.longValue },
                                onPlayTop = { onIntent(ReplayIntent.PlayTop) },
                                onSavePlaylist = { onIntent(ReplayIntent.SavePlaylist) },
                                onOpenDashboard = { onIntent(ReplayIntent.OpenDashboard) },
                                onExport = { onIntent(ReplayIntent.Export) },
                            )
                        }

                        // Bottom accessible control bar (>= 48dp targets).
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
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
                                        imageVector = if (audioState.muted || !audioState.ambientAssetAvailable && audioState.activePreviewTrackId == null) {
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
