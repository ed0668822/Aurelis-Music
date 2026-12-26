// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Pure state-mapping helper shared by [ReplayExportEngine] and deterministic JVM unit tests.
 */
internal fun mapWorkInfoToExportState(
    requestId: String,
    workStateName: String?,
    progressValue: Int?,
    outputStatus: String?,
    outputErrorReason: String?,
    outputErrorMessage: String?,
    manifest: ReplayExportManifest?,
): ReplayExportState {
    if (manifest == null && workStateName == null) {
        return ReplayExportState.Idle
    }
    return when (workStateName) {
        "ENQUEUED", "BLOCKED" -> ReplayExportState.Queued(requestId)
        "RUNNING" -> {
            val status = outputStatus ?: manifest?.status
            if (status == ReplayExportManifest.STATUS_PREPARING) {
                ReplayExportState.Preparing(requestId)
            } else {
                ReplayExportState.Processing(requestId, progressValue ?: manifest?.progress)
            }
        }
        "SUCCEEDED" -> {
            val path = manifest?.outputFilePath
            if (path.isNullOrBlank()) {
                ReplayExportState.Failed(
                    requestId = requestId,
                    reason = ReplayExportErrorReason.MISSING_ASSETS,
                    message = "Missing output artifact",
                )
            } else {
                val hasAudio = manifest.exportedWithAudio ||
                    (manifest.attachVerifiedAmbientAudio && !manifest.ambientAssetPath.isNullOrBlank())
                ReplayExportState.Ready(
                    requestId = requestId,
                    outputFilePath = path,
                    contentUri = null,
                    format = manifest.plan.format,
                    aspect = manifest.plan.aspect,
                    width = manifest.outputWidth,
                    height = manifest.outputHeight,
                    usedFallback720p = manifest.usedFallback720p,
                    durationMs = manifest.plan.totalDurationMs,
                    silentAudio = !hasAudio,
                )
            }
        }
        "CANCELLED" -> {
            val reason = parseErrorReason(outputErrorReason ?: manifest?.errorReason)
            if (reason == ReplayExportErrorReason.JOB_QUOTA_EXCEEDED ||
                reason == ReplayExportErrorReason.TIMEOUT
            ) {
                ReplayExportState.Failed(
                    requestId = requestId,
                    reason = reason,
                    message = outputErrorMessage ?: manifest?.errorMessage ?: reason.name,
                )
            } else {
                ReplayExportState.Cancelled(requestId)
            }
        }
        "FAILED" -> ReplayExportState.Failed(
            requestId = requestId,
            reason = parseErrorReason(outputErrorReason ?: manifest?.errorReason)
                ?: ReplayExportErrorReason.IO_FAILURE,
            message = outputErrorMessage ?: manifest?.errorMessage ?: "Export failed",
        )
        else -> when (manifest?.status) {
            ReplayExportManifest.STATUS_READY -> manifest.outputFilePath?.let { path ->
                val hasAudio = manifest.exportedWithAudio ||
                    (manifest.attachVerifiedAmbientAudio && !manifest.ambientAssetPath.isNullOrBlank())
                ReplayExportState.Ready(
                    requestId = requestId,
                    outputFilePath = path,
                    contentUri = null,
                    format = manifest.plan.format,
                    aspect = manifest.plan.aspect,
                    width = manifest.outputWidth,
                    height = manifest.outputHeight,
                    usedFallback720p = manifest.usedFallback720p,
                    durationMs = manifest.plan.totalDurationMs,
                    silentAudio = !hasAudio,
                )
            } ?: ReplayExportState.Idle
            ReplayExportManifest.STATUS_FAILED -> ReplayExportState.Failed(
                requestId = requestId,
                reason = parseErrorReason(manifest.errorReason) ?: ReplayExportErrorReason.IO_FAILURE,
                message = manifest.errorMessage ?: "Export failed",
            )
            ReplayExportManifest.STATUS_CANCELLED -> ReplayExportState.Cancelled(requestId)
            else -> ReplayExportState.Idle
        }
    }
}

