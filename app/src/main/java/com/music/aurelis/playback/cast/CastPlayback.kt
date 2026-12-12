// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback.cast

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueData
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.api.PendingResult
import com.google.android.gms.common.api.Result
import com.google.android.gms.common.images.WebImage
import com.music.aurelis.R
import com.music.aurelis.data.innertube.PlaybackTracker
import com.music.aurelis.data.lyrics.LyricLine
import com.music.aurelis.data.stats.ListeningRecorder
import com.music.aurelis.playback.toSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

/** A stream the receiver can open by itself: a URL and what it holds. */
class CastStream(val url: String, val mimeType: String)

/** Told when the receiver changes something the session player reports as its own. */
interface CastSink {
    /** Play state, buffering, or the playhead moved. */
    fun onRemotePlaybackChanged()

    /** The music moved to a receiver, or back. */
    fun onRemoteRouteChanged()

    /** The receiver's volume changed, from here or from its own remote. */
    fun onRemoteVolumeChanged()
}

/**
 * What plays on the receiver while a Cast session is up.
 *
 * The phone's player stays the owner of the *queue* — every row, reorder,
 * autoplay refill, lyric and widget keeps reading it exactly as before — and is
 * held paused while the receiver is the speaker. The receiver is the owner of
 * the *clock*: [positionMs], [isPlaying] and the rest come from it, and
 * the session player reports them in place of the paused local ones, so the
 * app, the lock screen and the notification all show what the receiver is
 * doing. Two things keep the halves in step:
 *
 *  - The phone moving to another track (a skip, a tap in the queue) loads that
 *    track on the receiver.
 *  - The receiver moving to another track (it finished one, or somebody used
 *    its own remote) moves the phone's player to the same one.
 *
 * Which is which is told by comparing media ids rather than by a flag: the
 * player reports its own moves a beat after they happen, so a flag raised
 * around a seek would already be down by the time the report arrives, whereas
 * "the receiver is already on this track" stays true.
 *
 * A receiver cannot ask the service to resolve a `aurelis://` address, so the
 * stream URL is resolved here, on the phone, and the receiver is handed the
 * finished URL. Authorized, seekable local tracks can instead be streamed
 * through a temporary LAN HTTP server. Sources needing custom headers may
 * still be unsupported on the receiver.
 *
 * The receiver's queue holds the playing track and a few after it, so that it
 * moves on by itself with no gap and with the phone asleep. Everything runs on
 * the main thread.
 *
 * The TV only plays audio: lyrics are never sent to the receiver.
 */
