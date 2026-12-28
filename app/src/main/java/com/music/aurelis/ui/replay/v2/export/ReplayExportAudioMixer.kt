// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.music.aurelis.download.Downloads
import com.music.aurelis.playback.AudioCache
import com.music.aurelis.playback.smart.AutomixAnalysisSource
import com.music.aurelis.playback.smart.LocalAudioSource
import com.music.aurelis.ui.replay.v2.audio.ReplayAudioNetworkPolicy
import com.music.aurelis.ui.replay.v2.audio.ReplayBestParts
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlan
import com.music.aurelis.ui.replay.v2.render.ReplayRenderScene
import com.music.aurelis.ui.replay.v2.render.ReplaySceneAudioClip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure deterministic 48 kHz stereo PCM audio timeline aligned 1:1 with Replay export scenes.
 * Guarantees strictly 1.0x speed, zero sample-rate drift, and exact silence padding per scene
 * so missing or short tracks never shift subsequent scenes or extend video duration.
 */
object ReplayExportAudioTimeline {
    const val TARGET_SAMPLE_RATE: Int = 48_000
    const val TARGET_CHANNELS: Int = 2
    const val BITS_PER_SAMPLE: Int = 16
    const val BYTES_PER_FRAME: Int = TARGET_CHANNELS * (BITS_PER_SAMPLE / 8)
    const val NORMAL_PLAYBACK_SPEED: Float = 1.0f
    const val FADE_IN_MS: Long = 220L
    const val FADE_OUT_MS: Long = 260L
    const val SCENE_DECODE_TIMEOUT_MS: Long = 12_000L

    data class SceneAudioSlot(
        val sceneId: String,
        val startOffsetMs: Long,
        val durationMs: Long,
        val startFrame: Long,
        val frameCount: Long,
        val clip: ReplaySceneAudioClip?,
        val effectiveStartMs: Long,
        val playbackSpeed: Float = NORMAL_PLAYBACK_SPEED,
    )

    fun frameCountForMs(durationMs: Long, sampleRate: Int = TARGET_SAMPLE_RATE): Long =
        (durationMs.coerceAtLeast(0L) * sampleRate.toLong()) / 1_000L

    fun durationMsForFrames(frameCount: Long, sampleRate: Int = TARGET_SAMPLE_RATE): Long {
        if (sampleRate <= 0) return 0L
        return (frameCount.coerceAtLeast(0L) * 1_000L) / sampleRate.toLong()
    }

    /** Prevents seeking past the end of a track while preserving best-part starts whenever room exists. */
    fun clampClipStartMs(
        requestedStartMs: Long,
        sceneDurationMs: Long,
        trackDurationMs: Long,
    ): Long {
        val safeRequested = requestedStartMs.coerceAtLeast(0L)
        if (trackDurationMs <= 0L) return safeRequested
        val safeScene = sceneDurationMs.coerceAtLeast(0L)
        if (trackDurationMs <= safeScene) return 0L
        return safeRequested.coerceAtMost(trackDurationMs - safeScene)
    }

    fun planSceneAudioSlots(scenes: List<ReplayRenderScene>): List<SceneAudioSlot> {
        var frameCursor = 0L
        var prevVideoId: String? = null
        var prevRawStartMs = -1L
        var prevEffectiveStartMs = 0L
        var prevDurationMs = 0L

        return scenes.flatMap { scene ->
            val cues = scene.rankAudio.take(5).mapIndexedNotNull { i, clip ->
                val at = ReplayTimeline.cue(i)
                if (clip == null || at >= scene.durationMs) null else at to clip
            }
            if (cues.isEmpty()) listOf(scene) else buildList {
                var from = 0L
                var current = scene.audioClip
                for ((at, clip) in cues) {
                    add(scene.copy(startOffsetMs = scene.startOffsetMs + from, durationMs = at - from,
                        audioClip = current, rankAudio = emptyList()))
                    from = at
                    current = clip
                }
                add(scene.copy(startOffsetMs = scene.startOffsetMs + from, durationMs = scene.durationMs - from,
                    audioClip = current, rankAudio = emptyList()))
            }
        }.map { scene ->
            val durationMs = scene.durationMs.coerceAtLeast(0L)
            val frames = frameCountForMs(durationMs, TARGET_SAMPLE_RATE)
            val clip = scene.audioClip
            val effectiveStartMs = if (clip != null) {
                val baseStart = clip.startMs.coerceAtLeast(0L)
                val continued = if (prevVideoId == clip.videoId && prevRawStartMs == baseStart) {
                    prevEffectiveStartMs + prevDurationMs
                } else {
                    baseStart
                }
                prevVideoId = clip.videoId
                prevRawStartMs = baseStart
                prevEffectiveStartMs = continued
                prevDurationMs = durationMs
                clampClipStartMs(continued, durationMs, clip.trackDurationMs)
            } else {
                prevVideoId = null
                prevRawStartMs = -1L
                prevEffectiveStartMs = 0L
                prevDurationMs = 0L
                0L
            }
            val slot = SceneAudioSlot(
                sceneId = scene.sceneId,
                startOffsetMs = scene.startOffsetMs,
                durationMs = durationMs,
                startFrame = frameCursor,
                frameCount = frames,
                clip = clip,
                effectiveStartMs = effectiveStartMs,
                playbackSpeed = NORMAL_PLAYBACK_SPEED,
            )
            frameCursor += frames
            slot
        }
    }
}

