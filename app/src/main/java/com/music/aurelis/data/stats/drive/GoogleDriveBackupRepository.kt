// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import android.content.Context
import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class DriveSyncResult(
    val fileId: String,
    val months: Int,
    val exportedAt: String,
    val sha256Hex: String,
    val sizeBytes: Long = 0L,
)

data class DriveRestorePreview(
    val metadata: DriveBackupMetadata,
    val backupFile: Backup.BackupFile,
)

/**
 * Coordinates E2E encrypted "Aurelis Recovery" container creation, single-file
 * Google Drive `appDataFolder` auto-detection & in-place updates, Drive storage
 * quota inspection, zero-metadata uploads, token refresh retry, and periodic
 * WorkManager sync.
 */
object GoogleDriveBackupRepository {

    private val client = GoogleDriveBackupClient()

    /**
     * Fetches the authenticated user's Google Drive storage quota and account
     * identity via `/about`, updating [GoogleDriveAuthManager.state].
     */
    suspend fun refreshStorageQuota(context: Context): Result<DriveStorageQuota> =
        withContext(Dispatchers.IO) {
            runCatching {
                val quota = withAuthorizedRetry(context) { token ->
                    client.fetchStorageQuota(token)
                }
                GoogleDriveAuthManager.recordDriveStorageQuota(context, quota)
                quota
            }.onFailure { if (it is CancellationException) throw it }
        }

    /**
     * Checks Google Drive `appDataFolder` for an existing Aurelis Recovery
     * container without decrypting it, updating [GoogleDriveAuthManager.state]
     * and refreshing Drive storage quota best-effort.
     */
    suspend fun probeRemoteContainer(context: Context): Result<DriveBackupMetadata?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val found = withAuthorizedRetry(context) { token ->
                    val container = client.findRecoveryContainer(client.listBackups(token))
                    runCatching {
                        val quota = client.fetchStorageQuota(token)
                        GoogleDriveAuthManager.recordDriveStorageQuota(context, quota)
                    }
                    container
                }
                GoogleDriveAuthManager.recordRemoteContainer(context, found)
                found
            }.onFailure { if (it is CancellationException) throw it }
        }

    suspend fun syncNow(
        context: Context,
        passphrase: CharArray,
        scope: BackupScope = GoogleDriveAuthManager.readBackupScope(context),
    ): Result<DriveSyncResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = Backup.exportEncryptedBytes(passphrase, scope).getOrThrow()
                // Zero-metadata appProperties: never leak listening months, timestamps,
                // device models, or user preferences outside the AES-256-GCM ciphertext.
                val opaqueProps = mapOf(
                    "container" to "aurelis_recovery",
                    "format" to "AURLBAK1",
                )
                val uploaded = withAuthorizedRetry(context) { token ->
                    val existingId = GoogleDriveAuthManager.lastKnownFileId(context)
                        ?: client.findRecoveryContainer(client.listBackups(token))?.id
                    val result = client.uploadBackup(
                        accessToken = token,
                        fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
                        encryptedBytes = payload.bytes,
                        appProperties = opaqueProps,
                        existingFileId = existingId,
                    )
                    runCatching {
                        val quota = client.fetchStorageQuota(token)
                        GoogleDriveAuthManager.recordDriveStorageQuota(context, quota)
                    }
                    result
                }
                GoogleDriveAuthManager.recordSyncMetadata(
                    context = context,
                    exportedAt = payload.exportedAt,
                    months = payload.months,
                    fileId = uploaded.id,
                    sizeBytes = payload.bytes.size.toLong(),
                )
                DriveSyncResult(
                    fileId = uploaded.id,
                    months = payload.months,
                    exportedAt = payload.exportedAt,
                    sha256Hex = payload.sha256Hex,
                    sizeBytes = payload.bytes.size.toLong(),
                )
            }.onFailure { if (it is CancellationException) throw it }
        }

    suspend fun fetchLatestForRestore(context: Context, passphrase: CharArray): Result<DriveRestorePreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (metadata, bytes) = withAuthorizedRetry(context) { token ->
                    val latest = client.findRecoveryContainer(client.listBackups(token))
                        ?: throw IOException("No encrypted Aurelis Recovery backup found in Google Drive")
                    latest to client.downloadBackup(token, latest.id)
                }
                GoogleDriveAuthManager.recordRemoteContainer(context, metadata)
                val parsed = Backup.previewEncryptedBytes(bytes, passphrase).getOrThrow()
                DriveRestorePreview(metadata = metadata, backupFile = parsed)
            }.onFailure { if (it is CancellationException) throw it }
        }

    /**
     * Deletes the encrypted Aurelis Recovery container from Google Drive while
     * leaving all local device data intact.
     */
    suspend fun deleteRemoteBackup(context: Context): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                withAuthorizedRetry(context) { token ->
                    val backups = client.listBackups(token)
                    val targetIds = buildSet {
                        GoogleDriveAuthManager.lastKnownFileId(context)?.let(::add)
                        backups.filter {
                            it.name == GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME ||
                                it.name == GoogleDriveBackupClient.LEGACY_BACKUP_FILENAME
                        }.forEach { add(it.id) }
                    }
                    targetIds.forEach { fileId -> client.deleteBackup(token, fileId) }
                    runCatching {
                        val quota = client.fetchStorageQuota(token)
                        GoogleDriveAuthManager.recordDriveStorageQuota(context, quota)
                    }
                }
                GoogleDriveAuthManager.clearSyncMetadata(context)
            }.onFailure { if (it is CancellationException) throw it }
        }

    fun enableAutoSync(
        context: Context,
        passphrase: CharArray,
        cadence: DriveSyncCadence = GoogleDriveAuthManager.state.value.syncCadence
            .takeUnless { it == DriveSyncCadence.OFF } ?: DriveSyncCadence.DAILY,
    ): Result<Unit> = runCatching {
        require(GoogleDriveAuthManager.saveAutoSyncPassphrase(context, passphrase)) {
            "Could not store encrypted passphrase in Android Keystore"
        }
        GoogleDriveAuthManager.setSyncCadence(context, cadence)
        GoogleDriveBackupWorker.schedulePeriodic(
            context = context,
            cadence = cadence,
            allowMeteredNetwork = GoogleDriveAuthManager.state.value.syncOverMobileData,
        )
    }

    fun updateSchedule(context: Context, cadence: DriveSyncCadence, allowMeteredNetwork: Boolean) {
        GoogleDriveAuthManager.setSyncCadence(context, cadence)
        GoogleDriveAuthManager.setSyncOverMobileData(context, allowMeteredNetwork)
        val state = GoogleDriveAuthManager.state.value
        if (cadence == DriveSyncCadence.OFF || !state.hasPassphrase || !state.connected) {
            GoogleDriveBackupWorker.cancel(context)
        } else {
            GoogleDriveBackupWorker.schedulePeriodic(context, cadence, allowMeteredNetwork)
        }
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
