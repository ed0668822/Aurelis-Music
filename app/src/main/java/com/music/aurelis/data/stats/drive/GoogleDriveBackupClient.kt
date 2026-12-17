// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import com.music.aurelis.data.stats.BackupEncryption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class DriveBackupStorageLocation(val storageValue: String) {
    VISIBLE_DRIVE_FOLDER("drive_folder"),
    HIDDEN_APP_DATA("app_data");

    companion object {
        fun fromStorage(raw: String?): DriveBackupStorageLocation =
            entries.firstOrNull { it.storageValue == raw } ?: VISIBLE_DRIVE_FOLDER
    }
}

data class DriveBackupMetadata(
    val id: String,
    val name: String,
    val modifiedTime: String?,
    val sizeBytes: Long,
    val appProperties: Map<String, String> = emptyMap(),
    val webViewLink: String? = null,
    val sha256Checksum: String? = null,
    val storageLocation: DriveBackupStorageLocation = DriveBackupStorageLocation.HIDDEN_APP_DATA,
)

data class DriveStorageQuota(
    val limitBytes: Long?,
    val usageBytes: Long,
    val usageInDriveBytes: Long,
    val usageInDriveTrashBytes: Long,
    val userEmail: String? = null,
    val userDisplayName: String? = null,
) {
    /** Overall Drive storage utilization percentage in [0, 100], or null for unlimited accounts. */
    fun usagePercent(): Int? {
        val limit = limitBytes?.takeIf { it > 0L } ?: return null
        return ((usageBytes.coerceAtLeast(0L).toDouble() / limit.toDouble()).coerceIn(0.0, 1.0) * 100.0).roundToInt()
    }
}

class DriveUnauthorizedException(message: String = "Google Drive authorization expired") : IOException(message)

class DriveInsufficientScopeException(message: String = "Google Drive visible-folder scope not granted") : IOException(message)

class UnencryptedBackupRejectedException(
    message: String = "Backup payload is missing the required AURLBAK1 encryption header",
) : IOException(message)

/**
 * Lightweight Google Drive REST v3 client supporting both visible user-owned
 * `Aurelis Backups` folder (`drive.file` scope) and legacy `appDataFolder`
 * containers over OkHttp.
 *
 * Enforces end-to-end encryption and single-container hygiene at the transport boundary:
 * - Refuses to upload any byte array lacking the `AURLBAK1` magic header.
 * - Refuses to accept any downloaded payload lacking `AURLBAK1` or exceeding
 *   [MAX_DOWNLOAD_BYTES].
 * - Resolves and updates a single canonical recovery container
 *   ([DEFAULT_BACKUP_FILENAME]) in-place, never creating duplicate folders or files.
 */
class GoogleDriveBackupClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val uploadBaseUrl: String = DEFAULT_UPLOAD_BASE_URL,
) {

    /**
     * Fetches the authenticated user's Drive storage quota and account identity
     * via `GET /drive/v3/about?fields=storageQuota,user`.
     */
    fun fetchStorageQuota(accessToken: String): DriveStorageQuota {
        val url = "${apiBaseUrl.trimEnd('/')}/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "storageQuota,user(emailAddress,displayName)")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (!response.isSuccessful) throw IOException("Drive about failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val root = json.parseToJsonElement(bodyText).jsonObject
            val quotaObj = root["storageQuota"] as? JsonObject
            val userObj = root["user"] as? JsonObject
            val limit = quotaObj?.get("limit")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            val usage = quotaObj?.get("usage")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val usageInDrive = quotaObj?.get("usageInDrive")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val usageTrash = quotaObj?.get("usageInDriveTrash")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val email = userObj?.get("emailAddress")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() && it != "null" }
            val displayName = userObj?.get("displayName")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() && it != "null" }
            return DriveStorageQuota(
                limitBytes = limit,
                usageBytes = usage.coerceAtLeast(0L),
                usageInDriveBytes = usageInDrive.coerceAtLeast(0L),
                usageInDriveTrashBytes = usageTrash.coerceAtLeast(0L),
                userEmail = email,
                userDisplayName = displayName,
            )
        }
    }

    /**
     * Resolves an existing visible `Aurelis Backups` folder in My Drive (`drive.file` scope),
     * creating it once if it does not yet exist.
     */
    fun ensureVisibleBackupFolder(accessToken: String): String {
        val listUrl = "${apiBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter(
                "q",
                "name = '$VISIBLE_BACKUP_FOLDER_NAME' and mimeType = '$DRIVE_FOLDER_MIME_TYPE' and trashed = false",
            )
            .addQueryParameter("pageSize", "5")
            .build()
        val listRequest = Request.Builder()
            .url(listUrl)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(listRequest).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (response.code == 403) throw DriveInsufficientScopeException()
            if (!response.isSuccessful) throw IOException("Drive folder lookup failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val files = json.parseToJsonElement(bodyText).jsonObject["files"]?.jsonArray
            val existingId = files?.firstNotNullOfOrNull { el ->
                (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            }
            if (existingId != null) return existingId
        }

        val createMeta = buildJsonObject {
            put("name", VISIBLE_BACKUP_FOLDER_NAME)
            put("mimeType", DRIVE_FOLDER_MIME_TYPE)
        }
        val createUrl = "${apiBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "id,name")
            .build()
        val createRequest = Request.Builder()
            .url(createUrl)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .post(createMeta.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()
        httpClient.newCall(createRequest).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (response.code == 403) throw DriveInsufficientScopeException()
            if (!response.isSuccessful) throw IOException("Drive folder creation failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val obj = json.parseToJsonElement(bodyText).jsonObject
            return obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw IOException("Drive folder creation response missing folder id")
        }
    }

    /**
     * Lists encrypted Aurelis Recovery containers in the visible `drive` space (`drive.file` scope).
     */
    fun listVisibleBackups(accessToken: String, folderId: String? = null): List<DriveBackupMetadata> {
        val query = if (!folderId.isNullOrBlank()) {
            "'$folderId' in parents and trashed = false and mimeType != '$DRIVE_FOLDER_MIME_TYPE'"
        } else {
            "(name = '$DEFAULT_BACKUP_FILENAME' or name = '$LEGACY_BACKUP_FILENAME') and trashed = false"
        }
        val url = "${apiBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("fields", "files($METADATA_FIELDS)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("q", query)
            .addQueryParameter("pageSize", "10")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (response.code == 403) throw DriveInsufficientScopeException()
            if (!response.isSuccessful) throw IOException("Drive visible list failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val root = json.parseToJsonElement(bodyText).jsonObject
            val files = root["files"]?.jsonArray ?: return emptyList()
            return buildList {
                for (element in files) {
                    val obj = element as? JsonObject ?: continue
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                    add(parseMetadata(obj, id, DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER))
                }
            }
        }
    }

    /**
     * Lists encrypted Aurelis Recovery containers in the hidden `appDataFolder` space (legacy compatibility).
     */
    fun listBackups(accessToken: String): List<DriveBackupMetadata> {
        val url = "${apiBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("fields", "files($METADATA_FIELDS)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("q", "trashed = false")
            .addQueryParameter("pageSize", "10")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (!response.isSuccessful) throw IOException("Drive list failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val root = json.parseToJsonElement(bodyText).jsonObject
            val files = root["files"]?.jsonArray ?: return emptyList()
            return buildList {
                for (element in files) {
                    val obj = element as? JsonObject ?: continue
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                    add(parseMetadata(obj, id, DriveBackupStorageLocation.HIDDEN_APP_DATA))
                }
            }
        }
    }

    /**
     * Verifies live existence, non-trashed status, size, `webViewLink`, and `sha256Checksum`
     * of a specific Drive backup container by file ID. Returns `null` if deleted or trashed.
     */
    fun verifyRemoteBackup(
        accessToken: String,
        fileId: String,
        defaultLocation: DriveBackupStorageLocation = DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER,
    ): DriveBackupMetadata? {
        val url = "${apiBaseUrl.trimEnd('/')}/files/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "$METADATA_FIELDS,trashed")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("Drive verify failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val obj = json.parseToJsonElement(bodyText).jsonObject
            if (obj["trashed"]?.jsonPrimitive?.booleanOrNull == true) return null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fileId
            val inferredLocation = if (!obj["webViewLink"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()) {
                DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER
            } else {
                defaultLocation
            }
            return parseMetadata(obj, id, inferredLocation)
        }
    }

    /**
     * Resolves the single Aurelis Recovery container, preferring
     * the canonical [DEFAULT_BACKUP_FILENAME] and falling back to [LEGACY_BACKUP_FILENAME]
     * so existing backups are migrated in-place without creating duplicates.
     */
    fun findRecoveryContainer(backups: List<DriveBackupMetadata>): DriveBackupMetadata? =
        backups.firstOrNull { it.name == DEFAULT_BACKUP_FILENAME }
            ?: backups.firstOrNull { it.name == LEGACY_BACKUP_FILENAME }
            ?: backups.firstOrNull()

    fun uploadBackup(
        accessToken: String,
        fileName: String = DEFAULT_BACKUP_FILENAME,
        encryptedBytes: ByteArray,
        appProperties: Map<String, String> = emptyMap(),
        existingFileId: String? = null,
        parentFolderId: String? = null,
    ): DriveBackupMetadata {
        if (!BackupEncryption.hasMagic(encryptedBytes.inputStream())) {
            throw UnencryptedBackupRejectedException("Refusing to upload unencrypted backup to Google Drive")
        }
        val targetLocation = if (!parentFolderId.isNullOrBlank()) {
            DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER
        } else {
            DriveBackupStorageLocation.HIDDEN_APP_DATA
        }
        val boundary = "aurelis_${UUID.randomUUID().toString().replace("-", "")}"
        val metadata = buildJsonObject {
            put("name", fileName)
            put("mimeType", "application/octet-stream")
            if (existingFileId.isNullOrBlank()) {
                val parent = parentFolderId?.takeIf { it.isNotBlank() } ?: "appDataFolder"
                put("parents", buildJsonArray { add(parent) })
            }
            if (appProperties.isNotEmpty()) {
                put(
                    "appProperties",
                    buildJsonObject {
                        appProperties.forEach { (k, v) -> put(k, v) }
                    },
                )
            }
        }
        val bodyBytes = buildMultipartBody(boundary, metadata.toString(), encryptedBytes)
        val requestBody = bodyBytes.toRequestBody("multipart/related; boundary=$boundary".toMediaType())
        val base = uploadBaseUrl.trimEnd('/')
        val url = if (existingFileId.isNullOrBlank()) {
            "$base/files".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "multipart")
                .addQueryParameter("fields", METADATA_FIELDS)
                .build()
        } else {
            "$base/files/$existingFileId".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "multipart")
                .addQueryParameter("fields", METADATA_FIELDS)
                .build()
        }
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
        val request = if (existingFileId.isNullOrBlank()) {
            requestBuilder.post(requestBody).build()
        } else {
            requestBuilder.patch(requestBody).build()
        }
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (response.code == 403) throw DriveInsufficientScopeException()
            if (!response.isSuccessful) throw IOException("Drive upload failed (${response.code})")
            val bodyText = response.body.string().ifBlank { "{}" }
            val obj = json.parseToJsonElement(bodyText).jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: existingFileId
                ?: throw IOException("Drive upload response missing file id")
            val resolvedLocation = if (!obj["webViewLink"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()) {
                DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER
            } else {
                targetLocation
            }
            return parseMetadata(obj, id, resolvedLocation)
        }
    }

    fun downloadBackup(accessToken: String, fileId: String): ByteArray {
        val url = "${apiBaseUrl.trimEnd('/')}/files/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "media")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (!response.isSuccessful) throw IOException("Drive download failed (${response.code})")
            val body = response.body
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            body.byteStream().use { stream ->
                while (true) {
                    val read = stream.read(buf)
                    if (read < 0) break
                    if (out.size() + read > MAX_DOWNLOAD_BYTES) {
                        throw IOException("Drive backup exceeds the 18 MiB download limit")
                    }
                    out.write(buf, 0, read)
                }
            }
            val bytes = out.toByteArray()
            if (!BackupEncryption.hasMagic(bytes.inputStream())) {
                throw UnencryptedBackupRejectedException()
            }
            return bytes
        }
    }

    /** Permanently deletes an encrypted recovery container from Google Drive. */
    fun deleteBackup(accessToken: String, fileId: String) {
        val url = "${apiBaseUrl.trimEnd('/')}/files/$fileId".toHttpUrl()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .delete()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 401) throw DriveUnauthorizedException()
            if (response.code == 404) return
            if (!response.isSuccessful) throw IOException("Drive delete failed (${response.code})")
        }
    }

    private fun buildMultipartBody(boundary: String, metadataJson: String, binaryPayload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeAscii(text: String) = out.write(text.toByteArray(Charsets.UTF_8))
        writeAscii("--$boundary\r\n")
        writeAscii("Content-Type: application/json; charset=UTF-8\r\n\r\n")
        writeAscii(metadataJson)
        writeAscii("\r\n--$boundary\r\n")
        writeAscii("Content-Type: application/octet-stream\r\n\r\n")
        out.write(binaryPayload)
        writeAscii("\r\n--$boundary--\r\n")
        return out.toByteArray()
    }

    private fun parseMetadata(
        obj: JsonObject,
        id: String,
        storageLocation: DriveBackupStorageLocation,
    ): DriveBackupMetadata {
        val propsObj = obj["appProperties"] as? JsonObject
        val props = buildMap {
            propsObj?.forEach { (key, value) ->
                put(key, value.jsonPrimitive.contentOrNull.orEmpty())
            }
        }
        val sizeStr = obj["size"]?.jsonPrimitive?.contentOrNull
        return DriveBackupMetadata(
            id = id,
            name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: DEFAULT_BACKUP_FILENAME,
            modifiedTime = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() && it != "null" },
            sizeBytes = sizeStr?.toLongOrNull() ?: 0L,
            appProperties = props,
            webViewLink = obj["webViewLink"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() && it != "null" },
            sha256Checksum = obj["sha256Checksum"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() && it != "null" },
            storageLocation = storageLocation,
        )
    }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://www.googleapis.com/drive/v3"
        const val DEFAULT_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"
        const val VISIBLE_BACKUP_FOLDER_NAME = "Aurelis Backups"
        const val DRIVE_FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        const val DEFAULT_BACKUP_FILENAME = "Aurelis-Recovery.aurelisbackup"
        const val LEGACY_BACKUP_FILENAME = "aurelis-cloud-backup.aurelisbackup"
        const val METADATA_FIELDS = "id,name,modifiedTime,size,webViewLink,sha256Checksum,appProperties"
        const val MAX_DOWNLOAD_BYTES = 18 * 1024 * 1024

        private val json = Json { ignoreUnknownKeys = true }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .callTimeout(45, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