/**
 * Stateful linear stereo resampler converting arbitrary codec output rates to [targetSampleRate]
 * at strictly 1.0x playback speed across arbitrary chunk boundaries.
 */
class ReplayPcmResampler(
    private val targetSampleRate: Int = ReplayExportAudioTimeline.TARGET_SAMPLE_RATE,
) {
    private var prevL: Float = 0f
    private var prevR: Float = 0f
    private var hasPrev: Boolean = false
    private var srcCursor: Double = 0.0

    fun process(
        inLeft: FloatArray,
        inRight: FloatArray,
        inFrames: Int,
        srcSampleRate: Int,
        outLeft: FloatArray,
        outRight: FloatArray,
        outOffset: Int,
        maxOutFrames: Int,
    ): Int {
        if (inFrames <= 0 || maxOutFrames <= 0 || srcSampleRate <= 0 || targetSampleRate <= 0) {
            return 0
        }
        val availableOut = minOf(maxOutFrames, outLeft.size - outOffset, outRight.size - outOffset)
        if (availableOut <= 0) return 0

        if (srcSampleRate == targetSampleRate && !hasPrev && srcCursor == 0.0) {
            val copy = minOf(inFrames, availableOut)
            System.arraycopy(inLeft, 0, outLeft, outOffset, copy)
            System.arraycopy(inRight, 0, outRight, outOffset, copy)
            return copy
        }

        val step = srcSampleRate.toDouble() / targetSampleRate.toDouble()
        var written = 0
        val lastIdx = inFrames - 1

        while (written < availableOut && srcCursor < lastIdx.toDouble()) {
            if (srcCursor < 0.0) {
                if (!hasPrev) {
                    srcCursor = 0.0
                    continue
                }
                val frac = (srcCursor + 1.0).coerceIn(0.0, 1.0).toFloat()
                outLeft[outOffset + written] = prevL + (inLeft[0] - prevL) * frac
                outRight[outOffset + written] = prevR + (inRight[0] - prevR) * frac
            } else {
                val idx = srcCursor.toInt()
                val frac = (srcCursor - idx).toFloat()
                val nextIdx = (idx + 1).coerceAtMost(lastIdx)
                outLeft[outOffset + written] = inLeft[idx] + (inLeft[nextIdx] - inLeft[idx]) * frac
                outRight[outOffset + written] = inRight[idx] + (inRight[nextIdx] - inRight[idx]) * frac
            }
            written++
            srcCursor += step
        }

        if (written < availableOut || srcCursor >= lastIdx.toDouble()) {
            prevL = inLeft[lastIdx]
            prevR = inRight[lastIdx]
            hasPrev = true
            srcCursor -= inFrames.toDouble()
        }
        return written
    }

    fun flush(
        outLeft: FloatArray,
        outRight: FloatArray,
        outOffset: Int,
        maxOutFrames: Int,
    ): Int {
        if (!hasPrev || srcCursor >= 0.0 || maxOutFrames <= 0) return 0
        if (outOffset >= outLeft.size || outOffset >= outRight.size) return 0
        outLeft[outOffset] = prevL
        outRight[outOffset] = prevR
        hasPrev = false
        srcCursor = 0.0
        return 1
    }
}

