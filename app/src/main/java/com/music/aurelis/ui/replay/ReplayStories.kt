// SPDX-FileCopyrightText: © 2026 Aurelis

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.playback.AudioCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.HEADER_ART_PX
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.player.MeshGradientBackground
import com.music.aurelis.ui.player.MeshPalette
import com.music.aurelis.ui.player.rememberArtworkColors
import com.music.aurelis.ui.theme.AccentRed
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.absoluteValue

/**
 * The Replay as a run of full-screen cards you tap through.
 *
 * ## Why a story rather than a scroll
 *
 * The page below this already has every number on it, ranked and scrollable, and
 * that is the right shape for looking something up. It is the wrong shape for
 * being *told* something: a scroll gives every fact the same weight and lets the
 * eye run past the one that matters. A story gives each fact the whole screen
 * and a few seconds of nobody else's attention.
 *
 * ## The layout
 *
 * Every card is the same three bands, which is what makes eight of them read as
 * one piece rather than eight designs: a sentence at the top with the number in
 * it set bold, the thing that sentence is about in the middle, and the share
 * button at the bottom. The sentence carries the meaning, so a card that has
 * lost its artwork to a slow connection still says something.
 *
 * ## The mechanics people already know
 *
 * Tap the right of the screen to move on, the left to go back, hold anywhere to
 * stop the clock, swipe to move by hand, back or the cross to leave. None of it
 * is explained on screen: it is the same everywhere, and explaining it would be
 * the first thing on a page whose whole job is to be effortless.
 *
 * The auto-advance stops at the last card rather than closing — closing on a
 * timer takes the share button away from someone reaching for it.
 */
