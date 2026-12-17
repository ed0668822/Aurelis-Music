// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.music.aurelis.BuildConfig
import com.music.aurelis.R
import com.music.aurelis.auth.EncryptedPrefs
import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class DriveSyncCadence(val storageValue: String) {
    OFF("off"),
    DAILY("daily"),
    WEEKLY("weekly"),
    MONTHLY("monthly");

    companion object {
        fun fromStorage(raw: String?): DriveSyncCadence =
            entries.firstOrNull { it.storageValue == raw } ?: DAILY
    }
}

data class GoogleDriveAuthState(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val hasPassphrase: Boolean = false,
    val autoSyncEnabled: Boolean = false,
    val syncCadence: DriveSyncCadence = DriveSyncCadence.DAILY,
    val syncOverMobileData: Boolean = false,
    val biometricUnlockEnabled: Boolean = false,
    val backupScope: BackupScope = BackupScope.ALL,
    val remoteContainerDetected: Boolean = false,
    val remoteModifiedTime: String? = null,
    val remoteSizeBytes: Long = 0L,
    val remoteWebViewLink: String? = null,
    val remoteSha256: String? = null,
    val remoteStorageLocation: DriveBackupStorageLocation = DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER,
    val preferVisibleDriveFolder: Boolean = true,
    val lastSyncAt: String? = null,
    val lastSyncMonths: Int? = null,
    val accountEmail: String? = null,
    val accountDisplayName: String? = null,
    val driveQuotaLimitBytes: Long? = null,
    val driveQuotaUsageBytes: Long? = null,
    val lastLocalExportAt: String? = null,
    val lastLocalExportSizeBytes: Long = 0L,
    val lastLocalExportMonths: Int? = null,
    val reuseVaultForLocal: Boolean = true,
    val error: String? = null,
) {
    /** Overall Drive storage utilization percentage in [0, 100], or null if unavailable/unlimited. */
    val driveQuotaPercent: Int?
        get() {
            val limit = driveQuotaLimitBytes?.takeIf { it > 0L } ?: return null
            val usage = driveQuotaUsageBytes?.coerceAtLeast(0L) ?: return null
            return ((usage.toDouble() / limit.toDouble()).coerceIn(0.0, 1.0) * 100.0).roundToInt()
        }
}

/**
 * Dedicated OAuth 2.0 Authorization Code + PKCE S256 manager for Google Drive
 * encrypted backups ("Aurelis Recovery"), scoped strictly to non-restricted
 * `drive.file` (visible `Aurelis Backups` folder) + `drive.appdata` (legacy migration).
 *
 * Completely independent of YouTube Music WebView cookies. Tokens and the
 * optional vault passphrase live exclusively in Android Keystore-backed
 * [EncryptedPrefs.openStrict] (`aurelis_gdrive_oauth_secure`), excluded from
 * Android Auto Backup and device transfer, and wiped completely on disconnect.
 */
object GoogleDriveAuthManager {

    const val SECURE_PREFS_NAME = "aurelis_gdrive_oauth_secure"
    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    const val DRIVE_COMBINED_SCOPES = "$DRIVE_FILE_SCOPE $DRIVE_APPDATA_SCOPE"

