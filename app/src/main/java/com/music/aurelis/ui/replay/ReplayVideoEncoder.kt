// SPDX-FileCopyrightText: © 2026 Aurelis
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.SystemClock
import android.view.Surface
import androidx.core.content.FileProvider
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.playback.AudioCache
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

internal const val REPLAY_EXPORT_WIDTH = 1080
internal const val REPLAY_EXPORT_HEIGHT = 1920
internal const val REPLAY_EXPORT_FPS = 30
private const val VIDEO_MIME = "video/avc"
private const val TRANSITION_MS = 650L

internal enum class ReplayExportQuality(val fps: Int, val bitRate: Int) {
    FAST_30(fps = REPLAY_EXPORT_FPS, bitRate = 10_000_000),
}

internal data class ReplayExportResult(val uri: Uri, val audibleSections: Int, val totalSections: Int)

internal fun ReplayStoryPage.exportFrameCount(fps: Int = REPLAY_EXPORT_FPS): Int =
    (durationMillis() * fps / 1000L).toInt()

/**
 * Export is a deterministic render, not screen recording. Every available
 * section is rendered from its own clock, at 30 frames per second, in order.
 * The encoder never depends on the pager or on user interaction with a story.
 */
internal suspend fun exportReplayVideo(
    context: Context,
    summary: ReplaySummary,
    includeAuthorizedLocalAudio: Boolean,
    holder: String = "",
    summaryTheme: ReplaySummaryTheme = ReplayThemeState.selectedSummaryTheme,
    quality: ReplayExportQuality = ReplayExportQuality.FAST_30,
    onProgress: (Int) -> Unit,
): ReplayExportResult = withContext(Dispatchers.IO) {
    val jobContext = coroutineContext
    val checkCancelled = { jobContext.ensureActive() }
    val app = context.applicationContext
    val id = UUID.randomUUID().toString()
    val work = File(app.cacheDir, "replay-export-$id").apply { check(mkdirs()) }
    val shared = File(app.cacheDir, "shared").apply { mkdirs() }
    shared.listFiles()?.filter { it.name.startsWith("replay-") && System.currentTimeMillis() - it.lastModified() > 172_800_000L }
        ?.forEach { it.delete() }
    val output = File(shared, "replay-$id.mp4")
    val video = File(work, "video.mp4")
    val audio = File(work, "audio.m4a")
    try {
        val scene = loadReplayScene(app, summary, holder)
        val pages = scene.pages
        val tracks = if (includeAuthorizedLocalAudio) {
            val librarySongs = try {
                LocalMediaRepository.getLocalMusic(app)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            val cachedSources = try {
                AudioCache.replayCachedSources(summary.songs.map { it.song })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyMap()
            }
            val matchingLibrary = buildMatchingLocalLibrary(summary, librarySongs)
            val selected = replaySoundtrack(
                summary = summary,
                pages = pages,
                library = matchingLibrary,
                cachedSources = cachedSources,
                aiPreferredTrackId = scene.insights.preferredTrackId,
                discoveryTrackId = scene.insights.keyDiscovery?.song?.videoId,
            )
            val localIds = librarySongs.mapTo(mutableSetOf()) { it.videoId }
            val resolvedTracks = selected.mapValues { (_, track) ->
                track.copy(song = matchingLibrary[track.song.videoId] ?: track.song)
            }
            val playable = ReplayBestPart.resolveTracks(resolvedTracks, localIds).filterValues { track ->
                val scheme = Uri.parse(track.uri).scheme
                scheme in setOf("content", "file", "aurelis")
            }
            // Guarantee continuous audio across every exported chapter whenever at least one
            // local or cached recording is available on device.
            fillExportAudioGaps(pages, playable)
        } else emptyMap()
        val audible = if (tracks.isNotEmpty()) {
            encodeReplaySoundtrack(app, pages, tracks, audio, work, checkCancelled, onProgress)
        } else emptyMap()
        checkCancelled()
        onProgress(12)
        try {
            encodeReplayFrames(scene, audible, summaryTheme, quality, video, checkCancelled) { done, total ->
                onProgress(12 + (done * 83) / total.coerceAtLeast(1))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw IllegalStateException("Replay video encoding failed", failure)
        }
        checkCancelled()
        if (audible.isNotEmpty() && audio.isFile) {
            muxReplayTracks(video, audio, output, pages.sumOf { it.durationMillis() } * 1000L, checkCancelled)
        } else {
            video.copyTo(output, overwrite = false)
        }
        check(output.length() > 0L)
        checkCancelled()
        val uri = FileProvider.getUriForFile(app, app.packageName + ".fileprovider", output)
        onProgress(100)
        ReplayExportResult(uri, audible.size, pages.size)
    } catch (failure: Throwable) {
        output.delete()
        throw failure
    } finally {
        work.deleteRecursively()
    }
}

private fun encodeReplayFrames(
    scene: ReplayScene,
    soundtrack: Map<ReplayStoryPage, ReplayTrack>,
    summaryTheme: ReplaySummaryTheme,
    quality: ReplayExportQuality,
    output: File,
    checkCancelled: () -> Unit,
    onProgress: (Int, Int) -> Unit,
) {
    val codec = MediaCodec.createEncoderByType(VIDEO_MIME)
    var muxer: MediaMuxer? = null
    var inputSurface: Surface? = null
    var egl: ReplayEncoderEgl? = null
    var frame: Bitmap? = null
    var previous: Bitmap? = null
    var composite: Bitmap? = null
    var muxerStarted = false
    try {
        val fps = quality.fps
        val format = MediaFormat.createVideoFormat(VIDEO_MIME, REPLAY_EXPORT_WIDTH, REPLAY_EXPORT_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, quality.bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        inputSurface = surface
        codec.start()
        val target = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = target
        val renderer = ReplayEncoderEgl(surface)
        egl = renderer
        val currentImage = Bitmap.createBitmap(REPLAY_EXPORT_WIDTH, REPLAY_EXPORT_HEIGHT, Bitmap.Config.ARGB_8888)
        val previousImage = Bitmap.createBitmap(REPLAY_EXPORT_WIDTH, REPLAY_EXPORT_HEIGHT, Bitmap.Config.ARGB_8888)
        val mixedImage = Bitmap.createBitmap(REPLAY_EXPORT_WIDTH, REPLAY_EXPORT_HEIGHT, Bitmap.Config.ARGB_8888)
        frame = currentImage
        previous = previousImage
        composite = mixedImage
        val currentCanvas = Canvas(currentImage)
        val previousCanvas = Canvas(previousImage)
        val mixedCanvas = Canvas(mixedImage)
        val blend = Paint(Paint.FILTER_BITMAP_FLAG)
        val info = MediaCodec.BufferInfo()
        var track = -1
        var written = 0
        val total = scene.pages.sumOf { it.exportFrameCount(fps) }

        // Map each page to its continuous audio segment start offset so beat-synced visuals
        // inside the exported MP4 align frame-for-frame with the mixed AAC audio track.
        val segmentStartByPage = HashMap<ReplayStoryPage, Long>(scene.pages.size)
        var pageOffsetMs = 0L
        val segments = replayAudioSegments(scene.pages, soundtrack)
        segments.forEach { seg ->
            seg.pages.forEach { p -> segmentStartByPage[p] = seg.startMs }
        }

        fun drain(end: Boolean) {
            var lastActivity = SystemClock.elapsedRealtime()
            while (true) {
                checkCancelled()
                when (val index = codec.dequeueOutputBuffer(info, if (end) 10_000L else 0L)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!end) return
                        check(SystemClock.elapsedRealtime() - lastActivity < 15_000L) { "Video encoder stalled" }
                    }
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxerStarted)
                        track = target.addTrack(codec.outputFormat)
                        target.start()
                        muxerStarted = true
                        lastActivity = SystemClock.elapsedRealtime()
                    }
                    else -> if (index >= 0) {
                        val ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        try {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                check(muxerStarted)
                                val data = codec.getOutputBuffer(index) ?: error("Missing encoded frame")
                                data.position(info.offset)
                                data.limit(info.offset + info.size)
                                target.writeSampleData(track, data, info)
                            }
                        } finally {
                            codec.releaseOutputBuffer(index, false)
                        }
                        lastActivity = SystemClock.elapsedRealtime()
                        if (ended) return
                    }
                }
            }
        }
        scene.pages.forEachIndexed { index, page ->
            val pageTrack = soundtrack[page]
            val segStartMs = segmentStartByPage[page] ?: pageOffsetMs
            val pageCount = page.exportFrameCount(fps)
            repeat(pageCount) { frameIndex ->
                checkCancelled()
                val elapsed = frameIndex * 1000L / fps
                val globalMs = pageOffsetMs + elapsed
                val audioPosMs = if (pageTrack != null) {
                    pageTrack.startMs.coerceAtLeast(0L) + (globalMs - segStartMs).coerceAtLeast(0L)
                } else -1L
                val inTransition = index > 0 && elapsed < TRANSITION_MS
                val transProgress = if (inTransition) {
                    (elapsed.toFloat() / TRANSITION_MS).coerceIn(0f, 1f)
                } else 1f
                val auraTransition = if (inTransition) {
                    ReplayAuraTransition(
                        targetPage = scene.pages[index - 1],
                        progress = 1f - ReplayMotionMath.easeInOutCubic(transProgress),
                    )
                } else null
                scene.draw(
                    canvas = currentCanvas,
                    width = REPLAY_EXPORT_WIDTH.toFloat(),
                    height = REPLAY_EXPORT_HEIGHT.toFloat(),
                    page = page,
                    elapsedMs = elapsed,
                    track = pageTrack,
                    playing = pageTrack != null,
                    audioPositionMs = audioPosMs,
                    summaryTheme = summaryTheme,
                    transition = auraTransition,
                    visible = true,
                )
                val rendered = if (inTransition) {
                    val eased = ReplayMotionMath.easeInOutCubic(transProgress)
                    val cx = REPLAY_EXPORT_WIDTH / 2f
                    val cy = REPLAY_EXPORT_HEIGHT / 2f
                    // Editorial minimal-displacement crossfade + cover match cut mirroring live Replay
                    mixedCanvas.drawColor(ReplayDesign.OBSIDIAN)
                    val outSave = mixedCanvas.save()
                    val outScale = 1f - 0.028f * eased
                    mixedCanvas.translate(-REPLAY_EXPORT_WIDTH * 0.045f * eased, 0f)
                    mixedCanvas.scale(outScale, outScale, cx, cy)
                    blend.alpha = ((1f - eased * 0.85f) * 255f).toInt().coerceIn(0, 255)
                    mixedCanvas.drawBitmap(previousImage, 0f, 0f, blend)
                    mixedCanvas.restoreToCount(outSave)

                    val inSave = mixedCanvas.save()
                    val inScale = 1.024f - 0.024f * eased
                    mixedCanvas.translate(REPLAY_EXPORT_WIDTH * 0.055f * (1f - eased), 0f)
                    mixedCanvas.scale(inScale, inScale, cx, cy)
                    blend.alpha = (255f * eased).toInt().coerceIn(0, 255)
                    mixedCanvas.drawBitmap(currentImage, 0f, 0f, blend)
                    mixedCanvas.restoreToCount(inSave)
                    blend.alpha = 255

                    scene.drawMatchCutOverlay(
                        canvas = mixedCanvas,
                        width = REPLAY_EXPORT_WIDTH.toFloat(),
                        height = REPLAY_EXPORT_HEIGHT.toFloat(),
                        fromPage = scene.pages[index - 1],
                        toPage = page,
                        progress = transProgress,
                    )
                    mixedImage
                } else currentImage
                drain(false)
                renderer.draw(rendered, written * 1_000_000_000L / fps)
                written++
                drain(false)
                if (written % fps == 0 || written == total) onProgress(written, total)
            }
            val endAudioPosMs = if (pageTrack != null) {
                pageTrack.startMs.coerceAtLeast(0L) + (pageOffsetMs + page.durationMillis() - segStartMs).coerceAtLeast(0L)
            } else -1L
            scene.draw(
                canvas = previousCanvas,
                width = REPLAY_EXPORT_WIDTH.toFloat(),
                height = REPLAY_EXPORT_HEIGHT.toFloat(),
                page = page,
                elapsedMs = page.durationMillis(),
                track = pageTrack,
                playing = pageTrack != null,
                audioPositionMs = endAudioPosMs,
                summaryTheme = summaryTheme,
            )
            pageOffsetMs += page.durationMillis()
        }
        check(written == total)
        codec.signalEndOfInputStream()
        drain(true)
        check(muxerStarted)
        target.stop()
        muxerStarted = false
    } finally {
        runCatching { egl?.close() }
        runCatching { inputSurface?.release() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        if (muxerStarted) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        frame?.recycle()
        previous?.recycle()
        composite?.recycle()
    }
}