@Composable
fun ReplayStories(
    summary: ReplaySummary,
    start: ReplayStoryPage,
    onClose: () -> Unit,
    /** Shares the card that was on screen when the button was pressed. */
    onShare: (ReplayStoryPage) -> Unit,
    /**
     * Holds the clock while something is up in front of the story.
     *
     * The share sheet is the case: it covers the lower half of the card, takes a
     * second to draw its picture, and behind it the story was still counting
     * down — so by the time anyone had chosen an app, the card they were sending
     * was two cards further on than the one on screen.
     */
    paused: Boolean = false,
    reduceMotion: Boolean = false,
) {
    var localReduce by rememberSaveable { mutableStateOf(reduceMotion) }
    var manuallyPaused by rememberSaveable { mutableStateOf(false) }
    val motionEnabled = !localReduce && ValueAnimator.areAnimatorsEnabled()
    // A category with nothing in it has no card: an empty page in the middle of
    // a story reads as the app having lost something.
    val context = LocalContext.current
    val pages = remember(summary) { summary.replayPages() }
    var scene by remember(summary, context) { mutableStateOf(ReplayScene(context, summary, emptyMap())) }
    LaunchedEffect(summary, context) { scene = loadReplayScene(context, summary) }
    val pagerState = rememberPagerState(
        initialPage = (if (start == ReplayStoryPage.SUMMARY) pages.lastIndex
            else pages.indexOf(if (start in listOf(ReplayStoryPage.HABITS, ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND)) ReplayStoryPage.ANNUAL_MOMENTS else start)).coerceAtLeast(0),
        pageCount = { pages.size },
    )
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val current by remember(pages.size) { derivedStateOf { pagerState.settledPage.coerceIn(0, pages.lastIndex) } }
    val finished by remember(current, pages) { derivedStateOf { current == pages.lastIndex && progress.value >= 1f } }
    val elapsedSeconds by remember(current, pages) { derivedStateOf {
        (pages.take(current).sumOf { it.durationMillis() } + (pages[current].durationMillis()*progress.value).toLong()) / 1000L
    } }

    /**
     * Where a tap sends the story.
     *
     * Two things here are the fix for two separate bugs, and both come from a
     * tap and the auto-advance being able to move the pager at the same time.
     *
     *  - **The step is taken from [PagerState.settledPage], not `currentPage`.**
     *    `currentPage` flips to the destination halfway through a scroll, so a
     *    tap landing during the auto-advance was computing "next" from the page
     *    the story was already on its way to — and skipping one. `settledPage`
     *    is the last page that actually came to rest, so the worst a mistimed
     *    tap can do is ask for the transition already in flight.
     *  - **It snaps rather than animating.** An `animateScrollToPage` that gets
     *    cancelled mid-flight — which is exactly what a second scroll request
     *    does to it — leaves the pager wherever it had got to, which is the
     *    story sitting between two cards with neither readable. A snap has no
     *    in-between state to be interrupted in. It is also what every story
     *    player does: tapping is meant to feel like turning a page, not like
     *    starting a transition.
     */
    fun goTo(target: Int, animate: Boolean) {
        val next = target.coerceIn(0, pages.lastIndex)
        scope.launch {
            if (next == pagerState.settledPage) progress.snapTo(0f)
            if (animate && motionEnabled) pagerState.animateScrollToPage(next) else pagerState.scrollToPage(next)
        }
    }

    fun step(forward: Boolean) {
        val currentPage = pagerState.settledPage
        // On the last slide, forward tap closes the replay instead of staying put.
        if (forward && currentPage == pages.lastIndex) {
            manuallyPaused = true
            scope.launch { progress.snapTo(1f) }
            return
        }
        goTo(currentPage + if (forward) 1 else -1, animate = false)
    }

    var timerPage by remember { mutableStateOf(-1) }
    LaunchedEffect(current, held, paused, manuallyPaused, pagerState.isScrollInProgress) {
        if (timerPage != current) {
            progress.snapTo(0f)
            timerPage = current
        }
        if (held || paused || manuallyPaused || pagerState.isScrollInProgress) return@LaunchedEffect
        val duration = pages[current].durationMillis().toFloat()
        var lastTick = android.os.SystemClock.elapsedRealtime()
        while (progress.value < 1f) {
            delay(24)
            val now = android.os.SystemClock.elapsedRealtime()
            progress.snapTo((progress.value + (now-lastTick)/duration).coerceAtMost(1f))
            lastTick = now
        }
        if (current < pages.lastIndex) goTo(current + 1, animate = true)
    }

    var soundEnabled by rememberSaveable { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    val soundtrack = rememberReplaySoundtrack(summary, pages)
    // The card that is *showing* flips halfway through a slide rather than after
    // it, and it drives the music and the entrances: a card's song starts as the
    // card arrives, not a beat after it has.
    val showingIndex = pagerState.currentPage.coerceIn(0, pages.lastIndex)
    var audioPlaying by remember { mutableStateOf(false) }
    ReplayStoryAudio(
        track = soundtrack[pages[showingIndex]],
        nextTrack = pages.getOrNull(showingIndex + 1)?.let { soundtrack[it] },
        hasSoundtrack = soundtrack.isNotEmpty(),
        enabled = soundEnabled,
        paused = held || paused || manuallyPaused,
        lastPage = showingIndex == pages.lastIndex,
        progress = progress,
        onPlaying = { audioPlaying = it },
    )
    val view = LocalView.current
    val window = remember(context) { context.findActivity()?.window }
    DisposableEffect(window, view, paused) {
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousBehavior = controller?.systemBarsBehavior
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (paused) controller?.show(WindowInsetsCompat.Type.systemBars())
        else controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (previousBehavior != null) controller?.systemBarsBehavior = previousBehavior
        }
    }
    LaunchedEffect(controlsVisible, current, manuallyPaused, paused) {
        if (controlsVisible && !manuallyPaused && !paused) {
            delay(CONTROLS_HIDE_DELAY_MS)
            controlsVisible = false
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF0B1020))) {
        Stage(
            pages = pages, pagerState = pagerState, summary = summary,
            current = current, progress = progress, onHold = { held = it },
            onStep = { forward -> controlsVisible = true; step(forward) },
            onSeek = { controlsVisible = true; goTo(it, false) }, onClose = onClose,
            soundEnabled = soundEnabled, onToggleSound = { soundEnabled = !soundEnabled },
            onToggleControls = { controlsVisible = !controlsVisible },
            motionEnabled = motionEnabled, showingIndex = showingIndex,
            soundtrack = soundtrack, audioPlaying = audioPlaying, scene = scene,
        )
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            enter = if (motionEnabled) fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 3 } else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 3 } else ExitTransition.None,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60B1020), Color(0xF50B1020))))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "${current + 1} / ${pages.size} · " + formatReplayTime(elapsedSeconds * 1000L) + " / " + formatReplayTime(pages.sumOf { it.durationMillis() }),
                    color = Color(0xFFB8C7E8), fontSize = 11.sp, modifier = Modifier.padding(bottom = 7.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReplayControl(Icons.Rounded.Replay, stringResource(R.string.replay2_restart)) {
                        manuallyPaused = false; goTo(0, false)
                    }
                    ReplayControl(Icons.Rounded.SkipPrevious, stringResource(R.string.replay2_previous)) { goTo(current - 1, false) }
                    ReplayControl(if (manuallyPaused || finished) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        stringResource(if (manuallyPaused || finished) R.string.play else R.string.pause), primary = true) {
                        if (finished) { manuallyPaused = false; goTo(0, true) }
                        else manuallyPaused = !manuallyPaused
                    }
                    ReplayControl(Icons.Rounded.SkipNext, stringResource(R.string.replay2_next)) { step(true) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = localReduce, onCheckedChange = { localReduce = it })
                    Text(stringResource(R.string.replay2_reduce_motion), color = Color(0xFFCAD5EC), fontSize = 11.sp)
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0xFF1B2946))
                        .clickable { onShare(pages[current]) }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.share_my_replay), color = Color.White, fontWeight = FontWeight.W700, fontSize = 14.sp)
                    Spacer(Modifier.width(7.dp))
                    Icon(Icons.Rounded.IosShare, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}


/**
 * Which recording each card plays, loaded once for the whole story.
 *
 * Resolved from local storage and the existing complete, previously played
 * cache. No new network requests are made.
 */