    private const val AUTHORIZE_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    private const val REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"
    private const val REDIRECT_PATH = "/oauth2redirect"
    private const val PENDING_LIMIT_MS = 10 * 60 * 1000L
    private const val CUSTOM_TABS_EXTRA_SESSION = "android.support.customtabs.extra.SESSION"

    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_EXPIRES_AT = "expires_at"
    private const val KEY_PENDING_STATE = "pending_state"
    private const val KEY_PENDING_VERIFIER = "pending_verifier"
    private const val KEY_PENDING_TIME = "pending_time"
    private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
    private const val KEY_AUTO_SYNC_PASSPHRASE = "auto_sync_passphrase"
    private const val KEY_SYNC_CADENCE = "sync_cadence"
    private const val KEY_SYNC_MOBILE_DATA = "sync_mobile_data"
    private const val KEY_BIOMETRIC_UNLOCK = "biometric_unlock"
    private const val KEY_SCOPE_HISTORY = "scope_history"
    private const val KEY_SCOPE_PLAYLISTS = "scope_playlists"
    private const val KEY_SCOPE_LIKES = "scope_likes"
    private const val KEY_SCOPE_SETTINGS = "scope_settings"
    private const val KEY_SCOPE_INTELLIGENCE = "scope_intelligence"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val KEY_LAST_SYNC_MONTHS = "last_sync_months"
    private const val KEY_LAST_SYNC_FILE_ID = "last_sync_file_id"
    private const val KEY_REMOTE_MODIFIED_TIME = "remote_modified_time"
    private const val KEY_REMOTE_SIZE_BYTES = "remote_size_bytes"
    private const val KEY_REMOTE_WEB_VIEW_LINK = "remote_web_view_link"
    private const val KEY_REMOTE_SHA256 = "remote_sha256"
    private const val KEY_REMOTE_STORAGE_LOCATION = "remote_storage_location"
    private const val KEY_VISIBLE_FOLDER_ID = "visible_folder_id"
    private const val KEY_PREFER_VISIBLE_FOLDER = "prefer_visible_folder"
    private const val KEY_ACCOUNT_EMAIL = "account_email"
    private const val KEY_ACCOUNT_DISPLAY_NAME = "account_display_name"
    private const val KEY_QUOTA_LIMIT_BYTES = "quota_limit_bytes"
    private const val KEY_QUOTA_USAGE_BYTES = "quota_usage_bytes"
    private const val KEY_LAST_LOCAL_EXPORT_AT = "last_local_export_at"
    private const val KEY_LAST_LOCAL_EXPORT_SIZE = "last_local_export_size"
    private const val KEY_LAST_LOCAL_EXPORT_MONTHS = "last_local_export_months"
    private const val KEY_REUSE_VAULT_FOR_LOCAL = "reuse_vault_for_local"

    private val _state = MutableStateFlow(
        GoogleDriveAuthState(configured = isConfigured()),
    )
    val state: StateFlow<GoogleDriveAuthState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    fun isConfigured(clientId: String = BuildConfig.GOOGLE_DRIVE_CLIENT_ID): Boolean =
        clientId.isNotBlank()

    fun redirectUri(context: Context): String = "${context.packageName}:$REDIRECT_PATH"

    fun initialize(context: Context) {
        val configured = isConfigured()
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
        if (prefs == null) {
            _state.value = GoogleDriveAuthState(
                configured = configured,
                error = if (configured) context.getString(R.string.gdrive_backup_storage_error) else null,
            )
            return
        }
        publishFromPrefs(configured, prefs)
    }

