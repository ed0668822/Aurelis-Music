// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.music.aurelis.data.innertube.MostReplayed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ReplayAudioMode {
    SILENT,
    AMBIENT,
    PREVIEW,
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
        inputs.previewRequested && inputs.previewLocalUriAvailable -> ReplayAudioMode.PREVIEW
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
 * Isolated Replay audio controller that never registers a MediaSession, never mutates the main
 * playback queue/history/recorder, never streams over network, and stops immediately (<= 100ms)
 * whenever primary playback begins.
 */
@OptIn(UnstableApi::class)
class ReplayAudioController(
    context: Context,
    private val scope: CoroutineScope,
    private val ambientProvider: ReplayAmbientAssetProvider = SilentAmbientAssetProvider,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var player: ExoPlayer? = null
    private var fadeJob: Job? = null
    private var noisyReceiverRegistered = false
    private var focusRequest: AudioFocusRequest? = null

    private var currentInputs = ReplayAudioInputs(
        mainPlaybackActive = false,
        screenVisible = true,
        muted = false,
        exporting = false,
        hasFocusLossOrCall = false,
        headphonesDisconnected = false,
        previewRequested = false,
        previewLocalUriAvailable = false,
        ambientSource = ambientProvider.resolve(),
    )
    private var pendingPreviewTrackId: String? = null
    private var pendingPreviewLocalUri: String? = null
    private var pendingPreviewStartMs: Long = 0L

    private val _state = MutableStateFlow(
        ReplayAudioUiState(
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
        currentInputs = currentInputs.copy(
            muted = !currentInputs.muted,
            headphonesDisconnected = false,
        )
        reconcile(fastStop = currentInputs.muted)
    }

    fun setMuted(muted: Boolean) {
        if (currentInputs.muted == muted) return
        currentInputs = currentInputs.copy(muted = muted)
        reconcile(fastStop = muted)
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

    fun release() {
        fadeJob?.cancel()
        fadeJob = null
        releasePlayerImmediate()
        unregisterNoisyReceiver()
        abandonFocus()
        pendingPreviewTrackId = null
        pendingPreviewLocalUri = null
        _state.value = _state.value.copy(
            mode = ReplayAudioMode.SILENT,
            activePreviewTrackId = null,
        )
    }

    private fun reconcile(fastStop: Boolean) {
        val nextMode = ReplayAudioArbitrator.decide(currentInputs)
        val ambientAvailable = currentInputs.ambientSource is AmbientAudioSource.VerifiedAsset
        when (nextMode) {
            ReplayAudioMode.SILENT -> {
                stopWithFade(fadeMs = if (fastStop) INTERRUPT_FADE_MS else NORMAL_FADE_MS)
                _state.value = ReplayAudioUiState(
                    mode = ReplayAudioMode.SILENT,
                    muted = currentInputs.muted,
                    ambientAssetAvailable = ambientAvailable,
                    activePreviewTrackId = null,
                )
            }
            ReplayAudioMode.PREVIEW -> {
                val uri = pendingPreviewLocalUri ?: run {
                    stopWithFade(INTERRUPT_FADE_MS)
                    return
                }
                if (requestNonIntrusiveFocus()) {
                    startLocalMedia(uri = uri, startMs = pendingPreviewStartMs, loop = false)
                    _state.value = ReplayAudioUiState(
                        mode = ReplayAudioMode.PREVIEW,
                        muted = currentInputs.muted,
                        ambientAssetAvailable = ambientAvailable,
                        activePreviewTrackId = pendingPreviewTrackId,
                    )
                }
            }
            ReplayAudioMode.AMBIENT -> {
                val asset = currentInputs.ambientSource as? AmbientAudioSource.VerifiedAsset ?: return
                if (requestNonIntrusiveFocus()) {
                    startLocalMedia(uri = "asset:///${asset.assetPath}", startMs = 0L, loop = true)
                    _state.value = ReplayAudioUiState(
                        mode = ReplayAudioMode.AMBIENT,
                        muted = currentInputs.muted,
                        ambientAssetAvailable = true,
                        activePreviewTrackId = null,
                    )
                }
            }
        }
    }

    private fun startLocalMedia(uri: String, startMs: Long, loop: Boolean) {
        fadeJob?.cancel()
        registerNoisyReceiver()
        val p = player ?: ExoPlayer.Builder(appContext).build().also { built ->
            built.setHandleAudioBecomingNoisy(false)
            player = built
        }
        p.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
        p.volume = 0f
        p.prepare()
        if (startMs > 0L) p.seekTo(startMs)
        p.play()
        fadeJob = scope.launch {
            val steps = 7
            val stepDelay = NORMAL_FADE_MS / steps
            for (i in 1..steps) {
                delay(stepDelay)
                player?.volume = (i.toFloat() / steps.toFloat()) * TARGET_VOLUME
            }
        }
    }

    private fun stopWithFade(fadeMs: Long) {
        fadeJob?.cancel()
        val activePlayer = player ?: run {
            unregisterNoisyReceiver()
            abandonFocus()
            return
        }
        val startVol = activePlayer.volume
        if (fadeMs <= 0L || startVol <= 0.01f) {
            releasePlayerImmediate()
            unregisterNoisyReceiver()
            abandonFocus()
            return
        }
        fadeJob = scope.launch {
            val steps = if (fadeMs <= INTERRUPT_FADE_MS) 2 else 6
            val stepDelay = (fadeMs / steps).coerceAtLeast(16L)
            for (i in 1..steps) {
                delay(stepDelay)
                player?.volume = startVol * (1f - i.toFloat() / steps.toFloat())
            }
            releasePlayerImmediate()
            unregisterNoisyReceiver()
            abandonFocus()
        }
    }

    private fun releasePlayerImmediate() {
        player?.let { p ->
            try { p.stop() } catch (_: Throwable) {}
            try { p.release() } catch (_: Throwable) {}
        }
        player = null
    }

    private fun requestNonIntrusiveFocus(): Boolean {
        val am = audioManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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

    companion object {
        const val NORMAL_FADE_MS: Long = 350L
        const val INTERRUPT_FADE_MS: Long = 100L
        private const val TARGET_VOLUME: Float = 0.45f
    }
}
