// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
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
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.playback.AudioCache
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
internal const val REPLAY_EXPORT_RENDER_PROGRESS_MAX = 70
private const val VIDEO_MIME = "video/avc"
private const val TRANSITION_MS = 300L

/**
 * Deterministic audio-energy envelope used during offline video export so audio-reactive
 * chapter elements (rings, micro-bars, vinyl pulse) stay alive in sync with the chapter BPM.
 */
internal fun syntheticExportAudioFrame(
    elapsedMs: Long,
    bpm: Double,
    playing: Boolean,
): ReplayAudioFrame {
    if (!playing) return ReplayAudioFrame.NEUTRAL
    val safeBpm = bpm.coerceIn(60.0, 200.0)
    val beatPeriodMs = 60_000.0 / safeBpm
    val safeMs = elapsedMs.coerceAtLeast(0L).toDouble()
    val phase = ((safeMs % beatPeriodMs) / beatPeriodMs).toFloat().coerceIn(0f, 1f)
    val pulse = ReplayMotionMath.beatPulse(elapsedMs, safeBpm, playing = true, motion = true, gain = 1f)
    val rms = (0.28f + 0.56f * pulse).coerceIn(0f, 1f)
    val bass = if (phase < 0.22f) (1f - phase / 0.22f).coerceIn(0f, 1f) else 0f
    return ReplayAudioFrame(
        rmsEnv = rms,
        bassHit = bass,
        beatPhase = phase,
        playing = true,
    )
}

internal enum class ReplayExportQuality(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitRate: Int,
    val shortLabel: String,
) {
    STANDARD_720P(
        width = 720,
        height = 1280,
        fps = REPLAY_EXPORT_FPS,
        bitRate = 3_500_000,
        shortLabel = "720p",
    ),
    HIGH_1080P(
        width = REPLAY_EXPORT_WIDTH,
        height = REPLAY_EXPORT_HEIGHT,
        fps = REPLAY_EXPORT_FPS,
        bitRate = 6_000_000,
        shortLabel = "1080p",
    ),
}

internal enum class ReplayExportMode(
    val targetDurationMs: Long,
    val shortLabel: String,
) {
    SUMMARY_15S(targetDurationMs = 15_000L, shortLabel = "15s"),
    REEL_45S(targetDurationMs = 45_000L, shortLabel = "45s"),
}

internal data class ReplayExportResult(
    val uri: Uri,
    val audibleSections: Int,
    val totalSections: Int,
    val silentVideo: Boolean = audibleSections <= 0,
)

internal fun ReplayStoryPage.exportFrameCount(fps: Int = REPLAY_EXPORT_FPS): Int =
    (durationMillis() * fps / 1000L).toInt()

internal fun selectReplayExportPages(
    availablePages: List<ReplayStoryPage>,
    mode: ReplayExportMode,
): List<ReplayStoryPage> {
    if (availablePages.isEmpty() || mode == ReplayExportMode.REEL_45S) return availablePages
    val preferred = listOf(
        ReplayStoryPage.ARTISTS,
        ReplayStoryPage.SONGS,
        ReplayStoryPage.SUMMARY,
    ).filter { it in availablePages }
    return if (preferred.size >= 2) preferred else availablePages.take(3)
}

internal fun replayExportTotalDurationMs(
    pages: List<ReplayStoryPage>,
    mode: ReplayExportMode = ReplayExportMode.REEL_45S,
): Long = selectReplayExportPages(pages, mode).sumOf { it.durationMillis() }

internal fun replayExportPresentationTimeNs(
    frameIndex: Int,
    fps: Int = REPLAY_EXPORT_FPS,
): Long = frameIndex.coerceAtLeast(0).toLong() * 1_000_000_000L / fps.coerceAtLeast(1)

internal fun replayExportPresentationTimeUs(
    frameIndex: Int,
    fps: Int = REPLAY_EXPORT_FPS,
): Long = frameIndex.coerceAtLeast(0).toLong() * 1_000_000L / fps.coerceAtLeast(1)

internal fun replayRenderProgressPercent(doneFrames: Int, totalFrames: Int): Int {
    if (totalFrames <= 0) return REPLAY_EXPORT_RENDER_PROGRESS_MAX
    val clampedDone = doneFrames.coerceIn(0, totalFrames)
    return ((clampedDone * REPLAY_EXPORT_RENDER_PROGRESS_MAX) / totalFrames)
        .coerceIn(0, REPLAY_EXPORT_RENDER_PROGRESS_MAX)
}

internal fun replayAudioProgressPercent(audioStagePercent: Int): Int {
    val clamped = audioStagePercent.coerceIn(0, 100)
    return (REPLAY_EXPORT_RENDER_PROGRESS_MAX + (clamped * (100 - REPLAY_EXPORT_RENDER_PROGRESS_MAX)) / 100)
        .coerceIn(REPLAY_EXPORT_RENDER_PROGRESS_MAX, 100)
}

internal fun shouldShowSilentVideoNotice(
    includeAudioRequested: Boolean,
    audibleSections: Int,
): Boolean = includeAudioRequested && audibleSections <= 0

internal fun isAuthorizedLocalExportScheme(scheme: String?): Boolean =
    scheme in setOf("content", "file", "aurelis")

/**
 * Export is a deterministic render, not screen recording. Every selected
 * chapter is rendered from its own clock at 30 fps onto a single reused Bitmap.
 * Progress maps 0..70% to video rendering and 70..100% to local/cached audio + muxing.
 */