/** Applies smooth raised-sine fade-in and fade-out across the audible region of a scene slice. */
fun applySceneFadeEnvelope(
    left: FloatArray,
    right: FloatArray,
    audibleFrames: Int,
    sampleRate: Int = ReplayExportAudioTimeline.TARGET_SAMPLE_RATE,
    fadeInMs: Long = ReplayExportAudioTimeline.FADE_IN_MS,
    fadeOutMs: Long = ReplayExportAudioTimeline.FADE_OUT_MS,
) {
    val count = minOf(audibleFrames, left.size, right.size)
    if (count <= 0 || sampleRate <= 0) return
    val half = count / 2
    val fadeInFrames = minOf(ReplayExportAudioTimeline.frameCountForMs(fadeInMs, sampleRate).toInt(), half)
    val fadeOutFrames = minOf(ReplayExportAudioTimeline.frameCountForMs(fadeOutMs, sampleRate).toInt(), half)

    for (i in 0 until fadeInFrames) {
        val t = (i + 1).toDouble() / fadeInFrames.toDouble()
        val s = sin(t * (PI * 0.5))
        val gain = (s * s).toFloat()
        left[i] *= gain
        right[i] *= gain
    }
    val outStart = count - fadeOutFrames
    for (i in 0 until fadeOutFrames) {
        val t = (fadeOutFrames - i).toDouble() / fadeOutFrames.toDouble()
        val s = sin(t * (PI * 0.5))
        val gain = (s * s).toFloat()
        left[outStart + i] *= gain
        right[outStart + i] *= gain
    }
}

/** Writes a deterministic RIFF/WAVE 16-bit little-endian stereo PCM file of exact frame length. */
class ReplayWavWriter(
    file: File,
    private val totalFrames: Long,
    private val sampleRate: Int = ReplayExportAudioTimeline.TARGET_SAMPLE_RATE,
    private val channels: Int = ReplayExportAudioTimeline.TARGET_CHANNELS,
) : Closeable {
    private val bytesPerFrame = channels * 2
    private val stream = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
    private val scratchBytes = ByteArray(4096 * bytesPerFrame)
    private var framesWritten: Long = 0L

    init {
        file.parentFile?.mkdirs()
        writeHeader()
    }

    private fun writeHeader() {
        val dataBytes = (totalFrames.coerceAtLeast(0L) * bytesPerFrame.toLong())
        val riffSize = 36L + dataBytes
        val byteRate = sampleRate.toLong() * bytesPerFrame.toLong()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(riffSize.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate.toInt())
            putShort(bytesPerFrame.toShort())
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes.toInt())
        }
        stream.write(header.array())
    }

    fun writeStereoFrames(left: FloatArray, right: FloatArray, frameCount: Int) {
        val remainingBudget = (totalFrames - framesWritten).coerceAtLeast(0L)
        val count = minOf(frameCount.toLong(), remainingBudget, left.size.toLong(), right.size.toLong()).toInt()
        if (count <= 0) return

        val chunkCapacityFrames = scratchBytes.size / bytesPerFrame
        var offset = 0
        while (offset < count) {
            val batch = minOf(count - offset, chunkCapacityFrames)
            var bytePos = 0
            for (i in 0 until batch) {
                val lSample = (left[offset + i].takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f)
                val rSample = (right[offset + i].takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f)
                val lInt = (lSample * 32_767f).roundToInt().coerceIn(-32_768, 32_767)
                val rInt = (rSample * 32_767f).roundToInt().coerceIn(-32_768, 32_767)
                scratchBytes[bytePos++] = (lInt and 0xFF).toByte()
                scratchBytes[bytePos++] = ((lInt ushr 8) and 0xFF).toByte()
                if (channels > 1) {
                    scratchBytes[bytePos++] = (rInt and 0xFF).toByte()
                    scratchBytes[bytePos++] = ((rInt ushr 8) and 0xFF).toByte()
                }
            }
            stream.write(scratchBytes, 0, bytePos)
            offset += batch
            framesWritten += batch.toLong()
        }
    }

    fun writeSilence(frameCount: Long) {
        val remainingBudget = (totalFrames - framesWritten).coerceAtLeast(0L)
        var left = minOf(frameCount.coerceAtLeast(0L), remainingBudget)
        if (left <= 0L) return
        scratchBytes.fill(0)
        val chunkCapacityFrames = (scratchBytes.size / bytesPerFrame).toLong()
        while (left > 0L) {
            val batch = minOf(left, chunkCapacityFrames)
            stream.write(scratchBytes, 0, (batch * bytesPerFrame.toLong()).toInt())
            left -= batch
            framesWritten += batch
        }
    }

    override fun close() {
        try {
            val deficit = totalFrames - framesWritten
            if (deficit > 0L) {
                writeSilence(deficit)
            }
            stream.flush()
        } finally {
            runCatching { stream.close() }
        }
    }
}

