// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats.drive

import com.music.aurelis.data.stats.BackupEncryption
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class DriveBackupMetadata(
    val id: String,
    val name: String,
    val modifiedTime: String?,
    val sizeBytes: Long,
    val appProperties: Map<String, String> = emptyMap(),
)

class DriveUnauthorizedException(message: String = "Google Drive authorization expired") : IOException(message)

class UnencryptedBackupRejectedException(
    message: String = "Backup payload is missing the required AURLBAK1 encryption header",
) : IOException(message)

/**
 * Lightweight Google Drive REST v3 client targeting `appDataFolder` over OkHttp.
 *
 * Enforces end-to-end encryption at the transport boundary:
 * - Refuses to upload any byte array lacking the `AURLBAK1` magic header.
 * - Refuses to accept any downloaded payload lacking `AURLBAK1` or exceeding
 *   [MAX_DOWNLOAD_BYTES].
 */
class GoogleDriveBackupClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val uploadBaseUrl: String = DEFAULT_UPLOAD_BASE_URL,
) {

    fun listBackups(accessToken: String): List<DriveBackupMetadata> {
        val url = "${apiBaseUrl.trimEnd('/')}/files".toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("fields", "files(id,name,modifiedTime,size,appProperties)")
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
            val root = JSONObject(response.body?.string() ?: "{}")
            val files = root.optJSONArray("files") ?: return emptyList()
            return buildList {
                for (i in 0 until files.length()) {
                    val obj = files.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    add(parseMetadata(obj, id))
                }
            }
        }
    }

    fun uploadBackup(
        accessToken: String,
        fileName: String,
        encryptedBytes: ByteArray,
        appProperties: Map<String, String> = emptyMap(),
        existingFileId: String? = null,
    ): DriveBackupMetadata {
        if (!BackupEncryption.hasMagic(encryptedBytes.inputStream())) {
            throw UnencryptedBackupRejectedException("Refusing to upload unencrypted backup to Google Drive")
        }
        val boundary = "aurelis_${UUID.randomUUID().toString().replace("-", "")}"
        val metadata = JSONObject().apply {
            put("name", fileName)
            put("mimeType", "application/octet-stream")
            if (existingFileId.isNullOrBlank()) {
                put("parents", JSONArray().put("appDataFolder"))
            }
            if (appProperties.isNotEmpty()) {
                val props = JSONObject()
                appProperties.forEach { (k, v) -> props.put(k, v) }
                put("appProperties", props)
            }
        }
        val bodyBytes = buildMultipartBody(boundary, metadata.toString(), encryptedBytes)
        val requestBody = bodyBytes.toRequestBody("multipart/related; boundary=$boundary".toMediaType())
        val base = uploadBaseUrl.trimEnd('/')
        val url = if (existingFileId.isNullOrBlank()) {
            "$base/files".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "multipart")
                .addQueryParameter("fields", "id,name,modifiedTime,size,appProperties")
                .build()
        } else {
            "$base/files/$existingFileId".toHttpUrl().newBuilder()
                .addQueryParameter("uploadType", "multipart")
                .addQueryParameter("fields", "id,name,modifiedTime,size,appProperties")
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
            if (!response.isSuccessful) throw IOException("Drive upload failed (${response.code})")
            val obj = JSONObject(response.body?.string() ?: "{}")
            val id = obj.optString("id").takeIf { it.isNotBlank() }
                ?: existingFileId
                ?: throw IOException("Drive upload response missing file id")
            return parseMetadata(obj, id)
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
            val body = response.body ?: throw IOException("Empty Drive backup response")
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

    private fun parseMetadata(obj: JSONObject, id: String): DriveBackupMetadata {
        val propsObj = obj.optJSONObject("appProperties")
        val props = buildMap {
            if (propsObj != null) {
                val keys = propsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, propsObj.optString(key))
                }
            }
        }
        return DriveBackupMetadata(
            id = id,
            name = obj.optString("name", DEFAULT_BACKUP_FILENAME),
            modifiedTime = obj.optString("modifiedTime").takeIf { it.isNotBlank() && it != "null" },
            sizeBytes = obj.optString("size").toLongOrNull() ?: obj.optLong("size", 0L),
            appProperties = props,
        )
    }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://www.googleapis.com/drive/v3"
        const val DEFAULT_UPLOAD_BASE_URL = "https://www.googleapis.com/upload/drive/v3"
        const val DEFAULT_BACKUP_FILENAME = "aurelis-cloud-backup.aurelisbackup"
        const val MAX_DOWNLOAD_BYTES = 18 * 1024 * 1024

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .callTimeout(45, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
