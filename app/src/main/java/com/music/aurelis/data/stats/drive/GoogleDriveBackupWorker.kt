// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that creates a fresh E2E-encrypted `AURLBAK1`
 * backup using the Keystore-protected passphrase and uploads it to Google Drive
 * `appDataFolder` on unmetered Wi-Fi when battery is not low.
 */
class GoogleDriveBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!GoogleDriveAuthManager.isConfigured()) return Result.failure()
        val passphrase = GoogleDriveAuthManager.readAutoSyncPassphrase(applicationContext)
            ?: return Result.failure()
        return try {
            GoogleDriveBackupRepository.syncNow(applicationContext, passphrase).fold(
                onSuccess = { Result.success() },
                onFailure = { err ->
                    when (err) {
                        is DriveUnauthorizedException -> Result.failure()
                        is IOException -> Result.retry()
                        else -> Result.failure()
                    }
                },
            )
        } finally {
            passphrase.fill('\u0000')
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "aurelis_gdrive_backup_periodic"
        private const val PERIOD_HOURS = 24L
        private const val FLEX_HOURS = 4L

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<GoogleDriveBackupWorker>(
                PERIOD_HOURS,
                TimeUnit.HOURS,
                FLEX_HOURS,
                TimeUnit.HOURS,
            ).setConstraints(constraints).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }
}