/**
 * Decodes each Replay scene's planned audio clip at strictly 1.0x speed into one normalized
 * 48 kHz stereo WAV track matching [ReplayRenderPlan.totalDurationMs].
 *
 * Offline/unavailable scenes fall back to exact silence so adjacent scenes stay locked in sync.
 */
@OptIn(UnstableApi::class)
object ReplayExportAudioMixer {
    private const val TAG = "ReplayExportAudioMixer"
    private const val DECODE_TIMEOUT_US = 10_000L

    suspend fun buildSoundtrackWav(
        context: Context,
        plan: ReplayRenderPlan,
        workDir: File,
        policy: ReplayAudioNetworkPolicy.State = ReplayAudioNetworkPolicy.currentFromSettings(),
        onProgress: (Int) -> Unit = {},
    ): File? {
        val slots = ReplayExportAudioTimeline.planSceneAudioSlots(plan.scenes)
        if (slots.isEmpty() || slots.none { it.clip != null }) return null
        val totalFrames = slots.sumOf { it.frameCount }
        if (totalFrames <= 0L) return null

        val audioDir = File(workDir, "audio").apply { mkdirs() }
        val wavFile = File(audioDir, "soundtrack.wav")
        var anyAudible = false

        try {
            withContext(Dispatchers.IO) {
                ReplayWavWriter(wavFile, totalFrames = totalFrames).use { writer ->
                    slots.forEachIndexed { idx, slot ->
                        coroutineContext.ensureActive()
                        val sceneFrames = slot.frameCount.toInt()
                        if (sceneFrames <= 0) return@forEachIndexed
                        val clip = slot.clip
                        if (clip == null) {
                            writer.writeSilence(slot.frameCount)
                        } else {
                            val left = FloatArray(sceneFrames)
                            val right = FloatArray(sceneFrames)
                            val callerCtx = coroutineContext
                            val deadlineNanos = System.nanoTime() +
                                ReplayExportAudioTimeline.SCENE_DECODE_TIMEOUT_MS * 1_000_000L
                            val audibleFrames = decodeSceneSlice(
                                context = context,
                                slot = slot,
                                clip = clip,
                                policy = policy,
                                outLeft = left,
                                outRight = right,
                                targetFrames = sceneFrames,
                                abort = { !callerCtx.isActive || System.nanoTime() >= deadlineNanos },
                            )
                            if (audibleFrames > 0) {
                                anyAudible = true
                                applySceneFadeEnvelope(left, right, audibleFrames)
                            }
                            writer.writeStereoFrames(left, right, sceneFrames)
                        }
                        onProgress((((idx + 1) * 100) / slots.size).coerceIn(0, 100))
                    }
                }
            }
            if (!anyAudible || !wavFile.isFile || wavFile.length() <= 44L) {
                audioDir.deleteRecursively()
                return null
            }
            return wavFile
        } catch (cancelled: CancellationException) {
            audioDir.deleteRecursively()
            throw cancelled
        } catch (error: Throwable) {
            Log.w(TAG, "Scene audio mix failed; falling back to silent export", error)
            audioDir.deleteRecursively()
            return null
        }
    }

