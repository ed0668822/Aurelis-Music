// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.music.aurelis.data.innertube.MostReplayed
import com.music.aurelis.data.model.Song
import com.music.aurelis.download.Downloads
import com.music.aurelis.playback.AudioCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.sqrt

enum class ReplayAudioMode {
    SILENT,
    AMBIENT,
    PREVIEW,
    CLIP,
}

/**
 * Contract for original authorized ambient audio packaged with Aurelis.
 * Until a verified asset is delivered, [SilentAmbientAssetProvider] returns [Silent].
 */
sealed interface AmbientAudioSource {
    data object Silent : AmbientAudioSource
    data class VerifiedAsset(
        val assetPath: String,
        val licenseId: String,
        val attribution: String,
    ) : AmbientAudioSource
}

interface ReplayAmbientAssetProvider {
    fun resolve(): AmbientAudioSource
}

object SilentAmbientAssetProvider : ReplayAmbientAssetProvider {
    override fun resolve(): AmbientAudioSource = AmbientAudioSource.Silent
}

/** Input snapshot for pure audio arbitration decisions. */
data class ReplayAudioInputs(
    val mainPlaybackActive: Boolean,
    val screenVisible: Boolean,
    val muted: Boolean,
    val exporting: Boolean,
    val hasFocusLossOrCall: Boolean,
    val headphonesDisconnected: Boolean,
    val previewRequested: Boolean,
    val previewLocalUriAvailable: Boolean,
    val ambientSource: AmbientAudioSource,
    val clipRequested: Boolean = false,
    val clipAvailable: Boolean = false,
    val heldOrPaused: Boolean = false,
)

/** Pure arbitrator ensuring main [com.music.aurelis.playback.PlaybackService] always wins. */
object ReplayAudioArbitrator {
    fun decide(inputs: ReplayAudioInputs): ReplayAudioMode = when {
        inputs.mainPlaybackActive -> ReplayAudioMode.SILENT
        !inputs.screenVisible -> ReplayAudioMode.SILENT
        inputs.muted -> ReplayAudioMode.SILENT
        inputs.exporting -> ReplayAudioMode.SILENT
        inputs.hasFocusLossOrCall -> ReplayAudioMode.SILENT
        inputs.headphonesDisconnected -> ReplayAudioMode.SILENT
        inputs.heldOrPaused -> ReplayAudioMode.SILENT
        inputs.previewRequested && inputs.previewLocalUriAvailable -> ReplayAudioMode.PREVIEW
        inputs.clipRequested && inputs.clipAvailable -> ReplayAudioMode.CLIP
        inputs.ambientSource is AmbientAudioSource.VerifiedAsset -> ReplayAudioMode.AMBIENT
        else -> ReplayAudioMode.SILENT
    }
}

data class ReplayAudioUiState(
    val mode: ReplayAudioMode = ReplayAudioMode.SILENT,
    val muted: Boolean = false,
    val ambientAssetAvailable: Boolean = false,
    val activePreviewTrackId: String? = null,
)

/**
 * Isolated dual-deck Replay audio controller.
 *
 * Uses two private ExoPlayer decks (one playing, one preloading) reading straight from
 * [AudioCache.opusShareSource] or local/downloaded URIs. Never registers a MediaSession,
 * never touches the main queue, listening stats, scrobbling, AutoMix, or notification,
 * and always forces playback speed `1.0f`.
 */
