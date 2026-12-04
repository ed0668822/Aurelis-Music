// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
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
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Downloads only the pinned approved ranking. Never enables personalization. */
class ApprovedRankingDelivery(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        ApprovedRankingStore.refresh(applicationContext)
        if (ApprovedRankingStore.verifiedInstallation.value) return@withContext Result.success()
        val address = BuildConfig.APPROVED_RANKING_URL
        if (address.isBlank()) return@withContext Result.failure()
        val url = try { URL(address) } catch (_: IOException) { return@withContext Result.failure() }
        if (url.protocol != "https" || url.host != HOST || url.port != -1 ||
            url.userInfo != null || url.query != null || url.ref != null ||
            !url.path.startsWith("/aurelis-music/") || !url.path.endsWith(".onnx")
        ) return@withContext Result.failure()
        var staged: File? = null
        var connection: HttpsURLConnection? = null
        try {
            val target = File.createTempFile("approved-ranking-", ".onnx", applicationContext.cacheDir)
            staged = target
            val request = url.openConnection() as HttpsURLConnection
            connection = request
            request.instanceFollowRedirects = false
            request.connectTimeout = 10_000
            request.readTimeout = 15_000
            request.useCaches = false
            request.setRequestProperty("Accept-Encoding", "identity")
            val status = request.responseCode
            if (status != 200) return@withContext if (status == 429 || status in 500..599) retryBounded() else Result.failure()
            if (request.contentLengthLong > ApprovedRankingStore.MAX_BYTES) return@withContext Result.failure()
            request.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > ApprovedRankingStore.MAX_BYTES) return@withContext Result.failure()
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            ensureActive()
            // The existing atomic installer verifies the pinned SHA and ONNX
            // contract before replacing anything. A rejected download is harmless.
            if (ApprovedRankingStore.install(applicationContext, Uri.fromFile(target))) Result.success()
            else retryBounded()
        } catch (_: IOException) {
            retryBounded()
        } catch (_: SecurityException) {
            Result.failure()
        } finally {
            connection?.disconnect()
            staged?.delete()
        }
    }

    private fun retryBounded(): Result = if (runAttemptCount < 2) Result.retry() else Result.failure()

    companion object {
        private const val HOST = "3xgw9rgxhqmc3cof.public.blob.vercel-storage.com"
        private const val WORK = "approved-acoustic-ranking-v1"

        internal suspend fun scheduleIfMissing(context: Context) {
            if (BuildConfig.APPROVED_RANKING_URL.isBlank()) return
            ApprovedRankingStore.refresh(context)
            if (ApprovedRankingStore.verifiedInstallation.value) return
            val request = OneTimeWorkRequestBuilder<ApprovedRankingDelivery>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
        }
    }
}