private class ReplayEncoderEgl(private val target: Surface) : AutoCloseable {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var texture = 0
    private var allocated = false
    private val vertices = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f,-1f,0f,1f, 1f,-1f,1f,1f, -1f,1f,0f,0f, 1f,1f,1f,0f))
        position(0)
    }
    init {
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(display != EGL14.EGL_NO_DISPLAY)
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1))
            val attrs = intArrayOf(
                EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,
                EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,
                0x3142,1,EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(display,attrs,0,configs,0,1,count,0) && count[0]>0)
            val config = configs[0] ?: error("No recordable EGL configuration")
            context = EGL14.eglCreateContext(display,config,EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
            check(context != EGL14.EGL_NO_CONTEXT)
            surface = EGL14.eglCreateWindowSurface(display,config,target,intArrayOf(EGL14.EGL_NONE),0)
            check(surface != EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display,surface,surface,context))
            val vertex = shader(GLES20.GL_VERTEX_SHADER,
                "attribute vec2 p; attribute vec2 uv; varying vec2 t; void main(){gl_Position=vec4(p,0.,1.);t=uv;}")
            val fragment = shader(GLES20.GL_FRAGMENT_SHADER,
                "precision mediump float; uniform sampler2D tex; varying vec2 t; void main(){gl_FragColor=texture2D(tex,t);}")
            program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program,vertex)
            GLES20.glAttachShader(program,fragment)
            GLES20.glLinkProgram(program)
            val status = IntArray(1)
            GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,status,0)
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            check(status[0] == GLES20.GL_TRUE) { "Replay shader link failed" }
            val names = IntArray(1)
            GLES20.glGenTextures(1,names,0)
            texture = names[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE)
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    private fun shader(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id,source)
        GLES20.glCompileShader(id)
        val status = IntArray(1)
        GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,status,0)
        check(status[0] == GLES20.GL_TRUE) { GLES20.glGetShaderInfoLog(id) }
        return id
    }

    fun draw(bitmap: Bitmap, ptsNs: Long) {
        GLES20.glViewport(0,0,REPLAY_EXPORT_WIDTH,REPLAY_EXPORT_HEIGHT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture)
        if (!allocated) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,bitmap,0)
            allocated = true
        } else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D,0,0,0,bitmap)
        val p = GLES20.glGetAttribLocation(program,"p")
        val uv = GLES20.glGetAttribLocation(program,"uv")
        vertices.position(0)
        GLES20.glVertexAttribPointer(p,2,GLES20.GL_FLOAT,false,16,vertices)
        vertices.position(2)
        GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,16,vertices)
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glEnableVertexAttribArray(uv)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"tex"),0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR) { "Replay frame render failed" }
        check(EGLExt.eglPresentationTimeANDROID(display,surface,ptsNs))
        check(EGL14.eglSwapBuffers(display,surface)) { "Replay frame submission failed" }
    }

    override fun close() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        if (context != EGL14.EGL_NO_CONTEXT && surface != EGL14.EGL_NO_SURFACE) {
            runCatching { GLES20.glDeleteTextures(1,intArrayOf(texture),0) }
            runCatching { GLES20.glDeleteProgram(program) }
        }
        EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
        display = EGL14.EGL_NO_DISPLAY
    }
}

