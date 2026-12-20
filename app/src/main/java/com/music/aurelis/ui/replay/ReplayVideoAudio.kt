// SPDX-FileCopyrightText: © 2026 Aurelis
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import androidx.media3.datasource.DataSpec
import com.music.aurelis.playback.AudioCache
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tanh

internal const val REPLAY_EXPORT_SAMPLE_RATE = 48_000
internal const val REPLAY_EXPORT_FADE_MS = 800L
private const val CHANNELS = 2
private const val AUDIO_MIME = "audio/mp4a-latm"
// Raw AudioFormat constants for Android 12+ hi-res PCM decoders (24-bit packed / 32-bit int)
private const val PCM_24BIT_PACKED = 21
private const val PCM_32BIT = 22

internal data class ReplayAudioSegment(
    val track: ReplayTrack?,
    val pages: List<ReplayStoryPage>,
    val startMs: Long,
    val durationMs: Long,
)

/** The export always walks the complete timeline, even if the live story was skipped. */
internal fun replayAudioSegments(
    pages: List<ReplayStoryPage>,
    tracks: Map<ReplayStoryPage, ReplayTrack>,
): List<ReplayAudioSegment> {
    val result = mutableListOf<ReplayAudioSegment>()
    var position = 0L
    pages.forEach { page ->
        val track = tracks[page]
        val duration = page.durationMillis()
        val previous = result.lastOrNull()
        if (previous != null && previous.track?.uri == track?.uri && previous.track?.startMs == track?.startMs) {
            result[result.lastIndex] = previous.copy(pages = previous.pages + page, durationMs = previous.durationMs + duration)
        } else {
            result += ReplayAudioSegment(track, listOf(page), position, duration)
        }
        position += duration
    }
    return result
}

internal fun replayExportFadeIn(frame: Int, fadeFrames: Int): Float =
    if (fadeFrames <= 0) 1f else (frame.toFloat() / fadeFrames).coerceIn(0f, 1f)

private fun equalPowerCurve(linear: Float): Float =
    sin(linear.coerceIn(0f, 1f).toDouble() * (PI / 2.0)).toFloat()

private fun frames(ms: Long) = (ms * REPLAY_EXPORT_SAMPLE_RATE / 1000L).toInt()

/** Exact PCM frame count for the full exported Replay timeline at [REPLAY_EXPORT_SAMPLE_RATE]. */
internal fun replayExportTotalAudioFrames(pages: List<ReplayStoryPage>): Int =
    frames(pages.sumOf { it.durationMillis() })

/** Maps a target output frame at [targetSampleRate] back to its exact fractional source frame at [sourceSampleRate] (1.0x speed). */
internal fun replayExportSourceFramePosition(
    startUs: Long,
    targetFrame: Int,
    bufferPresentationTimeUs: Long,
    sourceSampleRate: Int,
    targetSampleRate: Int = REPLAY_EXPORT_SAMPLE_RATE,
): Double = ((startUs + targetFrame * 1_000_000.0 / targetSampleRate - bufferPresentationTimeUs) * sourceSampleRate / 1_000_000.0)

/**
 * A private PCM mixer for local library and complete previously-played cache
 * entries on this device (strictly read-only, zero network calls).
 *
 * Uses equal-power sine/cosine crossfading across chapter boundaries and a gentle
 * soft-clipping limiter so overlapping choruses stay loud and clean.
 */
