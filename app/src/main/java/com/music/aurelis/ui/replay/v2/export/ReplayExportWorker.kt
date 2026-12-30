// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import com.music.aurelis.ui.replay.v2.ReplayCurtain
import com.music.aurelis.ui.replay.v2.replayZoom
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.render.AndroidReplayFrameRenderer
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import com.music.aurelis.ui.replay.v2.render.ReplayExportTimeline
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlan
import com.music.aurelis.ui.replay.v2.render.ReplayRenderScene
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * WorkManager foreground worker exporting a frozen [ReplayRenderPlan] to PNG or MP4
 * using [AndroidReplayFrameRenderer], [ReplayExportAudioMixer], and Media3 Transformer 1.11.0.
 *
 * Uses normalized 48 kHz stereo 1.0x scene audio when requested (falling back cleanly to silence
 * per scene when unavailable or offline) and cleans all temporary files on completion, failure,
 * or cancellation.
 */
@OptIn(UnstableApi::class)
class ReplayExportWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val requestId = inputData.getString(KEY_REQUEST_ID)?.takeIf { it.isNotBlank() }
            ?: return failureData(
                requestId = "",
                reason = ReplayExportErrorReason.MISSING_ASSETS,
                message = "Missing export request id",
            )

        ReplayExportStore.cleanupExpired(applicationContext)
        val initialManifest = ReplayExportStore.readManifest(applicationContext, requestId)
            ?: return failureData(
                requestId = requestId,
                reason = ReplayExportErrorReason.MISSING_ASSETS,
                message = "Export manifest not found",
            )

        val workDir = ReplayExportStore.exportDir(applicationContext, requestId)
        val tmpFiles = mutableListOf<File>()
        try {
            // Idempotent retry: clear partial artifacts from any prior attempt.
            ReplayExportStore.cleanTempArtifacts(workDir)
            if (!(workDir.isDirectory || workDir.mkdirs() || workDir.isDirectory)) {
                return failWithManifest(
                    initialManifest,
                    ReplayExportErrorReason.IO_FAILURE,
                    "Could not create export directory",
                )
            }

            if (!ReplayExportStore.checkDeviceFreeSpace(applicationContext, initialManifest.plan.format)) {
                return failWithManifest(
                    initialManifest,
                    ReplayExportErrorReason.INSUFFICIENT_STORAGE,
                    "Insufficient free storage for export",
                )
            }

            ensureNotificationChannel()
            updateForegroundSafe(progress = null, indeterminate = true)

            val preparingManifest = initialManifest.copy(
                status = ReplayExportManifest.STATUS_PREPARING,
                progress = 5,
                errorReason = null,
                errorMessage = null,
            )
            ReplayExportStore.saveManifest(applicationContext, preparingManifest)
            setProgressAsync(progressData(requestId, ReplayExportManifest.STATUS_PREPARING, 5))

            val stagedPlan = stageArtworkAssets(preparingManifest.plan, workDir)
            val renderer = AndroidReplayFrameRenderer(applicationContext)

            return if (stagedPlan.format == ReplayExportFormat.PNG) {
                exportPng(preparingManifest, stagedPlan, renderer, workDir, tmpFiles)
            } else {
                exportMp4(preparingManifest, stagedPlan, renderer, workDir, tmpFiles)
            }
        } catch (cancelled: CancellationException) {
            tmpFiles.forEach { if (it.exists()) it.delete() }
            val currentReason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mapStopReasonToError(stopReason)
            } else {
                ReplayExportErrorReason.CANCELLED
            }
            if (currentReason == ReplayExportErrorReason.CANCELLED) {
                // Wipe all temporary artifacts and do not resurrect manifest.json after cancellation.
                ReplayExportStore.deleteWorkDirectory(workDir)
            } else {
                ReplayExportStore.cleanTempArtifacts(workDir)
                File(workDir, "output.png").delete()
                File(workDir, "output.mp4").delete()
                try {
                    ReplayExportStore.saveManifest(
                        applicationContext,
                        initialManifest.copy(
                            status = ReplayExportManifest.STATUS_FAILED,
                            errorReason = currentReason.name,
                            errorMessage = if (currentReason == ReplayExportErrorReason.JOB_QUOTA_EXCEEDED) {
                                "System export quota reached"
                            } else {
                                "Export timed out"
                            },
                        ),
                    )
                } catch (_: Throwable) {
                    // Best-effort state persistence.
                }
            }
            throw cancelled
        } catch (error: Throwable) {
            tmpFiles.forEach { if (it.exists()) it.delete() }
            ReplayExportStore.cleanTempArtifacts(workDir)
            return failWithManifest(
                initialManifest,
                ReplayExportErrorReason.IO_FAILURE,
                error.message ?: "Export failed",
            )
        }
    }

    private suspend fun exportPng(
        manifest: ReplayExportManifest,
        plan: ReplayRenderPlan,
        renderer: AndroidReplayFrameRenderer,
        workDir: File,
        tmpFiles: MutableList<File>,
    ): Result = withContext(Dispatchers.Default) {
        val scene = plan.scenes.firstOrNull()
            ?: return@withContext failWithManifest(
                manifest,
                ReplayExportErrorReason.MISSING_ASSETS,
                "No scene selected for PNG export",
            )
        val width = plan.aspect.width
        val height = plan.aspect.height
        val tmpOut = File(workDir, "output.png.tmp").also { tmpFiles += it }
        val finalOut = File(workDir, "output.png")

        try {
            val bitmap = renderer.renderSceneToBitmap(plan, scene, width, height)
            try {
                FileOutputStream(tmpOut).use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        "PNG compression failed"
                    }
                }
            } finally {
                bitmap.recycle()
            }

            if (finalOut.exists()) finalOut.delete()
            check(tmpOut.renameTo(finalOut)) { "Could not finalize PNG output" }

            val ready = manifest.copy(
                plan = plan,
                exportedWithAudio = false,
                outputFilePath = finalOut.absolutePath,
                status = ReplayExportManifest.STATUS_READY,
                progress = 100,
                errorReason = null,
                errorMessage = null,
                usedFallback720p = false,
                outputWidth = width,
                outputHeight = height,
            )
            ReplayExportStore.saveManifest(applicationContext, ready)
            setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_READY, 100))
            Result.success(
                Data.Builder()
                    .putString(KEY_REQUEST_ID, manifest.requestId)
                    .putString(KEY_STATUS, ReplayExportManifest.STATUS_READY)
                    .putString(KEY_OUTPUT_PATH, finalOut.absolutePath)
                    .build(),
            )
        } finally {
            ReplayExportStore.cleanTempArtifacts(workDir)
        }
    }

    private suspend fun exportMp4(
        manifest: ReplayExportManifest,
        plan: ReplayRenderPlan,
        renderer: AndroidReplayFrameRenderer,
        workDir: File,
        tmpFiles: MutableList<File>,
    ): Result {
        val scenesDir = File(workDir, "scenes").apply { mkdirs() }
        val scenePngFiles = mutableListOf<Pair<ReplayRenderScene, File>>()

        try {
            withContext(Dispatchers.Default) {
                val baseW = plan.aspect.width
                val baseH = plan.aspect.height
                plan.scenes.forEachIndexed { idx, scene ->
                    coroutineContext.ensureActive()
                    val target = File(scenesDir, "scene_$idx.png")
                    val bitmap = renderer.renderSceneToBitmap(plan, scene, baseW, baseH)
                    try {
                        FileOutputStream(target).use { out ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                                "Scene PNG compression failed"
                            }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    check(target.isFile && target.length() > 0L) {
                        "Rendered scene PNG is empty for index $idx"
                    }
                    scenePngFiles += scene to target
                }
            }

            val wantsSceneAudio = manifest.includeSceneAudio
            val soundtrackWav = if (wantsSceneAudio) {
                setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PREPARING, 10))
                updateForegroundSafe(progress = 10, indeterminate = false)
                ReplayExportAudioMixer.buildSoundtrackWav(
                    context = applicationContext,
                    plan = plan.copy(scenes = plan.scenes.flatMap { it.soundtrackSpans() }),
                    workDir = workDir,
                    onProgress = { pct ->
                        val scaled = 10 + ((pct.coerceIn(0, 100) * 14) / 100)
                        setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PREPARING, scaled))
                        updateNotificationSafe(progress = scaled, indeterminate = false)
                    },
                )
            } else {
                null
            }
            if (wantsSceneAudio && soundtrackWav == null) {
                return failWithManifest(manifest, ReplayExportErrorReason.AUDIO_UNAVAILABLE,
                    "No requested scene clip could be decoded")
            }

            val baseProgress = if (wantsSceneAudio) 24 else 12
            val progressSpan = 98 - baseProgress
            val processingManifest = manifest.copy(
                plan = plan,
                status = ReplayExportManifest.STATUS_PROCESSING,
                progress = baseProgress,
            )
            ReplayExportStore.saveManifest(applicationContext, processingManifest)
            setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PROCESSING, baseProgress))
            updateForegroundSafe(progress = baseProgress, indeterminate = false)

            val tmpOut = File(workDir, "output.mp4.tmp").also { tmpFiles += it }
            val finalOut = File(workDir, "output.mp4")

            val ambientPath = if (soundtrackWav == null) {
                manifest.ambientAssetPath?.takeIf {
                    manifest.attachVerifiedAmbientAudio && it.isNotBlank()
                }
            } else {
                null
            }
            val hasRequestedAudio = soundtrackWav != null || ambientPath != null

            fun reportTransformerProgress(pct: Int) {
                val scaled = baseProgress + ((pct.coerceIn(0, 100) * progressSpan) / 100)
                setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PROCESSING, scaled))
                updateNotificationSafe(progress = scaled, indeterminate = false)
            }

            val primaryWidth = plan.aspect.width
            val primaryHeight = plan.aspect.height
            var usedFallback = false
            var finalWidth = primaryWidth
            var finalHeight = primaryHeight

            var succeeded = runTransformer(
                scenes = scenePngFiles,
                width = primaryWidth,
                height = primaryHeight,
                soundtrackWav = soundtrackWav,
                ambientAssetPath = ambientPath,
                totalDurationMs = plan.totalDurationMs,
                plan = plan,
                renderer = renderer,
                outputFile = tmpOut,
                onProgress = ::reportTransformerProgress,
            )

            if (!succeeded) {
                // Single 720p fallback retry for devices with 1080p codec limits.
                if (tmpOut.exists()) tmpOut.delete()
                usedFallback = true
                finalWidth = plan.aspect.fallbackWidth
                finalHeight = plan.aspect.fallbackHeight
                succeeded = runTransformer(
                    scenes = scenePngFiles,
                    width = finalWidth,
                    height = finalHeight,
                    soundtrackWav = soundtrackWav,
                    ambientAssetPath = ambientPath,
                    totalDurationMs = plan.totalDurationMs,
                    plan = plan,
                    renderer = renderer,
                    outputFile = tmpOut,
                    onProgress = ::reportTransformerProgress,
                )
            }

            if (!succeeded || !tmpOut.isFile || tmpOut.length() <= 0L) {
                if (tmpOut.exists()) tmpOut.delete()
                return failWithManifest(
                    manifest,
                    ReplayExportErrorReason.CODEC_UNSUPPORTED,
                    "Video encoder failed at both 1080p and 720p",
                )
            }

            if (hasRequestedAudio && !hasAudioSamples(tmpOut)) {
                tmpOut.delete()
                return failWithManifest(manifest, ReplayExportErrorReason.AUDIO_UNAVAILABLE,
                    "The encoded video has no audio samples")
            }

            if (finalOut.exists()) finalOut.delete()
            check(tmpOut.renameTo(finalOut)) { "Could not finalize MP4 output" }

            val ready = manifest.copy(
                plan = plan,
                exportedWithAudio = hasRequestedAudio,
                outputFilePath = finalOut.absolutePath,
                status = ReplayExportManifest.STATUS_READY,
                progress = 100,
                errorReason = null,
                errorMessage = null,
                usedFallback720p = usedFallback,
                outputWidth = finalWidth,
                outputHeight = finalHeight,
            )
            ReplayExportStore.saveManifest(applicationContext, ready)
            setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_READY, 100))
            return Result.success(
                Data.Builder()
                    .putString(KEY_REQUEST_ID, manifest.requestId)
                    .putString(KEY_STATUS, ReplayExportManifest.STATUS_READY)
                    .putString(KEY_OUTPUT_PATH, finalOut.absolutePath)
                    .putBoolean(KEY_USED_FALLBACK_720P, usedFallback)
                    .build(),
            )
        } finally {
            ReplayExportStore.cleanTempArtifacts(workDir)
        }
    }

    private fun hasAudioSamples(file: File): Boolean {
        val extractor = android.media.MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(android.media.MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: return false
            extractor.selectTrack(track)
            extractor.sampleTime >= 0L
        } catch (_: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    private suspend fun runTransformer(
        scenes: List<Pair<ReplayRenderScene, File>>,
        width: Int,
        height: Int,
        soundtrackWav: File?,
        ambientAssetPath: String?,
        totalDurationMs: Long,
        plan: ReplayRenderPlan,
        renderer: AndroidReplayFrameRenderer,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ): Boolean {
        val videoItems = scenes.map { (scene, pngFile) ->
            val durationMs = scene.durationMs.coerceAtLeast(1_000L)
            val kind = ReplaySceneKind.fromStableId(scene.kindName) ?: ReplaySceneKind.INTRO
            val effectsList: List<Effect> = buildList {
                add(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                val ranked = scene.hasCountdown
                if (!plan.reduceMotion || ranked) {
                    val counter = if (!plan.reduceMotion && kind == ReplaySceneKind.TIME && !plan.hideTotals) {
                        ReplayTimeCounter.parse(scene.headline)
                    } else null
                    val overlay = object : CanvasOverlay(true) {
                        private val curtain = ReplayCurtain()
                        private val cover by lazy {
                            if (!ranked) null else scene.stagedArtworkPath?.let { path ->
                                android.graphics.BitmapFactory.decodeFile(path)
                            }
                        }

                        override fun onDraw(canvas: android.graphics.Canvas, presentationTimeUs: Long) {
                            val ms = presentationTimeUs / 1_000f
                            canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                            if (counter != null) {
                                renderer.drawDataFrame(plan, scene.copy(headline = counter.at(presentationTimeUs)), canvas)
                            } else if (ms < 2_100f && (scene.bars.isNotEmpty() || scene.dayGridCells.isNotEmpty())) {
                                val animated = scene.copy(
                                    bars = scene.bars.mapIndexed { i, bar ->
                                        bar.copy(fraction = bar.fraction * ReplayTimeline.ease(ms, 230L + i * 42L, 760L))
                                    },
                                    dayGridCells = scene.dayGridCells.mapIndexed { i, cell ->
                                        val delay = i * 900L / scene.dayGridCells.size.coerceAtLeast(1)
                                        cell.copy(intensity = cell.intensity * ReplayTimeline.ease(ms, delay, 600L))
                                    },
                                )
                                renderer.drawDataFrame(plan, animated, canvas)
                            } else if (ranked && ms >= ReplayTimeline.LIST_MS) {
                                renderer.drawCountdown(plan, scene, canvas, ms, cover)
                            }
                            if (!plan.reduceMotion) {
                                curtain.draw(canvas, canvas.width.toFloat(), canvas.height.toFloat(), kind, ms,
                                    durationMs, plan.palette.backgroundArgb, plan.palette.accentArgb)
                            }
                        }
                    }
                    add(OverlayEffect(listOf(overlay)))
                }
                if (!plan.reduceMotion) {
                    add(
                        MatrixTransformation { presentationTimeUs ->
                            val scale = replayZoom(kind, presentationTimeUs / 1_000f, durationMs)
                            Matrix().apply { setScale(scale, scale) }
                        },
                    )
                }
            }
            EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(pngFile))
                    .setMimeType(MimeTypes.IMAGE_PNG)
                    .setImageDurationMs(durationMs)
                    .build(),
            )
                .setFrameRate(ReplayExportTimeline.FPS)
                .setEffects(Effects(emptyList(), effectsList))
                .build()
        }

        @Suppress("DEPRECATION")
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(videoItems).build())
        val safeTotalMs = totalDurationMs.coerceAtLeast(1_000L)
        if (soundtrackWav != null && soundtrackWav.isFile && soundtrackWav.length() > 44L) {
            val audioItem = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(soundtrackWav))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(safeTotalMs)
                            .build(),
                    )
                    .build(),
            )
                .setRemoveVideo(true)
                .build()
            @Suppress("DEPRECATION")
            sequences += EditedMediaItemSequence.Builder(audioItem).setIsLooping(false).build()
        } else if (ambientAssetPath != null) {
            val ambientItem = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.parse("asset:///$ambientAssetPath"))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(safeTotalMs)
                            .build(),
                    )
                    .build(),
            )
                .setRemoveVideo(true)
                .build()
            @Suppress("DEPRECATION")
            sequences += EditedMediaItemSequence.Builder(ambientItem).setIsLooping(false).build()
        }

        val composition = Composition.Builder(sequences).build()
        var activeTransformer: Transformer? = null
        var terminalCallbackSeen = false
        val handler = Handler(Looper.getMainLooper())
        var progressRunnableRef: Runnable? = null

        return try {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val progressHolder = ProgressHolder()
                    var lastProgress = -1

                    val progressRunnable = object : Runnable {
                        override fun run() {
                            if (!cont.isActive) return
                            val tf = activeTransformer
                            if (tf != null) {
                                val state = tf.getProgress(progressHolder)
                                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                    val pct = progressHolder.progress
                                    if (pct != lastProgress) {
                                        lastProgress = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                            handler.postDelayed(this, PROGRESS_POLL_MS)
                        }
                    }
                    progressRunnableRef = progressRunnable

                    val transformer = Transformer.Builder(applicationContext)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(
                            DefaultEncoderFactory.Builder(applicationContext)
                                .setRequestedVideoEncoderSettings(
                                    VideoEncoderSettings.Builder()
                                        .setBitrate(ReplayExportTimeline.bitrateFor(width, height))
                                        .build(),
                                )
                                .build(),
                        )
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                terminalCallbackSeen = true
                                handler.removeCallbacks(progressRunnable)
                                onProgress(100)
                                if (cont.isActive) cont.resume(true)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                terminalCallbackSeen = true
                                handler.removeCallbacks(progressRunnable)
                                if (cont.isActive) cont.resume(false)
                            }
                        })
                        .build()

                    activeTransformer = transformer
                    if (outputFile.exists()) outputFile.delete()
                    transformer.start(composition, outputFile.absolutePath)
                    handler.post(progressRunnable)

                    cont.invokeOnCancellation {
                        handler.removeCallbacks(progressRunnable)
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable + Dispatchers.Main) {
                progressRunnableRef?.let { handler.removeCallbacks(it) }
                if (!terminalCallbackSeen) {
                    runCatching { activeTransformer?.cancel() }
                }
            }
            throw cancelled
        } finally {
            progressRunnableRef?.let { handler.removeCallbacks(it) }
        }
    }

    private suspend fun stageArtworkAssets(plan: ReplayRenderPlan, workDir: File): ReplayRenderPlan {
        val uniqueUrls = buildList {
            plan.scenes.forEach { scene ->
                scene.artworkUrl?.takeIf(String::isNotBlank)?.let(::add)
                scene.extraArtworkUrls.forEach { url ->
                    if (url.isNotBlank()) add(url)
                }
            }
        }.distinct()
        if (uniqueUrls.isEmpty()) return plan

        val artDir = File(workDir, "art").apply { mkdirs() }
        val urlToLocal = HashMap<String, String>(uniqueUrls.size)
        val loader = SingletonImageLoader.get(applicationContext)

        withContext(Dispatchers.IO) {
            uniqueUrls.forEachIndexed { idx, url ->
                coroutineContext.ensureActive()
                val bmp = withTimeoutOrNull(ARTWORK_TIMEOUT_MS) {
                    runCatching {
                        val req = ImageRequest.Builder(applicationContext)
                            .data(url)
                            .size(640)
                            .allowHardware(false)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .build()
                        (loader.execute(req) as? SuccessResult)?.image?.toBitmap()
                    }.getOrNull()
                } ?: return@forEachIndexed
                try {
                    val out = File(artDir, "art_${abs(url.hashCode())}_$idx.png")
                    FileOutputStream(out).use { stream ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 95, stream)
                    }
                    urlToLocal[url] = out.absolutePath
                } finally {
                    bmp.recycle()
                }
            }
        }

        return plan.copy(
            scenes = plan.scenes.map { scene ->
                val localMain = scene.artworkUrl?.let { urlToLocal[it] }
                val localExtras = scene.extraArtworkUrls.mapNotNull { urlToLocal[it] }
                scene.copy(
                    stagedArtworkPath = localMain ?: scene.stagedArtworkPath,
                    stagedExtraArtworkPaths = localExtras.ifEmpty { scene.stagedExtraArtworkPaths },
                )
            },
        )
    }

    private fun failWithManifest(
        manifest: ReplayExportManifest,
        reason: ReplayExportErrorReason,
        message: String,
    ): Result {
        try {
            ReplayExportStore.saveManifest(
                applicationContext,
                manifest.copy(
                    status = ReplayExportManifest.STATUS_FAILED,
                    errorReason = reason.name,
                    errorMessage = message,
                ),
            )
        } catch (_: Throwable) {
            // Still return Result.failure with structured error data.
        }
        return failureData(manifest.requestId, reason, message)
    }

    private fun failureData(
        requestId: String,
        reason: ReplayExportErrorReason,
        message: String,
    ): Result = Result.failure(
        Data.Builder()
            .putString(KEY_REQUEST_ID, requestId)
            .putString(KEY_STATUS, ReplayExportManifest.STATUS_FAILED)
            .putString(KEY_ERROR_REASON, reason.name)
            .putString(KEY_ERROR_MESSAGE, message)
            .build(),
    )

    private fun progressData(requestId: String, status: String, progress: Int): Data =
        Data.Builder()
            .putString(KEY_REQUEST_ID, requestId)
            .putString(KEY_STATUS, status)
            .putInt(KEY_PROGRESS, progress.coerceIn(0, 100))
            .build()

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.replay_v2_export_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(progress: Int?, indeterminate: Boolean): Notification {
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle(applicationContext.getString(R.string.replay_v2_export_notif_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, (progress ?: 0).coerceIn(0, 100), indeterminate)
            .addAction(
                0,
                applicationContext.getString(R.string.replay_v2_export_cancel),
                cancelIntent,
            )
            .build()
    }

    private fun buildForegroundInfo(progress: Int?, indeterminate: Boolean): ForegroundInfo {
        val notification = buildNotification(progress, indeterminate)
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
            else -> ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun updateForegroundSafe(progress: Int?, indeterminate: Boolean) {
        try {
            setForeground(buildForegroundInfo(progress, indeterminate))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            // Android 12+ may restrict starting FGS when backgrounded; still let WorkManager proceed.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && error is ForegroundServiceStartNotAllowedException) {
                return
            }
        }
    }

    private fun updateNotificationSafe(progress: Int?, indeterminate: Boolean) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        try {
            manager.notify(NOTIFICATION_ID, buildNotification(progress, indeterminate))
        } catch (_: Throwable) {
            // Notification posting may be suppressed when POST_NOTIFICATIONS is denied.
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "aurelis_replay_v2_export"
        const val KEY_REQUEST_ID = "request_id"
        const val KEY_STATUS = "status"
        const val KEY_PROGRESS = "progress"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_ERROR_REASON = "error_reason"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val KEY_USED_FALLBACK_720P = "used_fallback_720p"

        private const val CHANNEL_ID = "aurelis_replay_export"
        private const val NOTIFICATION_ID = 41_902
        private const val ARTWORK_TIMEOUT_MS = 8_000L
        private const val PROGRESS_POLL_MS = 150L

        internal fun mapStopReasonToError(stopReason: Int): ReplayExportErrorReason = when (stopReason) {
            WorkInfo.STOP_REASON_QUOTA -> ReplayExportErrorReason.JOB_QUOTA_EXCEEDED
            WorkInfo.STOP_REASON_TIMEOUT -> ReplayExportErrorReason.TIMEOUT
            else -> ReplayExportErrorReason.CANCELLED
        }
    }
}
