// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.unified.Aui2DownloadStage
import com.music.aurelis.intelligence.unified.Aui2RemoteModelDownloader

/**
 * On-demand WorkManager worker that downloads verified AUI 2.0 AI models from the
 * Vercel delivery endpoint only when the user enables AI in the settings panel.
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!AppSettings.intelligenceEnabled.value) {
            return Result.success()
        }
        val progress = Aui2RemoteModelDownloader.downloadMissing(applicationContext)
        return when (progress.stage) {
            Aui2DownloadStage.READY -> {
                runCatching { ApprovedRankingStore.refresh(applicationContext) }
                Result.success()
            }
            Aui2DownloadStage.UNCONFIGURED -> {
                Log.i(TAG, "Remote AI model base URL not configured; staying in lightweight mode")
                Result.success()
            }
            else -> {
                Log.w(TAG, "AUI 2.0 model download failed (${progress.error}); will retry")
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        private const val TAG = "ModelDownloadWorker"
        private const val UNIQUE_WORK_NAME = "aurelis_aui2_model_download"

        /**
         * Downloads use an unmetered connection by default. A metered run is only
         * queued after the user confirms the in-app cellular-data prompt.
         */
        fun enqueue(context: Context, allowMetered: Boolean = false) {
            if (!AppSettings.intelligenceEnabled.value) return
            if (Aui2RemoteModelDownloader.resolvedBaseUrl() == null) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED,
                )
                .setRequiresStorageNotLow(true)
                .build()
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (allowMetered) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
