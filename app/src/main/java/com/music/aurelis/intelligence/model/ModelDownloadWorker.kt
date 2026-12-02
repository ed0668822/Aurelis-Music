// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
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
        if (!configured) return@withContext Result.success()
        val pref = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = File(applicationContext.noBackupFilesDir, "aurelis_models")
        var partial: File? = null
        try {
            val manifest = client.newCall(Request.Builder().url(BuildConfig.MODEL_CATALOG_URL).build())
                .execute().use { response ->
                    if (response.code == 404 || response.code == 204) return@withContext Result.success()
                    if (!response.isSuccessful) return@withContext fallback(response.code)
                    val body = response.body ?: return@withContext Result.failure()
                    // Read at most the declared application cap, irrespective of the server's length.
                    val bytes = body.byteStream().use { stream ->
                        val buf = ByteArray(ModelManifest.MAX_MANIFEST_BYTES + 1)
                        var offset = 0
                        while (offset < buf.size) {
                            val count = stream.read(buf, offset, buf.size - offset)
                            if (count < 0) break
                            offset += count
                        }
                        buf.copyOf(offset)
                    }
                    ModelManifest.verify(bytes, BuildConfig.MODEL_SIGNING_PUBLIC_KEY,
                        BuildConfig.MODEL_ASSET_HOST, BuildConfig.VERSION_CODE)
                } ?: return@withContext Result.failure()

            val installed = File(root, "candidate.onnx")
            val version = pref.getInt(KEY_VERSION, 0)
            if (manifest.version < version) return@withContext Result.failure()
            if (manifest.version == version && installed.length() == manifest.bytes) {
                mutableDownloadedVersion.value = version
                return@withContext Result.success()
            }
            if ((!root.isDirectory && !root.mkdirs()) || root.usableSpace < manifest.bytes * 2) {
                return@withContext if (runAttemptCount < 3) Result.retry() else Result.failure()
            }
            val dest = File.createTempFile("download-", ".part", root).also { partial = it }
            val hash = MessageDigest.getInstance("SHA-256")
            var count = 0L
            client.newCall(Request.Builder().url(manifest.url).header("Accept-Encoding", "identity").build())
                .execute().use { response ->
                    if (!response.isSuccessful) return@withContext fallback(response.code)
                    val body = response.body ?: return@withContext Result.failure()
                    if (body.contentLength() >= 0 && body.contentLength() != manifest.bytes) {
                        return@withContext Result.failure()
                    }
                    body.byteStream().use { input ->
                        dest.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                count += read
                                if (count > manifest.bytes) return@withContext Result.failure()
                                hash.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                            }
                            output.fd.sync()
                        }
                    }
                }
            val digest = hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            if (count != manifest.bytes || digest != manifest.sha256) return@withContext Result.failure()
            ensureActive()
            Files.move(dest.toPath(), installed.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            pref.edit().putInt(KEY_VERSION, manifest.version).apply()
            mutableDownloadedVersion.value = manifest.version
            Result.success()
        } catch (_: IOException) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } finally {
            partial?.delete()
        }
    }

    private fun fallback(code: Int): Result =
        if (runAttemptCount < 3 && (code == 429 || code >= 500)) Result.retry() else Result.failure()

    companion object {
        private const val PREFS = "aurelis_model_catalog"
        private const val KEY_VERSION = "downloaded_version"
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

        internal fun schedule(context: Context) {
            if (!configured) return
            val previous = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_VERSION, 0)
            if (previous > 0 && File(context.noBackupFilesDir, "aurelis_models/candidate.onnx").isFile) {
                mutableDownloadedVersion.value = previous
            }
            // On first launch (installation alone cannot run this worker). No mobile-data downloads.
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresStorageNotLow(true).setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
        }
    }
}
