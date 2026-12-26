// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * WorkManager foreground worker exporting a frozen [ReplayRenderPlan] to PNG or MP4
 * using [AndroidReplayFrameRenderer] and Media3 Transformer 1.11.0.
 *
 * Never reads user music tracks, never touches PlaybackService, and uses only silent output
 * or an explicitly provided verified original Aurelis ambient asset.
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
            cleanPartialOutputs(workDir)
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
            val updatedStatus = if (currentReason == ReplayExportErrorReason.CANCELLED) {
                ReplayExportManifest.STATUS_CANCELLED
            } else {
                ReplayExportManifest.STATUS_FAILED
            }
            try {
                ReplayExportStore.saveManifest(
                    applicationContext,
                    initialManifest.copy(
                        status = updatedStatus,
                        errorReason = currentReason.name,
                        errorMessage = if (currentReason == ReplayExportErrorReason.JOB_QUOTA_EXCEEDED) {
                            "System export quota reached"
                        } else {
                            "Export cancelled"
                        },
                    ),
                )
            } catch (_: Throwable) {
                // Best-effort cancellation state write.
            }
            throw cancelled
        } catch (error: Throwable) {
            tmpFiles.forEach { if (it.exists()) it.delete() }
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

        withContext(Dispatchers.Default) {
            val baseW = plan.aspect.width
            val baseH = plan.aspect.height
            plan.scenes.forEachIndexed { idx, scene ->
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
                scenePngFiles += scene to target
            }
        }

        val processingManifest = manifest.copy(
            plan = plan,
            status = ReplayExportManifest.STATUS_PROCESSING,
            progress = 12,
        )
        ReplayExportStore.saveManifest(applicationContext, processingManifest)
        setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PROCESSING, 12))
        updateForegroundSafe(progress = 12, indeterminate = false)

        val tmpOut = File(workDir, "output.mp4.tmp").also { tmpFiles += it }
        val finalOut = File(workDir, "output.mp4")

        val ambientPath = manifest.ambientAssetPath?.takeIf {
            manifest.attachVerifiedAmbientAudio && it.isNotBlank()
        }

        val primaryWidth = plan.aspect.width
        val primaryHeight = plan.aspect.height
        val primaryOk = runTransformer(
            scenes = scenePngFiles,
            width = primaryWidth,
            height = primaryHeight,
            ambientAssetPath = ambientPath,
            totalDurationMs = plan.totalDurationMs,
            outputFile = tmpOut,
            onProgress = { pct ->
                val scaled = 12 + ((pct.coerceIn(0, 100) * 86) / 100)
                setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PROCESSING, scaled))
                updateNotificationSafe(progress = scaled, indeterminate = false)
            },
        )

        var usedFallback = false
        var finalWidth = primaryWidth
        var finalHeight = primaryHeight
        val succeeded = if (primaryOk) {
            true
        } else {
            // Explicit single 720p fallback retry for devices with 1080p codec limits.
            if (tmpOut.exists()) tmpOut.delete()
            usedFallback = true
            finalWidth = plan.aspect.fallbackWidth
            finalHeight = plan.aspect.fallbackHeight
            runTransformer(
                scenes = scenePngFiles,
                width = finalWidth,
                height = finalHeight,
                ambientAssetPath = ambientPath,
                totalDurationMs = plan.totalDurationMs,
                outputFile = tmpOut,
                onProgress = { pct ->
                    val scaled = 12 + ((pct.coerceIn(0, 100) * 86) / 100)
                    setProgressAsync(progressData(manifest.requestId, ReplayExportManifest.STATUS_PROCESSING, scaled))
                    updateNotificationSafe(progress = scaled, indeterminate = false)
                },
            )
        }

        // Clean per-scene staged PNGs promptly after encoding.
        scenesDir.deleteRecursively()

        if (!succeeded || !tmpOut.isFile || tmpOut.length() <= 0L) {
            if (tmpOut.exists()) tmpOut.delete()
            return failWithManifest(
                manifest,
                ReplayExportErrorReason.CODEC_UNSUPPORTED,
                "Video encoder failed at both 1080p and 720p",
            )
        }

        if (finalOut.exists()) finalOut.delete()
        check(tmpOut.renameTo(finalOut)) { "Could not finalize MP4 output" }

        val ready = manifest.copy(
            plan = plan,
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
    }

    private suspend fun runTransformer(
        scenes: List<Pair<ReplayRenderScene, File>>,
        width: Int,
        height: Int,
        ambientAssetPath: String?,
        totalDurationMs: Long,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.Main) {
        val videoItems = scenes.map { (scene, pngFile) ->
            val durationUs = (scene.durationMs.coerceAtLeast(1_000L)) * 1_000L
            val driftEffect = MatrixTransformation { presentationTimeUs ->
                val frac = (presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
                val scale = 1.00f + 0.03f * frac
                Matrix().apply { setScale(scale, scale) }
            }
            val effectsList: List<Effect> = listOf(
                Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT),
                driftEffect,
            )
            EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(pngFile))
                    .setMimeType(MimeTypes.IMAGE_PNG)
                    .setImageDurationMs(scene.durationMs.coerceAtLeast(1_000L))
                    .build(),
            )
                .setFrameRate(ReplayExportTimeline.FPS)
                .setEffects(Effects(emptyList(), effectsList))
                .build()
        }

        @Suppress("DEPRECATION")
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(videoItems).build())
        if (ambientAssetPath != null) {
            val ambientItem = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.parse("asset:///$ambientAssetPath"))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(totalDurationMs.coerceAtLeast(1_000L))
                            .build(),
                    )
                    .build(),
            )
                .setRemoveVideo(true)
                .build()
            @Suppress("DEPRECATION")
            val ambientSeq = EditedMediaItemSequence.Builder(ambientItem).setIsLooping(false).build()
            sequences += ambientSeq
        }

        val composition = Composition.Builder(sequences).build()
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var lastProgress = -1
            var transformerRef: Transformer? = null

            val progressRunnable = object : Runnable {
                override fun run() {
                    if (!cont.isActive) return
                    val tf = transformerRef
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
                        handler.removeCallbacks(progressRunnable)
                        onProgress(100)
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        handler.removeCallbacks(progressRunnable)
                        if (cont.isActive) cont.resume(false)
                    }
                })
                .build()

            transformerRef = transformer
            if (outputFile.exists()) outputFile.delete()
            transformer.start(composition, outputFile.absolutePath)
            handler.post(progressRunnable)

            cont.invokeOnCancellation {
                handler.removeCallbacks(progressRunnable)
                handler.post { try { transformer.cancel() } catch (_: Throwable) {} }
            }
        }
    }

    private suspend fun stageArtworkAssets(plan: ReplayRenderPlan, workDir: File): ReplayRenderPlan {
        val uniqueUrls = plan.scenes.mapNotNull { it.artworkUrl?.takeIf(String::isNotBlank) }.distinct()
        if (uniqueUrls.isEmpty()) return plan
        val artDir = File(workDir, "art").apply { mkdirs() }
        val urlToLocal = HashMap<String, String>(uniqueUrls.size)
        val loader = SingletonImageLoader.get(applicationContext)

        withContext(Dispatchers.IO) {
            uniqueUrls.forEachIndexed { idx, url ->
                val bmp = withTimeoutOrNull(ARTWORK_TIMEOUT_MS) {
                    runCatching {
                        val req = ImageRequest.Builder(applicationContext)
                            .data(url)
                            .size(640)
                            .allowHardware(false)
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
                val localPath = scene.artworkUrl?.let { urlToLocal[it] }
                if (localPath != null) scene.copy(stagedArtworkPath = localPath) else scene
            },
        )
    }

    private fun cleanPartialOutputs(workDir: File) {
        if (!workDir.isDirectory) return
        workDir.listFiles()?.forEach { child ->
            if (child.name.endsWith(".tmp") || child.name == "scenes") {
                child.deleteRecursively()
            }
        }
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
