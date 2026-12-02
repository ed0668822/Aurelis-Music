// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.workDataOf
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.aurelis.BuildConfig
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Downloads a signed candidate, but does not activate an unbenchmarked encoder. */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!configured) return@withContext rejected(ERROR_EMPTY)
        val pref = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = File(applicationContext.noBackupFilesDir, "aurelis_models")
        var partial: File? = null
        try {
            val manifest = fetchManifest() ?: return@withContext rejected(ERROR_SECURITY)
            val requestedVersion = inputData.getInt(KEY_REQUESTED_VERSION, -1)
            if (requestedVersion > 0 && manifest.version != requestedVersion) {
                return@withContext rejected(ERROR_SECURITY)
            }

            val installed = File(root, "candidate.onnx")
            val version = pref.getInt(KEY_VERSION, 0)
            if (manifest.version < version) return@withContext rejected(ERROR_SECURITY)
            if (manifest.version == version && matches(installed, manifest)) {
                mutableDownloadedVersion.value = version
                return@withContext Result.success()
            }
            if ((!root.isDirectory && !root.mkdirs()) || root.usableSpace < manifest.bytes * 2) {
                return@withContext rejected(ERROR_STORAGE)
            }
            val dest = try {
                File.createTempFile("download-", ".part", root).also { partial = it }
            } catch (_: IOException) {
                return@withContext rejected(ERROR_STORAGE)
            }
            val hash = MessageDigest.getInstance("SHA-256")
            var count = 0L
            var lastProgress = 0
            setProgress(workDataOf(KEY_PROGRESS to 0))
            client.newCall(Request.Builder().url(manifest.url).header("Accept-Encoding", "identity").build())
                .execute().use { response ->
                    if (!response.isSuccessful) return@withContext fallback(response.code)
                    val body = response.body ?: return@withContext rejected(ERROR_NETWORK)
                    if (body.contentLength() >= 0 && body.contentLength() != manifest.bytes) {
                        return@withContext rejected(ERROR_SECURITY)
                    }
                    body.byteStream().use { input ->
                        dest.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                count += read
                                if (count > manifest.bytes) return@withContext rejected(ERROR_SECURITY)
                                hash.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                                val progress = (count * 100 / manifest.bytes).toInt()
                                if (progress > lastProgress && (progress == 100 || progress >= lastProgress + 5)) {
                                    setProgress(workDataOf(KEY_PROGRESS to progress))
                                    lastProgress = progress
                                }
                            }
                            output.fd.sync()
                        }
                    }
                }
            val digest = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            if (count != manifest.bytes || digest != manifest.sha256) return@withContext rejected(ERROR_SECURITY)
            ensureActive()
            try {
                Files.move(dest.toPath(), installed.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: IOException) {
                return@withContext rejected(ERROR_STORAGE)
            }
            pref.edit().putInt(KEY_VERSION, manifest.version).apply()
            mutableDownloadedVersion.value = manifest.version
            Result.success()
        } catch (failure: CatalogResponseException) {
            fallback(failure.code)
        } catch (_: IOException) {
            if (root.isDirectory && root.usableSpace < ModelManifest.MAX_MODEL_BYTES) rejected(ERROR_STORAGE)
            else rejected(ERROR_NETWORK)
        } finally {
            partial?.delete()
        }
    }

    private fun rejected(reason: Int): Result = Result.failure(workDataOf(KEY_ERROR to reason))

    private fun fallback(code: Int): Result = rejected(
        if (code == 404 || code == 204) ERROR_EMPTY else ERROR_NETWORK,
    )

    companion object {
        private const val PREFS = "aurelis_model_catalog"
        private const val KEY_VERSION = "downloaded_version"
        private const val KEY_REQUESTED_VERSION = "requested_version"
        internal const val KEY_PROGRESS = "percent"
        internal const val KEY_ERROR = "error"
        internal const val ERROR_NETWORK = 1
        internal const val ERROR_SECURITY = 2
        internal const val ERROR_STORAGE = 3
        internal const val ERROR_EMPTY = 4
        private const val WORK = "aurelis-advanced-model"
        private val mutableDownloadedVersion = MutableStateFlow<Int?>(null)
        internal val downloadedVersion = mutableDownloadedVersion.asStateFlow()

        // A file on disk is never a valid runtime. Enable only when the approved
        // encoder has a real ONNX loader and the session passes its startup validation.
        internal const val runtimeReady = false
        internal val catalogConfigured: Boolean get() = configured
        private val configured: Boolean
            get() = BuildConfig.MODEL_CATALOG_HOST.isNotBlank() &&
                ModelManifest.trustedHttps(BuildConfig.MODEL_CATALOG_URL, BuildConfig.MODEL_CATALOG_HOST) != null &&
                BuildConfig.MODEL_SIGNING_PUBLIC_KEY.isNotBlank() && BuildConfig.MODEL_ASSET_HOST.isNotBlank()
        private val client by lazy {
            // No cookies, shared interceptors, authentication, or cross-host redirects.
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .callTimeout(8, TimeUnit.MINUTES).readTimeout(20, TimeUnit.SECONDS).build()
        }

        private class CatalogResponseException(val code: Int) : IOException()

        private fun fetchManifest(): ModelManifest? {
            return client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(BuildConfig.MODEL_CATALOG_URL).build())
                .execute().use { response ->
                    if (!response.isSuccessful || response.code == 204) throw CatalogResponseException(response.code)
                    val body = response.body ?: return null
                    // Read at most the application cap, irrespective of the server's length.
                    val bytes = body.byteStream().use { stream ->
                        val buffer = ByteArray(ModelManifest.MAX_MANIFEST_BYTES + 1)
                        var offset = 0
                        while (offset < buffer.size) {
                            val count = stream.read(buffer, offset, buffer.size - offset)
                            if (count < 0) break
                            offset += count
                        }
                        buffer.copyOf(offset)
                    }
                    ModelManifest.verify(bytes, BuildConfig.MODEL_SIGNING_PUBLIC_KEY,
                        BuildConfig.MODEL_ASSET_HOST, BuildConfig.VERSION_CODE)
                }
        }

        private fun matches(file: File, manifest: ModelManifest): Boolean {
            if (!file.isFile || file.length() != manifest.bytes) return false
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    hash.update(buffer, 0, read)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == manifest.sha256
        }

        internal fun restoreDownloadedVersion(context: Context) {
            val previous = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_VERSION, 0)
            if (previous > 0 && File(context.noBackupFilesDir, "aurelis_models/candidate.onnx").isFile) {
                mutableDownloadedVersion.value = previous
            }
        }

        internal fun workInfos(context: Context) =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK)

        internal fun cancel(context: Context): Operation =
            WorkManager.getInstance(context).cancelUniqueWork(WORK)

        internal fun activeNetworkIsMetered(context: Context): Boolean =
            runCatching {
                context.getSystemService(ConnectivityManager::class.java)?.let {
                    it.activeNetwork != null && it.isActiveNetworkMetered
                } ?: false
            }.getOrDefault(true)

        internal fun download(context: Context, allowMetered: Boolean = false): Operation {
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED)
                    .build())
                .addTag("$ORDER_TAG${System.currentTimeMillis()}")
                .build()
            return WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
        }

        private const val ORDER_TAG = "model-download-epoch:"
        internal fun order(info: WorkInfo): Long =
            info.tags.firstNotNullOfOrNull { tag ->
                if (tag.startsWith(ORDER_TAG)) tag.removePrefix(ORDER_TAG).toLongOrNull() else null
            } ?: 0L
    }
}