private fun muxReplayTracks(video: File, audio: File, output: File, durationUs: Long, checkCancelled: () -> Unit) {
    val ve = MediaExtractor()
    val ae = MediaExtractor()
    var muxer: MediaMuxer? = null
    var started = false
    try {
        ve.setDataSource(video.absolutePath)
        ae.setDataSource(audio.absolutePath)
        val vi = (0 until ve.trackCount).first { ve.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        val ai = (0 until ae.trackCount).first { ae.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        ve.selectTrack(vi)
        ae.selectTrack(ai)
        val target = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = target
        val vt = target.addTrack(ve.getTrackFormat(vi))
        val at = target.addTrack(ae.getTrackFormat(ai))
        target.start()
        started = true
        val buffer = ByteBuffer.allocateDirect(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var lastVideoPtsUs = -1L
        var lastAudioPtsUs = -1L
        while (true) {
            checkCancelled()
            val v = ve.sampleTime
            val a = ae.sampleTime.takeIf { it in 0 until durationUs } ?: -1L
            if (v < 0 && a < 0) break
            val useVideo = v >= 0 && (a < 0 || v <= a)
            val source = if (useVideo) ve else ae
            buffer.clear()
            val size = source.readSampleData(buffer, 0)
            if (size < 0) error("Incomplete Replay stream")
            val flags = if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            val rawPts = source.sampleTime.coerceAtLeast(0L)
            val safePts = if (useVideo) {
                val nextPts = maxOf(rawPts, lastVideoPtsUs + 1L)
                lastVideoPtsUs = nextPts
                nextPts
            } else {
                val nextPts = maxOf(rawPts, lastAudioPtsUs + 1L)
                lastAudioPtsUs = nextPts
                nextPts
            }
            info.set(0, size, safePts, flags)
            buffer.position(0)
            buffer.limit(size)
            target.writeSampleData(if (useVideo) vt else at, buffer, info)
            source.advance()
        }
        target.stop()
        started = false
    } finally {
        if (started) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        ve.release()
        ae.release()
    }
}
