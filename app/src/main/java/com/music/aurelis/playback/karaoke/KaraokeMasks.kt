// SPDX-FileCopyrightText: © 2026 Aurelis

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.playback.karaoke

import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligenceScheduler
import com.music.aurelis.playback.AudioCache
import com.music.aurelis.playback.karaoke.TrackMasks.Result
import com.music.aurelis.playback.smart.AudioDecoder
import com.music.aurelis.playback.smart.AutomixModelDepot
import com.music.aurelis.playback.smart.LocalAudioSource
import com.music.aurelis.playback.smart.MelSpectrogram
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * [TrackMasks] for the playing track and the next one, their stems worked out on one
 * background thread while Karaoke is on using the embedded offline `stems_scnet_q8.onnx` asset.
 *
 * Enforces Aurelis's strict `< 2 GB RAM` budget by acquiring
 * [AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS], which immediately evicts
 * secondary ONNX specialists and pauses P2/P3 neural work while Karaoke is running.
 */
class KaraokeMasks(context: Context) {
    data class Item(val id: String, val uri: Uri, val durationSeconds: Double)

    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val depot = AutomixModelDepot(appContext)
    private val separator = StemSeparator(
        modelPath = { depot.path(AutomixModelDepot.STEMS_MODEL_ASSET) },
        // Two threads: optimal throughput-to-thermal ratio on ARM64 phones.
        threads = 2,
    )
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var order: List<Pair<String, TrackMasks>> = emptyList()
    private var job: Job? = null

    /** True while the bundled stem model is still unpacking into app storage. */
    @Volatile var awaitingModel = false
        private set

    init {
        AurelisUnifiedIntelligence.scheduler.registerHeavySessionEvictor(
            AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS,
        ) {
            scope.launch { separator.close() }
        }
    }

    /** Masks for [current] and [next], current worked first; any other track's are let go. */
    @Synchronized
    fun follow(current: Item?, next: Item?): Pair<TrackMasks?, TrackMasks?> {
        val held = order.toMap()
        order = listOfNotNull(current, next).distinctBy { it.id }.map { item ->
            item.id to (held[item.id] ?: TrackMasks { index -> window(item, index) })
        }
        if (order.isNotEmpty()) {
            // Acquire exclusive heavy session so secondary ONNX specialists pause (< 2 GB RAM).
            AurelisUnifiedIntelligence.scheduler.acquireHeavySession(
                AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS,
            )
        }
        if (job?.isActive != true && order.isNotEmpty()) job = scope.launch {
            while (isActive) {
                val tracks = synchronized(this@KaraokeMasks) { order.map { it.second } }
                if (tracks.isEmpty()) break
                if (tracks.none { it.step() }) delay(IDLE_MS)
            }
        }
        val byId = order.toMap()
        return current?.let { byId[it.id] } to next?.let { byId[it.id] }
    }

    /** Karaoke is off: stop working and let every mask go, and the model with its memory. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        order = emptyList()
        AurelisUnifiedIntelligence.scheduler.releaseHeavySession(
            AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS,
            immediate = true,
        )
        // On the same single thread, so after any segment still running.
        scope.launch { separator.close() }
    }

    private fun window(item: Item, index: Int): Result {
        val start = index * TrackMasks.STEP_SECONDS
        if (item.durationSeconds > 0 && start >= item.durationSeconds) return Result.PastEnd
        if (!AurelisUnifiedIntelligence.scheduler.acquireHeavySession(
                AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS,
            )
        ) {
            return Result.NotYet
        }
        if (runCatching { depot.path(AutomixModelDepot.STEMS_MODEL_ASSET) }.isFailure) {
            awaitingModel = true
            return Result.Failed
        }
        awaitingModel = false
        val copy = copyOf(item.uri) ?: return Result.NotYet
        val began = System.currentTimeMillis()
        val end = start + WINDOW_SECONDS
        val decoded = copy.open()?.use { AudioDecoder.decodeRegionStereo(it, start, end) }
            // A whole copy that won't decode here: past its end, unless it's the first window.
            ?: return if (!copy.complete) Result.NotYet else if (index > 0) Result.PastEnd else Result.Failed
        val (pcm, realStart) = decoded
        val left = MelSpectrogram.resample(pcm.left, pcm.sampleRate, TrackMasks.MODEL_RATE) ?: return Result.Failed
        val right = MelSpectrogram.resample(pcm.right, pcm.sampleRate, TrackMasks.MODEL_RATE) ?: return Result.Failed
        val wanted = ((minOf(end, item.durationSeconds.takeIf { it > 0 } ?: end) - realStart) *
            TrackMasks.MODEL_RATE).toInt()
        // Short of what was asked for with more still to download: the rest isn't on disk yet.
        if (!copy.complete && left.size < wanted * 0.98) return Result.NotYet
        val samples = minOf(left.size, StemSeparator.SEGMENT_SAMPLES)
        if (samples == 0) return if (index > 0) Result.PastEnd else Result.Failed
        val result = separator.separate(left.copyOf(samples), right.copyOf(samples))
            ?: return Result.Failed.also { Log.w(TAG, "No stems for ${item.id} window $index") }
        // The first full window decides whether this phone can keep up (KaraokeDevice).
        if (samples >= StemSeparator.SEGMENT_SAMPLES * 0.9 &&
            KaraokeDevice.record(TrackMasks.STEP_SECONDS, System.currentTimeMillis() - began) ==
            KaraokeDevice.Verdict.TooSlow
        ) {
            separator.close()
            depot.delete(AutomixModelDepot.STEMS_MODEL_ASSET)
            AurelisUnifiedIntelligence.scheduler.releaseHeavySession(
                AurelisUnifiedIntelligenceScheduler.HeavySessionKind.KARAOKE_STEMS,
                immediate = true,
            )
            return Result.Failed
        }
        return Result.Ready(TrackMasks.Window(realStart, result.stems))
    }

    private class Copy(val complete: Boolean, val open: () -> MediaDataSource?)

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun copyOf(uri: Uri): Copy? {
        if (LocalAudioSource.isLocal(uri)) return Copy(complete = true) { LocalAudioSource.open(resolver, uri) }
        val key = AudioCache.cacheKeyOf(uri)
        val rendition = AudioCache.renditionsOf(uri).firstOrNull { it.key == key } ?: return null
        return Copy(rendition.isComplete) { AudioCache.renditionDataSource(uri, rendition) }
    }

    companion object {
        private const val TAG = "KaraokeMasks"
        private const val IDLE_MS = 250L
        private const val WINDOW_SECONDS = StemSeparator.SEGMENT_SECONDS
    }
}
