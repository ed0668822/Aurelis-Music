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
 * Aurelis Recovery container using the Keystore-protected passphrase and updates
 * the single container in Google Drive `appDataFolder` when battery is not low.
 */
class GoogleDriveBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!GoogleDriveAuthManager.isConfigured()) return Result.failure()
        // Hydrate state from Keystore-backed prefs on cold background wakeups before reading cadence.
        GoogleDriveAuthManager.initialize(applicationContext)
        val state = GoogleDriveAuthManager.state.value
        if (!state.connected || state.syncCadence == DriveSyncCadence.OFF) return Result.success()
        val passphrase = GoogleDriveAuthManager.readAutoSyncPassphrase(applicationContext)
            ?: return Result.failure()
        return try {
            val scope = GoogleDriveAuthManager.readBackupScope(applicationContext)
            if (!scope.hasAnySelection()) return Result.success()
            GoogleDriveBackupRepository.syncNow(applicationContext, passphrase, scope).fold(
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

        fun schedulePeriodic(
            context: Context,
            cadence: DriveSyncCadence = GoogleDriveAuthManager.state.value.syncCadence
                .takeUnless { it == DriveSyncCadence.OFF } ?: DriveSyncCadence.DAILY,
            allowMeteredNetwork: Boolean = GoogleDriveAuthManager.state.value.syncOverMobileData,
        ) {
            if (cadence == DriveSyncCadence.OFF) {
                cancel(context)
                return
            }
            val (periodHours, flexHours) = when (cadence) {
                DriveSyncCadence.DAILY -> 24L to 4L
                DriveSyncCadence.WEEKLY -> 168L to 12L
                DriveSyncCadence.MONTHLY -> 720L to 24L
                DriveSyncCadence.OFF -> return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(
                    if (allowMeteredNetwork) NetworkType.CONNECTED else NetworkType.UNMETERED,
                )
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<GoogleDriveBackupWorker>(
                periodHours,
                TimeUnit.HOURS,
                flexHours,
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