    private fun decodeSceneSlice(
        context: Context,
        slot: ReplayExportAudioTimeline.SceneAudioSlot,
        clip: ReplaySceneAudioClip,
        policy: ReplayAudioNetworkPolicy.State,
        outLeft: FloatArray,
        outRight: FloatArray,
        targetFrames: Int,
        abort: () -> Boolean,
    ): Int {
        if (abort() || targetFrames <= 0) return 0
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var ownedSource: Closeable? = null
        var recordingFallback: LocalAudioSource.Recording? = null
        try {
            val attached = attachExtractorSource(
                context = context,
                extractor = extractor,
                clip = clip,
                policy = policy,
                abort = abort,
                onOwnedSource = { ownedSource = it },
                onRecording = { recordingFallback = it },
            )
            if (!attached || abort()) return 0

            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return 0
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return 0

            val containerDurationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1_000L).coerceAtLeast(0L)
            } else {
                clip.trackDurationMs
            }
            val startMs = ReplayExportAudioTimeline.clampClipStartMs(
                requestedStartMs = slot.effectiveStartMs,
                sceneDurationMs = slot.durationMs,
                trackDurationMs = containerDurationMs,
            )
            val startUs = startMs * 1_000L
            val endUs = startUs + slot.durationMs * 1_000L + 250_000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val resampler = ReplayPcmResampler(ReplayExportAudioTimeline.TARGET_SAMPLE_RATE)
            if (mime == "audio/raw") {
                return readRawPcm(extractor, format, startUs, endUs, resampler, outLeft, outRight, targetFrames, abort)
            }

            codec = runCatching { MediaCodec.createDecoderByType(mime) }.getOrNull() ?: return 0
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var outputChannels = format.intOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: 1
            var outputRate = format.intOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: 0
            var outputEncoding = AudioFormat.ENCODING_PCM_16BIT
            var inputDone = false
            var outputDone = false
            var outWritten = 0

