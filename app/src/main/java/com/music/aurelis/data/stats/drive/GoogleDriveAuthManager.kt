// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.music.aurelis.BuildConfig
import com.music.aurelis.R
import com.music.aurelis.auth.EncryptedPrefs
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

data class GoogleDriveAuthState(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val autoSyncEnabled: Boolean = false,
    val lastSyncAt: String? = null,
    val lastSyncMonths: Int? = null,
    val error: String? = null,
)

/**
 * Dedicated OAuth 2.0 Authorization Code + PKCE S256 manager for Google Drive
 * encrypted backups, scoped strictly to `drive.appdata`.
 *
 * Completely independent of YouTube Music WebView cookies. Tokens and the
 * optional Auto-Sync passphrase live exclusively in Android Keystore-backed
 * [EncryptedPrefs.openStrict] (`aurelis_gdrive_oauth_secure`), excluded from
 * Android Auto Backup and device transfer, and wiped completely on disconnect.
 */
object GoogleDriveAuthManager {

    const val SECURE_PREFS_NAME = "aurelis_gdrive_oauth_secure"
    const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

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
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val KEY_LAST_SYNC_MONTHS = "last_sync_months"
    private const val KEY_LAST_SYNC_FILE_ID = "last_sync_file_id"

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
            .appendQueryParameter("scope", DRIVE_APPDATA_SCOPE)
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
     * Stores the user's E2E backup passphrase encrypted in Android Keystore
     * (`EncryptedPrefs.openStrict`) so WorkManager can generate a fresh PBKDF2
     * salt and `AURLBAK1` archive on each periodic backup without prompts.
     */
    fun saveAutoSyncPassphrase(context: Context, passphrase: CharArray): Boolean {
        if (passphrase.size !in 12..128) return false
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return false
        val ok = prefs.edit()
            .putString(KEY_AUTO_SYNC_PASSPHRASE, String(passphrase))
            .putBoolean(KEY_AUTO_SYNC_ENABLED, true)
            .commit()
        if (ok) publishFromPrefs(isConfigured(), prefs)
        return ok
    }

    /** Reads the Keystore-encrypted passphrase as a fresh CharArray (caller must wipe it). */
    fun readAutoSyncPassphrase(context: Context): CharArray? {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return null
        if (!prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false)) return null
        val stored = prefs.getString(KEY_AUTO_SYNC_PASSPHRASE, null) ?: return null
        return stored.takeIf { it.length in 12..128 }?.toCharArray()
    }

    /** Clears the stored passphrase and disables Auto-Sync. */
    fun clearAutoSyncPassphrase(context: Context) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit()
            .remove(KEY_AUTO_SYNC_PASSPHRASE)
            .putBoolean(KEY_AUTO_SYNC_ENABLED, false)
            .commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun recordSyncMetadata(context: Context, exportedAt: String, months: Int, fileId: String?) {
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME) ?: return
        prefs.edit().apply {
            putString(KEY_LAST_SYNC_AT, exportedAt)
            putInt(KEY_LAST_SYNC_MONTHS, months)
            if (!fileId.isNullOrBlank()) putString(KEY_LAST_SYNC_FILE_ID, fileId)
        }.commit()
        publishFromPrefs(isConfigured(), prefs)
    }

    fun lastKnownFileId(context: Context): String? =
        EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
            ?.getString(KEY_LAST_SYNC_FILE_ID, null)
            ?.takeIf { it.isNotBlank() }

    /**
     * Disconnects Google Drive: cancels periodic sync, revokes token best-effort,
     * and wipes all OAuth tokens and the stored Auto-Sync passphrase.
     */
    fun disconnect(context: Context) {
        GoogleDriveBackupWorker.cancel(context)
        val prefs = EncryptedPrefs.openStrict(context, SECURE_PREFS_NAME)
        val tokenToRevoke = prefs?.getString(KEY_REFRESH_TOKEN, null)
            ?: prefs?.getString(KEY_ACCESS_TOKEN, null)
        prefs?.edit()?.clear()?.commit()
        _state.value = GoogleDriveAuthState(configured = isConfigured())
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
        val autoSync = connected && prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false) && hasPassphrase
        val months = if (prefs.contains(KEY_LAST_SYNC_MONTHS)) prefs.getInt(KEY_LAST_SYNC_MONTHS, 0) else null
        _state.value = GoogleDriveAuthState(
            configured = configured,
            connected = connected,
            busy = false,
            autoSyncEnabled = autoSync,
            lastSyncAt = prefs.getString(KEY_LAST_SYNC_AT, null),
            lastSyncMonths = months,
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