@Composable
private fun rememberReplaySoundtrack(
    summary: ReplaySummary,
    pages: List<ReplayStoryPage>,
): Map<ReplayStoryPage, ReplayTrack> {
    val context = LocalContext.current
    var soundtrack by remember(summary, pages, context) {
        mutableStateOf<Map<ReplayStoryPage, ReplayTrack>>(emptyMap())
    }
    LaunchedEffect(summary, pages, context) {
        val library = try {
            LocalMediaRepository.getLocalMusic(context).associateBy { it.videoId }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
        val cached = try {
            AudioCache.replayCachedSources(summary.songs.map { it.song })
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
        val selected = replaySoundtrack(summary, pages, library, cached)
        soundtrack = ReplayBestPart.resolveTracks(selected, library.keys)
    }
    return soundtrack
}

/**
 * Two private decks, so one card's recording can fade out underneath the next
 * card's fade-in instead of the music cutting from one song to the other.
 *
 * The deck that is [front] is the one the current card wants; the other one is
 * either idle or finishing its fade-out. A new recording is always prepared on
 * the idle deck, started at [replayPreviewStartMs], and faded in by [tick].
 * Everything here runs on the main thread, like the ExoPlayers it owns.
 */
private class ReplayDecks(context: Context) {
    private class Deck(val player: ExoPlayer) {
        var gain = 0f
        var uri: String? = null
        var startMs: Long = 0L
        var startPending = false
        var preloaded = false
    }

    private val sourceFactory = DefaultMediaSourceFactory(AudioCache.replayPreviewFactory(context))
    private val deckA = newDeck(context)
    private val deckB = newDeck(context)
    private var front = deckA
    private var released = false

    private fun newDeck(context: Context): Deck {
        val player = ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(sourceFactory)
            .build()
        player.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            false,
        )
        player.setHandleAudioBecomingNoisy(true)
        // A recording shorter than its card loops rather than leaving it silent.
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.volume = 0f
        val deck = Deck(player)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && deck.startPending) {
                    deck.startPending = false
                    val duration = player.duration
                    val preferred = deck.startMs.takeIf { it > 0L } ?: replayPreviewStartMs(duration)
                    val start = if (duration > 0L) preferred.coerceAtMost(
                        (duration - REPLAY_PREVIEW_WINDOW_MS).coerceAtLeast(0L),
                    ) else preferred
                    if (start > 0L) player.seekTo(start)
                }
            }
        })
        return deck
    }

    private fun other() = if (front === deckA) deckB else deckA

    private fun prepare(deck: Deck, uri: String?, preload: Boolean, startMs: Long = 0L) {
        deck.player.playWhenReady = false
        deck.player.volume = 0f
        deck.player.stop()
        deck.player.clearMediaItems()
        deck.gain = 0f
        deck.uri = uri
        deck.startMs = startMs.coerceAtLeast(0L)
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
        if (idle.uri != uri || idle.startMs != track.startMs) prepare(idle, uri, true, track.startMs)
    }

    fun show(track: ReplayTrack?) {
        val uri = track?.uri
        val startMs = track?.startMs ?: 0L
        if (released || (uri == front.uri && startMs == front.startMs)) return
        val incoming = other()
        if (!incoming.preloaded || incoming.uri != uri || incoming.startMs != startMs) {
            prepare(incoming, uri, false, startMs)
        }
        incoming.preloaded = false
        front = incoming
    }

    /**
     * One step of the mix, every 32 ms. [allowed] is whether anything may play
     * right now (focus held, no finger on the card); [ending] scales the front
     * deck down over the last moments of the final card, which has no next card
     * to crossfade into. Returns whether the front recording is audible.
     */
    fun tick(allowed: Boolean, ending: Float): Boolean {
        if (released) return false
        step(deckA, deckA === front, allowed, ending)
        step(deckB, deckB === front, allowed, ending)
        return front.uri != null && front.player.isPlaying && front.player.volume > 0.02f
    }

    private fun step(deck: Deck, isFront: Boolean, allowed: Boolean, ending: Float) {
        val player = deck.player
        if (isFront) {
            val play = deck.uri != null && allowed && !deck.startPending
            if (player.playWhenReady != play) player.playWhenReady = play
            deck.gain = when {
                // Held or out of focus: come back in with a fade instead of a jump.
                !allowed -> 0f
                player.isPlaying -> (deck.gain + FADE_IN_STEP).coerceAtMost(1f)
                else -> deck.gain
            }
            player.volume = MAX_VOLUME * deck.gain * ending
        } else {
            if (deck.preloaded) return
            if (!allowed) {
                deck.gain = 0f
                player.playWhenReady = false
            } else if (front.uri == null || front.player.isPlaying || front.player.playerError != null) {
                deck.gain = (deck.gain - FADE_OUT_STEP).coerceAtLeast(0f)
            } else if (deck.gain > 0f) {
                player.playWhenReady = true
            }
            player.volume = MAX_VOLUME * deck.gain
            if (deck.gain == 0f && deck.uri != null) {
                player.playWhenReady = false
                player.stop()
                player.clearMediaItems()
                deck.uri = null
                deck.startPending = false
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        deckA.player.release()
        deckB.player.release()
    }
}

/** The loudest a preview gets: it sits under the person's own music volume, not on top of it. */
private const val MAX_VOLUME = 0.85f
private const val CONTROLS_HIDE_DELAY_MS = 2_800L

/** About half a second to fade in and a little less to fade out, at one step per 32 ms tick. */
private const val FADE_IN_STEP = 0.04f
private const val FADE_OUT_STEP = 0.04f

/**
 * A private, foreground-only preview. It never enters the MediaSession queue or
 * listening recorder, and it plays [track] — the recording that belongs to the
 * card on screen — until the card changes, when [ReplayDecks] crossfades to the
 * next one.
 */
@Composable
private fun ReplayStoryAudio(
    track: ReplayTrack?,
    nextTrack: ReplayTrack?,
    hasSoundtrack: Boolean,
    enabled: Boolean,
    paused: Boolean,
    lastPage: Boolean,
    progress: Animatable<Float, *>,
    onPlaying: (Boolean) -> Unit,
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
    // One pair of private decks and one audio-focus lease for the entire recap,
    // not a release/reacquire cycle on every card.
    DisposableEffect(context, enabled, foreground, hasSoundtrack) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var created: ReplayDecks? = null
        var request: AudioFocusRequest? = null
        focused = false
        if (enabled && foreground && hasSoundtrack && audio != null) {
            try {
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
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

    // The card changed: hand the new recording to the decks, which crossfade.
    LaunchedEffect(decks, track?.uri, track?.startMs) { decks?.show(track) }

    LaunchedEffect(decks, focused, paused, lastPage, nextTrack?.uri, nextTrack?.startMs) {
        val mixer = decks ?: return@LaunchedEffect
        val allowed = focused && !paused
        var audible = false
        try {
            while (isActive) {
                // Only the final card fades itself out; every other card is
                // crossfaded into the next by the decks.
                val ending = if (lastPage) ((1f - progress.value) / 0.045f).coerceIn(0f, 1f) else 1f
                val now = mixer.tick(allowed, ending)
                if (allowed) mixer.preload(nextTrack)
                if (now != audible) {
                    audible = now
                    onPlaying(now)
                }
                delay(32)
            }
        } finally {
            onPlaying(false)
        }
    }
}

/** The story card itself, inside whatever box [StoryFrame] gave it. */
private fun formatReplayTime(ms: Long): String {
    val seconds = ms / 1000L
    return (seconds / 60L).toString() + ":" + (seconds % 60L).toString().padStart(2, '0')
}

@Composable
private fun ReplayControl(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    primary: Boolean = false,
    action: () -> Unit,
) {
    Box(Modifier.size(if (primary) 49.dp else 40.dp).clip(CircleShape)
        .background(if (primary) Color(0xFFD3E0FF) else Color(0xFF1B2439)).clickable(onClick = action),
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = if (primary) Color(0xFF0B1830) else Color.White, modifier = Modifier.size(23.dp))
    }
}

@Composable
private fun Stage(
    pages: List<ReplayStoryPage>,
    pagerState: PagerState,
    summary: ReplaySummary,
    current: Int,
    progress: Animatable<Float, *>,
    onHold: (Boolean) -> Unit,
    onStep: (Boolean) -> Unit,
    onSeek: (Int) -> Unit,
    onClose: () -> Unit,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    onToggleControls: () -> Unit,
    motionEnabled: Boolean,
    showingIndex: Int,
    soundtrack: Map<ReplayStoryPage, ReplayTrack>,
    audioPlaying: Boolean,
    scene: ReplayScene,
) {
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        detectTapGestures(
            onPress = { onHold(true); try { tryAwaitRelease() } finally { onHold(false) } },
            onLongPress = {},
            onTap = { offset ->
                val fraction = offset.x / size.width.coerceAtLeast(1)
                when {
                    fraction < BACK_ZONE -> onStep(false)
                    fraction > 1f - BACK_ZONE -> onStep(true)
                    else -> onToggleControls()
                }
            },
        )
    }) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
            val page = pages[index]
            val description = scene.description(page)
            val pageOffset = if (motionEnabled) {
                ((pagerState.currentPage - index) + pagerState.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
            } else 0f
            Canvas(Modifier.fillMaxSize().graphicsLayer {
                val scale = 1f - pageOffset * 0.045f
                scaleX = scale
                scaleY = scale
                alpha = 1f - pageOffset * 0.24f
            }.semantics { contentDescription = description }) {
                val elapsed = when {
                    index < current -> page.durationMillis()
                    index > current -> 0L
                    else -> (page.durationMillis()*progress.value).toLong()
                }
                drawIntoCanvas { canvas ->
                    scene.draw(canvas.nativeCanvas, size.width, size.height, page, elapsed,
                        soundtrack[page], audioPlaying && showingIndex == index, motionEnabled, includeProgress = false, includeBrand = false)
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val page = pages[current]
            drawIntoCanvas { canvas ->
                scene.drawChrome(canvas.nativeCanvas, size.width, size.height, page,
                    (page.durationMillis() * progress.value).toLong(), motionEnabled)
            }
        }
        Row(Modifier.fillMaxWidth().height(19.dp).align(Alignment.TopCenter).padding(horizontal = 10.dp)) {
            pages.forEachIndexed { index, page ->
                val label = scene.description(page)
                Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = label }.clickable { onSeek(index) })
            }
        }
        Row(Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 20.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close_replay),
                tint = Color.White, modifier = Modifier.size(29.dp).clip(CircleShape).clickable(onClick = onClose).padding(5.dp))
            Icon(if (soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = stringResource(if (soundEnabled) R.string.pause else R.string.play),
                tint = Color.White, modifier = Modifier.size(29.dp).clip(CircleShape).clickable(onClick = onToggleSound).padding(5.dp))
        }
    }
}