    /** Launches OAuth 2.0 + PKCE in Chrome Custom Tabs (or default browser). */
    fun beginSignIn(context: Context) {
        val clientId = BuildConfig.GOOGLE_DRIVE_CLIENT_ID.trim()
        if (clientId.isBlank()) {
            _state.value = _state.value.copy(
                configured = false,
                error = context.getString(R.string.gdrive_backup_not_configured),
            )
            return
        }
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
        if (prefs == null) {
            _state.value = _state.value.copy(
                error = context.getString(R.string.gdrive_backup_storage_error),
            )
            return
        }
        val verifier = randomUrlSafe(48)
        val oauthState = randomUrlSafe(32)
        val challenge = sha256UrlSafe(verifier)
        val saved = prefs.edit()
            .putString(KEY_PENDING_VERIFIER, verifier)
            .putString(KEY_PENDING_STATE, oauthState)
            .putLong(KEY_PENDING_TIME, System.currentTimeMillis())
            .commit()
        if (!saved) {
            _state.value = _state.value.copy(
                error = context.getString(R.string.gdrive_backup_storage_error),
            )
            return
        }
        val uri = Uri.parse(AUTHORIZE_ENDPOINT).buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirectUri(context))
            .appendQueryParameter("scope", DRIVE_COMBINED_SCOPES)
            .appendQueryParameter("state", oauthState)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Requests Chrome Custom Tabs when a compatible browser is installed.
            putExtras(Bundle().apply { putBinder(CUSTOM_TABS_EXTRA_SESSION, null) })
        }
        _state.value = _state.value.copy(error = null)
        runCatching { context.startActivity(intent) }.onFailure {
            prefs.edit()
                .remove(KEY_PENDING_VERIFIER)
                .remove(KEY_PENDING_STATE)
                .remove(KEY_PENDING_TIME)
                .apply()
            _state.value = _state.value.copy(
                error = context.getString(R.string.gdrive_backup_browser_error),
            )
        }
    }

    /** Handles OAuth redirect intents from MainActivity.onCreate and onNewIntent. */
    fun handleRedirect(context: Context, intent: Intent): Boolean {
        val uri = intent.data ?: return false
        if (intent.action != Intent.ACTION_VIEW ||
            uri.scheme != context.packageName ||
            uri.path != REDIRECT_PATH
        ) {
            return false
        }
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
        if (prefs == null) {
            _state.value = _state.value.copy(
                error = context.getString(R.string.gdrive_backup_storage_error),
            )
            return true
        }
        val expectedState = prefs.getString(KEY_PENDING_STATE, null)
        val verifier = prefs.getString(KEY_PENDING_VERIFIER, null)
        val startedAt = prefs.getLong(KEY_PENDING_TIME, 0L)
        val consumed = prefs.edit()
            .remove(KEY_PENDING_STATE)
            .remove(KEY_PENDING_VERIFIER)
            .remove(KEY_PENDING_TIME)
            .commit()
        if (!consumed ||
            expectedState.isNullOrBlank() ||
            verifier.isNullOrBlank() ||
            System.currentTimeMillis() - startedAt !in 0..PENDING_LIMIT_MS ||
            uri.getQueryParameter("state") != expectedState
        ) {
            _state.value = _state.value.copy(
                error = context.getString(R.string.gdrive_backup_auth_failed),
            )
            return true
        }
        val code = uri.getQueryParameter("code")
        if (uri.getQueryParameter("error") != null || code.isNullOrBlank()) {
            _state.value = _state.value.copy(
                error = context.getString(R.string.gdrive_backup_auth_failed),
            )
            return true
        }
        _state.value = _state.value.copy(busy = true, error = null)
        scope.launch {
            runCatching {
                exchangeCode(context.applicationContext, code, verifier)
            }.onSuccess {
                EncryptedPrefs.openStrict(context.applicationContext, SECURE_PREFS_NAME)?.let {
                    publishFromPrefs(isConfigured(), it)
                }
                // Immediately auto-detect an existing Aurelis Recovery container and storage quota.
                GoogleDriveBackupRepository.probeRemoteContainer(context.applicationContext)
            }.onFailure {
                _state.value = _state.value.copy(
                    busy = false,
                    error = context.getString(R.string.gdrive_backup_auth_failed),
                )
            }
        }
        return true
    }

    /** Returns a valid Bearer token, refreshing automatically when near expiry. */
    suspend fun getValidAccessToken(context: Context, forceRefresh: Boolean = false): String? =
        withContext(Dispatchers.IO) {
            val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return@withContext null
            val access = prefs.getString(KEY_ACCESS_TOKEN, null)
            val refresh = prefs.getString(KEY_REFRESH_TOKEN, null)
            val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
            if (!forceRefresh && !access.isNullOrBlank() && expiresAt > System.currentTimeMillis() + 60_000L) {
                return@withContext access
            }
            if (refresh.isNullOrBlank()) {
                return@withContext access?.takeIf { !forceRefresh && it.isNotBlank() }
            }
            runCatching {
                refreshToken(context.applicationContext, refresh)
            }.getOrNull()
        }

    /**
     * Stores the user's E2E vault passphrase (8..128 chars) encrypted in Android Keystore
     * (`EncryptedPrefs.openStrict`) so WorkManager can generate a fresh PBKDF2
     * salt and `AURLBAK1` archive on each periodic backup without prompts.
     */
    fun saveAutoSyncPassphrase(context: Context, passphrase: CharArray): Boolean {
        if (passphrase.size !in Backup.MIN_PASSPHRASE_LENGTH..Backup.MAX_PASSPHRASE_LENGTH) return false
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return false
        val currentCadence = DriveSyncCadence.fromStorage(prefs.getString(KEY_SYNC_CADENCE, null))
        val targetCadence = if (currentCadence == DriveSyncCadence.OFF) DriveSyncCadence.DAILY else currentCadence
        val ok = prefs.edit()
            .putString(KEY_AUTO_SYNC_PASSPHRASE, String(passphrase))
            .putBoolean(KEY_AUTO_SYNC_ENABLED, true)
            .putString(KEY_SYNC_CADENCE, targetCadence.storageValue)
            .commit()
        if (ok) publishFromPrefs(isConfigured(), prefs)
        return ok
    }

    /** Reads the Keystore-encrypted passphrase as a fresh CharArray (caller must wipe it). */
    fun readAutoSyncPassphrase(context: Context): CharArray? {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return null
        val stored = prefs.getString(KEY_AUTO_SYNC_PASSPHRASE, null) ?: return null
        return stored.takeIf { it.length in Backup.MIN_PASSPHRASE_LENGTH..Backup.MAX_PASSPHRASE_LENGTH }?.toCharArray()
    }

    /** Clears the stored passphrase and disables Auto-Sync. */
    fun clearAutoSyncPassphrase(context: Context) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit()
            .remove(KEY_AUTO_SYNC_PASSPHRASE)
            .putBoolean(KEY_AUTO_SYNC_ENABLED, false)
            .putBoolean(KEY_BIOMETRIC_UNLOCK, false)
            .putString(KEY_SYNC_CADENCE, DriveSyncCadence.OFF.storageValue)
            .commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun setSyncCadence(context: Context, cadence: DriveSyncCadence) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        val hasPassphrase = !prefs.getString(KEY_AUTO_SYNC_PASSPHRASE, null).isNullOrBlank()
        prefs.edit()
            .putString(KEY_SYNC_CADENCE, cadence.storageValue)
            .putBoolean(KEY_AUTO_SYNC_ENABLED, cadence != DriveSyncCadence.OFF && hasPassphrase)
            .commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun setSyncOverMobileData(context: Context, allow: Boolean) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().putBoolean(KEY_SYNC_MOBILE_DATA, allow).commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun setBiometricUnlockEnabled(context: Context, enabled: Boolean) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().putBoolean(KEY_BIOMETRIC_UNLOCK, enabled).commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun setReuseVaultForLocal(context: Context, reuse: Boolean) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().putBoolean(KEY_REUSE_VAULT_FOR_LOCAL, reuse).commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun setPreferVisibleDriveFolder(context: Context, preferVisible: Boolean) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().putBoolean(KEY_PREFER_VISIBLE_FOLDER, preferVisible).commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun preferVisibleDriveFolder(context: Context): Boolean =
        EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
            ?.getBoolean(KEY_PREFER_VISIBLE_FOLDER, true)
            ?: true

    fun lastKnownVisibleFolderId(context: Context): String? =
        EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
            ?.getString(KEY_VISIBLE_FOLDER_ID, null)
            ?.takeIf { it.isNotBlank() }

    fun recordVisibleFolderId(context: Context, folderId: String?) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().apply {
            if (folderId.isNullOrBlank()) remove(KEY_VISIBLE_FOLDER_ID)
            else putString(KEY_VISIBLE_FOLDER_ID, folderId)
        }.commit()
    }

    fun updateBackupScope(context: Context, scopeConfig: BackupScope) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit()
            .putBoolean(KEY_SCOPE_HISTORY, scopeConfig.includeHistoryAndMinutes)
            .putBoolean(KEY_SCOPE_PLAYLISTS, scopeConfig.includePlaylistsAndAlbums)
            .putBoolean(KEY_SCOPE_LIKES, scopeConfig.includeLikes)
            .putBoolean(KEY_SCOPE_SETTINGS, scopeConfig.includeSettings)
            .putBoolean(KEY_SCOPE_INTELLIGENCE, scopeConfig.includeIntelligenceProfile)
            .commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun readBackupScope(context: Context): BackupScope {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return BackupScope.ALL
        return BackupScope(
            includeHistoryAndMinutes = prefs.getBoolean(KEY_SCOPE_HISTORY, true),
            includePlaylistsAndAlbums = prefs.getBoolean(KEY_SCOPE_PLAYLISTS, true),
            includeLikes = prefs.getBoolean(KEY_SCOPE_LIKES, true),
            includeSettings = prefs.getBoolean(KEY_SCOPE_SETTINGS, true),
            includeIntelligenceProfile = prefs.getBoolean(KEY_SCOPE_INTELLIGENCE, true),
        )
    }

    fun recordDriveStorageQuota(context: Context, quota: DriveStorageQuota) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().apply {
            if (quota.limitBytes != null && quota.limitBytes > 0L) {
                putLong(KEY_QUOTA_LIMIT_BYTES, quota.limitBytes)
            } else {
                remove(KEY_QUOTA_LIMIT_BYTES)
            }
            putLong(KEY_QUOTA_USAGE_BYTES, quota.usageBytes.coerceAtLeast(0L))
            if (!quota.userEmail.isNullOrBlank()) {
                putString(KEY_ACCOUNT_EMAIL, quota.userEmail)
            }
            if (!quota.userDisplayName.isNullOrBlank()) {
                putString(KEY_ACCOUNT_DISPLAY_NAME, quota.userDisplayName)
            }
        }.commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun recordLocalExportMetadata(
        context: Context,
        exportedAt: String,
        months: Int,
        sizeBytes: Long,
    ) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit()
            .putString(KEY_LAST_LOCAL_EXPORT_AT, exportedAt)
            .putInt(KEY_LAST_LOCAL_EXPORT_MONTHS, months)
            .putLong(KEY_LAST_LOCAL_EXPORT_SIZE, sizeBytes.coerceAtLeast(0L))
            .commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun recordRemoteContainer(context: Context, metadata: DriveBackupMetadata?) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().apply {
            if (metadata == null) {
                remove(KEY_LAST_SYNC_FILE_ID)
                remove(KEY_REMOTE_MODIFIED_TIME)
                remove(KEY_REMOTE_SIZE_BYTES)
                remove(KEY_REMOTE_WEB_VIEW_LINK)
                remove(KEY_REMOTE_SHA256)
                remove(KEY_REMOTE_STORAGE_LOCATION)
            } else {
                putString(KEY_LAST_SYNC_FILE_ID, metadata.id)
                if (metadata.modifiedTime != null) putString(KEY_REMOTE_MODIFIED_TIME, metadata.modifiedTime)
                putLong(KEY_REMOTE_SIZE_BYTES, metadata.sizeBytes)
                if (!metadata.webViewLink.isNullOrBlank()) {
                    putString(KEY_REMOTE_WEB_VIEW_LINK, metadata.webViewLink)
                } else {
                    remove(KEY_REMOTE_WEB_VIEW_LINK)
                }
                if (!metadata.sha256Checksum.isNullOrBlank()) {
                    putString(KEY_REMOTE_SHA256, metadata.sha256Checksum)
                }
                putString(KEY_REMOTE_STORAGE_LOCATION, metadata.storageLocation.storageValue)
            }
        }.commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun recordSyncMetadata(
        context: Context,
        exportedAt: String,
        months: Int,
        fileId: String?,
        sizeBytes: Long = 0L,
        webViewLink: String? = null,
        sha256Hex: String? = null,
        storageLocation: DriveBackupStorageLocation = DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER,
    ) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().apply {
            putString(KEY_LAST_SYNC_AT, exportedAt)
            putInt(KEY_LAST_SYNC_MONTHS, months)
            if (!fileId.isNullOrBlank()) putString(KEY_LAST_SYNC_FILE_ID, fileId)
            putString(KEY_REMOTE_MODIFIED_TIME, exportedAt)
            if (sizeBytes > 0L) putLong(KEY_REMOTE_SIZE_BYTES, sizeBytes)
            if (!webViewLink.isNullOrBlank()) {
                putString(KEY_REMOTE_WEB_VIEW_LINK, webViewLink)
            } else if (storageLocation == DriveBackupStorageLocation.HIDDEN_APP_DATA) {
                remove(KEY_REMOTE_WEB_VIEW_LINK)
            }
            if (!sha256Hex.isNullOrBlank()) putString(KEY_REMOTE_SHA256, sha256Hex)
            putString(KEY_REMOTE_STORAGE_LOCATION, storageLocation.storageValue)
        }.commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun clearSyncMetadata(context: Context) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit()
            .remove(KEY_LAST_SYNC_AT)
            .remove(KEY_LAST_SYNC_MONTHS)
            .remove(KEY_LAST_SYNC_FILE_ID)
            .remove(KEY_REMOTE_MODIFIED_TIME)
            .remove(KEY_REMOTE_SIZE_BYTES)
            .remove(KEY_REMOTE_WEB_VIEW_LINK)
            .remove(KEY_REMOTE_SHA256)
            .remove(KEY_REMOTE_STORAGE_LOCATION)
            .commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun lastKnownFileId(context: Context): String? =
        EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
            ?.getString(KEY_LAST_SYNC_FILE_ID, null)
            ?.takeIf { it.isNotBlank() }

    /**
     * Disconnects Google Drive: cancels periodic sync, revokes token best-effort,
     * and wipes all OAuth tokens, Drive quota/account metadata, and the stored
     * Auto-Sync passphrase while keeping local backup history and scope intact.
     */
    fun disconnect(context: Context) {
        GoogleDriveBackupWorker.cancel(context)
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
        val tokenToRevoke = prefs?.getString(KEY_REFRESH_TOKEN, null)
            ?: prefs?.getString(KEY_ACCESS_TOKEN, null)
        if (prefs != null) {
            prefs.edit()
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_REFRESH_TOKEN)
                .remove(KEY_EXPIRES_AT)
                .remove(KEY_PENDING_STATE)
                .remove(KEY_PENDING_VERIFIER)
                .remove(KEY_PENDING_TIME)
                .remove(KEY_AUTO_SYNC_ENABLED)
                .remove(KEY_AUTO_SYNC_PASSPHRASE)
                .remove(KEY_SYNC_CADENCE)
                .remove(KEY_SYNC_MOBILE_DATA)
                .remove(KEY_BIOMETRIC_UNLOCK)
                .remove(KEY_LAST_SYNC_AT)
                .remove(KEY_LAST_SYNC_MONTHS)
                .remove(KEY_LAST_SYNC_FILE_ID)
                .remove(KEY_REMOTE_MODIFIED_TIME)
                .remove(KEY_REMOTE_SIZE_BYTES)
                .remove(KEY_REMOTE_WEB_VIEW_LINK)
                .remove(KEY_REMOTE_SHA256)
                .remove(KEY_REMOTE_STORAGE_LOCATION)
                .remove(KEY_VISIBLE_FOLDER_ID)
                .remove(KEY_ACCOUNT_EMAIL)
                .remove(KEY_ACCOUNT_DISPLAY_NAME)
                .remove(KEY_QUOTA_LIMIT_BYTES)
                .remove(KEY_QUOTA_USAGE_BYTES)
                .commit()
            publishFromPrefs(isConfigured(), prefs)
        } else {
            _state.value = GoogleDriveAuthState(configured = isConfigured())
        }
        if (!tokenToRevoke.isNullOrBlank()) {
            scope.launch {
                runCatching {
                    val request = Request.Builder()
                        .url(REVOKE_ENDPOINT)
                        .post(FormBody.Builder().add("token", tokenToRevoke).build())
                        .build()
                    http.newCall(request).execute().close()
                }
            }
        }
    }

    private fun exchangeCode(context: Context, code: String, verifier: String) {
        val clientId = BuildConfig.GOOGLE_DRIVE_CLIENT_ID.trim()
        require(clientId.isNotBlank()) { "Google Drive Client ID is not configured" }
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", redirectUri(context))
            .add("code_verifier", verifier)
            .build()
        saveTokens(context, requestToken(form), existingRefresh = null)
    }

    private fun refreshToken(context: Context, refresh: String): String {
        val clientId = BuildConfig.GOOGLE_DRIVE_CLIENT_ID.trim()
        require(clientId.isNotBlank()) { "Google Drive Client ID is not configured" }
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refresh)
            .build()
        return saveTokens(context, requestToken(form), existingRefresh = refresh)
    }

    private fun requestToken(form: FormBody): JSONObject {
        val request = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .header("Accept", "application/json")
            .post(form)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("Google OAuth token exchange rejected (${response.code})")
            return JSONObject(response.body?.string() ?: error("Empty Google OAuth response"))
        }
    }

    private fun saveTokens(context: Context, json: JSONObject, existingRefresh: String?): String {
        val access = json.optString("access_token").takeIf { it.isNotBlank() }
            ?: error("No access_token returned")
        val refresh = json.optString("refresh_token").takeIf { it.isNotBlank() } ?: existingRefresh
        val expiresInSec = json.optLong("expires_in", 3600L).coerceAtLeast(60L)
        val expiresAt = System.currentTimeMillis() + expiresInSec * 1000L
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
            ?: error("Keystore storage unavailable")
        prefs.edit().apply {
            putString(KEY_ACCESS_TOKEN, access)
            if (!refresh.isNullOrBlank()) putString(KEY_REFRESH_TOKEN, refresh)
            putLong(KEY_EXPIRES_AT, expiresAt)
        }.commit()
        return access
    }

    private fun publishFromPrefs(configured: Boolean, prefs: android.content.SharedPreferences) {
        val connected = !prefs.getString(KEY_ACCESS_TOKEN, null).isNullOrBlank() ||
            !prefs.getString(KEY_REFRESH_TOKEN, null).isNullOrBlank()
        val hasPassphrase = !prefs.getString(KEY_AUTO_SYNC_PASSPHRASE, null).isNullOrBlank()
        val cadence = DriveSyncCadence.fromStorage(prefs.getString(KEY_SYNC_CADENCE, null))
        val autoSync = connected && prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false) &&
            hasPassphrase && cadence != DriveSyncCadence.OFF
        val months = if (prefs.contains(KEY_LAST_SYNC_MONTHS)) prefs.getInt(KEY_LAST_SYNC_MONTHS, 0) else null
        val remoteFileId = prefs.getString(KEY_LAST_SYNC_FILE_ID, null)?.takeIf { it.isNotBlank() }
        val quotaLimit = if (prefs.contains(KEY_QUOTA_LIMIT_BYTES)) {
            prefs.getLong(KEY_QUOTA_LIMIT_BYTES, 0L).takeIf { it > 0L }
        } else {
            null
        }
        val quotaUsage = if (prefs.contains(KEY_QUOTA_USAGE_BYTES)) {
            prefs.getLong(KEY_QUOTA_USAGE_BYTES, 0L).coerceAtLeast(0L)
        } else {
            null
        }
        val localMonths = if (prefs.contains(KEY_LAST_LOCAL_EXPORT_MONTHS)) {
            prefs.getInt(KEY_LAST_LOCAL_EXPORT_MONTHS, 0)
        } else {
            null
        }
        val scopeConfig = BackupScope(
            includeHistoryAndMinutes = prefs.getBoolean(KEY_SCOPE_HISTORY, true),
            includePlaylistsAndAlbums = prefs.getBoolean(KEY_SCOPE_PLAYLISTS, true),
            includeLikes = prefs.getBoolean(KEY_SCOPE_LIKES, true),
            includeSettings = prefs.getBoolean(KEY_SCOPE_SETTINGS, true),
            includeIntelligenceProfile = prefs.getBoolean(KEY_SCOPE_INTELLIGENCE, true),
        )
        _state.value = GoogleDriveAuthState(
            configured = configured,
            connected = connected,
            busy = false,
            hasPassphrase = hasPassphrase,
            autoSyncEnabled = autoSync,
            syncCadence = cadence,
            syncOverMobileData = prefs.getBoolean(KEY_SYNC_MOBILE_DATA, false),
            biometricUnlockEnabled = hasPassphrase && prefs.getBoolean(KEY_BIOMETRIC_UNLOCK, false),
            backupScope = scopeConfig,
            remoteContainerDetected = remoteFileId != null,
            remoteModifiedTime = prefs.getString(KEY_REMOTE_MODIFIED_TIME, null),
            remoteSizeBytes = prefs.getLong(KEY_REMOTE_SIZE_BYTES, 0L),
            remoteWebViewLink = prefs.getString(KEY_REMOTE_WEB_VIEW_LINK, null)?.takeIf { it.isNotBlank() },
            remoteSha256 = prefs.getString(KEY_REMOTE_SHA256, null)?.takeIf { it.isNotBlank() },
            remoteStorageLocation = DriveBackupStorageLocation.fromStorage(
                prefs.getString(KEY_REMOTE_STORAGE_LOCATION, null),
            ),
            preferVisibleDriveFolder = prefs.getBoolean(KEY_PREFER_VISIBLE_FOLDER, true),
            lastSyncAt = prefs.getString(KEY_LAST_SYNC_AT, null),
            lastSyncMonths = months,
            accountEmail = prefs.getString(KEY_ACCOUNT_EMAIL, null)?.takeIf { it.isNotBlank() },
            accountDisplayName = prefs.getString(KEY_ACCOUNT_DISPLAY_NAME, null)?.takeIf { it.isNotBlank() },
            driveQuotaLimitBytes = quotaLimit,
            driveQuotaUsageBytes = quotaUsage,
            lastLocalExportAt = prefs.getString(KEY_LAST_LOCAL_EXPORT_AT, null)?.takeIf { it.isNotBlank() },
            lastLocalExportSizeBytes = prefs.getLong(KEY_LAST_LOCAL_EXPORT_SIZE, 0L),
            lastLocalExportMonths = localMonths,
            reuseVaultForLocal = prefs.getBoolean(KEY_REUSE_VAULT_FOR_LOCAL, true),
            error = null,
        )
    }

    internal fun randomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    internal fun sha256UrlSafe(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}
