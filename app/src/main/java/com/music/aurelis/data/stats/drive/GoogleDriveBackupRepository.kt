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
    val webViewLink: String? = null,
    val storageLocation: DriveBackupStorageLocation = DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER,
)

data class DriveRestorePreview(
    val metadata: DriveBackupMetadata,
    val backupFile: Backup.BackupFile,
)

/**
 * Coordinates E2E encrypted "Aurelis Recovery" container creation, visible
 * `Mi unidad / Aurelis Backups` (`drive.file`) uploads with automatic fallback
 * to legacy `appDataFolder`, live SHA-256 verification, Drive storage quota
 * inspection, zero-metadata uploads, token refresh retry, and periodic WorkManager sync.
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
     * Checks Google Drive (visible `Aurelis Backups` folder first, then legacy
     * `appDataFolder`) for an existing Aurelis Recovery container without decrypting it,
     * updating [GoogleDriveAuthManager.state] and refreshing Drive storage quota best-effort.
     */
    suspend fun probeRemoteContainer(context: Context): Result<DriveBackupMetadata?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val found = withAuthorizedRetry(context) { token ->
                    val container = findLatestContainerAcrossSpaces(context, token)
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

    /**
     * Verifies live existence, size, `webViewLink`, and `sha256Checksum` of the
     * active remote Aurelis Recovery container in Google Drive.
     */
    suspend fun verifyRemoteBackup(context: Context): Result<DriveBackupMetadata?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val verified = withAuthorizedRetry(context) { token ->
                    val knownId = GoogleDriveAuthManager.lastKnownFileId(context)
                    val direct = knownId?.let { id ->
                        try {
                            client.verifyRemoteBackup(
                                accessToken = token,
                                fileId = id,
                                defaultLocation = GoogleDriveAuthManager.state.value.remoteStorageLocation,
                            )
                        } catch (error: DriveUnauthorizedException) {
                            throw error
                        } catch (error: IOException) {
                            // A cached ID may no longer be accessible. Recover via discovery, but
                            // keep the verification error if discovery cannot find a backup.
                            findLatestContainerAcrossSpaces(context, token) ?: throw error
                        }
                    }
                    direct ?: findLatestContainerAcrossSpaces(context, token)
                }
                GoogleDriveAuthManager.recordRemoteContainer(context, verified)
                verified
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
                val preferVisible = GoogleDriveAuthManager.preferVisibleDriveFolder(context)
                val uploaded = withAuthorizedRetry(context) { token ->
                    val result = if (preferVisible) {
                        try {
                            uploadToVisibleFolder(context, token, payload.bytes, opaqueProps)
                        } catch (_: DriveInsufficientScopeException) {
                            // Seamless fallback for tokens granted before drive.file scope was added.
                            uploadToHiddenAppData(context, token, payload.bytes, opaqueProps)
                        }
                    } else {
                        uploadToHiddenAppData(context, token, payload.bytes, opaqueProps)
                    }
                    runCatching {
                        val quota = client.fetchStorageQuota(token)
                        GoogleDriveAuthManager.recordDriveStorageQuota(context, quota)
                    }
                    result
                }
                val resolvedSha256 = uploaded.sha256Checksum ?: payload.sha256Hex
                GoogleDriveAuthManager.recordSyncMetadata(
                    context = context,
                    exportedAt = payload.exportedAt,
                    months = payload.months,
                    fileId = uploaded.id,
                    sizeBytes = payload.bytes.size.toLong(),
                    webViewLink = uploaded.webViewLink,
                    sha256Hex = resolvedSha256,
                    storageLocation = uploaded.storageLocation,
                )
                DriveSyncResult(
                    fileId = uploaded.id,
                    months = payload.months,
                    exportedAt = payload.exportedAt,
                    sha256Hex = resolvedSha256,
                    sizeBytes = payload.bytes.size.toLong(),
                    webViewLink = uploaded.webViewLink,
                    storageLocation = uploaded.storageLocation,
                )
            }.onFailure { if (it is CancellationException) throw it }
        }

    suspend fun fetchLatestForRestore(context: Context, passphrase: CharArray): Result<DriveRestorePreview> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (metadata, bytes) = withAuthorizedRetry(context) { token ->
                    val latest = findLatestContainerAcrossSpaces(context, token)
                        ?: throw IOException("No encrypted Aurelis Recovery backup found in Google Drive")
                    latest to client.downloadBackup(token, latest.id)
                }
                GoogleDriveAuthManager.recordRemoteContainer(context, metadata)
                val parsed = Backup.previewEncryptedBytes(bytes, passphrase).getOrThrow()
                DriveRestorePreview(metadata = metadata, backupFile = parsed)
            }.onFailure { if (it is CancellationException) throw it }
        }

    /**
     * Deletes the encrypted Aurelis Recovery container(s) from Google Drive (both
     * visible `Aurelis Backups` folder and legacy `appDataFolder`) while leaving
     * all local device data intact.
     */
    suspend fun deleteRemoteBackup(context: Context): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                withAuthorizedRetry(context) { token ->
                    val visibleBackups = runCatching {
                        val folderId = GoogleDriveAuthManager.lastKnownVisibleFolderId(context)
                        client.listVisibleBackups(token, folderId)
                    }.getOrDefault(emptyList())
                    val legacyBackups = runCatching {
                        client.listBackups(token)
                    }.getOrDefault(emptyList())
                    val targetIds = buildSet {
                        GoogleDriveAuthManager.lastKnownFileId(context)?.let(::add)
                        (visibleBackups + legacyBackups).filter {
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

    private fun findLatestContainerAcrossSpaces(context: Context, token: String): DriveBackupMetadata? {
        val visible = try {
            val cachedFolderId = GoogleDriveAuthManager.lastKnownVisibleFolderId(context)
            val inFolder = if (!cachedFolderId.isNullOrBlank()) {
                client.listVisibleBackups(token, cachedFolderId)
            } else {
                emptyList()
            }
            client.findRecoveryContainer(inFolder)
                ?: client.findRecoveryContainer(client.listVisibleBackups(token, folderId = null))
        } catch (error: DriveInsufficientScopeException) {
            // Legacy grants may only cover appDataFolder. A missing hidden backup
            // does not establish that the inaccessible visible space is empty.
            return client.findRecoveryContainer(client.listBackups(token)) ?: throw error
        }
        if (visible != null) return visible

        // Let authorization and lookup errors reach the caller. A 401 must restart
        // discovery with the refreshed token through withAuthorizedRetry.
        return client.findRecoveryContainer(client.listBackups(token))
    }

    private fun uploadToVisibleFolder(
        context: Context,
        token: String,
        encryptedBytes: ByteArray,
        opaqueProps: Map<String, String>,
    ): DriveBackupMetadata {
        val folderId = client.ensureVisibleBackupFolder(token)
        GoogleDriveAuthManager.recordVisibleFolderId(context, folderId)
        val existingVisibleId = client.findRecoveryContainer(client.listVisibleBackups(token, folderId))?.id
        return client.uploadBackup(
            accessToken = token,
            fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
            encryptedBytes = encryptedBytes,
            appProperties = opaqueProps,
            existingFileId = existingVisibleId,
            parentFolderId = folderId,
        )
    }

    private fun uploadToHiddenAppData(
        context: Context,
        token: String,
        encryptedBytes: ByteArray,
        opaqueProps: Map<String, String>,
    ): DriveBackupMetadata {
        val existingLegacyId = client.findRecoveryContainer(client.listBackups(token))?.id
            ?: GoogleDriveAuthManager.lastKnownFileId(context)
                ?.takeIf { GoogleDriveAuthManager.state.value.remoteStorageLocation == DriveBackupStorageLocation.HIDDEN_APP_DATA }
        return client.uploadBackup(
            accessToken = token,
            fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
            encryptedBytes = encryptedBytes,
            appProperties = opaqueProps,
            existingFileId = existingLegacyId,
            parentFolderId = null,
        )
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