/**
 * The furniture that doesn't move between cards: the cross, the run of progress
 * segments, and the two words saying what this is.
 *
 * Drawn over the pager rather than inside each page so it stays put while the
 * cards slide under it — a header that swipes with its page reads as eight
 * headers rather than one.
 */
@Composable
private fun StoryChrome(
    label: String,
    count: Int,
    current: Int,
    progress: Float,
    onClose: () -> Unit,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            Icon(
                imageVector = if (soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = stringResource(if (soundEnabled) R.string.pause else R.string.play),
                tint = Color.White,
                modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onToggleSound).padding(4.dp),
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.close_replay),
                tint = Color.White,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose)
                    .padding(4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(count) { index ->
                Segment(
                    fraction = when {
                        index < current -> 1f
                        index > current -> 0f
                        else -> progress
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                // "Replay'26" for a year, which is the shape everyone knows this
                // by. A month or "All time" has no two-digit form and is spelt
                // out rather than truncated into nonsense.
                text = if (label.length == 4 && label.all { it.isDigit() }) {
                    "Replay ${label.takeLast(2)}"
                } else {
                    "Replay · $label"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.W700,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            // The mark and the word together, the way the card carries it.
            Icon(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(width = 26.dp, height = 17.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "Aurelis Music",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.W700,
                color = Color.White.copy(alpha = 0.9f),
            )
        }
    }
}

@Composable
private fun Segment(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(2.5.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.28f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(2.5.dp)
                .background(Color.White),
        )
    }
}

// ── One card ────────────────────────────────────────────────────────────────

@Composable
private fun StoryPage(
    page: ReplayStoryPage,
    summary: ReplaySummary,
    onShare: (ReplayStoryPage) -> Unit,
    track: ReplayTrack?,
    playing: Boolean,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .padding(top = CHROME_HEIGHT, bottom = 18.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize()) {
                val headline = summary.storyHeadline(LocalContext.current, page)
                when (page) {
                    ReplayStoryPage.INTRO -> Intro(summary, headline)
                    ReplayStoryPage.MINUTES -> Minutes(summary, headline)
                    ReplayStoryPage.SONGS ->
                        Leaderboard(headline, summary.songRows(STORY_ROWS), circular = false)
                    ReplayStoryPage.ARTISTS ->
                        Leaderboard(headline, summary.artistRows(STORY_ROWS), circular = true)
                    ReplayStoryPage.ALBUMS ->
                        Leaderboard(headline, summary.albumRows(STORY_ROWS), circular = false)
                    ReplayStoryPage.GENRES -> Genres(summary, headline)
                    ReplayStoryPage.HABITS -> Habits(summary, headline)
                    ReplayStoryPage.ANNUAL_MOMENTS -> Moments(summary, headline)
                    ReplayStoryPage.ANNUAL_MONTHS_FIRST, ReplayStoryPage.ANNUAL_MONTHS_SECOND -> Moments(summary, headline)
                    ReplayStoryPage.SUMMARY -> Recap(summary, headline)
                }
            }
        }
        // The share button is on every card, not only the last one: the card
        // somebody wants to send is whichever one surprised them, and making
        // them sit through the rest to reach a button is how a share doesn't
        // happen. It sends *this* card — the one being looked at — because that
        // is the one that prompted the tap; the whole-Replay picture is what the
        // button at the foot of the Replay page produces.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // What this card is playing, on the left; the share button stays where it was.
            Box(Modifier.weight(1f)) {
                NowPlayingPill(track, playing, Modifier.align(Alignment.CenterStart))
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f))
                    .clickable { onShare(page) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.IosShare,
                    contentDescription = stringResource(R.string.share_my_replay),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun Moments(summary: ReplaySummary, headline: List<HeadlineRun>) {
    Headline(headline)
    val rows = summary.replayMoments(LocalContext.current)
    Spacer(Modifier.height(18.dp))
    rows.chunked(2).forEachIndexed { index, pair ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEachIndexed { column, (label, value) ->
                Column(Modifier.weight(1f).staggered(index * 2 + column + 1)
                    .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.10f)).padding(12.dp)) {
                    Text(label, color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(5.dp))
                    Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.W800, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** Rows of the annual cards, each arriving a beat after the one above it. */
@Composable
private fun AnnualStory(headline: List<HeadlineRun>, rows: List<Pair<String, String>>) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Headline(headline)
        rows.forEachIndexed { index, (label, value) ->
            Column(
                Modifier.fillMaxWidth()
                    .staggered(index + 1)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(label, color = Color.White.copy(alpha = 0.76f), style = MaterialTheme.typography.labelMedium)
                Text(value, color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/**
 * The sentence at the top of every card.
 *
 * Two weights in one line rather than a heading and a subheading, which is what
 * lets the number be the loud part of an ordinary sentence instead of a figure
 * with a caption under it. [parts] pairs each run of text with whether it is the
 * emphasised one. It lifts into place first, then the rest of the card follows.
 */
@Composable
private fun Headline(
    parts: List<HeadlineRun>,
    modifier: Modifier = Modifier.staggered(0, rise = 18.dp),
) {
    Text(
        text = buildAnnotatedString {
            parts.forEach { run ->
                withStyle(
                    SpanStyle(
                        fontWeight = if (run.bold) FontWeight.W800 else FontWeight.W600,
                        color = if (run.bold) Color.White else Color.White.copy(alpha = 0.62f),
                    ),
                ) { append(run.text) }
            }
        },
        style = MaterialTheme.typography.displayLarge,
        fontSize = 30.sp,
        lineHeight = 37.sp,
        modifier = modifier.fillMaxWidth(),
    )
}

// ── The cards ───────────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.Intro(summary: ReplaySummary, headline: List<HeadlineRun>) {
    Headline(headline)
    Spacer(Modifier.weight(1f))
    ArtworkCollage(summary)
    Spacer(Modifier.weight(1f))
    Text(
        text = stringResource(R.string.replay_private_counting),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.5f),
        modifier = Modifier.staggered(5),
    )
}

/**
 * The minutes headline with its figure counting up from zero.
 *
 * The finished sentence is laid out invisibly underneath, so the card holds the
 * height it will end up with while the number is still climbing and nothing
 * below it jumps.
 */
@Composable
private fun CountingHeadline(summary: ReplaySummary, finished: List<HeadlineRun>) {
    val context = LocalContext.current
    val progress = rememberCount(delayMillis = 250, durationMillis = 1_900)
    val fraction = progress.value
    Box {
        Headline(finished, Modifier.alpha(0f))
        Headline(
            parts = if (fraction >= 1f) {
                finished
            } else {
                summary.storyHeadline(context, ReplayStoryPage.MINUTES, minutes = scaled(summary.minutes, fraction))
            },
            modifier = Modifier.staggered(0, rise = 18.dp),
        )
    }
}

@Composable
private fun ColumnScope.Minutes(summary: ReplaySummary, headline: List<HeadlineRun>) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    CountingHeadline(summary, headline)
    Spacer(Modifier.weight(1f))
    ArtworkCollage(summary)
    Spacer(Modifier.weight(1f))
    Text(
        // "That's 0 hours" is what an unconditional hours line says for the
        // first afternoon of listening, and it reads as the page failing to
        // count rather than as a small number. Under an hour, the plays are the
        // only figure worth restating.
        text = buildString {
            if (summary.hours >= 1) {
                append(uiResources.getString(R.string.replay_hours_across, grouped(summary.hours)))
            } else {
                append(uiResources.getString(R.string.replay_across))
                append(" ")
            }
            // Add a comma+space separator between the hours and the track count
            if (summary.hours >= 1) {
                append(", ")
            }
            append(context.resources.getQuantityString(
                R.plurals.replay_play_count,
                summary.totalPlays,
                grouped(summary.totalPlays.toLong()),
            ))
            // Replace period+comma with just a comma
            if (summary.peakHour != null) {
                append(", mostly around ")
                append(formatHour(context, summary.peakHour!!))
                append(".")
            } else {
                append(".")
            }
        },
        style = MaterialTheme.typography.bodyLarge,
        color = Color.White.copy(alpha = 0.62f),
        modifier = Modifier.staggered(5),
    )
}

/** "1h 23m · 41 plays", counting both figures up together; exactly the final text at 1. */
private fun countedListening(context: android.content.Context, ms: Long, plays: Int, fraction: Float): String {
    val shownPlays = scaled(plays, fraction)
    return "${formatListening(context, scaled(ms, fraction))} · " + context.resources.getQuantityString(
        R.plurals.replay_play_count,
        shownPlays,
        grouped(shownPlays.toLong()),
    )
}

/**
 * A number one with its runners-up.
 *
 * The same card for songs, artists and albums, because the shape of the fact is
 * identical in all three and only the noun changes. The ranked four underneath
 * are the part Apple's version leaves out and the reason this is worth opening
 * twice: the hero is the answer, the list is the evidence.
 *
 * The listening time of every entry counts up from zero when the card arrives,
 * and each runner-up has a bar behind it that grows to its share of the leader's.
 */
@Composable
private fun ColumnScope.Leaderboard(
    headline: List<HeadlineRun>,
    rows: List<ReplayRow>,
    circular: Boolean,
) {
    val context = LocalContext.current
    val lead = rows.firstOrNull() ?: return
    val shape = if (circular) CircleShape else RoundedCornerShape(10.dp)
    val pop = rememberPop(delayMillis = 150)
    Headline(headline)
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Cover(
            lead.artworkUrl, lead.title, 116.dp, shape, HEADER_ART_PX,
            modifier = Modifier.floating(rememberDrift(), amplitude = 5.dp, phase = 0).popIn(pop),
            elevated = true,
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).staggered(1)) {
            Text(
                text = lead.title,
                style = MaterialTheme.typography.headlineMedium,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.W800,
                color = Color.White,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            lead.subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            CountingText(
                format = { countedListening(context, lead.ms, lead.plays, it) },
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.55f),
                delayMillis = 350,
                durationMillis = 1_500,
            )
        }
    }
    Spacer(Modifier.weight(1f))
    val leadMs = lead.ms.coerceAtLeast(1L).toFloat()
    rows.drop(1).forEachIndexed { index, row ->
        Box(
            Modifier
                .fillMaxWidth()
                .staggered(2 + index)
                .clip(RoundedCornerShape(12.dp)),
        ) {
            GrowBar(
                fraction = row.ms / leadMs,
                modifier = Modifier.matchParentSize(),
                delayMillis = 450 + index * 90,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RankBadge(row.rank, AccentRed)
                Cover(row.artworkUrl, row.title, 36.dp, shape, ROW_ART_PX)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.W600,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CountingText(
                    format = { formatListening(context, scaled(row.ms, it)) },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.5f),
                    delayMillis = 500 + index * 90,
                    durationMillis = 1_300,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.Genres(summary: ReplaySummary, headline: List<HeadlineRun>) {
    val context = LocalContext.current
    val rows = summary.genreRows(STORY_ROWS)
    val lead = rows.firstOrNull() ?: return
    Headline(headline)
    Spacer(Modifier.weight(1f))
    Text(
        text = lead.title,
        style = MaterialTheme.typography.displayLarge,
        fontSize = 60.sp,
        lineHeight = 62.sp,
        fontWeight = FontWeight.W800,
        color = Color.White,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.staggered(1, rise = 34.dp),
    )
    CountingText(
        format = { formatListening(context, scaled(lead.ms, it)) },
        style = MaterialTheme.typography.titleMedium,
        color = Color.White.copy(alpha = 0.6f),
        delayMillis = 400,
        durationMillis = 1_500,
    )
    Spacer(Modifier.height(22.dp))
    val leadMs = lead.ms.coerceAtLeast(1L).toFloat()
    rows.drop(1).forEachIndexed { index, row ->
        Box(
            Modifier
                .fillMaxWidth()
                .staggered(3 + index)
                .clip(RoundedCornerShape(12.dp)),
        ) {
            GrowBar(
                fraction = row.ms / leadMs,
                modifier = Modifier.matchParentSize(),
                delayMillis = 500 + index * 90,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RankBadge(row.rank, AccentRed)
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.W600,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.weight(1f),
                )
                CountingText(
                    format = { formatListening(context, scaled(row.ms, it)) },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.45f),
                    delayMillis = 550 + index * 90,
                    durationMillis = 1_300,
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ColumnScope.Habits(summary: ReplaySummary, headline: List<HeadlineRun>) {
    val context = LocalContext.current
    Headline(headline)
    Spacer(Modifier.weight(1f))
    var index = 1
    if (summary.distinctAlbums > 0) {
        BigStat(
            value = grouped(summary.distinctAlbums.toLong()),
            label = stringResource(R.string.different_albums),
            index = index++,
            countTo = summary.distinctAlbums.toLong(),
        )
    }
    summary.busiestDay?.let {
        BigStat(
            value = formatDay(context, it),
            label = stringResource(R.string.your_biggest_day, formatListening(context, summary.busiestDayMs)),
            index = index++,
        )
    }
    summary.peakHour?.let {
        BigStat(
            value = formatHour(context, it),
            label = stringResource(R.string.when_you_listen_the_most),
            index = index++,
        )
    }
    Spacer(Modifier.height(8.dp))
}

/** A figure with its caption. With [countTo] the figure counts up to it instead of just appearing. */
@Composable
private fun BigStat(value: String, label: String, index: Int, countTo: Long? = null) {
    Column(Modifier.padding(bottom = 22.dp).staggered(index, rise = 30.dp)) {
        if (countTo != null) {
            CountingText(
                format = { grouped(scaled(countTo, it)) },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.W800,
                color = Color.White,
                delayMillis = 200 + index * STAGGER_COUNT_DELAY,
                durationMillis = 1_400,
            )
        } else {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.W800,
                color = Color.White,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.58f),
        )
    }
}

/** A count starts a little after its block has lifted into place. */
private const val STAGGER_COUNT_DELAY = 90

@Composable
private fun ColumnScope.Recap(summary: ReplaySummary, headline: List<HeadlineRun>) {
    Headline(headline)
    Spacer(Modifier.height(20.dp))
    Text(formatMinutes(summary.totalMs), color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.W800, modifier = Modifier.staggered(1))
    Text(stringResource(R.string.minutes), color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(stringResource(R.string.top_song) to summary.songs.take(5).map { it.song.title },
            stringResource(R.string.top_artist) to summary.artists.take(5).map { it.title }).forEach { (label, items) ->
            Column(Modifier.weight(1f).staggered(2)) {
                Text(label, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.W700)
                items.forEachIndexed { index, item ->
                    Text("${index + 1}. $item", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    summary.albums.firstOrNull()?.let { RecapLine(stringResource(R.string.top_album), it.title, index = 3) }
    summary.genres.firstOrNull()?.let { RecapLine(stringResource(R.string.top_genre), it.title, index = 4) }
    Spacer(Modifier.weight(1f))
}

@Composable
private fun RecapLine(label: String, value: String, index: Int) {
    Row(
        Modifier.fillMaxWidth().staggered(index, rise = 20.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.5f),
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.W700,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * What the card is playing: the song's name, with level bars while it is
 * actually audible and a plain note while it is not (muted, held, or still
 * loading). Nothing at all on a card that has no recording.
 */
@Composable
private fun NowPlayingPill(track: ReplayTrack?, playing: Boolean, modifier: Modifier = Modifier) {
    if (track == null) return
    val artist = track.song.artist.takeIf { it.isNotBlank() }
    Row(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (playing) {
            Equalizer(Modifier.size(width = 14.dp, height = 14.dp))
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (artist != null) "${track.song.title} · $artist" else track.song.title,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = 0.9f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ── Pieces ──────────────────────────────────────────────────────────────────

@Composable
private fun Cover(
    url: String?,
    fallbackText: String,
    size: Dp,
    shape: Shape,
    px: Int,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
) {
    val base = modifier
        .size(size)
        .let { if (elevated) it.shadow(18.dp, shape, clip = false) else it }
        .clip(shape)
    when {
        url != null -> AsyncImage(
            model = url.artworkAt(px),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = base,
        )
        fallbackText.isNotBlank() -> Box(base) { InitialTile(fallbackText, size, shape) }
        else -> Box(base.background(Color.White.copy(alpha = 0.10f)))
    }
}

/**
 * The scatter of covers and faces the opening cards are built around.
 *
 * Deliberately hand-placed rather than laid out. A grid of the top six looks
 * like a search result; the point of this is to look like a pile of records
 * someone has been through, which needs overlap, rotation and inconsistent
 * sizes — none of which any layout the framework offers will produce, and all of
 * which are stable here because the offsets are fractions of the box rather than
 * pixel positions.
 *
 * Artists come back as circles and releases as squares, which is the same
 * distinction every music app makes and the only label these need.
 */
@Composable
private fun ArtworkCollage(summary: ReplaySummary, modifier: Modifier = Modifier) {
    val covers = remember(summary) {
        summary.songs.mapNotNull { it.song.thumbnailUrl }.distinct().take(3)
    }
    val faces = remember(summary) {
        summary.artists.mapNotNull { it.artworkUrl }.distinct()
            .filterNot { it in covers }
            .take(3)
    }
    if (covers.isEmpty() && faces.isEmpty()) return
    // Each piece lands with a bounce, one after the other, then floats on its
    // own slow cycle — the pile is alive rather than a picture of a pile.
    val drift = rememberDrift()

    BoxWithConstraints(modifier.fillMaxWidth().height(300.dp)) {
        val w = maxWidth
        val h = maxHeight
        // Top-left corner as a fraction of the box, then the size and the tilt.
        // Every anchor is chosen so `fraction * width + size` lands inside the
        // box on the narrowest frame this is drawn in — a piece cropped by the
        // edge reads as a layout that overflowed, not as a pile.
        val squares = listOf(
            Triple(0.26f to 0.34f, 168.dp, -3f),
            Triple(0.05f to 0.10f, 88.dp, -9f),
            Triple(0.62f to 0.04f, 72.dp, 7f),
        )
        val circles = listOf(
            Triple(0.02f to 0.62f, 62.dp, 0f),
            Triple(0.70f to 0.34f, 76.dp, 0f),
            Triple(0.44f to 0.78f, 66.dp, 0f),
        )
        covers.forEachIndexed { index, url ->
            val (position, size, angle) = squares[index]
            val pop = rememberPop(delayMillis = 150 + index * 130)
            Cover(
                url = url,
                fallbackText = "",
                size = size,
                shape = RoundedCornerShape(4.dp),
                px = CARD_ART_PX,
                modifier = Modifier
                    .offset(x = w * position.first, y = h * position.second)
                    .rotate(angle)
                    .floating(drift, amplitude = 7.dp, phase = index)
                    .popIn(pop),
                elevated = true,
            )
        }
        faces.forEachIndexed { index, url ->
            val (position, size, _) = circles[index]
            val pop = rememberPop(delayMillis = 450 + index * 130)
            Cover(
                url = url,
                fallbackText = "",
                size = size,
                shape = CircleShape,
                px = CARD_ART_PX,
                modifier = Modifier
                    .offset(x = w * position.first, y = h * position.second)
                    .floating(drift, amplitude = 5.dp, phase = index + 1)
                    .popIn(pop),
                elevated = true,
            )
        }
    }
}

/** [this] with every colour turned [degrees] around the wheel, tone untouched. */
private fun MeshPalette.rotated(degrees: Float): MeshPalette {
    if (degrees == 0f) return this
    return MeshPalette(
        colors.map { color ->
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color.toArgb(), hsl)
            hsl[0] = (hsl[0] + degrees) % 360f
            Color(ColorUtils.HSLToColor(hsl))
        },
    )
}

/**
 * How much room [StoryChrome] takes above a card's content — the cross, the
 * segments and the two words, measured rather than guessed at because the
 * chrome is drawn over the pager and cannot push anything down.
 */
private val CHROME_HEIGHT = 96.dp

/** How far down a chart a card goes. */
private const val STORY_ROWS = 5

/** How long a card holds before moving on, unless a finger is on the screen. */

/** The share of the width that means "back" — the left edge, as everywhere else. */
private const val BACK_ZONE = 0.32f

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
