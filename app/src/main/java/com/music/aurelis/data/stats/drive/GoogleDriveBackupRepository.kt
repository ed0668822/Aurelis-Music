// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import android.content.Context
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.stats.Backup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class DriveSyncResult(
    val fileId: String,
    val months: Int,
    val exportedAt: String,
    val sha256Hex: String,
)

data class DriveRestorePreview(
    val metadata: DriveBackupMetadata,
    val backupFile: Backup.BackupFile,
)

/**
 * Coordinates E2E encrypted backup creation, Google Drive `appDataFolder`
 * upload/download, token refresh retry, and optional periodic WorkManager sync.
 */
object GoogleDriveBackupRepository {

    private val client = GoogleDriveBackupClient()

    suspend fun syncNow(context: Context, passphrase: CharArray): Result<DriveSyncResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = Backup.exportEncryptedBytes(passphrase).getOrThrow()
                val appProps = mapOf(
                    "schemaVersion" to "1",
                    "appVersion" to BuildConfig.VERSION_NAME,
                    "exportedAt" to payload.exportedAt,
                    "months" to payload.months.toString(),
                    "sha256" to payload.sha256Hex,
                )
                val uploaded = withAuthorizedRetry(context) { token ->
                    val existingId = GoogleDriveAuthManager.lastKnownFileId(context)
                        ?: client.listBackups(token)
                            .firstOrNull { it.name == GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME }
                            ?.id
                    client.uploadBackup(
                        accessToken = token,
                        fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
                        encryptedBytes = payload.bytes,
                        appProperties = appProps,
                        existingFileId = existingId,
                    )
                }
                GoogleDriveAuthManager.recordSyncMetadata(
                    context = context,
                    exportedAt = payload.exportedAt,
                    months = payload.months,
                    fileId = uploaded.id,
                )
                DriveSyncResult(
                    fileId = uploaded.id,
                    months = payload.months,
                    exportedAt = payload.exportedAt,
                    sha256Hex = payload.sha256Hex,
                )
            }.onFailure { if (it is CancellationException) throw it }
        }

    suspend fun fetchLatestForRestore(context: Context, passphrase: CharArray): Result<DriveRestorePreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (metadata, bytes) = withAuthorizedRetry(context) { token ->
                    val backups = client.listBackups(token)
                    val latest = backups.firstOrNull()
                        ?: throw IOException("No encrypted backup found in Google Drive")
                    latest to client.downloadBackup(token, latest.id)
                }
                val parsed = Backup.previewEncryptedBytes(bytes, passphrase).getOrThrow()
                DriveRestorePreview(metadata = metadata, backupFile = parsed)
            }.onFailure { if (it is CancellationException) throw it }
        }

    fun enableAutoSync(context: Context, passphrase: CharArray): Result<Unit> = runCatching {
        require(GoogleDriveAuthManager.saveAutoSyncPassphrase(context, passphrase)) {
            "Could not store encrypted passphrase in Android Keystore"
        }
        GoogleDriveBackupWorker.schedulePeriodic(context)
    }

    fun disableAutoSync(context: Context) {
        GoogleDriveAuthManager.clearAutoSyncPassphrase(context)
        GoogleDriveBackupWorker.cancel(context)
    }

    private suspend fun <T> withAuthorizedRetry(context: Context, block: (String) -> T): T {
        val token = GoogleDriveAuthManager.getValidAccessToken(context, forceRefresh = false)
            ?: throw DriveUnauthorizedException()
        return try {
            block(token)
        } catch (_: DriveUnauthorizedException) {
            val refreshed = GoogleDriveAuthManager.getValidAccessToken(context, forceRefresh = true)
                ?: throw DriveUnauthorizedException()
            block(refreshed)
        }
    }
}