private fun parseErrorReason(raw: String?): ReplayExportErrorReason? {
    if (raw.isNullOrBlank()) return null
    return ReplayExportErrorReason.entries.firstOrNull { it.name == raw }
}

/** Public facade coordinating WorkManager export execution and durable private manifests. */
class ReplayExportEngine(context: Context) {
    private val appContext = context.applicationContext
    private val workManager = WorkManager.getInstance(appContext)

    fun enqueue(request: ReplayExportRequest): String {
        val manifest = ReplayExportManifest(
            requestId = request.requestId,
            plan = request.plan,
            attachVerifiedAmbientAudio = request.attachVerifiedAmbientAudio,
            ambientAssetPath = request.ambientAssetPath,
            includeSceneAudio = request.includeSceneAudio,
            status = ReplayExportManifest.STATUS_QUEUED,
            createdAtMs = System.currentTimeMillis(),
        )
        ReplayExportStore.saveManifest(appContext, manifest)
        enqueueUnique(request.requestId)
        return request.requestId
    }

    fun observe(requestId: String): Flow<ReplayExportState> =
        workManager.getWorkInfosForUniqueWorkFlow(ReplayExportWorker.UNIQUE_WORK_NAME)
            .map { infos ->
                val matching = infos.firstOrNull { info ->
                    info.tags.contains(requestTag(requestId))
                }
                val manifest = ReplayExportStore.readManifest(appContext, requestId)
                val progress = matching?.progress?.getInt(ReplayExportWorker.KEY_PROGRESS, -1)
                    ?.takeIf { it >= 0 }
                val progressStatus = matching?.progress?.getString(ReplayExportWorker.KEY_STATUS)
                val errorReason = matching?.outputData?.getString(ReplayExportWorker.KEY_ERROR_REASON)
                val errorMessage = matching?.outputData?.getString(ReplayExportWorker.KEY_ERROR_MESSAGE)
                mapWorkInfoToExportState(
                    requestId = requestId,
                    workStateName = matching?.state?.name,
                    progressValue = progress,
                    outputStatus = progressStatus ?: matching?.outputData?.getString(ReplayExportWorker.KEY_STATUS),
                    outputErrorReason = errorReason,
                    outputErrorMessage = errorMessage,
                    manifest = manifest,
                )
            }

    fun cancel(requestId: String) {
        workManager.cancelUniqueWork(ReplayExportWorker.UNIQUE_WORK_NAME)
        ReplayExportStore.deleteWorkArtifacts(appContext, requestId)
    }

    fun retry(requestId: String): Boolean {
        val manifest = ReplayExportStore.readManifest(appContext, requestId) ?: return false
        ReplayExportStore.saveManifest(
            appContext,
            manifest.copy(
                status = ReplayExportManifest.STATUS_QUEUED,
                progress = 0,
                errorReason = null,
                errorMessage = null,
                outputFilePath = null,
            ),
        )
        enqueueUnique(requestId)
        return true
    }

    suspend fun publishToGallery(ready: ReplayExportState.Ready): Uri? =
        ReplayExportStore.publishToGallery(appContext, ready)

    suspend fun createShareIntent(ready: ReplayExportState.Ready): Intent? =
        ReplayExportStore.createShareIntent(appContext, ready)

    private fun enqueueUnique(requestId: String) {
        val work = OneTimeWorkRequestBuilder<ReplayExportWorker>()
            .setInputData(
                Data.Builder()
                    .putString(ReplayExportWorker.KEY_REQUEST_ID, requestId)
                    .build(),
            )
            .addTag(requestTag(requestId))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        workManager.enqueueUniqueWork(
            ReplayExportWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            work,
        )
    }

    private fun requestTag(requestId: String): String = "replay_v2_req:$requestId"

    companion object {
        @Suppress("unused")
        internal fun isTerminal(state: WorkInfo.State): Boolean = state.isFinished
    }
}