            while (!outputDone && outWritten < targetFrames) {
                if (abort()) return 0
                var progressed = false
                while (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(0L)
                    if (inputIndex < 0) break
                    val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                    progressed = true
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    val sampleTimeUs = extractor.sampleTime
                    if (sampleSize < 0 || (sampleTimeUs >= 0L && sampleTimeUs > endUs)) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, sampleSize, sampleTimeUs, 0)
                        extractor.advance()
                    }
                }

                var timeout = if (progressed) 0L else DECODE_TIMEOUT_US
                while (!outputDone && outWritten < targetFrames) {
                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, timeout)
                    if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    timeout = 0L
                    when (outputIndex) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFormat = codec.outputFormat
                            outputRate = newFormat.intOrNull(MediaFormat.KEY_SAMPLE_RATE) ?: outputRate
                            outputChannels = newFormat.intOrNull(MediaFormat.KEY_CHANNEL_COUNT) ?: outputChannels
                            outputEncoding = newFormat.intOrNull(MediaFormat.KEY_PCM_ENCODING) ?: outputEncoding
                        }
                        MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                        else -> if (outputIndex >= 0) {
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                            if (bufferInfo.size > 0 && outputRate > 0) {
                                codec.getOutputBuffer(outputIndex)?.let { output ->
                                    outWritten += appendPcmBuffer(
                                        buffer = output,
                                        info = bufferInfo,
                                        channels = outputChannels,
                                        sampleRate = outputRate,
                                        encoding = outputEncoding,
                                        startUs = startUs,
                                        resampler = resampler,
                                        outLeft = outLeft,
                                        outRight = outRight,
                                        outOffset = outWritten,
                                        maxOutFrames = targetFrames - outWritten,
                                    )
                                }
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            }

            if (outWritten < targetFrames && !abort()) {
                outWritten += resampler.flush(outLeft, outRight, outWritten, targetFrames - outWritten)
            }
            return if (abort()) 0 else outWritten
        } catch (error: Exception) {
            Log.w(TAG, "Decode failed for scene ${slot.sceneId} (${clip.videoId})", error)
            return 0
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { ownedSource?.close() }
            runCatching { recordingFallback?.close() }
        }
    }

    private fun attachExtractorSource(
        context: Context,
        extractor: MediaExtractor,
        clip: ReplaySceneAudioClip,
        policy: ReplayAudioNetworkPolicy.State,
        abort: () -> Boolean,
        onOwnedSource: (Closeable) -> Unit,
        onRecording: (LocalAudioSource.Recording) -> Unit,
    ): Boolean {
        val downloadedUri = runCatching { Downloads.saved.value[clip.videoId] }.getOrNull()?.takeIf { it.isNotBlank() }
        val localUriStr = clip.localUri?.takeIf { it.startsWith("content://") || it.startsWith("file://") }
            ?: clip.videoId.takeIf { it.startsWith("content://") || it.startsWith("file://") }
            ?: downloadedUri?.takeIf { it.startsWith("content://") || it.startsWith("file://") }

        if (localUriStr != null) {
            val uri = Uri.parse(localUriStr)
            val directOk = runCatching {
                extractor.setDataSource(context, uri, null)
                true
            }.getOrDefault(false)
            if (directOk) return true

            val recording = LocalAudioSource.Recording(context, uri, abort)
            val localDs = recording.open()
            if (localDs != null) {
                val localOk = runCatching {
                    extractor.setDataSource(localDs)
                    true
                }.getOrDefault(false)
                if (localOk) {
                    onRecording(recording)
                    onOwnedSource(localDs)
                    return true
                }
                runCatching { localDs.close() }
            }
            recording.close()
        }

        val isYt = ReplayBestParts.isYouTubeId(clip.videoId)
        if (isYt) {
            val opusUri = Uri.parse(AutomixAnalysisSource.opusUri(clip.videoId))
            val cachedDs = runCatching { AudioCache.mediaDataSource(opusUri) }.getOrNull()
            if (cachedDs != null) {
                val cachedOk = runCatching {
                    extractor.setDataSource(cachedDs)
                    true
                }.getOrDefault(false)
                if (cachedOk) {
                    onOwnedSource(cachedDs)
                    return true
                }
                runCatching { cachedDs.close() }
            }
        }

        if (!ReplayAudioNetworkPolicy.canStreamClip(policy, isLocalOrDownloaded = false, isYouTubeId = isYt)) {
            return false
        }
        val (factory, uri) = runCatching { AudioCache.opusShareSource(clip.videoId) }.getOrNull() ?: return false
        val streamDs = DataSourceMediaDataSource(factory.createDataSource(), uri, abort)
        onOwnedSource(streamDs)
        return runCatching {
            extractor.setDataSource(streamDs)
            true
        }.getOrDefault(false)
    }

    private fun readRawPcm(
        extractor: MediaExtractor,
        format: MediaFormat,
        startUs: Long,
        endUs: Long,
        resampler: ReplayPcmResampler,
        outLeft: FloatArray,
        outRight: FloatArray,
        targetFrames: Int,
        abort: () -> Boolean,
    ): Int {
        val rate = format.intOrNull(MediaFormat.KEY_SAMPLE_RATE)?.takeIf { it > 0 } ?: return 0
        val channels = format.intOrNull(MediaFormat.KEY_CHANNEL_COUNT)?.takeIf { it > 0 } ?: return 0
        val encoding = format.intOrNull(MediaFormat.KEY_PCM_ENCODING) ?: AudioFormat.ENCODING_PCM_16BIT
        val capacity = (format.intOrNull(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 64 * 1024)
            .coerceIn(64 * 1024, 2 * 1024 * 1024)
        val buffer = ByteBuffer.allocateDirect(capacity)
        val info = MediaCodec.BufferInfo()
        var outWritten = 0
        while (!abort() && outWritten < targetFrames) {
            val timeUs = extractor.sampleTime
            if (timeUs < 0L || timeUs > endUs) break
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0 || size > capacity) break
            if (size > 0) {
                info.set(0, size, timeUs, 0)
                outWritten += appendPcmBuffer(
                    buffer = buffer,
                    info = info,
                    channels = channels,
                    sampleRate = rate,
                    encoding = encoding,
                    startUs = startUs,
                    resampler = resampler,
                    outLeft = outLeft,
                    outRight = outRight,
                    outOffset = outWritten,
                    maxOutFrames = targetFrames - outWritten,
                )
            }
            extractor.advance()
        }
        return if (abort()) 0 else outWritten
    }

    private fun appendPcmBuffer(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        channels: Int,
        sampleRate: Int,
        encoding: Int,
        startUs: Long,
        resampler: ReplayPcmResampler,
        outLeft: FloatArray,
        outRight: FloatArray,
        outOffset: Int,
        maxOutFrames: Int,
    ): Int {
        if (maxOutFrames <= 0 || sampleRate <= 0) return 0
        val safeChannels = max(1, channels)
        val bytesPerSample = bytesPerPcmSample(encoding) ?: return 0
        val totalSamples = info.size / bytesPerSample
        val totalFrames = totalSamples / safeChannels
        if (totalFrames <= 0) return 0

        val bufStartUs = info.presentationTimeUs
        val bufDurationUs = (totalFrames.toLong() * 1_000_000L) / sampleRate.toLong()
        val bufEndUs = bufStartUs + bufDurationUs
        if (bufEndUs <= startUs) return 0

        val skipFrames = if (bufStartUs < startUs) {
            (((startUs - bufStartUs) * sampleRate.toLong()) / 1_000_000L).toInt().coerceIn(0, totalFrames)
        } else {
            0
        }
        val keepFrames = totalFrames - skipFrames
        if (keepFrames <= 0) return 0

        val dup = buffer.duplicate().apply {
            clear()
            position(info.offset + skipFrames * safeChannels * bytesPerSample)
            limit(info.offset + info.size)
            order(ByteOrder.LITTLE_ENDIAN)
        }
        val inLeft = FloatArray(keepFrames)
        val inRight = FloatArray(keepFrames)
        for (i in 0 until keepFrames) {
            val l = readPcmSample(dup, encoding)
            val r = if (safeChannels > 1) readPcmSample(dup, encoding) else l
            repeat((safeChannels - 2).coerceAtLeast(0)) { readPcmSample(dup, encoding) }
            inLeft[i] = l
            inRight[i] = r
        }
        return resampler.process(
            inLeft = inLeft,
            inRight = inRight,
            inFrames = keepFrames,
            srcSampleRate = sampleRate,
            outLeft = outLeft,
            outRight = outRight,
            outOffset = outOffset,
            maxOutFrames = maxOutFrames,
        )
    }

    private fun bytesPerPcmSample(encoding: Int): Int? = when {
        encoding == AudioFormat.ENCODING_PCM_8BIT -> 1
        encoding == AudioFormat.ENCODING_PCM_16BIT -> 2
        encoding == AudioFormat.ENCODING_PCM_FLOAT -> 4
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT -> 4
        else -> null
    }

    private fun readPcmSample(bytes: ByteBuffer, encoding: Int): Float = when {
        encoding == AudioFormat.ENCODING_PCM_8BIT -> ((bytes.get().toInt() and 0xFF) - 128) / 128f
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
            val low = bytes.get().toInt() and 0xFF
            val mid = bytes.get().toInt() and 0xFF
            val high = bytes.get().toInt()
            (low or (mid shl 8) or (high shl 16)) / 8_388_608f
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT ->
            bytes.int / 2_147_483_648f
        encoding == AudioFormat.ENCODING_PCM_FLOAT ->
            bytes.float.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
        else -> bytes.short / 32_768f
    }

    private fun MediaFormat.intOrNull(key: String): Int? = if (containsKey(key)) getInteger(key) else null

    /** Synchronized MediaDataSource bridge over a Media3 DataSource that avoids duplicate open calls. */
    private class DataSourceMediaDataSource(
        private val dataSource: DataSource,
        private val uri: Uri,
        private val abort: () -> Boolean,
    ) : MediaDataSource() {
        private var isOpen = false
        private var openPosition = -1L
        private var knownSize: Long? = null

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (abort() || position < 0L) return -1
            if (size == 0) return 0
            if (!isOpen || position != openPosition) {
                closeInternal()
                val available = try {
                    dataSource.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
                } catch (_: IOException) {
                    return -1
                }
                isOpen = true
                openPosition = position
                if (position == 0L && available > 0L) knownSize = available
                if (available == 0L) return -1
            }
            val count = try {
                dataSource.read(buffer, offset, size)
            } catch (_: IOException) {
                closeInternal()
                return -1
            }
            if (count == C.RESULT_END_OF_INPUT) {
                closeInternal()
                return -1
            }
            openPosition += count
            return count
        }

        @Synchronized
        override fun getSize(): Long {
            knownSize?.let { return it }
            if (abort()) return -1L
            closeInternal()
            return try {
                val len = dataSource.open(DataSpec.Builder().setUri(uri).setPosition(0L).build())
                isOpen = true
                openPosition = 0L
                val resolved = if (len > 0L) len else -1L
                knownSize = resolved
                resolved
            } catch (_: IOException) {
                closeInternal()
                -1L
            }
        }

        @Synchronized
        override fun close() {
            closeInternal()
        }

        private fun closeInternal() {
            if (isOpen) {
                runCatching { dataSource.close() }
                isOpen = false
                openPosition = -1L
            }
        }
    }
}