internal fun encodeReplaySoundtrack(
    context: Context,
    pages: List<ReplayStoryPage>,
    tracks: Map<ReplayStoryPage, ReplayTrack>,
    output: File,
    workDir: File,
    checkCancelled: () -> Unit,
    onProgress: (Int) -> Unit,
): Map<ReplayStoryPage, ReplayTrack> {
    val duration = pages.sumOf { it.durationMillis() }
    val totalFrames = frames(duration)
    val mixed = FloatArray(totalFrames * CHANNELS)
    val audible = linkedMapOf<ReplayStoryPage, ReplayTrack>()
    val segments = replayAudioSegments(pages, tracks)
    val fadeFrames = frames(REPLAY_EXPORT_FADE_MS)
    segments.forEachIndexed { index, segment ->
        checkCancelled()
        val track = segment.track
        if (track != null) {
            val offset = frames(segment.startMs)
            val body = frames(segment.durationMs)
            val tail = minOf(fadeFrames, totalFrames - offset - body).coerceAtLeast(0)
            val clip = try {
                decodeClip(context, Uri.parse(track.uri), body + tail, track.startMs, workDir, checkCancelled)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (clip != null) {
                segment.pages.forEach { audible[it] = track }
                for (i in 0 until body + tail) {
                    if (i % REPLAY_EXPORT_SAMPLE_RATE == 0) checkCancelled()
                    val gainIn = equalPowerCurve(replayExportFadeIn(i, fadeFrames))
                    val gainOut = when {
                        tail > 0 && i >= body -> equalPowerCurve(1f - replayExportFadeIn(i - body, tail))
                        tail == 0 && i >= body - fadeFrames / 2 ->
                            equalPowerCurve((2f * (body - i) / fadeFrames).coerceIn(0f, 1f))
                        else -> 1f
                    }
                    val gain = gainIn * gainOut * 0.88f
                    val source = i * CHANNELS
                    val target = (offset + i) * CHANNELS
                    mixed[target] += clip[source] * gain
                    mixed[target + 1] += clip[source + 1] * gain
                }
            }
        }
        onProgress((10 * (index + 1)) / segments.size.coerceAtLeast(1))
    }
    if (audible.isNotEmpty()) {
        // Soft-clipping limiter prevents harsh digital distortion during equal-power overlaps.
        for (i in mixed.indices) {
            val v = mixed[i]
            if (v > 0.92f || v < -0.92f) {
                mixed[i] = tanh(v.toDouble()).toFloat()
            }
        }
        encodeAac(mixed, output, checkCancelled)
    }
    return audible
}

/** Decode to 48 kHz stereo at the same preview offset used by the live decks. */
private fun materializeCachedAudio(context: Context, uri: Uri, workDir: File, checkCancelled: () -> Unit): File? {
    val ds = AudioCache.replayPreviewFactory(context).createDataSource()
    val temp = File(workDir, "cached-${uri.hashCode().toUInt()}.tmp")
    return try {
        ds.open(DataSpec(uri))
        FileOutputStream(temp).use { out ->
            val buf = ByteArray(16_384)
            while (true) {
                checkCancelled()
                val n = ds.read(buf, 0, buf.size)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        temp.takeIf { it.isFile && it.length() > 0L }
    } catch (cancelled: CancellationException) {
        temp.delete()
        throw cancelled
    } catch (_: Exception) {
        temp.delete()
        null
    } finally {
        runCatching { ds.close() }
    }
}

private fun decodeClip(
    context: Context,
    uri: Uri,
    wantedFrames: Int,
    startMs: Long,
    workDir: File,
    checkCancelled: () -> Unit,
): FloatArray? {
    val scheme = uri.scheme
    if (scheme != "content" && scheme != "file" && scheme != "aurelis") return null
    val tempFile = if (scheme == "aurelis") materializeCachedAudio(context, uri, workDir, checkCancelled) ?: return null else null
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        if (tempFile != null) extractor.setDataSource(tempFile.absolutePath)
        else extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return null
        val source = extractor.getTrackFormat(track)
        val mime = source.getString(MediaFormat.KEY_MIME) ?: return null
        val durationUs = if (source.containsKey(MediaFormat.KEY_DURATION)) source.getLong(MediaFormat.KEY_DURATION) else 0L
        val durationMs = durationUs / 1000L
        val preferredStart = startMs.takeIf { it > 0L } ?: replayPreviewStartMs(durationMs)
        val safeStart = if (durationMs > 0L) preferredStart.coerceAtMost(
            (durationMs - REPLAY_PREVIEW_WINDOW_MS).coerceAtLeast(0L),
        ) else preferredStart
        val startUs = safeStart * 1000L
        extractor.selectTrack(track)
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val codec = MediaCodec.createDecoderByType(mime)
        decoder = codec
        codec.configure(source, null, null, 0)
        codec.start()
        val result = FloatArray(wantedFrames * CHANNELS)
        val info = MediaCodec.BufferInfo()
        var sampleRate = source.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = source.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var inputEnded = false
        var outputEnded = false
        var filled = 0
        var lastActivity = SystemClock.elapsedRealtime()
        while (!outputEnded && filled < wantedFrames) {
            checkCancelled()
            if (!inputEnded) {
                val inputIndex = codec.dequeueInputBuffer(10_000L)
                if (inputIndex >= 0) {
                    val input = codec.getInputBuffer(inputIndex) ?: error("No PCM input")
                    input.clear()
                    val n = extractor.readSampleData(input, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, n, extractor.sampleTime.coerceAtLeast(0L), 0)
                        extractor.advance()
                    }
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
            when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val format = codec.outputFormat
                    sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING))
                        format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                    lastActivity = SystemClock.elapsedRealtime()
                }
                else -> if (outputIndex >= 0) {
                    val data = codec.getOutputBuffer(outputIndex)
                    try {
                        if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            data.order(ByteOrder.nativeOrder())
                            val bytes = when (encoding) {
                                AudioFormat.ENCODING_PCM_16BIT -> 2
                                PCM_24BIT_PACKED -> 3
                                AudioFormat.ENCODING_PCM_FLOAT, PCM_32BIT -> 4
                                else -> error("Unsupported decoder PCM format: $encoding")
                            }
                            check(sampleRate > 0 && channels > 0)
                            val sourceFrames = info.size / (channels * bytes)
                            val first = ceil((info.presentationTimeUs - startUs) * REPLAY_EXPORT_SAMPLE_RATE / 1_000_000.0)
                                .toInt().coerceIn(0, wantedFrames)
                            val last = ceil(((info.presentationTimeUs - startUs) + sourceFrames * 1_000_000.0 / sampleRate) *
                                REPLAY_EXPORT_SAMPLE_RATE / 1_000_000.0).toInt().coerceIn(0, wantedFrames)
                            fun read(frame: Int, channel: Int): Float {
                                val at = info.offset + (frame * channels + channel.coerceAtMost(channels - 1)) * bytes
                                return when (encoding) {
                                    AudioFormat.ENCODING_PCM_16BIT -> data.getShort(at) / 32768f
                                    PCM_24BIT_PACKED -> {
                                        val b0 = data.get(at).toInt() and 0xFF
                                        val b1 = data.get(at + 1).toInt() and 0xFF
                                        val b2 = data.get(at + 2).toInt() // sign-extended MSB
                                        ((b2 shl 16) or (b1 shl 8) or b0) / 8_388_608f
                                    }
                                    PCM_32BIT -> (data.getInt(at) / 2_147_483_648.0).toFloat()
                                    else -> data.getFloat(at).takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
                                }
                            }
                            if (sourceFrames > 0 && last > first) {
                                for (target in first until last) {
                                    val sourcePosition = replayExportSourceFramePosition(
                                        startUs = startUs,
                                        targetFrame = target,
                                        bufferPresentationTimeUs = info.presentationTimeUs,
                                        sourceSampleRate = sampleRate,
                                    ).coerceIn(0.0, (sourceFrames - 1).toDouble())
                                    val a = floor(sourcePosition).toInt()
                                    val b = (a + 1).coerceAtMost(sourceFrames - 1)
                                    val part = (sourcePosition - a).toFloat()
                                    for (channel in 0..1) {
                                        val v = read(a, channel)
                                        result[target * 2 + channel] = v + (read(b, channel) - v) * part
                                    }
                                }
                                filled = maxOf(filled, last)
                            }
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
            check(SystemClock.elapsedRealtime() - lastActivity < 12_000L) { "Audio decoder stalled" }
        }
        if (filled <= 0) return null
        // Short recordings loop rather than leaving the remainder of a card empty.
        if (filled < wantedFrames) {
            for (i in filled until wantedFrames) {
                val at = (i % filled) * 2
                result[i * 2] = result[at]
                result[i * 2 + 1] = result[at + 1]
            }
        }
        return result
    } finally {
        decoder?.let { codec ->
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
        extractor.release()
        tempFile?.delete()
    }
}

private fun encodeAac(pcm: FloatArray, output: File, checkCancelled: () -> Unit) {
    val codec = MediaCodec.createEncoderByType(AUDIO_MIME)
    val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var started = false
    try {
        val format = MediaFormat.createAudioFormat(AUDIO_MIME, REPLAY_EXPORT_SAMPLE_RATE, CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var sent = 0
        var inputEnded = false
        var outputEnded = false
        var trackIndex = -1
        var lastWrittenPtsUs = -1L
        var lastActivity = SystemClock.elapsedRealtime()
        while (!outputEnded) {
            checkCancelled()
            if (!inputEnded) {
                val index = codec.dequeueInputBuffer(10_000L)
                if (index >= 0) {
                    val buffer = codec.getInputBuffer(index) ?: error("No AAC input buffer")
                    buffer.clear()
                    buffer.order(ByteOrder.LITTLE_ENDIAN)
                    val count = minOf(2048, buffer.remaining() / 2, pcm.size - sent).let { it - it % CHANNELS }
                    val pts = (sent / CHANNELS).toLong() * 1_000_000L / REPLAY_EXPORT_SAMPLE_RATE
                    if (count == 0) {
                        codec.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        repeat(count) { i ->
                            buffer.putShort((pcm[sent + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
                        }
                        codec.queueInputBuffer(index, 0, count * 2, pts, 0)
                        sent += count
                    }
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
            when (val index = codec.dequeueOutputBuffer(info, 10_000L)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(!started)
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    started = true
                    lastActivity = SystemClock.elapsedRealtime()
                }
                else -> if (index >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            check(started)
                            val data = codec.getOutputBuffer(index) ?: error("No AAC output buffer")
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            val safePts = maxOf(info.presentationTimeUs.coerceAtLeast(0L), lastWrittenPtsUs + 1L)
                            info.presentationTimeUs = safePts
                            lastWrittenPtsUs = safePts
                            muxer.writeSampleData(trackIndex, data, info)
                        }
                        outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        codec.releaseOutputBuffer(index, false)
                    }
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
            check(SystemClock.elapsedRealtime() - lastActivity < 12_000L) { "AAC encoder stalled" }
        }
        check(started)
        muxer.stop()
        started = false
    } finally {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        if (started) runCatching { muxer.stop() }
        muxer.release()
    }
}