internal suspend fun exportReplayVideo(
    context: Context,
    summary: ReplaySummary,
    includeAuthorizedLocalAudio: Boolean,
    holder: String = "",
    summaryTheme: ReplaySummaryTheme = ReplayThemeState.selectedSummaryTheme,
    quality: ReplayExportQuality = ReplayExportQuality.STANDARD_720P,
    mode: ReplayExportMode = ReplayExportMode.REEL_45S,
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
        val exportPages = selectReplayExportPages(scene.pages, mode)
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
                pages = exportPages,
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
                isAuthorizedLocalExportScheme(Uri.parse(track.uri).scheme)
            }
            fillExportAudioGaps(exportPages, playable)
        } else {
            emptyMap()
        }
        checkCancelled()
        onProgress(0)
        try {
            encodeReplayFrames(
                scene = scene,
                exportPages = exportPages,
                soundtrack = tracks,
                summaryTheme = summaryTheme,
                quality = quality,
                output = video,
                checkCancelled = checkCancelled,
            ) { done, total ->
                onProgress(replayRenderProgressPercent(done, total))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw IllegalStateException("Replay video encoding failed", failure)
        }
        checkCancelled()
        onProgress(REPLAY_EXPORT_RENDER_PROGRESS_MAX)
        val audible = if (tracks.isNotEmpty()) {
            encodeReplaySoundtrack(
                context = app,
                pages = exportPages,
                tracks = tracks,
                output = audio,
                workDir = work,
                checkCancelled = checkCancelled,
            ) { rawAudioStep ->
                onProgress(replayAudioProgressPercent((rawAudioStep * 9).coerceIn(0, 90)))
            }
        } else {
            emptyMap()
        }
        checkCancelled()
        if (audible.isNotEmpty() && audio.isFile) {
            onProgress(replayAudioProgressPercent(95))
            muxReplayTracks(video, audio, output, exportPages.sumOf { it.durationMillis() } * 1000L, checkCancelled)
        } else {
            video.copyTo(output, overwrite = false)
        }
        check(output.length() > 0L)
        checkCancelled()
        val uri = FileProvider.getUriForFile(app, app.packageName + ".fileprovider", output)
        onProgress(100)
        ReplayExportResult(
            uri = uri,
            audibleSections = audible.size,
            totalSections = exportPages.size,
            silentVideo = audible.isEmpty(),
        )
    } catch (failure: Throwable) {
        output.delete()
        throw failure
    } finally {
        work.deleteRecursively()
    }
}

private fun encodeReplayFrames(
    scene: ReplayScene,
    exportPages: List<ReplayStoryPage>,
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
    var muxerStarted = false
    try {
        val fps = quality.fps
        val width = quality.width
        val height = quality.height
        val format = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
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
        val reusedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        frame = reusedBitmap
        val frameCanvas = Canvas(reusedBitmap)
        val info = MediaCodec.BufferInfo()
        var track = -1
        var written = 0
        val total = exportPages.sumOf { it.exportFrameCount(fps) }

        val segmentStartByPage = HashMap<ReplayStoryPage, Long>(exportPages.size)
        var pageOffsetMs = 0L
        val segments = replayAudioSegments(exportPages, soundtrack)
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
        exportPages.forEachIndexed { index, page ->
            val pageTrack = soundtrack[page]
            val segStartMs = segmentStartByPage[page] ?: pageOffsetMs
            val pageCount = page.exportFrameCount(fps)
            repeat(pageCount) { frameIndex ->
                checkCancelled()
                val elapsed = frameIndex * 1000L / fps
                val globalMs = pageOffsetMs + elapsed
                val audioPosMs = if (pageTrack != null) {
                    pageTrack.startMs.coerceAtLeast(0L) + (globalMs - segStartMs).coerceAtLeast(0L)
                } else {
                    -1L
                }
                val inTransition = index > 0 && elapsed < TRANSITION_MS
                val transProgress = if (inTransition) {
                    (elapsed.toFloat() / TRANSITION_MS).coerceIn(0f, 1f)
                } else {
                    1f
                }
                val auraTransition = if (inTransition) {
                    ReplayAuraTransition(
                        targetPage = exportPages[index - 1],
                        // Cap below 0.85 so frame 0 never triggers blank early-return and entrance springs stay visible.
                        progress = (1f - ReplayMotionMath.easeInOutCubic(transProgress)) * 0.82f,
                    )
                } else {
                    null
                }
                val exportAudioFrame = syntheticExportAudioFrame(
                    elapsedMs = globalMs,
                    bpm = scene.bpmFor(pageTrack),
                    playing = pageTrack != null,
                )
                scene.draw(
                    canvas = frameCanvas,
                    width = width.toFloat(),
                    height = height.toFloat(),
                    page = page,
                    elapsedMs = elapsed,
                    track = pageTrack,
                    playing = pageTrack != null,
                    includeProgress = false,
                    includeBrand = true,
                    includeNowPlaying = pageTrack != null,
                    audioPositionMs = audioPosMs,
                    summaryTheme = summaryTheme,
                    transition = auraTransition,
                    visible = true,
                    audioFrame = exportAudioFrame,
                )
                if (inTransition) {
                    scene.drawMatchCutOverlay(
                        canvas = frameCanvas,
                        width = width.toFloat(),
                        height = height.toFloat(),
                        fromPage = exportPages[index - 1],
                        toPage = page,
                        progress = transProgress,
                    )
                }
                drain(false)
                renderer.draw(reusedBitmap, replayExportPresentationTimeNs(written, fps))
                written++
                drain(false)
                if (written % fps == 0 || written == total) onProgress(written, total)
            }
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
        GLES20.glViewport(0, 0, bitmap.width, bitmap.height)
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