@OptIn(UnstableApi::class)
class ReplayAudioController(
    context: Context,
    private val scope: CoroutineScope,
    private val ambientProvider: ReplayAmbientAssetProvider = SilentAmbientAssetProvider,
) {
    /** Prepared clip payload identified by [key] across scene changes. */
    class Clip(val key: String, val startMs: Long, val songId: String, val source: () -> MediaSource)

    private class Deck(val player: ExoPlayer) {
        var key: String? = null
        var fade: Job? = null
    }

    private val appContext = context.applicationContext
    private val prefs = runCatching {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }.getOrNull()
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    // Dual-deck isolated players for scene clips (created lazily on first clip request).
    private var decks: Array<Deck>? = null
    private var liveDeckIndex = 0
    private var activeClip: Clip? = null
    private var heldOrPaused = false

    // Legacy single player reserved for optional verified ambient assets or opt-in local preview.
    private var legacyPlayer: ExoPlayer? = null
    private var legacyFadeJob: Job? = null
    private var noisyReceiverRegistered = false
    private var focusRequest: AudioFocusRequest? = null

    private var currentInputs = ReplayAudioInputs(
        mainPlaybackActive = false,
        screenVisible = true,
        muted = readMuted(),
        exporting = false,
        hasFocusLossOrCall = false,
        headphonesDisconnected = false,
        previewRequested = false,
        previewLocalUriAvailable = false,
        ambientSource = ambientProvider.resolve(),
        clipRequested = false,
        clipAvailable = false,
        heldOrPaused = false,
    )
    private var pendingPreviewTrackId: String? = null
    private var pendingPreviewLocalUri: String? = null
    private var pendingPreviewStartMs: Long = 0L

    private val _state = MutableStateFlow(
        ReplayAudioUiState(
            muted = currentInputs.muted,
            ambientAssetAvailable = currentInputs.ambientSource is AmbientAudioSource.VerifiedAsset,
        ),
    )
    val state: StateFlow<ReplayAudioUiState> = _state.asStateFlow()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                currentInputs = currentInputs.copy(headphonesDisconnected = true)
                reconcile(fastStop = true)
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                currentInputs = currentInputs.copy(hasFocusLossOrCall = true)
                reconcile(fastStop = true)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (!currentInputs.mainPlaybackActive) {
                    currentInputs = currentInputs.copy(hasFocusLossOrCall = false)
                    reconcile(fastStop = false)
                }
            }
        }
    }

    fun updateEnvironment(
        mainPlaybackActive: Boolean = currentInputs.mainPlaybackActive,
        screenVisible: Boolean = currentInputs.screenVisible,
        exporting: Boolean = currentInputs.exporting,
    ) {
        val mainStarted = mainPlaybackActive && !currentInputs.mainPlaybackActive
        currentInputs = currentInputs.copy(
            mainPlaybackActive = mainPlaybackActive,
            screenVisible = screenVisible,
            exporting = exporting,
            ambientSource = ambientProvider.resolve(),
        )
        reconcile(fastStop = mainStarted)
    }

    fun toggleMute() {
        setMuted(!currentInputs.muted)
    }

    fun setMuted(muted: Boolean) {
        if (currentInputs.muted == muted) return
        writeMuted(muted)
        currentInputs = currentInputs.copy(
            muted = muted,
            headphonesDisconnected = if (!muted) false else currentInputs.headphonesDisconnected,
        )
        val activeDecks = decks
        if (activeDecks != null && activeClip != null) {
            val deck = activeDecks[liveDeckIndex]
            if (deck.key != null) {
                fadeDeck(deck, if (muted) 0f else 1f, MUTE_FADE_MS)
                publishState(activeTrackId = activeClip?.songId)
                return
            }
        }
        reconcile(fastStop = muted)
    }

    /** Synchronizes hold-to-pause / scene-clock pause with the live clip deck without unloading. */
    fun setHeldOrPaused(paused: Boolean) {
        if (heldOrPaused == paused) return
        heldOrPaused = paused
        currentInputs = currentInputs.copy(heldOrPaused = paused)
        val activeDecks = decks
        if (activeDecks != null) {
            val deck = activeDecks[liveDeckIndex]
            if (deck.key != null) {
                if (paused) {
                    deck.player.pause()
                } else if (canDriveClipDeck()) {
                    deck.player.playbackParameters = PlaybackParameters(NORMAL_SPEED)
                    deck.player.play()
                }
            }
        }
        publishState(activeTrackId = activeClip?.songId)
    }

    /**
     * Resolves a clip source for [song] starting at [startMs], or null when offline,
     * restricted by mobile-data/source policy, or when no audio source is available.
     */
    fun clipFor(
        song: Song,
        startMs: Long,
        policy: ReplayAudioNetworkPolicy.State = ReplayAudioNetworkPolicy.currentFromSettings(),
    ): Clip? {
        val safeStart = startMs.coerceAtLeast(0L)
        val key = "${song.videoId}@$safeStart"
        val downloadedUri = Downloads.saved.value[song.videoId]?.takeIf { it.isNotBlank() }
        val localUri = song.localUri?.takeIf { it.startsWith("content://") || it.startsWith("file://") }
            ?: song.videoId.takeIf { it.startsWith("content://") || it.startsWith("file://") }
            ?: downloadedUri?.takeIf { it.startsWith("content://") || it.startsWith("file://") }
        if (localUri != null) {
            return Clip(key, safeStart, song.videoId) {
                DefaultMediaSourceFactory(appContext)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(localUri)))
            }
        }
        val isYt = ReplayBestParts.isYouTubeId(song.videoId)
        if (!ReplayAudioNetworkPolicy.canStreamClip(policy, isLocalOrDownloaded = false, isYouTubeId = isYt)) {
            return null
        }
        val (factory, uri) = AudioCache.opusShareSource(song.videoId) ?: return null
        return Clip(key, safeStart, song.videoId) {
            DefaultMediaSourceFactory(factory)
                .createMediaSource(MediaItem.fromUri(uri))
        }
    }

    /** Preloads [song]'s clip onto the waiting deck so the next scene starts without silence. */
    fun primeSceneClip(song: Song?, startMs: Long) {
        if (song == null || currentInputs.mainPlaybackActive || !currentInputs.screenVisible || currentInputs.exporting) {
            return
        }
        val policy = ReplayAudioNetworkPolicy.currentFromSettings()
        val downloadedUri = Downloads.saved.value[song.videoId]
        val isLocal = ReplayAudioNetworkPolicy.isLocalOrDownloaded(song, downloadedUri)
        val isYt = ReplayBestParts.isYouTubeId(song.videoId)
        if (!ReplayAudioNetworkPolicy.canPreloadClip(policy, isLocalOrDownloaded = isLocal, isYouTubeId = isYt)) {
            return
        }
        val clip = clipFor(song, startMs, policy) ?: return
        val deckPair = ensureDecks()
        if (deckPair[liveDeckIndex].key == clip.key) return
        val waiting = deckPair[1 - liveDeckIndex]
        if (waiting.key == clip.key) return
        val fading = waiting.fade
        scope.launch {
            fading?.join()
            val currentDecks = decks ?: return@launch
            if (currentDecks[liveDeckIndex] !== waiting && waiting.key != clip.key) {
                loadDeck(waiting, clip)
            }
        }
    }

    /**
     * Crossfades from the active scene clip to [song] at [startMs].
     * Passing null (or a track with no usable source) fades silently without blocking the story.
     */
    fun playSceneClip(song: Song?, startMs: Long) {
        val clip = song?.let { clipFor(it, startMs) }
        if (clip == null) {
            activeClip = null
            currentInputs = currentInputs.copy(clipRequested = false, clipAvailable = false)
            stopClipDecks(FADE_OUT_MS)
            publishState(activeTrackId = null)
            return
        }

        // Entering clip playback yields immediately if main playback or background/export owns audio.
        if (currentInputs.mainPlaybackActive || !currentInputs.screenVisible || currentInputs.exporting) {
            activeClip = clip
            currentInputs = currentInputs.copy(clipRequested = true, clipAvailable = true)
            stopClipDecks(INTERRUPT_FADE_MS)
            publishState(activeTrackId = null)
            return
        }

        stopLegacyPlayer(INTERRUPT_FADE_MS)
        registerNoisyReceiver()
        activeClip = clip
        currentInputs = currentInputs.copy(
            clipRequested = true,
            clipAvailable = true,
            headphonesDisconnected = false,
            hasFocusLossOrCall = false,
        )

        val deckPair = ensureDecks()
        val current = deckPair[liveDeckIndex]
        if (current.key == clip.key) {
            current.player.playbackParameters = PlaybackParameters(NORMAL_SPEED)
            if (canDriveClipDeck()) current.player.play()
            fadeDeck(current, if (currentInputs.muted) 0f else 1f, MUTE_FADE_MS)
            publishState(activeTrackId = clip.songId)
            return
        }

        stopDeck(current, FADE_OUT_MS)
        val next = deckPair[1 - liveDeckIndex]
        if (next.key != clip.key) {
            loadDeck(next, clip)
        }
        liveDeckIndex = 1 - liveDeckIndex
        next.player.volume = 0f
        next.player.playbackParameters = PlaybackParameters(NORMAL_SPEED)
        if (canDriveClipDeck()) next.player.play()
        fadeDeck(next, if (currentInputs.muted) 0f else 1f, FADE_IN_MS)
        publishState(activeTrackId = clip.songId)
    }

    /**
     * Opt-in local preview of a verified local/downloaded URI only. Never fetches from network
     * and never reports to PlaybackService or ListeningRecorder.
     */
    fun requestLocalPreview(trackId: String, localUri: String, durationMs: Long = 0L) {
        val uriValid = localUri.startsWith("content://") || localUri.startsWith("file://")
        if (!uriValid || currentInputs.mainPlaybackActive) return
        pendingPreviewTrackId = trackId
        pendingPreviewLocalUri = localUri
        pendingPreviewStartMs = if (durationMs > 0L) {
            MostReplayed.knownPeak(trackId, durationMs)?.coerceIn(0L, (durationMs - 10_000L).coerceAtLeast(0L)) ?: 0L
        } else {
            0L
        }
        currentInputs = currentInputs.copy(
            previewRequested = true,
            previewLocalUriAvailable = true,
            headphonesDisconnected = false,
            hasFocusLossOrCall = false,
        )
        reconcile(fastStop = false)
    }

    fun stopPreview() {
        pendingPreviewTrackId = null
        pendingPreviewLocalUri = null
        pendingPreviewStartMs = 0L
        currentInputs = currentInputs.copy(
            previewRequested = false,
            previewLocalUriAvailable = false,
        )
        reconcile(fastStop = false)
    }

    /**
     * Fades out and releases both clip decks on an independent scope so exit animations
     * and composition disposal never cancel cleanup and leave orphaned players running.
     */
    fun release() {
        val deckPair = decks
        decks = null
        activeClip = null
        liveDeckIndex = 0
        if (deckPair != null) {
            val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            deckPair.forEach { deck ->
                deck.fade?.cancel()
                deck.fade = null
                deck.key = null
                val player = deck.player
                if (!player.isPlaying) {
                    runCatching { player.stop() }
                    runCatching { player.release() }
                } else {
                    cleanupScope.launch {
                        try {
                            ramp(player, 0f, FADE_OUT_MS)
                        } finally {
                            runCatching { player.stop() }
                            runCatching { player.release() }
                        }
                    }
                }
            }
        }
        legacyFadeJob?.cancel()
        legacyFadeJob = null
        releaseLegacyPlayerImmediate()
        unregisterNoisyReceiver()
        abandonFocus()
        pendingPreviewTrackId = null
        pendingPreviewLocalUri = null
        currentInputs = currentInputs.copy(
            clipRequested = false,
            clipAvailable = false,
            previewRequested = false,
            previewLocalUriAvailable = false,
        )
        _state.value = _state.value.copy(
            mode = ReplayAudioMode.SILENT,
            activePreviewTrackId = null,
        )
    }

    private fun canDriveClipDeck(): Boolean =
        !heldOrPaused &&
            !currentInputs.mainPlaybackActive &&
            currentInputs.screenVisible &&
            !currentInputs.exporting &&
            !currentInputs.headphonesDisconnected &&
            !currentInputs.hasFocusLossOrCall

    private fun reconcile(fastStop: Boolean) {
        val nextMode = ReplayAudioArbitrator.decide(currentInputs)
        when (nextMode) {
            ReplayAudioMode.SILENT -> {
                val fadeMs = if (fastStop) INTERRUPT_FADE_MS else NORMAL_FADE_MS
                val activeDecks = decks
                if (activeDecks != null && currentInputs.muted && !fastStop && !currentInputs.mainPlaybackActive &&
                    currentInputs.screenVisible && !currentInputs.exporting && !currentInputs.headphonesDisconnected
                ) {
                    // Keep muted deck loaded and synchronized so unmuting resumes smoothly.
                    val deck = activeDecks[liveDeckIndex]
                    if (deck.key != null) fadeDeck(deck, 0f, MUTE_FADE_MS)
                } else if (activeDecks != null && heldOrPaused && !fastStop && !currentInputs.mainPlaybackActive &&
                    currentInputs.screenVisible && !currentInputs.exporting && !currentInputs.headphonesDisconnected
                ) {
                    val deck = activeDecks[liveDeckIndex]
                    if (deck.key != null) deck.player.pause()
                } else {
                    stopClipDecks(fadeMs)
                    stopLegacyPlayer(fadeMs)
                }
                publishState(activeTrackId = activeClip?.songId.takeIf { currentInputs.muted || heldOrPaused })
            }
            ReplayAudioMode.CLIP -> {
                stopLegacyPlayer(INTERRUPT_FADE_MS)
                val clip = activeClip
                val activeDecks = decks
                if (clip != null && activeDecks != null) {
                    registerNoisyReceiver()
                    val deck = activeDecks[liveDeckIndex]
                    if (deck.key == clip.key) {
                        deck.player.playbackParameters = PlaybackParameters(NORMAL_SPEED)
                        if (canDriveClipDeck()) deck.player.play()
                        fadeDeck(deck, if (currentInputs.muted) 0f else 1f, MUTE_FADE_MS)
                    } else {
                        playSceneClip(null, 0L)
                    }
                }
                publishState(activeTrackId = clip?.songId)
            }
            ReplayAudioMode.PREVIEW -> {
                stopClipDecks(INTERRUPT_FADE_MS)
                val uri = pendingPreviewLocalUri ?: run {
                    stopLegacyPlayer(INTERRUPT_FADE_MS)
                    return
                }
                if (requestNonIntrusiveFocus()) {
                    startLegacyMedia(uri = uri, startMs = pendingPreviewStartMs, loop = false)
                    publishState(activeTrackId = pendingPreviewTrackId)
                }
            }
            ReplayAudioMode.AMBIENT -> {
                stopClipDecks(INTERRUPT_FADE_MS)
                val asset = currentInputs.ambientSource as? AmbientAudioSource.VerifiedAsset ?: return
                if (requestNonIntrusiveFocus()) {
                    startLegacyMedia(uri = "asset:///${asset.assetPath}", startMs = 0L, loop = true)
                    publishState(activeTrackId = null)
                }
            }
        }
    }

    private fun publishState(activeTrackId: String?) {
        _state.value = ReplayAudioUiState(
            mode = ReplayAudioArbitrator.decide(currentInputs),
            muted = currentInputs.muted,
            ambientAssetAvailable = currentInputs.ambientSource is AmbientAudioSource.VerifiedAsset,
            activePreviewTrackId = activeTrackId,
        )
    }

    private fun ensureDecks(): Array<Deck> {
        decks?.let { return it }
        return Array(2) { createDeck() }.also { decks = it }
    }

    private fun createDeck(): Deck {
        val exo = ExoPlayer.Builder(appContext).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                // Story pauses main playback itself on entry so system focus won't strand PlaybackService.
                false,
            )
            repeatMode = Player.REPEAT_MODE_OFF
            playbackParameters = PlaybackParameters(NORMAL_SPEED)
            volume = 0f
            setHandleAudioBecomingNoisy(false)
        }
        val deck = Deck(exo)
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Missing network/source fails silently so the story advances without blocking.
                deck.fade?.cancel()
                deck.key = null
                runCatching {
                    exo.volume = 0f
                    exo.pause()
                    exo.stop()
                }
            }
        })
        return deck
    }

    private fun loadDeck(deck: Deck, clip: Clip) {
        deck.fade?.cancel()
        runCatching {
            deck.player.volume = 0f
            deck.player.playbackParameters = PlaybackParameters(NORMAL_SPEED)
            deck.player.setMediaSource(clip.source(), clip.startMs)
            deck.player.playWhenReady = false
            deck.player.prepare()
            deck.key = clip.key
        }.onFailure {
            deck.key = null
        }
    }

    private fun stopClipDecks(fadeMs: Long) {
        val deckPair = decks ?: return
        deckPair.forEach { stopDeck(it, fadeMs) }
    }

    private fun stopDeck(deck: Deck, millis: Long) {
        if (deck.key == null) return
        deck.fade?.cancel()
        if (millis <= 0L || deck.player.volume <= 0.01f) {
            runCatching {
                deck.player.volume = 0f
                deck.player.pause()
                deck.player.stop()
            }
            deck.key = null
            return
        }
        deck.fade = scope.launch {
            ramp(deck.player, 0f, millis)
            runCatching {
                deck.player.pause()
                deck.player.stop()
            }
            deck.key = null
        }
    }

    private fun fadeDeck(deck: Deck, to: Float, millis: Long) {
        deck.fade?.cancel()
        deck.fade = scope.launch { ramp(deck.player, to, millis) }
    }

    private suspend fun ramp(player: ExoPlayer, to: Float, millis: Long) {
        val from = runCatching { player.volume }.getOrDefault(0f)
        val steps = (millis / STEP_MS).coerceAtLeast(1L)
        for (i in 1..steps) {
            delay(STEP_MS)
            val t = i.toFloat() / steps.toFloat()
            // Rise fast and fall late to avoid a dip in the middle of crossfades.
            val eased = if (to > from) sqrt(t) else t * t
            runCatching { player.volume = from + (to - from) * eased }
        }
        runCatching { player.volume = to }
    }

    private fun startLegacyMedia(uri: String, startMs: Long, loop: Boolean) {
        legacyFadeJob?.cancel()
        registerNoisyReceiver()
        val p = legacyPlayer ?: ExoPlayer.Builder(appContext).build().also { built ->
            built.setHandleAudioBecomingNoisy(false)
            legacyPlayer = built
        }
        p.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.playbackParameters = PlaybackParameters(NORMAL_SPEED)
        p.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
        p.volume = 0f
        p.prepare()
        if (startMs > 0L) p.seekTo(startMs)
        p.play()
        legacyFadeJob = scope.launch {
            val steps = 7
            val stepDelay = NORMAL_FADE_MS / steps
            for (i in 1..steps) {
                delay(stepDelay)
                legacyPlayer?.volume = (i.toFloat() / steps.toFloat()) * LEGACY_TARGET_VOLUME
            }
        }
    }

    private fun stopLegacyPlayer(fadeMs: Long) {
        legacyFadeJob?.cancel()
        val activePlayer = legacyPlayer ?: run {
            if (decks == null) {
                unregisterNoisyReceiver()
                abandonFocus()
            }
            return
        }
        val startVol = activePlayer.volume
        if (fadeMs <= 0L || startVol <= 0.01f) {
            releaseLegacyPlayerImmediate()
            if (decks == null) {
                unregisterNoisyReceiver()
                abandonFocus()
            }
            return
        }
        legacyFadeJob = scope.launch {
            val steps = if (fadeMs <= INTERRUPT_FADE_MS) 2 else 6
            val stepDelay = (fadeMs / steps).coerceAtLeast(STEP_MS)
            for (i in 1..steps) {
                delay(stepDelay)
                legacyPlayer?.volume = startVol * (1f - i.toFloat() / steps.toFloat())
            }
            releaseLegacyPlayerImmediate()
            if (decks == null) {
                unregisterNoisyReceiver()
                abandonFocus()
            }
        }
    }

    private fun releaseLegacyPlayerImmediate() {
        legacyPlayer?.let { p ->
            try { p.stop() } catch (_: Throwable) {}
            try { p.release() } catch (_: Throwable) {}
        }
        legacyPlayer = null
    }

    private fun requestNonIntrusiveFocus(): Boolean {
        val am = audioManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    PlatformAudioAttributes.Builder()
                        .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                        .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        try {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        } catch (_: Throwable) {
            // Receiver registration may fail on restricted contexts; audio stays isolated.
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        try {
            appContext.unregisterReceiver(noisyReceiver)
        } catch (_: Throwable) {
            // Already unregistered.
        }
        noisyReceiverRegistered = false
    }

    private fun readMuted(): Boolean = runCatching { prefs?.getBoolean(KEY_MUTED, false) ?: false }.getOrDefault(false)

    private fun writeMuted(muted: Boolean) {
        runCatching { prefs?.edit()?.putBoolean(KEY_MUTED, muted)?.apply() }
    }

    companion object {
        const val NORMAL_FADE_MS: Long = 350L
        const val INTERRUPT_FADE_MS: Long = 100L
        const val NORMAL_SPEED: Float = 1.0f
        private const val FADE_IN_MS: Long = 500L
        private const val FADE_OUT_MS: Long = 420L
        private const val MUTE_FADE_MS: Long = 200L
        private const val STEP_MS: Long = 16L
        private const val LEGACY_TARGET_VOLUME: Float = 0.45f
        private const val PREFS_NAME = "replay_v2_audio"
        private const val KEY_MUTED = "muted"
    }
}
