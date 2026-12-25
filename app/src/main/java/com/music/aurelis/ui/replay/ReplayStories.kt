// SPDX-FileCopyrightText: © 2026 Aurelis

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.playback.AudioCache
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.foundation.interaction.MutableInteractionSource

private data class ReplayAudioState(
    val track: ReplayTrack? = null,
    val progressFraction: Float = 0f,
    val isAudible: Boolean = false,
    val ready: Boolean = true,
    val audioPositionMs: Long = -1L,
    val audioFrame: ReplayAudioFrame = ReplayAudioFrame.NEUTRAL,
)

private data class ReplaySoundtrackState(
    val tracks: Map<ReplayStoryPage, ReplayTrack> = emptyMap(),
    val loaded: Boolean = false,
)

/**
 * Full-screen Spotify Wrapped-style Replay stories with tactile number-change haptics,
 * BPM-synced visuals, real-time music synchronization, 4-colorway poster switcher,
 * and 3D depth parallax.
 */
@Composable
fun ReplayStories(
    summary: ReplaySummary,
    start: ReplayStoryPage,
    onClose: () -> Unit,
    /** Shares the card that was on screen when the button was pressed. */
    onShare: (ReplayStoryPage) -> Unit,
    /** Holds the clock while something is up in front of the story. */
    paused: Boolean = false,
    reduceMotion: Boolean = false,
    holder: String = "",
) {
    val context = LocalContext.current
    val animatorScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(if (ValueAnimator.areAnimatorsEnabled()) 1f else 0f)
    }
    val transitionScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)
        }.getOrDefault(1f)
    }
    val motionPolicy = remember(reduceMotion, animatorScale, transitionScale) {
        resolveReplayMotionPolicy(
            reduceMotionPreference = reduceMotion || !ValueAnimator.areAnimatorsEnabled(),
            animatorDurationScale = animatorScale,
            transitionAnimationScale = transitionScale,
        )
    }
    val thermalPolicy = remember(context) {
        val pm = context.getSystemService(PowerManager::class.java)
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE }
                .getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            0
        }
        val powerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
        resolveReplayThermalPolicy(
            thermalStatus = thermalStatus,
            isPowerSaveMode = powerSave,
            moderateThreshold = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                PowerManager.THERMAL_STATUS_MODERATE
            } else {
                2
            },
        )
    }
    val motionEnabled = !motionPolicy.reducedMotion
    val secondaryAnimationEnabled = motionEnabled && !thermalPolicy.disableSecondaryAnimation
    var showReadingMode by remember { mutableStateOf(false) }
    val uiResources = LocalResources.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var isForeground by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            isForeground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val effectivePaused = paused || !isForeground || showReadingMode
    val haptics = rememberHaptics()
    val replayHaptics = remember(context) { ReplayHapticsEngine(context) }
    val pages = remember(summary) { summary.replayPages() }
    val insights = remember(summary, context) { ReplayIntelligenceBridge.buildInsights(context, summary) }
    var scene by remember(summary, context, holder, insights) {
        mutableStateOf(ReplayScene(context, summary, emptyMap(), holder, insights))
    }
    LaunchedEffect(summary, context, holder, insights) {
        scene = loadReplayScene(context, summary, holder, insights)
    }
    var selectedSummaryTheme by remember { mutableStateOf(ReplayThemeState.selectedSummaryTheme) }
    val pagerState = rememberPagerState(
        initialPage = (if (start == ReplayStoryPage.SUMMARY) pages.lastIndex
            else pages.indexOf(
                if (start in listOf(
                        ReplayStoryPage.HABITS,
                        ReplayStoryPage.ANNUAL_MONTHS_FIRST,
                        ReplayStoryPage.ANNUAL_MONTHS_SECOND,
                    )
                ) ReplayStoryPage.ANNUAL_MOMENTS else start
            )).coerceAtLeast(0),
        pageCount = { pages.size },
    )
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    var timerPage by remember { mutableStateOf(-1) }
    val current by remember(pages.size) { derivedStateOf { pagerState.settledPage.coerceIn(0, pages.lastIndex) } }

    fun goTo(target: Int, animate: Boolean) {
        val next = target.coerceIn(0, pages.lastIndex)
        scope.launch {
            if (next == pagerState.settledPage || !animate || !motionEnabled) {
                progress.snapTo(0f)
            }
            if (animate && motionEnabled) {
                pagerState.animateScrollToPage(
                    page = next,
                    animationSpec = tween(durationMillis = motionPolicy.transitionDurationMs, easing = FastOutSlowInEasing),
                )
            } else if (animate) {
                pagerState.animateScrollToPage(
                    page = next,
                    animationSpec = spring(dampingRatio = 1f, stiffness = 500f),
                )
            } else {
                pagerState.scrollToPage(next)
            }
        }
    }

    var playbackSpeed by rememberSaveable { mutableStateOf(ReplayPlaybackSpeed.NORMAL) }
    var selectedMomentBarIndex by remember { mutableStateOf(-1) }
    var activeGenreCapsuleIndex by remember { mutableStateOf(-1) }
    var verticalDragPx by remember { mutableStateOf(0f) }

    LaunchedEffect(current) {
        selectedMomentBarIndex = -1
        activeGenreCapsuleIndex = -1
    }
    LaunchedEffect(activeGenreCapsuleIndex) {
        if (activeGenreCapsuleIndex >= 0) {
            delay(4_000L)
            activeGenreCapsuleIndex = -1
        }
    }

    fun step(forward: Boolean) {
        haptics.play(Haptic.Tick)
        val currentPage = pagerState.settledPage
        if (forward) {
            // Chapter 10 (Summary) never auto-closes on tap
            if (currentPage < pages.lastIndex) {
                goTo(currentPage + 1, animate = true)
            }
            return
        }
        val elapsedMs = (pages[currentPage].storyDurationMillis() * progress.value).toLong()
        when (resolveStoryTapAction(fractionX = 0f, elapsedMs = elapsedMs)) {
            ReplayStoryTapAction.RESTART_CHAPTER -> {
                scope.launch { progress.snapTo(0f) }
            }
            ReplayStoryTapAction.PREVIOUS -> {
                if (currentPage > 0) goTo(currentPage - 1, animate = true)
                else scope.launch { progress.snapTo(0f) }
            }
            ReplayStoryTapAction.NEXT -> Unit
        }
    }

    var soundEnabled by rememberSaveable { mutableStateOf(true) }
    val soundtrackState = rememberReplaySoundtrack(
        summary = summary,
        pages = pages,
        aiPreferredTrackId = insights.preferredTrackId,
        discoveryTrackId = insights.keyDiscovery?.song?.videoId,
    )
    val soundtrack = soundtrackState.tracks
    val soundtrackLoaded = soundtrackState.loaded
    // Audio, accent, "now playing" and the story clock all follow the settled
    // page, so music and screen change together instead of at mid-swipe.
    val showingIndex = current
    var audioState by remember { mutableStateOf(ReplayAudioState()) }
    // The audio clock ticks ~40x/s. It lives in its own state that is only read
    // during draw / snapshotFlow, so it never recomposes the whole Replay (that
    // recomposition storm was one of the sources of visible stutter).
    val audioPosition = remember { mutableStateOf(-1L) }
    val audioFrameState = remember { mutableStateOf(ReplayAudioFrame.NEUTRAL) }
    var initialAudioGateCleared by remember(summary) { mutableStateOf(false) }
    val activeGenrePreviewTrack = remember(activeGenreCapsuleIndex, pages, showingIndex, soundtrack) {
        if (activeGenreCapsuleIndex >= 0 && pages.getOrNull(showingIndex) == ReplayStoryPage.GENRES) {
            val pool = soundtrack.values.distinctBy { it.uri }
            if (pool.isNotEmpty()) pool[activeGenreCapsuleIndex % pool.size] else null
        } else {
            null
        }
    }
    val effectiveTrack = activeGenrePreviewTrack ?: soundtrack[pages[showingIndex]]
    ReplayStoryAudio(
        track = effectiveTrack,
        nextTrack = pages.getOrNull(showingIndex + 1)?.let { soundtrack[it] },
        hasSoundtrack = soundtrack.isNotEmpty(),
        enabled = soundEnabled,
        paused = held || effectivePaused,
        lastPage = showingIndex == pages.lastIndex,
        progress = progress,
        bpmProvider = { scene.bpmFor(effectiveTrack) },
        onState = { next ->
            audioPosition.value = next.audioPositionMs
            audioFrameState.value = next.audioFrame
            val prev = audioState
            if (prev.track != next.track ||
                prev.isAudible != next.isAudible ||
                prev.ready != next.ready ||
                (prev.progressFraction - next.progressFraction).absoluteValue >= 0.004f
            ) {
                audioState = next
            }
        },
    )

    // Audio-gated startup: hold the Replay clock and entrance animations until
    // the soundtrack is resolved and the first track is actually audible.
    LaunchedEffect(summary, soundEnabled, soundtrackLoaded, audioState.ready, audioState.isAudible) {
        if (initialAudioGateCleared) return@LaunchedEffect
        if (!soundEnabled) {
            initialAudioGateCleared = true
            return@LaunchedEffect
        }
        if (!soundtrackLoaded) return@LaunchedEffect
        val firstTrack = soundtrack[pages[showingIndex]]
        if (firstTrack == null || (audioState.ready && audioState.isAudible)) {
            initialAudioGateCleared = true
            if (firstTrack != null) haptics.play(Haptic.Resume)
        }
    }
    // Safety fallback timeout so a broken local/cached track never stalls Replay indefinitely.
    LaunchedEffect(summary, soundEnabled) {
        if (!initialAudioGateCleared && soundEnabled) {
            delay(INITIAL_AUDIO_GATE_TIMEOUT_MS)
            if (!initialAudioGateCleared) initialAudioGateCleared = true
        }
    }

    // Choreographed chapter arrival haptic accent (ChapterDrop on hero reveals, SnapDetent on standard settles)
    var lastHapticPage by remember { mutableStateOf(-1) }
    LaunchedEffect(current) {
        if (lastHapticPage != -1 && lastHapticPage != current) {
            val page = pages[current]
            if (page in setOf(
                    ReplayStoryPage.ARTISTS,
                    ReplayStoryPage.SONGS,
                    ReplayStoryPage.ALBUMS,
                    ReplayStoryPage.AI_PERSONALITY,
                    ReplayStoryPage.SUMMARY,
                )
            ) {
                replayHaptics.play(if (page == ReplayStoryPage.SUMMARY) ReplayHapticCue.SUMMARY_REVEAL else ReplayHapticCue.CHAPTER_ENTER, reducedMotion = !motionEnabled)
            } else {
                replayHaptics.play(ReplayHapticCue.CHAPTER_ENTER, reducedMotion = !motionEnabled)
            }
        }
        lastHapticPage = current
    }

    // Counter-change tactile haptics: fires crisp ticks whenever animated chapter numbers
    // roll up (Minutes, Genres %, Discoveries count) and a SnapDetent when they lock in.
    val leadGenreShare = remember(summary) {
        val totalGenreMs = summary.genres.take(5).sumOf { it.ms }.coerceAtLeast(1L)
        val firstMs = summary.genres.firstOrNull()?.ms ?: 0L
        ((firstMs * 100.0) / totalGenreMs).roundToInt().coerceIn(0, 100)
    }
    var lastCounterKey by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var lastCounterTickMs by remember { mutableStateOf(0L) }
    var counterSettledPage by remember { mutableStateOf(-1) }
    LaunchedEffect(current) {
        lastCounterKey = null
        counterSettledPage = -1
    }
    LaunchedEffect(current, timerPage, held, effectivePaused, pagerState.isScrollInProgress, motionEnabled) {
        if (timerPage != current || held || effectivePaused || pagerState.isScrollInProgress || !motionEnabled) return@LaunchedEffect
        val page = pages[current]
        if (page != ReplayStoryPage.MINUTES && page != ReplayStoryPage.GENRES && page != ReplayStoryPage.DISCOVERIES) {
            return@LaunchedEffect
        }
        androidx.compose.runtime.snapshotFlow { progress.value }.collect { prog ->
            val elapsedMs = (page.storyDurationMillis() * prog).toLong()
            val counterSample: Pair<Long, Boolean>? = when (page) {
                ReplayStoryPage.MINUTES -> {
                    val targetMinutes = (summary.totalMs / 60_000L).coerceAtLeast(0L)
                    val progressVal = ReplayMotionMath.counterProgress(
                        elapsedMs,
                        ReplayMotionMath.MINUTES_COUNTER_DELAY_MS,
                        ReplayMotionMath.MINUTES_COUNTER_DURATION_MS,
                    )
                    val currentValue = ReplayMotionMath.counterValue(
                        targetMinutes,
                        elapsedMs,
                        ReplayMotionMath.MINUTES_COUNTER_DELAY_MS,
                        ReplayMotionMath.MINUTES_COUNTER_DURATION_MS,
                    )
                    if (elapsedMs >= ReplayMotionMath.MINUTES_COUNTER_DELAY_MS && targetMinutes > 0L) {
                        currentValue to (progressVal >= 1f)
                    } else null
                }
                ReplayStoryPage.GENRES -> {
                    val progressVal = ReplayMotionMath.counterProgress(
                        elapsedMs,
                        ReplayMotionMath.GENRES_COUNTER_DELAY_MS,
                        ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
                    )
                    val currentValue = ReplayMotionMath.counterValue(
                        leadGenreShare.toLong(),
                        elapsedMs,
                        ReplayMotionMath.GENRES_COUNTER_DELAY_MS,
                        ReplayMotionMath.GENRES_COUNTER_DURATION_MS,
                    )
                    if (elapsedMs >= ReplayMotionMath.GENRES_COUNTER_DELAY_MS && leadGenreShare > 0) {
                        currentValue to (progressVal >= 1f)
                    } else null
                }
                ReplayStoryPage.DISCOVERIES -> {
                    val targetSongs = summary.distinctSongs.toLong().coerceAtLeast(0L)
                    val progressVal = ReplayMotionMath.counterProgress(
                        elapsedMs,
                        ReplayMotionMath.DISCOVERIES_COUNTER_DELAY_MS,
                        ReplayMotionMath.DISCOVERIES_COUNTER_DURATION_MS,
                    )
                    val currentValue = ReplayMotionMath.counterValue(
                        targetSongs,
                        elapsedMs,
                        ReplayMotionMath.DISCOVERIES_COUNTER_DELAY_MS,
                        ReplayMotionMath.DISCOVERIES_COUNTER_DURATION_MS,
                    )
                    if (elapsedMs >= ReplayMotionMath.DISCOVERIES_COUNTER_DELAY_MS && targetSongs > 0L) {
                        currentValue to (progressVal >= 1f)
                    } else null
                }
                else -> null
            }
            if (counterSample != null) {
                val (displayedNumber, settled) = counterSample
                val key = current to displayedNumber
                val now = SystemClock.elapsedRealtime()
                if (settled) {
                    if (counterSettledPage != current) {
                        counterSettledPage = current
                        replayHaptics.play(ReplayHapticCue.COUNTER_SETTLE, reducedMotion = !motionEnabled)
                    }
                } else if (lastCounterKey != null && lastCounterKey != key && now - lastCounterTickMs >= COUNTER_HAPTIC_MIN_MS) {
                    lastCounterTickMs = now
                    replayHaptics.play(ReplayHapticCue.COUNTER_TICK, reducedMotion = !motionEnabled)
                }
                lastCounterKey = key
            }
        }
    }

    // Musical downbeat haptic pulse (every 4 beats) locked to ExoPlayer's real audio clock
    var lastDownbeatKey by remember { mutableStateOf<Pair<String?, Long>?>(null) }
    LaunchedEffect(
        audioState.isAudible,
        audioState.track?.song?.videoId,
        held,
        effectivePaused,
        pagerState.isScrollInProgress,
        motionEnabled,
    ) {
        if (!audioState.isAudible || held || effectivePaused || pagerState.isScrollInProgress || !motionEnabled) {
            return@LaunchedEffect
        }
        val barPeriodMs = (60_000.0 / scene.bpmFor(audioState.track)) * 4.0
        androidx.compose.runtime.snapshotFlow { audioPosition.value }.collect { pos ->
            if (pos < 0L) return@collect
            val barIndex = (pos / barPeriodMs).toLong()
            val key = audioState.track?.song?.videoId to barIndex
            if (lastDownbeatKey != null && lastDownbeatKey != key) {
                replayHaptics.play(ReplayHapticCue.BEAT_DOWNBEAT, reducedMotion = !motionEnabled)
            }
            lastDownbeatKey = key
        }
    }

    // Tactile micro-ticks while Aurelis Intelligence writes the personalized narrative live
    var lastAiTypeTickMs by remember { mutableStateOf(0L) }
    var aiPillsSnappedPage by remember { mutableStateOf(-1) }
    LaunchedEffect(current) {
        lastAiTypeTickMs = 0L
        aiPillsSnappedPage = -1
    }
    LaunchedEffect(current, timerPage, held, effectivePaused, initialAudioGateCleared, motionEnabled) {
        if (timerPage != current || !initialAudioGateCleared || held || effectivePaused || !motionEnabled) return@LaunchedEffect
        val page = pages[current]
        if (page != ReplayStoryPage.AI_PERSONALITY) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { progress.value }.collect { prog ->
            val elapsedMs = (page.storyDurationMillis() * prog).toLong()
            if (elapsedMs >= 820L && aiPillsSnappedPage != current) {
                aiPillsSnappedPage = current
                haptics.play(Haptic.SnapDetent)
            }
            if (elapsedMs in 1_050L..4_550L) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastAiTypeTickMs >= AI_TYPE_HAPTIC_MIN_MS) {
                    lastAiTypeTickMs = now
                    haptics.play(Haptic.AiTypeTick)
                }
            }
        }
    }

    val bgExport by ReplayBackgroundExporter.state.collectAsStateWithLifecycle()
    var finalInteracted by remember(summary) { mutableStateOf(false) }

    LaunchedEffect(bgExport.shareIntent, effectivePaused) {
        if (effectivePaused) return@LaunchedEffect
        val intent = bgExport.shareIntent ?: return@LaunchedEffect
        ReplayBackgroundExporter.consumeShareIntent()
        replayHaptics.play(ReplayHapticCue.EXPORT_DONE, reducedMotion = !motionEnabled)
        context.startActivity(
            Intent.createChooser(intent, uiResources.getString(R.string.share_your_replay)),
        )
    }

    LaunchedEffect(current, held, effectivePaused, pagerState.isScrollInProgress, initialAudioGateCleared, bgExport.running, finalInteracted, motionPolicy.autoAdvanceEnabled, playbackSpeed) {
        if (!initialAudioGateCleared) {
            progress.snapTo(0f)
            return@LaunchedEffect
        }
        if (timerPage != current) {
            progress.snapTo(0f)
            timerPage = current
            // Sync window (up to 1600 ms) so each chapter's visual entrance locks to the chorus seek.
            if (soundEnabled && soundtrack[pages[current]] != null) {
                var waited = 0L
                while ((!audioState.ready || !audioState.isAudible) && waited < CHAPTER_AUDIO_SYNC_TIMEOUT_MS) {
                    delay(24)
                    waited += 24L
                }
            }
        }
        val isSummaryPage = pages[current] == ReplayStoryPage.SUMMARY
        if (!motionPolicy.autoAdvanceEnabled || held || effectivePaused || pagerState.isScrollInProgress || (isSummaryPage && (bgExport.running || finalInteracted))) {
            return@LaunchedEffect
        }
        val duration = pages[current].storyDurationMillis().toFloat()
        // Frame-locked clock: advances by real frame time, so the progress
        // bar and entrances stay smooth and never accumulate timer jitter.
        var lastFrame = -1L
        while (progress.value < 1f) {
            val frame = androidx.compose.runtime.withFrameNanos { it }
            if (lastFrame >= 0L) {
                val elapsedMs = ((frame - lastFrame) / 1_000_000f).coerceAtMost(64f) * playbackSpeed.multiplier
                progress.snapTo((progress.value + elapsedMs / duration).coerceAtMost(1f))
            }
            lastFrame = frame
        }
        if (current < pages.lastIndex) goTo(current + 1, animate = true)
    }

    val window = remember(context) { context.findActivity()?.window }
    DisposableEffect(window, view, paused) {
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (paused) controller?.show(WindowInsetsCompat.Type.systemBars())
        else controller?.hide(WindowInsetsCompat.Type.navigationBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (previousBehavior != null) controller?.systemBarsBehavior = previousBehavior
        }
    }
    val activeAccentColor = if (pages[showingIndex] == ReplayStoryPage.SUMMARY) {
        selectedSummaryTheme.accent
    } else {
        scene.accentColor(pages[showingIndex])
    }
    val activeAccent by animateColorAsState(
        targetValue = Color(activeAccentColor),
        animationSpec = tween(420),
        label = "replayChapterAccent",
    )
    val chromeAlpha by animateFloatAsState(
        targetValue = if (held) 0.15f else 1f,
        animationSpec = tween(180),
        label = "replayChromeAlpha",
    )
    val stageHoldScale by animateFloatAsState(
        targetValue = if (held && motionEnabled) 0.972f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "replayHoldScale",
    )
    val amoled = LocalAmoledTheme.current
    val storyTokens = remember(amoled) {
        replayColorTokensFor(if (amoled) ReplayColorMode.AMOLED else ReplayColorMode.DARK)
    }
    val periodTag = remember(summary, context) {
        summary.shortPeriodTag(context)
    }

    Box(Modifier.fillMaxSize().background(storyTokens.background)) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = stageHoldScale
                    scaleY = stageHoldScale
                    translationY = verticalDragPx.coerceAtLeast(0f)
                },
        ) {
            Stage(
                pages = pages,
                pagerState = pagerState,
                current = current,
                timerPage = timerPage,
                progress = progress,
                onHold = { isHolding ->
                    if (initialAudioGateCleared) {
                        if (isHolding != held) {
                            replayHaptics.play(if (isHolding) ReplayHapticCue.HOLD_PAUSE else ReplayHapticCue.TAP_STEP, reducedMotion = !motionEnabled)
                        }
                        held = isHolding
                    }
                },
                onStep = { forward ->
                    if (initialAudioGateCleared) step(forward)
                },
                motionEnabled = motionEnabled,
                secondaryMotionEnabled = secondaryAnimationEnabled,
                reducedMotion = motionPolicy.reducedMotion,
                enableParallaxAndRotation = motionPolicy.enableParallaxAndRotation,
                summary = summary,
                onTogglePause = { held = !held },
                onSaveImage = { onShare(pages[current]) },
                onExportVideo = {
                    if (!bgExport.running) {
                        ReplayBackgroundExporter.startShareVideo(
                            context = context,
                            summary = summary,
                            holder = holder,
                            memberSince = null,
                            summaryTheme = selectedSummaryTheme,
                            includeAudio = soundEnabled,
                            withSummary = false,
                        )
                    }
                },
                onOpenReadingMode = { showReadingMode = true },
                showingIndex = showingIndex,
                soundtrack = soundtrack,
                audioPlayingProvider = { audioState.isAudible },
                audioPositionMsProvider = { audioPosition.value },
                audioFrameProvider = { audioFrameState.value },
                summaryTheme = selectedSummaryTheme,
                scene = scene,
                isPaused = held || effectivePaused,
                selectedMomentBarIndex = selectedMomentBarIndex,
                activeGenreCapsuleIndex = activeGenreCapsuleIndex,
                onSelectMomentBar = { barIdx ->
                    haptics.play(Haptic.Tick)
                    selectedMomentBarIndex = if (selectedMomentBarIndex == barIdx) -1 else barIdx
                },
                onSelectGenreCapsule = { capsuleIdx ->
                    replayHaptics.play(ReplayHapticCue.GENRE_PREVIEW, reducedMotion = !motionEnabled)
                    activeGenreCapsuleIndex = if (activeGenreCapsuleIndex == capsuleIdx) -1 else capsuleIdx
                },
                onVerticalDragDelta = { delta ->
                    verticalDragPx = (verticalDragPx + delta).coerceAtLeast(0f)
                },
                onVerticalDragEnd = { dismissThresholdPx ->
                    if (verticalDragPx > dismissThresholdPx) {
                        haptics.play(Haptic.Collapse)
                        onClose()
                    }
                    verticalDragPx = 0f
                },
            )
        }

        // Top Spotify-style chrome: story progress segments + proportional 28:18 Aurelis logo + Mute/Close
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .graphicsLayer { alpha = chromeAlpha },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(12.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.forEachIndexed { index, page ->
                    val label = scene.description(page)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics { contentDescription = label }
                            .clickable {
                                haptics.play(Haptic.Tick)
                                goTo(index, animate = true)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        // Read progress.value strictly in the draw phase so the top chrome never recomposes per frame
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.2.dp),
                        ) {
                            val corner = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.24f),
                                cornerRadius = corner,
                            )
                            val fraction = when {
                                index < current -> 1f
                                index > current -> 0f
                                timerPage != current -> 0f
                                else -> progress.value.coerceIn(0f, 1f)
                            }
                            if (fraction > 0f) {
                                val fillW = size.width * fraction
                                drawRoundRect(
                                    color = if (index == current) Color.White else Color.White.copy(alpha = 0.82f),
                                    size = androidx.compose.ui.geometry.Size(fillW, size.height),
                                    cornerRadius = corner,
                                )
                                if (index == current && fraction < 0.99f) {
                                    drawCircle(
                                        color = activeAccent,
                                        radius = size.height * 0.72f,
                                        center = androidx.compose.ui.geometry.Offset(fillW, size.height / 2f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .replayGlassSurface(RoundedCornerShape(999.dp), storyTokens)
                        .padding(start = 5.dp, end = 11.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(storyTokens.ctaContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_logo),
                            contentDescription = null,
                            tint = storyTokens.onCta,
                            // Exact 28:18 horizontal aspect ratio matching ic_logo.xml
                            modifier = Modifier.width(15.dp).height(10.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.replay_brand_title),
                        color = storyTokens.glassOnSurface,
                        fontWeight = FontWeight.W800,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = periodTag,
                            color = storyTokens.glassOnSurface,
                            fontWeight = FontWeight.W700,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptics.play(Haptic.Tap)
                                showReadingMode = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .replayGlassSurface(CircleShape, storyTokens),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MenuBook,
                                contentDescription = "Modo lectura",
                                tint = storyTokens.glassOnSurface,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .height(44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                playbackSpeed = playbackSpeed.next()
                                haptics.play(Haptic.Tick)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .replayGlassSurface(RoundedCornerShape(999.dp), storyTokens)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = playbackSpeed.label,
                                color = storyTokens.glassOnSurface,
                                fontWeight = FontWeight.W800,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                soundEnabled = !soundEnabled
                                haptics.play(if (soundEnabled) Haptic.ToggleOn else Haptic.ToggleOff)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .replayGlassSurface(CircleShape, storyTokens),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = stringResource(if (soundEnabled) R.string.pause else R.string.play),
                                tint = storyTokens.glassOnSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptics.play(Haptic.Collapse)
                                onClose()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .replayGlassSurface(CircleShape, storyTokens),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.close_replay),
                                tint = storyTokens.glassOnSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        // Bottom clean overlay: Chapter 10 colorway dots + synced Now Playing pill + floating Share pill
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .graphicsLayer { alpha = chromeAlpha },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Spotify Wrapped-style 4-colorway poster switcher on Chapter 10 (Summary)
            if (pages[showingIndex] == ReplayStoryPage.SUMMARY) {
                Row(
                    modifier = Modifier
                        .replayGlassSurface(RoundedCornerShape(24.dp), storyTokens)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReplaySummaryTheme.entries.forEach { theme ->
                        val isSelected = theme == selectedSummaryTheme
                        Box(
                            modifier = Modifier
                                .size(if (isSelected) 24.dp else 20.dp)
                                .clip(CircleShape)
                                .background(if (theme == ReplaySummaryTheme.LIME) activeAccent else Color(theme.bg))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.35f),
                                    shape = CircleShape,
                                )
                                .semantics { contentDescription = theme.name }
                                .clickable {
                                    if (selectedSummaryTheme != theme) {
                                        haptics.play(Haptic.Tick)
                                        selectedSummaryTheme = theme
                                        ReplayThemeState.selectedSummaryTheme = theme
                                    }
                                },
                        )
                    }
                }
            }

            // Always name the song assigned to the card on screen, never the
            // deck that is still fading out.
            val displayedTrack = soundtrack[pages[showingIndex]]
            if (displayedTrack != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .replayGlassSurface(RoundedCornerShape(18.dp), storyTokens),
                ) {
                    AnimatedContent(
                        targetState = displayedTrack,
                        transitionSpec = {
                            if (motionEnabled) {
                                (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                                    slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 5 }) togetherWith
                                    fadeOut(tween(100))
                            } else {
                                fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                            }
                        },
                        label = "replayNowPlayingTrack",
                    ) { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = track.song.thumbnailUrl?.artworkAt(ROW_ART_PX),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.10f)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = track.song.title,
                                    color = storyTokens.glassOnSurface,
                                    fontWeight = FontWeight.W700,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (track.song.artist.isNotBlank()) {
                                    Text(
                                        text = track.song.artist,
                                        color = storyTokens.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            if (audioState.isAudible && motionEnabled) {
                                Equalizer(
                                    modifier = Modifier.width(22.dp).height(16.dp),
                                    color = activeAccent,
                                    bars = 4,
                                    bpm = scene.bpmFor(track),
                                )
                            }
                        }
                    }
                    // Live synchronized playback progress hairline along bottom of Now Playing pill (draw-phase only)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                    ) {
                        drawRect(color = Color.White.copy(alpha = 0.10f))
                        val liveFraction = when {
                            audioState.isAudible -> audioState.progressFraction
                            !soundEnabled -> progress.value
                            else -> 0f
                        }.coerceIn(0f, 1f)
                        if (liveFraction > 0f) {
                            drawRect(
                                color = activeAccent,
                                size = androidx.compose.ui.geometry.Size(size.width * liveFraction, size.height),
                            )
                        }
                    }
                }
            }

            if (pages[showingIndex] == ReplayStoryPage.SUMMARY) {
                if (bgExport.running) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .replayGlassSurface(RoundedCornerShape(16.dp), storyTokens)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.replay_export_notification_running),
                                color = storyTokens.glassOnSurface,
                                fontWeight = FontWeight.W700,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.replay2_video_progress, bgExport.progress),
                                color = storyTokens.glassOnSurface,
                                fontWeight = FontWeight.W800,
                                fontSize = 12.sp,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (bgExport.progress / 100f).coerceIn(0f, 1f) },
                            color = storyTokens.ctaContainer,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        )
                        Text(
                            text = stringResource(R.string.replay_export_background_hint),
                            color = storyTokens.onSurfaceVariant,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White)
                            .clickable {
                                finalInteracted = true
                                haptics.play(Haptic.Tap)
                                scope.launch {
                                    val bitmap = runCatching {
                                        renderReplayPoster(
                                            context = context,
                                            summary = summary,
                                            holder = holder,
                                            memberSince = null,
                                            page = ReplayStoryPage.SUMMARY,
                                            summaryTheme = selectedSummaryTheme,
                                        )
                                    }.getOrNull() ?: return@launch
                                    val uri = cacheForSharing(context, bitmap) ?: return@launch
                                    context.startActivity(
                                        Intent.createChooser(
                                            sendIntent(uri),
                                            uiResources.getString(R.string.share_your_replay),
                                        ),
                                    )
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = Color(0xFF111114),
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.replay_share_photo_action),
                            color = Color(0xFF111114),
                            fontWeight = FontWeight.W700,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(storyTokens.ctaContainer)
                            .clickable(enabled = !bgExport.running) {
                                finalInteracted = true
                                haptics.play(Haptic.Resume)
                                ReplayBackgroundExporter.startShareVideo(
                                    context = context,
                                    summary = summary,
                                    holder = holder,
                                    memberSince = null,
                                    summaryTheme = selectedSummaryTheme,
                                    includeAudio = soundEnabled,
                                    withSummary = false,
                                )
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            tint = storyTokens.onCta,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.replay_share_video_action),
                            color = storyTokens.onCta,
                            fontWeight = FontWeight.W700,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .replayGlassSurface(CircleShape, storyTokens)
                            .clickable {
                                finalInteracted = true
                                haptics.play(Haptic.Tap)
                                onShare(pages[current])
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = stringResource(R.string.share),
                            tint = storyTokens.glassOnSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (motionPolicy.showExplicitNavButtons) {
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .replayGlassSurface(CircleShape, storyTokens)
                                .clickable(enabled = current > 0) { step(false) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Anterior",
                                tint = storyTokens.glassOnSurface.copy(alpha = if (current > 0) 1f else 0.35f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color.White)
                            .clickable {
                                haptics.play(Haptic.Tap)
                                onShare(pages[current])
                            }
                            .padding(horizontal = 24.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = null,
                            tint = Color(0xFF111114),
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.share),
                            color = Color(0xFF111114),
                            fontWeight = FontWeight.W700,
                            fontSize = 14.sp,
                        )
                    }
                    if (motionPolicy.showExplicitNavButtons) {
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .replayGlassSurface(CircleShape, storyTokens)
                                .clickable(enabled = current < pages.lastIndex) { step(true) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Siguiente",
                                tint = storyTokens.glassOnSurface.copy(alpha = if (current < pages.lastIndex) 1f else 0.35f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }

        // Subtle Hold-to-Pause pill indicator
        AnimatedVisibility(
            visible = held,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 74.dp),
        ) {
            Box(
                modifier = Modifier
                    .replayGlassSurface(RoundedCornerShape(999.dp), storyTokens)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text(
                    text = stringResource(R.string.replay_paused_hint),
                    color = storyTokens.glassOnSurface,
                    fontWeight = FontWeight.W600,
                    fontSize = 11.sp,
                )
            }
        }

        if (showReadingMode) {
            val narratives = remember(pages, scene, summary, context) {
                pages.mapIndexed { idx, p ->
                    buildChapterNarrative(
                        chapterId = p.toChapterId(),
                        chapterIndex = idx + 1,
                        totalChapters = pages.size,
                        title = summary.localizedLabel(context),
                        headline = scene.description(p),
                    )
                }
            }
            ReplayReadingModeSheet(
                periodLabel = summary.localizedLabel(context),
                narratives = narratives,
                currentChapterIndex = current,
                onSelectChapter = { idx -> goTo(idx, animate = true) },
                onDismiss = { showReadingMode = false },
            )
        }

        // Audio-Gated Pre-roll Overlay: keeps story paused until music is buffered & audible
        AnimatedVisibility(
            visible = !initialAudioGateCleared,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(280)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(storyTokens.background.copy(alpha = 0.96f))
                    .pointerInput(Unit) { detectTapGestures {} },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 32.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(storyTokens.ctaContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_logo),
                            contentDescription = null,
                            tint = storyTokens.onCta,
                            modifier = Modifier.width(34.dp).height(22.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.replay_brand_title).uppercase() + " · " + periodTag,
                        color = storyTokens.accent,
                        fontWeight = FontWeight.W800,
                        fontSize = 11.sp,
                        letterSpacing = 1.6.sp,
                    )
                    Text(
                        text = stringResource(R.string.replay_audio_syncing),
                        color = storyTokens.onSurface,
                        fontWeight = FontWeight.W800,
                        fontSize = 18.sp,
                    )
                    Text(
                        text = stringResource(R.string.replay_audio_syncing_subtitle),
                        color = storyTokens.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    CircularProgressIndicator(
                        color = storyTokens.accent,
                        trackColor = storyTokens.outlineVariant,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

/**
 * Which recording each card plays, loaded once for the whole story.
 * Resolved from local storage (including normalized title/artist/duration alias matching)
 * and the existing complete, previously played cache.
 */
@Composable
private fun rememberReplaySoundtrack(
    summary: ReplaySummary,
    pages: List<ReplayStoryPage>,
    aiPreferredTrackId: String? = null,
    discoveryTrackId: String? = null,
): ReplaySoundtrackState {
    val context = LocalContext.current
    var soundtrack by remember(summary, pages, context, aiPreferredTrackId, discoveryTrackId) {
        mutableStateOf(ReplaySoundtrackState())
    }
    LaunchedEffect(summary, pages, context, aiPreferredTrackId, discoveryTrackId) {
        val librarySongs = try {
            LocalMediaRepository.getLocalMusic(context)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        val matchingLibrary = buildMatchingLocalLibrary(summary, librarySongs)
        val cached = try {
            AudioCache.replayCachedSources(summary.songs.map { it.song })
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
        val selected = replaySoundtrack(
            summary = summary,
            pages = pages,
            library = matchingLibrary,
            cachedSources = cached,
            aiPreferredTrackId = aiPreferredTrackId,
            discoveryTrackId = discoveryTrackId,
        )
        val localIds = librarySongs.mapTo(mutableSetOf()) { it.videoId }
        val resolvedTracks = selected.mapValues { (_, track) ->
            track.copy(song = matchingLibrary[track.song.videoId] ?: track.song)
        }
        soundtrack = ReplaySoundtrackState(
            tracks = ReplayBestPart.resolveTracks(resolvedTracks, localIds),
            loaded = true,
        )
    }
    return soundtrack
}

/**
 * Two private decks, so one card's recording can fade out underneath the next
 * card's equal-power fade-in instead of the music cutting from one song to the other.
 */
private class ReplayDecks(context: Context) {
    private class Deck(
        val player: ExoPlayer,
        val envelope: ReplayAudioEnvelopeProcessor,
    ) {
        var gain = 0f
        var track: ReplayTrack? = null
        var uri: String? = null
        var startMs: Long = 0L
        var actualStartMs: Long = 0L
        var startPending = false
        var preloaded = false
    }

    private val sourceFactory = DefaultMediaSourceFactory(AudioCache.replayPreviewFactory(context))
    private val deckA = newDeck(context)
    private val deckB = newDeck(context)
    private var front = deckA
    private var released = false
    private var pauseDuckFraction = 0f
    private var lastTickElapsedMs = SystemClock.elapsedRealtime()

    private fun newDeck(context: Context): Deck {
        val appContext = context.applicationContext
        val envelope = ReplayAudioEnvelopeProcessor()
        val renderersFactory = object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(envelope))
                .build()
        }
        val player = ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(sourceFactory)
            .build()
        player.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            false,
        )
        player.setHandleAudioBecomingNoisy(true)
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.volume = 0f
        val deck = Deck(player, envelope)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && deck.startPending) {
                    deck.startPending = false
                    val duration = player.duration
                    val preferred = deck.startMs.takeIf { it > 0L } ?: replayPreviewStartMs(duration)
                    val start = if (duration > 0L) preferred.coerceAtMost(
                        (duration - REPLAY_PREVIEW_WINDOW_MS).coerceAtLeast(0L),
                    ) else preferred
                    deck.actualStartMs = start.coerceAtLeast(0L)
                    if (start > 0L) player.seekTo(start)
                }
            }
        })
        return deck
    }

    private fun other() = if (front === deckA) deckB else deckA

    private fun prepare(deck: Deck, track: ReplayTrack?, preload: Boolean) {
        val uri = track?.uri
        val startMs = track?.startMs ?: 0L
        deck.player.playWhenReady = false
        deck.player.volume = 0f
        deck.player.stop()
        deck.player.clearMediaItems()
        deck.envelope.flush()
        deck.gain = 0f
        deck.track = track
        deck.uri = uri
        deck.startMs = startMs.coerceAtLeast(0L)
        deck.actualStartMs = deck.startMs
        deck.preloaded = preload
        deck.startPending = uri != null
        if (uri != null) {
            deck.player.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
            deck.player.prepare()
        }
    }

    fun preload(track: ReplayTrack?) {
        val uri = track?.uri
        if (released || uri == null || (uri == front.uri && track.startMs == front.startMs)) return
        val idle = other()
        if (idle.gain > 0f || (idle.uri != null && !idle.preloaded)) return
        if (idle.uri != uri || idle.startMs != track.startMs) prepare(idle, track, true)
    }

    fun show(track: ReplayTrack?) {
        val uri = track?.uri
        val startMs = track?.startMs ?: 0L
        if (released || (uri == front.uri && startMs == front.startMs)) return
        val incoming = other()
        if (!incoming.preloaded || incoming.uri != uri || incoming.startMs != startMs) {
            prepare(incoming, track, false)
        }
        incoming.preloaded = false
        front = incoming
    }

    fun tick(focused: Boolean, paused: Boolean, ending: Float, bpm: Double): ReplayAudioState {
        if (released) return ReplayAudioState()
        val now = SystemClock.elapsedRealtime()
        val dtMs = (now - lastTickElapsedMs).coerceIn(1L, 80L).toFloat()
        lastTickElapsedMs = now

        val crossfadeStep = dtMs / ReplayAudioEnvelopeMath.CROSSFADE_DURATION_MS
        val duckStep = dtMs / ReplayAudioEnvelopeMath.PAUSE_DUCK_DURATION_MS
        pauseDuckFraction = when {
            !focused -> 1f
            paused -> (pauseDuckFraction + duckStep).coerceAtMost(1f)
            else -> (pauseDuckFraction - duckStep).coerceAtLeast(0f)
        }
        val duckGain = ReplayAudioEnvelopeMath.pauseDuckMultiplier(pauseDuckFraction)
        val allowPlay = focused && (!paused || pauseDuckFraction < 1f)

        step(deckA, deckA === front, focused, allowPlay, crossfadeStep, duckGain, ending)
        step(deckB, deckB === front, focused, allowPlay, crossfadeStep, duckGain, ending)

        val frontAudible = front.uri != null && front.player.isPlaying && front.player.volume > 0.02f
        val otherDeck = other()
        val otherAudible = !otherDeck.preloaded && otherDeck.uri != null && otherDeck.player.isPlaying && otherDeck.player.volume > 0.02f
        val activeDeck = when {
            frontAudible -> front
            otherAudible -> otherDeck
            else -> front
        }
        val pos = activeDeck.player.currentPosition.coerceAtLeast(0L)
        val elapsedInPreview = (pos - activeDeck.actualStartMs).coerceAtLeast(0L)
        val fraction = (elapsedInPreview.toFloat() / REPLAY_PREVIEW_WINDOW_MS.toFloat()).coerceIn(0f, 1f)
        val audible = frontAudible || otherAudible
        val frontReady = front.uri == null || (!front.startPending && front.player.playbackState == Player.STATE_READY)
        val frame = activeDeck.envelope.snapshotFrame(
            playing = audible && !paused,
            audioPositionMs = pos,
            bpm = bpm,
        )
        return ReplayAudioState(
            track = activeDeck.track,
            progressFraction = fraction,
            isAudible = audible,
            ready = frontReady,
            audioPositionMs = if (audible) pos else -1L,
            audioFrame = frame,
        )
    }

    private fun step(
        deck: Deck,
        isFront: Boolean,
        focused: Boolean,
        allowPlay: Boolean,
        crossfadeStep: Float,
        duckGain: Float,
        ending: Float,
    ) {
        val player = deck.player
        if (isFront) {
            val play = deck.uri != null && allowPlay && !deck.startPending
            if (player.playWhenReady != play) player.playWhenReady = play
            deck.gain = when {
                !focused -> 0f
                player.isPlaying -> (deck.gain + crossfadeStep).coerceAtMost(1f)
                else -> deck.gain
            }
            player.volume = MAX_VOLUME * ReplayAudioEnvelopeMath.equalPowerIn(deck.gain) * duckGain * ending
        } else {
            if (deck.preloaded) return
            if (!focused) {
                deck.gain = 0f
                player.playWhenReady = false
            } else if (front.uri == null || front.player.isPlaying || front.player.playerError != null) {
                deck.gain = (deck.gain - crossfadeStep).coerceAtLeast(0f)
            } else if (deck.gain > 0f && allowPlay) {
                player.playWhenReady = true
            }
            player.volume = MAX_VOLUME * ReplayAudioEnvelopeMath.equalPowerIn(deck.gain) * duckGain
            if (deck.gain == 0f && deck.uri != null) {
                player.playWhenReady = false
                player.stop()
                player.clearMediaItems()
                deck.envelope.flush()
                deck.track = null
                deck.uri = null
                deck.startPending = false
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        deckA.player.volume = 0f
        deckB.player.volume = 0f
        deckA.envelope.reset()
        deckB.envelope.reset()
        deckA.player.release()
        deckB.player.release()
    }
}

private const val MAX_VOLUME = 0.88f
private const val COUNTER_HAPTIC_MIN_MS = 55L
private const val AI_TYPE_HAPTIC_MIN_MS = 140L
private const val INITIAL_AUDIO_GATE_TIMEOUT_MS = 900L
private const val CHAPTER_AUDIO_SYNC_TIMEOUT_MS = 450L

@Composable
private fun ReplayStoryAudio(
    track: ReplayTrack?,
    nextTrack: ReplayTrack?,
    hasSoundtrack: Boolean,
    enabled: Boolean,
    paused: Boolean,
    lastPage: Boolean,
    progress: Animatable<Float, *>,
    bpmProvider: () -> Double,
    onState: (ReplayAudioState) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    var decks by remember { mutableStateOf<ReplayDecks?>(null) }
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(context, enabled, foreground, hasSoundtrack) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var created: ReplayDecks? = null
        var request: AudioFocusRequest? = null
        focused = false
        if (enabled && foreground && hasSoundtrack && audio != null) {
            try {
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setOnAudioFocusChangeListener { change ->
                        focused = change == AudioManager.AUDIOFOCUS_GAIN
                    }
                    .build()
                request = focusRequest
                if (audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    focused = true
                    created = ReplayDecks(context)
                    decks = created
                }
            } catch (_: Exception) {
                created?.release()
                created = null
                request?.let { audio.abandonAudioFocusRequest(it) }
                request = null
                focused = false
            }
        }
        onDispose {
            decks = null
            focused = false
            created?.release()
            request?.let { audio?.abandonAudioFocusRequest(it) }
        }
    }

    LaunchedEffect(decks, track?.uri, track?.startMs) { decks?.show(track) }

    LaunchedEffect(decks, focused, paused, lastPage, nextTrack?.uri, nextTrack?.startMs) {
        val mixer = decks ?: return@LaunchedEffect
        val allowed = focused && !paused
        try {
            while (isActive) {
                val ending = if (lastPage) ((1f - progress.value) / 0.045f).coerceIn(0f, 1f) else 1f
                val state = mixer.tick(
                    focused = focused,
                    paused = paused,
                    ending = ending,
                    bpm = bpmProvider(),
                )
                if (allowed) mixer.preload(nextTrack)
                onState(state)
                delay(24)
            }
        } finally {
            onState(ReplayAudioState())
        }
    }
}

@Composable
private fun Stage(
    pages: List<ReplayStoryPage>,
    pagerState: PagerState,
    current: Int,
    timerPage: Int,
    progress: Animatable<Float, *>,
    onHold: (Boolean) -> Unit,
    onStep: (Boolean) -> Unit,
    motionEnabled: Boolean,
    secondaryMotionEnabled: Boolean = motionEnabled,
    reducedMotion: Boolean = !motionEnabled,
    enableParallaxAndRotation: Boolean = motionEnabled,
    summary: ReplaySummary? = null,
    onTogglePause: () -> Unit = {},
    onSaveImage: () -> Unit = {},
    onExportVideo: () -> Unit = {},
    onOpenReadingMode: () -> Unit = {},
    showingIndex: Int,
    soundtrack: Map<ReplayStoryPage, ReplayTrack>,
    audioPlayingProvider: () -> Boolean,
    audioPositionMsProvider: () -> Long,
    audioFrameProvider: () -> ReplayAudioFrame,
    summaryTheme: ReplaySummaryTheme,
    scene: ReplayScene,
    isPaused: Boolean = false,
    selectedMomentBarIndex: Int = -1,
    activeGenreCapsuleIndex: Int = -1,
    onSelectMomentBar: (Int) -> Unit = {},
    onSelectGenreCapsule: (Int) -> Unit = {},
    onVerticalDragDelta: (Float) -> Unit = {},
    onVerticalDragEnd: (Float) -> Unit = {},
) {
    val holdScope = rememberCoroutineScope()
    val currentPage = pages[showingIndex.coerceIn(0, pages.lastIndex)]
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(currentPage, isPaused) {
                detectTapGestures(
                    onPress = {
                        var holdTriggered = false
                        val holdJob = holdScope.launch {
                            delay(HOLD_PAUSE_DELAY_MS)
                            holdTriggered = true
                            onHold(true)
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            holdJob.cancel()
                            if (holdTriggered) onHold(false)
                        }
                    },
                    onLongPress = {},
                    onTap = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        if (currentPage == ReplayStoryPage.ANNUAL_MOMENTS && isPaused) {
                            val barIdx = scene.hitTestMomentBar(offset.x, offset.y, w, h)
                            if (barIdx >= 0) {
                                onSelectMomentBar(barIdx)
                                return@detectTapGestures
                            }
                        }
                        if (currentPage == ReplayStoryPage.GENRES) {
                            val capsuleIdx = scene.hitTestGenreCapsule(offset.x, offset.y, w, h)
                            if (capsuleIdx >= 0) {
                                onSelectGenreCapsule(capsuleIdx)
                                return@detectTapGestures
                            }
                        }
                        val fraction = offset.x / w
                        if (fraction < BACK_ZONE) onStep(false) else onStep(true)
                    },
                )
            }
            .pointerInput(Unit) {
                val dismissThresholdPx = VERTICAL_DISMISS_DP.dp.toPx()
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount ->
                        onVerticalDragDelta(dragAmount)
                    },
                    onDragEnd = {
                        onVerticalDragEnd(dismissThresholdPx)
                    },
                    onDragCancel = {
                        onVerticalDragEnd(Float.MAX_VALUE)
                    },
                )
            },
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
            val page = pages[index]
            val narrative = buildChapterNarrative(
                chapterId = page.toChapterId(),
                chapterIndex = index + 1,
                totalChapters = pages.size,
                title = page.name.lowercase().replace('_', ' '),
                headline = scene.description(page),
            )
            val spokenDescription = narrative.toSpokenDescription()
            Box(Modifier.fillMaxSize()) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (enableParallaxAndRotation) {
                            val signedOffset = ((pagerState.currentPage - index) + pagerState.currentPageOffsetFraction)
                                .coerceIn(-1f, 1f)
                            val absOffset = signedOffset.absoluteValue
                            val easedOff = ReplayMotionMath.easeInOutCubic(absOffset)
                            val scale = 1f - easedOff * 0.024f
                            scaleX = scale
                            scaleY = scale
                            translationX = signedOffset * size.width * 0.06f
                            alpha = 1f - easedOff * 0.36f
                        } else {
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            rotationZ = 0f
                            alpha = 1f
                        }
                    }
                    .semantics {
                        contentDescription = spokenDescription
                        liveRegion = LiveRegionMode.Polite
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            current = (index + 1).toFloat(),
                            range = 1f..pages.size.coerceAtLeast(1).toFloat(),
                            steps = pages.size.coerceAtLeast(1),
                        )
                        customActions = listOf(
                            CustomAccessibilityAction("Siguiente") {
                                onStep(true)
                                true
                            },
                            CustomAccessibilityAction("Anterior") {
                                onStep(false)
                                true
                            },
                            CustomAccessibilityAction(if (isPaused) "Reanudar" else "Pausar") {
                                onTogglePause()
                                true
                            },
                            CustomAccessibilityAction("Guardar imagen") {
                                onSaveImage()
                                true
                            },
                            CustomAccessibilityAction("Exportar video") {
                                onExportVideo()
                                true
                            },
                            CustomAccessibilityAction("Modo lectura") {
                                onOpenReadingMode()
                                true
                            },
                        )
                    },
            ) {
                // Every card that is not the settled one waits at the start of its own
                // timeline, in both swipe directions. Showing a revisited card in its
                // finished state and then restarting it at zero when the swipe settled
                // was a visible snap from full to blank.
                val elapsed = when {
                    index != current -> 0L
                    timerPage != current -> 0L
                    else -> (page.storyDurationMillis() * progress.value).toLong()
                }
                val isAudioPlaying = audioPlayingProvider() && showingIndex == index
                val currentAudioPosMs = if (isAudioPlaying) audioPositionMsProvider() else -1L
                val auraTransition = if (motionEnabled) {
                    val pagerIdx = pagerState.currentPage.coerceIn(0, pages.lastIndex)
                    val offsetFrac = pagerState.currentPageOffsetFraction
                    val absFrac = offsetFrac.absoluteValue
                    if (absFrac > 0.005f) {
                        val neighborIdx = (pagerIdx + if (offsetFrac > 0f) 1 else -1).coerceIn(0, pages.lastIndex)
                        when {
                            index == pagerIdx && neighborIdx != index -> ReplayAuraTransition(
                                targetPage = pages[neighborIdx],
                                progress = ReplayMotionMath.easeInOutCubic(absFrac),
                            )
                            index == neighborIdx && neighborIdx != pagerIdx -> ReplayAuraTransition(
                                targetPage = pages[pagerIdx],
                                progress = ReplayMotionMath.easeInOutCubic(1f - absFrac),
                            )
                            else -> null
                        }
                    } else null
                } else null

                drawIntoCanvas { canvas ->
                    scene.draw(
                        canvas.nativeCanvas,
                        size.width,
                        size.height,
                        page,
                        elapsed,
                        soundtrack[page],
                        isAudioPlaying,
                        motionEnabled,
                        includeProgress = false,
                        includeBrand = false,
                        includeNowPlaying = false,
                        audioPositionMs = currentAudioPosMs,
                        summaryTheme = summaryTheme,
                        transition = auraTransition,
                        visible = index == current,
                        audioFrame = if (index == current) audioFrameProvider() else ReplayAudioFrame.NEUTRAL,
                        reducedMotion = reducedMotion,
                        selectedMomentBarIndex = if (index == current) selectedMomentBarIndex else -1,
                        activeGenreCapsuleIndex = if (index == current) activeGenreCapsuleIndex else -1,
                        secondaryMotion = secondaryMotionEnabled,
                    )
                }
            }
            if (index == current && page == ReplayStoryPage.GENRES && summary != null && summary.genres.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 148.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    summary.genres.take(3).forEachIndexed { capsuleIdx, genre ->
                        val isSelected = activeGenreCapsuleIndex == capsuleIdx
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .semantics {
                                    contentDescription = genre.title
                                    selected = isSelected
                                }
                                .clickable { onSelectGenreCapsule(capsuleIdx) },
                        )
                    }
                }
            }
            if (index == current && page == ReplayStoryPage.ANNUAL_MOMENTS && summary != null) {
                val barCount = if ((summary.annual?.months?.size ?: 0) >= 2) {
                    summary.annual?.months?.size?.coerceAtMost(6) ?: 0
                } else {
                    4
                }
                if (barCount > 0) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 148.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(barCount) { barIdx ->
                            val isSelected = selectedMomentBarIndex == barIdx
                            Box(
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics {
                                        contentDescription = "Momento ${barIdx + 1}"
                                        selected = isSelected
                                    }
                                    .clickable { onSelectMomentBar(barIdx) },
                            )
                        }
                    }
                }
            }
            }
        }

        // Draw-phase-only cover match-cut overlay: glides shared lead artwork seamlessly across chapters
        if (motionEnabled) {
            Canvas(Modifier.fillMaxSize()) {
                val pagerIdx = pagerState.currentPage.coerceIn(0, pages.lastIndex)
                val offsetFrac = pagerState.currentPageOffsetFraction
                val absFrac = offsetFrac.absoluteValue
                if (absFrac > 0.02f && absFrac < 0.98f) {
                    val neighborIdx = (pagerIdx + if (offsetFrac > 0f) 1 else -1).coerceIn(0, pages.lastIndex)
                    if (neighborIdx != pagerIdx) {
                        drawIntoCanvas { canvas ->
                            scene.drawMatchCutOverlay(
                                canvas = canvas.nativeCanvas,
                                width = size.width,
                                height = size.height,
                                fromPage = pages[pagerIdx],
                                toPage = pages[neighborIdx],
                                progress = absFrac,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Left 35% taps restart (> 1200 ms) or go back (<= 1200 ms); right 65% taps advance. */
private const val BACK_ZONE = 0.35f
private const val HOLD_PAUSE_DELAY_MS = 180L
private const val VERTICAL_DISMISS_DP = 100f

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