@Suppress("UNUSED_PARAMETER")
class CastPlayback(
    private val scope: CoroutineScope,
    private val localPlayer: () -> ExoPlayer?,
    private val resolve: suspend (MediaItem) -> CastStream?,
    private val say: (Int) -> Unit,
    private val onReleased: () -> Unit = {},
    customReceiverEnabled: () -> Boolean = { false },
    private val liveMixEnabled: () -> Boolean = { true },
    private val openLiveMix: () -> CastStream? = { LiveCastMixBus.openLiveStream() },
    private val stopLiveMix: () -> Unit = { LiveCastMixBus.stopLiveStream() },
    private val flushLiveMix: () -> Unit = { LiveCastMixBus.default.flush() },
    private val loopPositionMs: () -> Long? = { null },
) : RemoteSpeaker {
    override var sink: CastSink? = null

    init {
        scope.launch {
            CastController.volume.drop(1).collect { if (active) sink?.onRemoteVolumeChanged() }
        }
    }

    /** Whether the receiver is the speaker. Everything else here is meaningful only while it is. */
    override var active = false
        private set

    /** True while streaming Aurelis's live processed stereo mix (AutoMix + DSP) to the TV. */
    var liveMixMode = false
        private set

    /** Set by [CastController.disconnect]: the listener chose this phone, so keep playing on it. */
    var resumeHereOnEnd = false

    private var client: RemoteMediaClient? = null

    /** The listener wants sound; what [playWhenReady] reports. */
    private var wantsPlay = false

    /** A track is on its way to the receiver and nothing has come back yet. */
    private var loading = false

    /** The receiver ran out of queue. */
    private var finished = false

    /** Where a load or a seek asked the receiver to be, until it says where it is. */
    private var requestedPositionMs = 0L
    private var requestedAt = 0L

    private var loadGeneration = 0
    private var loadJob: Job? = null
    private var reconcileJob: Job? = null
    private var directReplayJob: Job? = null
    private var reconcileAgain = false

    private var lastItemId = MediaQueueItem.INVALID_ITEM_ID

    /** What the receiver was doing when its session started to end. */
    private var endPositionMs = 0L
    private var endMediaId: String? = null
    private var endWasPlaying = false

    override val isPlaying: Boolean
        get() = when {
            !active -> false
            liveMixMode -> !loading && localPlayer()?.isPlaying == true
            else -> !loading && client?.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PLAYING
        }

    override val playWhenReady: Boolean
        get() = if (liveMixMode) active && localPlayer()?.playWhenReady == true else wantsPlay

    /** In [Player]'s own terms, so the session player can answer with it directly. */
    override val playbackState: Int
        get() = when {
            loading -> Player.STATE_BUFFERING
            liveMixMode -> localPlayer()?.playbackState ?: Player.STATE_READY
            finished -> Player.STATE_ENDED
            else -> when (client?.mediaStatus?.playerState) {
                MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> Player.STATE_BUFFERING
                else -> Player.STATE_READY
            }
        }

    override val positionMs: Long
        get() {
            if (liveMixMode) {
                return loopPositionMs() ?: localPlayer()?.currentPosition?.coerceAtLeast(0L) ?: 0L
            }
            val live = client?.takeIf { !loading }?.approximateStreamPosition
            val asked = requestedPositionMs
            // A seek is asked of the receiver and answered a moment later; in
            // between, its own clock still reads the old place and the bar would
            // spring back to it.
            return if (live == null || SystemClock.elapsedRealtime() - requestedAt < SEEK_GRACE_MS) {
                asked
            } else {
                live.coerceAtLeast(0L)
            }
        }

    override val durationMs: Long
        get() = if (liveMixMode) {
            localPlayer()?.duration ?: C.TIME_UNSET
        } else {
            client?.streamDuration?.takeIf { it > 0 } ?: C.TIME_UNSET
        }

    /** The receiver's own volume as the whole number 0..100 a [Player] device expects. */
    override val deviceVolume: Int get() = (CastController.volume.value * 100f).toInt()

    override fun setVolume(fraction: Float) = CastController.setVolume(fraction)

    override fun play() {
        if (!active) return
        wantsPlay = true
        finished = false
        if (liveMixMode) {
            localPlayer()?.play()
            if (client?.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PAUSED) {
                client?.play()
            }
        } else {
            client?.play()
        }
        sink?.onRemotePlaybackChanged()
    }

    override fun pause() {
        if (!active) return
        wantsPlay = false
        if (liveMixMode) {
            localPlayer()?.pause()
        } else {
            client?.pause()
            ListeningRecorder.onPaused()
        }
        sink?.onRemotePlaybackChanged()
    }

    override fun seekTo(positionMs: Long) {
        if (!active) return
        val clamped = positionMs.coerceAtLeast(0L)
        if (liveMixMode) {
            flushLiveMix()
            localPlayer()?.seekTo(clamped)
            sink?.onRemotePlaybackChanged()
            return
        }
        val client = client ?: return
        requestedPositionMs = clamped
        requestedAt = SystemClock.elapsedRealtime()
        client.seek(MediaSeekOptions.Builder().setPosition(requestedPositionMs).build())
        sink?.onRemotePlaybackChanged()
    }

    /**
     * No-op: the TV only plays audio, so lyrics are never sent to the receiver.
     * Kept so the service's existing calls still compile.
     */
    @Suppress("UNUSED_PARAMETER")
    fun updateLyrics(mediaId: String?, lines: List<LyricLine>?, offsetMs: Int) = Unit

    // ---- session lifecycle --------------------------------------------------

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = onStatus()
    }

    fun onSessionBegan(newSession: CastSession, resumed: Boolean) {
        try {
            beginSession(newSession, resumed)
        } catch (t: Throwable) {
            // This runs inside the framework's callback; an exception here ends
            // the app. A receiver that could not be set up is a failed cast.
            Log.e(TAG, "onSessionBegan threw", t)
            release()
            say(R.string.cast_connect_failed)
        }
    }

    private fun beginSession(newSession: CastSession, resumed: Boolean) {
        val remote = newSession.remoteMediaClient ?: return
        if (active && remote === client) return
        release()
        client = remote
        remote.registerCallback(callback)
        active = true
        finished = false

        val player = localPlayer()
        if (player != null) {
            val wasPlaying = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            val position = player.currentPosition.coerceAtLeast(0L)
            val currentId = player.currentMediaItem?.mediaId
            val shouldPlay = wasPlaying || !resumed

            if (liveMixEnabled()) {
                val liveStream = openLiveMix()
                if (liveStream != null) {
                    liveMixMode = true
                    if (shouldPlay && !player.playWhenReady) {
                        if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                            player.prepare()
                        }
                        player.play()
                    }
                    loadLiveMix(
                        stream = liveStream,
                        currentItem = player.currentMediaItem,
                        fallbackPositionMs = position,
                        play = shouldPlay,
                    )
                    sink?.onRemoteRouteChanged()
                    sink?.onRemotePlaybackChanged()
                    return
                }
            }

            // Direct URL mode: the phone goes quiet first, whatever happens next,
            // so the two are never both audible.
            player.pause()
            val onReceiver = remote.mediaStatus?.queueItems
                ?.firstOrNull { it.itemId == remote.mediaStatus?.currentItemId }
                ?.mediaId()
            if (resumed && currentId != null && currentId == onReceiver) {
                // A session that survived the app: the receiver is already on
                // this track, so it keeps going instead of being restarted.
                lastItemId = remote.mediaStatus?.currentItemId ?: MediaQueueItem.INVALID_ITEM_ID
                wantsPlay = remote.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PLAYING
                scheduleReconcile()
            } else {
                // Choosing a TV is asking for sound there, even if the phone was
                // paused: otherwise the receiver loads the track and sits paused.
                load(player.currentMediaItem, position, play = shouldPlay)
            }
        }
        sink?.onRemoteRouteChanged()
        sink?.onRemotePlaybackChanged()
    }

    fun onSessionEnding(ending: CastSession) {
        if (liveMixMode) {
            val player = localPlayer()
            endPositionMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
            endMediaId = player?.currentMediaItem?.mediaId
            endWasPlaying = player?.playWhenReady == true
            return
        }
        val remote = ending.remoteMediaClient ?: client ?: return
        endPositionMs = remote.approximateStreamPosition.coerceAtLeast(0L)
        endMediaId = remote.mediaStatus?.let { status ->
            status.queueItems.firstOrNull { it.itemId == status.currentItemId }?.mediaId()
        }
        endWasPlaying = wantsPlay && remote.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PLAYING
    }

    /**
     * The receiver let go. Its place is carried back to the phone's player so
     * that the track, and the second in it, are still there. Whether sound
     * follows depends on who asked: a listener who picked "this phone" wants it
     * to go on playing here; a receiver that was switched off, or a Wi-Fi that
     * dropped, should not have the phone start playing out loud unprompted.
     */
    fun onSessionEnded(error: Int) {
        if (!active) return
        val wasLive = liveMixMode
        val resume = resumeHereOnEnd && (if (wasLive) localPlayer()?.playWhenReady == true || endWasPlaying else endWasPlaying)
        resumeHereOnEnd = false
        release()
        val player = localPlayer()
        if (player != null) {
            if (wasLive) {
                if (!resume) player.pause()
            } else {
                val index = indexOfMediaId(player, endMediaId)
                if (index != null) player.seekTo(index, endPositionMs) else player.seekTo(endPositionMs)
                if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) player.prepare()
                if (resume) player.play()
            }
        }
        Log.i(TAG, "session ended: error=$error liveMix=$wasLive resumeHere=$resume")
        sink?.onRemoteRouteChanged()
        sink?.onRemotePlaybackChanged()
    }

    fun onConnectFailed() = say(R.string.cast_connect_failed)

    /** Lets go of the receiver without touching the phone's player. */
    fun release() {
        loadJob?.cancel()
        reconcileJob?.cancel()
        stopDirectReplayTicker()
        client?.unregisterCallback(callback)
        client = null
        val wasLive = liveMixMode
        liveMixMode = false
        active = false
        loading = false
        wantsPlay = false
        finished = false
        lastItemId = MediaQueueItem.INVALID_ITEM_ID
        if (wasLive) stopLiveMix()
        onReleased()
    }

    // ---- the phone's player moved -------------------------------------------

    /** A new track became the phone's current one. */
    override fun onLocalTransition(item: MediaItem?, reason: Int) {
        if (!active || item == null) return
        if (liveMixMode) {
            // Keep the continuous live WAV stream unbroken across AutoMix crossfades;
            // only flush buffered latency on explicit manual skips.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                flushLiveMix()
            }
            return
        }
        val remote = client ?: return
        if (item.mediaId == remoteMediaId()) {
            // Already there: the receiver moved first and this is the phone
            // catching up, or a queue edit that left the playing track alone.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) scheduleReconcile()
            return
        }
        val queued = remote.mediaStatus?.queueItems?.firstOrNull { it.mediaId() == item.mediaId }
        if (queued != null && !loading) {
            // A track the receiver already holds is a jump, not a reload, and
            // the jump is instant.
            wantsPlay = true
            finished = false
            requestedPositionMs = 0L
            requestedAt = SystemClock.elapsedRealtime()
            remote.queueJumpToItem(queued.itemId, null)
            sink?.onRemotePlaybackChanged()
        } else {
            load(item, 0L, play = true)
        }
    }

    /** The phone's queue changed under the playing track. */
    override fun onLocalQueueChanged() {
        if (!liveMixMode) scheduleReconcile()
    }

    override fun onLocalRepeatChanged(repeatMode: Int) {
        if (!active || liveMixMode) return
        client?.queueSetRepeatMode(receiverRepeat(repeatMode), null)
    }

    /**
     * Something other than the session player started the phone's own player
     * while the receiver is the speaker. In Direct URL mode the phone goes quiet
     * again; in Live Mix mode the phone's player is meant to run silently.
     */
    override fun onLocalStartedPlaying(player: Player) {
        if (!active || liveMixMode) return
        player.pause()
        play()
    }

    // ---- the receiver moved -------------------------------------------------

    private fun onStatus() {
        val remote = client ?: return
        val status = remote.mediaStatus ?: return
        val state = status.playerState
        // Whatever the phone last asked for has been answered by now.
        requestedAt = 0L

        if (liveMixMode) {
            when (state) {
                MediaStatus.PLAYER_STATE_PLAYING -> {
                    loading = false
                    wantsPlay = true
                    localPlayer()?.let { if (!it.playWhenReady) it.play() }
                }
                MediaStatus.PLAYER_STATE_PAUSED -> {
                    loading = false
                    wantsPlay = false
                    localPlayer()?.let { if (it.playWhenReady) it.pause() }
                }
                MediaStatus.PLAYER_STATE_IDLE -> {
                    if (!loading && status.idleReason == MediaStatus.IDLE_REASON_ERROR) {
                        Log.w(TAG, "Live Mix stream errored on Cast receiver; falling back to Direct URL")
                        fallbackToDirectUrl()
                        return
                    }
                }
            }
            sink?.onRemotePlaybackChanged()
            return
        }

        when (state) {
            MediaStatus.PLAYER_STATE_PLAYING -> {
                wantsPlay = true
                loading = false
                finished = false
                ensureDirectReplayTicker()
            }
            MediaStatus.PLAYER_STATE_PAUSED -> {
                wantsPlay = false
                loading = false
                ListeningRecorder.onPaused()
            }
            MediaStatus.PLAYER_STATE_IDLE -> {
                if (!loading && status.idleReason == MediaStatus.IDLE_REASON_FINISHED) {
                    wantsPlay = false
                    ListeningRecorder.onPaused()
                    onReceiverFinished()
                } else if (status.idleReason == MediaStatus.IDLE_REASON_ERROR) {
                    wantsPlay = false
                    loading = false
                    ListeningRecorder.onPaused()
                    say(R.string.cast_track_unsupported)
                }
            }
        }

        val itemId = status.currentItemId
        if (itemId != MediaQueueItem.INVALID_ITEM_ID && itemId != lastItemId) {
            lastItemId = itemId
            val mediaId = status.getQueueItemById(itemId)?.mediaId()
            val player = localPlayer()
            if (mediaId != null && player != null && player.currentMediaItem?.mediaId != mediaId) {
                indexOfMediaId(player, mediaId)?.let { player.seekTo(it, 0L) }
            }
            scheduleReconcile()
        }
        sink?.onRemotePlaybackChanged()
    }

    /** The receiver played its last queued track to the end. */
    private fun onReceiverFinished() {
        val player = localPlayer() ?: return
        when {
            // The receiver holds only a few tracks ahead, so running out of
            // them is not the end of the phone's queue.
            player.hasNextMediaItem() -> player.seekToNextMediaItem()
            player.repeatMode == Player.REPEAT_MODE_ALL && player.mediaItemCount > 0 -> player.seekTo(0, 0L)
            else -> finished = true
        }
    }

    // ---- loading ------------------------------------------------------------

    /**
     * Puts [item] on the receiver, replacing its queue, and then lets
     * [reconcile] fill in what follows. Only the playing track is resolved
     * before the receiver is asked to start: the rest are resolved while it
     * plays, so a cast begins as quickly as a single stream resolves.
     */
    private fun loadLiveMix(
        stream: CastStream,
        currentItem: MediaItem?,
        fallbackPositionMs: Long,
        play: Boolean,
    ) {
        val remote = client ?: return
        loadJob?.cancel()
        val generation = ++loadGeneration
        wantsPlay = play
        loading = true
        finished = false
        sink?.onRemotePlaybackChanged()

        loadJob = scope.launch {
            try {
                val metadata = currentItem?.mediaMetadata
                val music = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
                    putString(MediaMetadata.KEY_TITLE, metadata?.title?.toString() ?: "Aurelis Live Mix")
                    metadata?.artist?.let { putString(MediaMetadata.KEY_ARTIST, it.toString()) }
                    metadata?.albumTitle?.let { putString(MediaMetadata.KEY_ALBUM_TITLE, it.toString()) }
                    metadata?.artworkUri?.takeIf { it.scheme == "http" || it.scheme == "https" }
                        ?.let { addImage(WebImage(it)) }
                }
                val info = MediaInfo.Builder(stream.url)
                    .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
                    .setContentType(stream.mimeType)
                    .setMetadata(music)
                    .build()
                val request = MediaLoadRequestData.Builder()
                    .setMediaInfo(info)
                    .setAutoplay(true)
                    .build()
                val result = remote.load(request).awaitResult()
                if (generation != loadGeneration || !active || !liveMixMode) return@launch
                if (!result.status.isSuccess) {
                    Log.w(TAG, "Live Mix load failed (${result.status.statusCode}); falling back to Direct URL")
                    fallbackToDirectUrl(fallbackPositionMs)
                    return@launch
                }
                loading = false
                if (remote.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PAUSED) {
                    remote.play()
                }
                sink?.onRemotePlaybackChanged()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Live Mix load threw; falling back to Direct URL", t)
                if (generation == loadGeneration && active && liveMixMode) {
                    fallbackToDirectUrl(fallbackPositionMs)
                }
            }
        }
    }

    private fun fallbackToDirectUrl(fallbackPositionMs: Long? = null) {
        if (!liveMixMode) return
        liveMixMode = false
        stopLiveMix()
        val player = localPlayer()
        val item = player?.currentMediaItem
        val pos = fallbackPositionMs ?: player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val shouldPlay = player?.playWhenReady == true || wantsPlay
        player?.pause()
        load(item, pos, play = shouldPlay)
    }

    private fun load(item: MediaItem?, positionMs: Long, play: Boolean) {
        val remote = client ?: return
        loadJob?.cancel()
        val generation = ++loadGeneration
        wantsPlay = play
        loading = true
        finished = false
        requestedPositionMs = positionMs
        requestedAt = SystemClock.elapsedRealtime()
        sink?.onRemotePlaybackChanged()

        loadJob = scope.launch {
            try {
                loadNow(item, positionMs, play, generation, remote)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "load threw", t)
                loading = false
                wantsPlay = false
                say(R.string.cast_connect_failed)
                sink?.onRemotePlaybackChanged()
            }
        }
    }

    private suspend fun loadNow(item: MediaItem?, positionMs: Long, play: Boolean, generation: Int, remote: RemoteMediaClient) {
        run {
            val queueItem = item?.let { buildQueueItem(it, play) }
            if (generation != loadGeneration || !active) return@run
            if (queueItem == null) {
                // Nothing to play, so nothing to wait for. The receiver is left
                // as it was; only the phone's idea of it is corrected.
                loading = false
                wantsPlay = false
                if (item != null) say(R.string.cast_track_unsupported)
                sink?.onRemotePlaybackChanged()
                return@run
            }
            val repeat = receiverRepeat(localPlayer()?.repeatMode ?: Player.REPEAT_MODE_OFF)
            val request = MediaLoadRequestData.Builder()
                .setQueueData(
                    MediaQueueData.Builder()
                        .setItems(listOf(queueItem))
                        .setStartIndex(0)
                        .setRepeatMode(repeat)
                        .setStartTime(positionMs)
                        .build(),
                )
                .setAutoplay(play)
                .setCurrentTime(positionMs)
                .build()
            val result = remote.load(request).awaitResult()
            if (generation != loadGeneration || !active) return@run
            if (!result.status.isSuccess) {
                Log.w(TAG, "load failed: ${result.status.statusCode}")
                loading = false
                wantsPlay = false
                say(R.string.cast_track_unsupported)
                sink?.onRemotePlaybackChanged()
                return@run
            }
            lastItemId = remote.mediaStatus?.currentItemId ?: lastItemId
            loading = false
            // Some TVs load the track but leave it paused despite autoplay.
            if (play && remote.mediaStatus?.playerState == MediaStatus.PLAYER_STATE_PAUSED) remote.play()
            sink?.onRemotePlaybackChanged()
            scheduleReconcile()
        }
    }

    private fun scheduleReconcile() {
        if (!active) return
        if (reconcileJob?.isActive == true) {
            reconcileAgain = true
            return
        }
        reconcileJob = scope.launch {
            do {
                reconcileAgain = false
                // Let the receiver's own status catch up with whatever just
                // changed it; reading its queue earlier reads the old one.
                delay(RECONCILE_DELAY_MS)
                if (active && !loading) {
                    try {
                        reconcileOnce()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Log.e(TAG, "reconcile threw", t)
                    }
                }
            } while (reconcileAgain && active)
        }
    }

    /**
     * Makes what the receiver has queued after the playing track match what the
     * phone's queue says comes next — [AHEAD] tracks of it. The matching
     * prefix is kept (it may already be buffering); the first track that
     * differs and everything after it is replaced.
     */
    private suspend fun reconcileOnce() {
        val remote = client ?: return
        val player = localPlayer() ?: return
        val status = remote.mediaStatus ?: return
        val queue = status.queueItems
        val here = queue.indexOfFirst { it.itemId == status.currentItemId }
        if (here < 0) return
        val remoteAhead = queue.drop(here + 1)

        val current = player.currentMediaItemIndex
        if (current == C.INDEX_UNSET) return
        val wanted = ((current + 1)..minOf(current + AHEAD, player.mediaItemCount - 1))
            .map { player.getMediaItemAt(it) }

        var kept = 0
        while (kept < remoteAhead.size && kept < wanted.size && remoteAhead[kept].mediaId() == wanted[kept].mediaId) {
            kept++
        }
        if (kept == remoteAhead.size && kept == wanted.size) return

        if (kept < remoteAhead.size) {
            remote.queueRemoveItems(remoteAhead.drop(kept).map { it.itemId }.toIntArray(), null).awaitResult()
        }
        for (next in wanted.drop(kept)) {
            val queueItem = buildQueueItem(next, autoplay = true) ?: break
            if (!active) return
            remote.queueInsertItems(arrayOf(queueItem), MediaQueueItem.INVALID_ITEM_ID, null).awaitResult()
        }
    }

    private suspend fun buildQueueItem(item: MediaItem, autoplay: Boolean): MediaQueueItem? {
        val stream = try {
            resolve(item)
        } catch (e: Exception) {
            Log.w(TAG, "could not resolve ${item.mediaId} for casting", e)
            null
        } ?: return null

        val metadata = item.mediaMetadata
        val music = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            metadata.title?.let { putString(MediaMetadata.KEY_TITLE, it.toString()) }
            metadata.artist?.let { putString(MediaMetadata.KEY_ARTIST, it.toString()) }
            metadata.albumTitle?.let { putString(MediaMetadata.KEY_ALBUM_TITLE, it.toString()) }
            metadata.artworkUri?.takeIf { it.scheme == "http" || it.scheme == "https" }
                ?.let { addImage(WebImage(it)) }
        }
        val info = MediaInfo.Builder(stream.url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(stream.mimeType)
            .setMetadata(music)
            .setCustomData(JSONObject().put(KEY_MEDIA_ID, item.mediaId))
            .apply { metadata.durationMs?.takeIf { it > 0 }?.let(::setStreamDuration) }
            .build()
        return MediaQueueItem.Builder(info).setAutoplay(autoplay).build()
    }

    /**
     * Counts Replay ([ListeningRecorder]) and [PlaybackTracker] progress during
     * Direct URL fallback casting while the local ExoPlayer is paused.
     * In Live Mix mode the local ExoPlayer runs continuously, so PlaybackService's
     * own progress loop counts Replay natively.
     */
    private fun ensureDirectReplayTicker() {
        if (liveMixMode || directReplayJob?.isActive == true) return
        directReplayJob = scope.launch {
            while (active && !liveMixMode) {
                if (isPlaying) {
                    val player = localPlayer()
                    val item = player?.currentMediaItem
                    if (item != null) {
                        val posSec = positionMs / 1000L
                        PlaybackTracker.onProgress(item.mediaId, posSec)
                        val dur = durationMs.takeIf { it > 0 } ?: player.duration
                        ListeningRecorder.onSample(item.toSong(), dur)
                    }
                }
                delay(DIRECT_REPLAY_SAMPLE_MS)
            }
        }
    }

    private fun stopDirectReplayTicker() {
        val wasDirect = active && !liveMixMode
        directReplayJob?.cancel()
        directReplayJob = null
        if (wasDirect) ListeningRecorder.onPaused()
    }

    // ---- small helpers ------------------------------------------------------

    private fun MediaQueueItem.mediaId(): String? = media?.customData?.optString(KEY_MEDIA_ID)?.ifEmpty { null }

    private fun remoteMediaId(): String? {
        val status = client?.mediaStatus ?: return null
        return status.getQueueItemById(status.currentItemId)?.mediaId()
    }

    /**
     * The row of [mediaId] nearest the one playing — a track queued twice is
     * the case where more than one answers, and the near one is the one meant.
     */
    private fun indexOfMediaId(player: Player, mediaId: String?): Int? {
        if (mediaId == null) return null
        val at = player.currentMediaItemIndex.coerceAtLeast(0)
        return (0 until player.mediaItemCount)
            .filter { player.getMediaItemAt(it).mediaId == mediaId }
            .minByOrNull { kotlin.math.abs(it - at) }
    }

    private fun receiverRepeat(repeatMode: Int): Int =
        if (repeatMode == Player.REPEAT_MODE_ONE) {
            MediaStatus.REPEAT_MODE_REPEAT_SINGLE
        } else {
            // Repeat-all is the phone's to do: the receiver holds a window of
            // the queue, and looping the window is not looping the queue.
            MediaStatus.REPEAT_MODE_REPEAT_OFF
        }

    /**
     * Not named `await`: [PendingResult] has a blocking member of that name,
     * and a member always beats an extension — so the blocking one ran, on the
     * main thread, and threw.
     */
    private suspend fun <R : Result> PendingResult<R>.awaitResult(): R =
        suspendCancellableCoroutine { continuation ->
            setResultCallback { continuation.resume(it) }
            continuation.invokeOnCancellation { cancel() }
        }

    companion object {
        private const val TAG = "AurelisCast"
        private const val KEY_MEDIA_ID = "mediaId"

        /** Tracks kept queued on the receiver after the playing one. */
        private const val AHEAD = 3
        private const val RECONCILE_DELAY_MS = 300L
        private const val SEEK_GRACE_MS = 1_500L
        private const val DIRECT_REPLAY_SAMPLE_MS = 1_000L

        /**
         * What a stream is, for a receiver that is told rather than left to
         * guess. googlevideo URLs say so themselves; the rest are named by
         * their extension, and an unnamed one is taken to be MP4 audio, which
         * is what nearly every unnamed stream here is.
         */
        fun mimeTypeOf(uri: Uri): String {
            uri.getQueryParameter("mime")?.takeIf { it.isNotBlank() }?.let { return it }
            val path = uri.lastPathSegment?.lowercase().orEmpty()
            return when {
                path.endsWith(".flac") -> "audio/flac"
                path.endsWith(".mp3") -> "audio/mpeg"
                path.endsWith(".ogg") || path.endsWith(".opus") -> "audio/ogg"
                path.endsWith(".wav") -> "audio/wav"
                path.endsWith(".mpd") -> "application/dash+xml"
                path.endsWith(".m3u8") -> "application/x-mpegurl"
                else -> "audio/mp4"
            }
        }
    }
}
