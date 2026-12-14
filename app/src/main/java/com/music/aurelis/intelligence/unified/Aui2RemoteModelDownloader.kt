// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import android.util.Log
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.Http
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

internal enum class Aui2DownloadStage {
    IDLE,
    CHECKING_MANIFEST,
    DOWNLOADING,
    VERIFYING,
    READY,
    UNCONFIGURED,
    FAILED,
}

internal enum class Aui2DownloadErrorKind {
    UNCONFIGURED,
    NETWORK,
    HTTP,
    INTEGRITY,
    STORAGE,
    UNKNOWN,
}

internal data class VercelModelManifestEntry(
    val fileName: String,
    val expectedBytes: Long?,
    val expectedSha256: String?,
    val downloadUrl: String?,
)

internal data class VercelManifestSnapshot(
    val releaseTag: String,
    val entriesByFile: Map<String, VercelModelManifestEntry>,
    val retiredFiles: List<String>,
    val fromNetwork: Boolean,
)

internal data class Aui2DownloadProgress(
    val stage: Aui2DownloadStage = Aui2DownloadStage.IDLE,
    val currentFile: String? = null,
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
    val errorKind: Aui2DownloadErrorKind? = null,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * On-demand downloader for AUI 2.0 & AutoMix ONNX models (including SmolLM2-135M autonomous brain)
 * served via the Vercel delivery endpoint (`ed0668822/Aurelis-AI-Models`).
 */
internal object Aui2RemoteModelDownloader {
    private const val TAG = "Aui2ModelDownloader"
    private const val DEFAULT_RELEASE_TAG = "v2.0.0"
    private const val MANIFEST_CACHE_FILE = "vercel_manifest_cache.json"
    private const val MANIFEST_CACHE_TTL_MS = 15L * 60L * 1000L

    private val DEFAULT_RETIRED_FILES = setOf(
        "whisper_tiny_multilingual_int8.onnx",
        "whisper_tiny_vocab.json",
        "basic_pitch_nmp.onnx",
        "musicnn_mtt_int8.onnx",
    )

    private class IntegrityException(message: String) : IOException(message)
    private class HttpStatusException(val code: Int, message: String) : IOException(message)
    private class StorageException(message: String) : IOException(message)

    private data class ArtifactTarget(
        val fileName: String,
        val expectedBytes: Long?,
        val expectedSha256: String?,
        val downloadUrl: String?,
        val optional: Boolean = false,
    )

    private val downloadMutex = Mutex()
    private val _progress = MutableStateFlow(Aui2DownloadProgress())
    val progress = _progress.asStateFlow()

    @Volatile
    private var runtimeBaseUrlOverride: String? = null

    @Volatile
    private var cachedManifest: VercelManifestSnapshot? = null

    @Volatile
    private var cachedManifestAtMs: Long = 0L

    private val fastManifestClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    fun setBaseUrlOverride(url: String?) {
        runtimeBaseUrlOverride = url?.trim()?.trimEnd('/')?.takeIf { it.startsWith("https://") }
    }

    fun resolvedBaseUrl(): String? {
        val candidate = (runtimeBaseUrlOverride ?: BuildConfig.AUI2_MODELS_BASE_URL)
            .trim()
            .trimEnd('/')
        return candidate.takeIf { it.startsWith("https://") }
    }

    /** Deletes all downloaded AUI 2.0 models from app-private storage, returning freed bytes. */
    fun clearDownloadedModels(context: Context): Long {
        val app = context.applicationContext
        val dir = Aui2ModelCatalog.localStorageDir(app)
        if (!dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { file ->
            if (file.isFile) {
                val len = file.length()
                if (file.delete()) freed += len
            }
        }
        Aui2VerificationSealStore.clear(app)
        cachedManifest = null
        cachedManifestAtMs = 0L
        Aui2RuntimeState.clearVerificationCache()
        _progress.value = Aui2DownloadProgress(stage = Aui2DownloadStage.IDLE)
        return freed
    }

    /**
     * Deletes retired or orphaned model files from app-private storage (`aui2_models/`),
     * combining the local retired list with any `retired_files` advertised by Vercel's manifest.
     * Active catalog files are always protected. Returns total freed bytes.
     */
    fun pruneRetiredModels(
        context: Context,
        extraRetiredFiles: Collection<String> = emptyList(),
    ): Long {
        val dir = Aui2ModelCatalog.localStorageDir(context.applicationContext)
        if (!dir.isDirectory) return 0L
        val activeFileNames = Aui2ModelCatalog.specs.mapTo(mutableSetOf()) { it.fileName }.apply {
            add(Aui2VerificationSealStore.TOKENIZER_FILE_NAME)
            add(MANIFEST_CACHE_FILE)
            add(Aui2VerificationSealStore.SEAL_FILE_NAME)
        }
        val retired = buildSet {
            addAll(DEFAULT_RETIRED_FILES)
            for (raw in extraRetiredFiles) {
                val clean = raw.trim()
                if (clean.isNotEmpty() && !clean.contains('/') && !clean.contains('\\') && !clean.contains("..")) {
                    add(clean)
                }
            }
        }
        var freed = 0L
        var deletedCount = 0
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            if (name in activeFileNames) return@forEach
            val isOrphanedArtifact = name.endsWith(".onnx") ||
                name.endsWith(".litertlm") ||
                name.endsWith(".part") ||
                name in retired
            if (isOrphanedArtifact) {
                val len = file.length()
                if (file.delete()) {
                    freed += len
                    deletedCount++
                }
            }
        }
        if (deletedCount > 0) {
            Log.i(TAG, "Pruned $deletedCount retired AUI 2.0 model file(s), freed ${freed / (1024L * 1024L)} MB")
        }
        return freed
    }

    suspend fun downloadMissing(
        context: Context,
        includeBrainModel: Boolean = true,
    ): Aui2DownloadProgress = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
            if (Aui2RuntimeState.isArm32Locked) {
                return@withLock Aui2DownloadProgress(
                    stage = Aui2DownloadStage.UNCONFIGURED,
                    error = "Aurelis Intelligence requires 64-bit (arm64-v8a)",
                    errorKind = Aui2DownloadErrorKind.UNCONFIGURED,
                ).also { _progress.value = it }
            }
            val app = context.applicationContext
            val baseUrl = resolvedBaseUrl()
            if (baseUrl == null) {
                return@withLock Aui2DownloadProgress(
                    stage = Aui2DownloadStage.UNCONFIGURED,
                    error = "AUI2_MODELS_BASE_URL is not configured",
                    errorKind = Aui2DownloadErrorKind.UNCONFIGURED,
                ).also { _progress.value = it }
            }

            val storageDir = Aui2ModelCatalog.localStorageDir(app)
            if (!storageDir.isDirectory && !storageDir.mkdirs()) {
                return@withLock Aui2DownloadProgress(
                    stage = Aui2DownloadStage.FAILED,
                    error = "Unable to create model storage directory",
                    errorKind = Aui2DownloadErrorKind.STORAGE,
                ).also { _progress.value = it }
            }

            _progress.value = Aui2DownloadProgress(stage = Aui2DownloadStage.CHECKING_MANIFEST)

            val remoteUrlsByFile = mutableMapOf<String, String>()
            val remoteRetiredFiles = mutableListOf<String>()
            var releaseTag = DEFAULT_RELEASE_TAG
            runCatching { fetchRemoteManifest(baseUrl) }.onSuccess { manifest ->
                manifest.optString("release_tag").takeIf { it.isNotBlank() }?.let { releaseTag = it }
                val retiredArr = manifest.optJSONArray("retired_files")
                if (retiredArr != null) {
                    for (i in 0 until retiredArr.length()) {
                        retiredArr.optString(i).takeIf { it.isNotBlank() }?.let { remoteRetiredFiles += it }
                    }
                }
                val models = manifest.optJSONArray("models")
                if (models != null) {
                    for (i in 0 until models.length()) {
                        val item = models.optJSONObject(i) ?: continue
                        val file = item.optString("file").takeIf { it.isNotBlank() }
                        val url = item.optString("download_url").takeIf { it.startsWith("https://") }
                        if (file != null && url != null) remoteUrlsByFile[file] = url
                        val vocabFile = item.optString("vocab_file").takeIf { it.isNotBlank() }
                        val vocabUrl = item.optString("vocab_download_url").takeIf { it.startsWith("https://") }
                        if (vocabFile != null && vocabUrl != null) remoteUrlsByFile[vocabFile] = vocabUrl
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Remote manifest fetch skipped; falling back to direct download endpoint", err)
            }

            pruneRetiredModels(app, remoteRetiredFiles)

            val targets = buildTargets(baseUrl, releaseTag, remoteUrlsByFile, includeBrainModel)
            val missing = targets.filter { target ->
                val localReady = isLocallyVerified(
                    File(storageDir, target.fileName),
                    target.expectedBytes,
                    target.expectedSha256,
                )
                val bundledSpec = Aui2ModelCatalog.specs.firstOrNull { it.fileName == target.fileName }
                val bundledReady = when {
                    bundledSpec != null -> Aui2ModelCatalog.verifyModelOffline(app, bundledSpec).isReady
                    target.fileName == "smollm2_135m_tokenizer.json" -> isBundledAssetVerified(
                        app,
                        Aui2ModelCatalog.SMOLLM2_TOKENIZER_ASSET_PATH,
                        Aui2ModelCatalog.SMOLLM2_TOKENIZER_BYTES,
                        Aui2ModelCatalog.SMOLLM2_TOKENIZER_SHA256,
                    )
                    else -> false
                }
                !localReady && !bundledReady
            }
            if (missing.isEmpty()) {
                if (includeBrainModel) {
                    runCatching { Aui2RuntimeState.refresh(app, verifyAgain = true) }
                }
                return@withLock Aui2DownloadProgress(
                    stage = Aui2DownloadStage.READY,
                    completedFiles = targets.size,
                    totalFiles = targets.size,
                ).also { _progress.value = it }
            }

            val totalBytes = missing.sumOf { it.expectedBytes ?: 0L }
            var completedFiles = targets.size - missing.size
            var downloadedSoFar = 0L

            for (target in missing) {
                val url = target.downloadUrl ?: buildDefaultDownloadUrl(baseUrl, target.fileName, releaseTag)
                val dest = File(storageDir, target.fileName)
                val part = File(storageDir, "${target.fileName}.part")
                _progress.value = Aui2DownloadProgress(
                    stage = Aui2DownloadStage.DOWNLOADING,
                    currentFile = target.fileName,
                    completedFiles = completedFiles,
                    totalFiles = targets.size,
                    downloadedBytes = downloadedSoFar,
                    totalBytes = totalBytes,
                )

                val ok = try {
                    downloadAndVerify(
                        url = url,
                        partFile = part,
                        destFile = dest,
                        expectedBytes = target.expectedBytes,
                        expectedSha256 = target.expectedSha256,
                        onProgress = { fileBytes ->
                            _progress.value = Aui2DownloadProgress(
                                stage = Aui2DownloadStage.DOWNLOADING,
                                currentFile = target.fileName,
                                completedFiles = completedFiles,
                                totalFiles = targets.size,
                                downloadedBytes = downloadedSoFar + fileBytes,
                                totalBytes = totalBytes,
                            )
                        },
                        onVerifying = { fileBytes ->
                            _progress.value = Aui2DownloadProgress(
                                stage = Aui2DownloadStage.VERIFYING,
                                currentFile = target.fileName,
                                completedFiles = completedFiles,
                                totalFiles = targets.size,
                                downloadedBytes = downloadedSoFar + fileBytes,
                                totalBytes = totalBytes,
                            )
                        },
                    )
                    true
                } catch (err: Exception) {
                    part.delete()
                    if (target.optional) {
                        Log.w(TAG, "Optional model ${target.fileName} skipped: ${err.message}")
                        false
                    } else {
                        Log.e(TAG, "Required model ${target.fileName} download failed", err)
                        return@withLock Aui2DownloadProgress(
                            stage = Aui2DownloadStage.FAILED,
                            currentFile = target.fileName,
                            completedFiles = completedFiles,
                            totalFiles = targets.size,
                            downloadedBytes = downloadedSoFar,
                            totalBytes = totalBytes,
                            error = err.message ?: err.javaClass.simpleName,
                            errorKind = classifyError(err),
                        ).also { _progress.value = it }
                    }
                }
                if (ok) {
                    downloadedSoFar += dest.length()
                    completedFiles++
                }
            }

            if (includeBrainModel) {
                runCatching { Aui2RuntimeState.refresh(app, verifyAgain = true) }
            }
            Aui2DownloadProgress(
                stage = Aui2DownloadStage.READY,
                completedFiles = completedFiles,
                totalFiles = targets.size,
                downloadedBytes = downloadedSoFar,
                totalBytes = totalBytes,
            ).also { _progress.value = it }
        }
    }

    private fun classifyError(err: Throwable): Aui2DownloadErrorKind = when (err) {
        is IntegrityException -> Aui2DownloadErrorKind.INTEGRITY
        is HttpStatusException -> Aui2DownloadErrorKind.HTTP
        is StorageException -> Aui2DownloadErrorKind.STORAGE
        is UnknownHostException, is SocketTimeoutException -> Aui2DownloadErrorKind.NETWORK
        is IOException -> Aui2DownloadErrorKind.NETWORK
        else -> Aui2DownloadErrorKind.UNKNOWN
    }

    private fun buildTargets(
        baseUrl: String,
        releaseTag: String,
        remoteUrlsByFile: Map<String, String>,
        includeBrainModel: Boolean,
    ): List<ArtifactTarget> {
        val list = mutableListOf<ArtifactTarget>()
        for (spec in Aui2ModelCatalog.specs) {
            val isBrain = spec.id == Aui2ModelId.SMOLLM2_135M_INSTRUCT
            if (isBrain && !includeBrainModel) continue
            list += ArtifactTarget(
                fileName = spec.fileName,
                expectedBytes = spec.exactBytes,
                expectedSha256 = spec.pinnedSha256,
                downloadUrl = remoteUrlsByFile[spec.fileName]
                    ?: buildDefaultDownloadUrl(baseUrl, spec.fileName, releaseTag),
                optional = false,
            )
            if (isBrain) {
                val tokenizerName = "smollm2_135m_tokenizer.json"
                list += ArtifactTarget(
                    fileName = tokenizerName,
                    expectedBytes = Aui2ModelCatalog.SMOLLM2_TOKENIZER_BYTES,
                    expectedSha256 = Aui2ModelCatalog.SMOLLM2_TOKENIZER_SHA256,
                    downloadUrl = remoteUrlsByFile[tokenizerName]
                        ?: buildDefaultDownloadUrl(baseUrl, tokenizerName, releaseTag),
                    optional = false,
                )
            }
        }
        return list
    }

    private fun buildDefaultDownloadUrl(baseUrl: String, fileName: String, releaseTag: String): String {
        val encodedFile = URLEncoder.encode(fileName, "UTF-8")
        val encodedTag = URLEncoder.encode(releaseTag, "UTF-8")
        return "$baseUrl/api/aui2/download?file=$encodedFile&tag=$encodedTag"
    }

    /**
     * Connects to the Vercel model hub manifest when online (with a short timeout) and caches
     * it locally. When offline or unreachable, silently returns the cached manifest (or null)
     * without throwing or surfacing any error so local SHA-256 verification succeeds offline.
     */
    fun syncManifestBestEffort(
        context: Context,
        forceNetwork: Boolean = false,
    ): VercelManifestSnapshot? {
        val now = System.currentTimeMillis()
        val inMemory = cachedManifest
        if (!forceNetwork && inMemory != null && (now - cachedManifestAtMs) < MANIFEST_CACHE_TTL_MS) {
            return inMemory
        }
        val app = context.applicationContext
        val cacheFile = File(Aui2ModelCatalog.localStorageDir(app), MANIFEST_CACHE_FILE)
        val baseUrl = resolvedBaseUrl()
        if (baseUrl != null) {
            val remoteJson = runCatching { fetchRemoteManifest(baseUrl, fast = true) }.getOrNull()
            if (remoteJson != null) {
                val snapshot = parseManifestSnapshot(remoteJson, fromNetwork = true)
                cachedManifest = snapshot
                cachedManifestAtMs = now
                runCatching {
                    val dir = Aui2ModelCatalog.localStorageDir(app)
                    if (dir.isDirectory || dir.mkdirs()) {
                        val tmp = File(dir, "$MANIFEST_CACHE_FILE.tmp")
                        tmp.writeText(remoteJson.toString())
                        if (!tmp.renameTo(cacheFile)) {
                            cacheFile.delete()
                            tmp.renameTo(cacheFile)
                        }
                    }
                }
                return snapshot
            }
        }
        if (inMemory != null) return inMemory.copy(fromNetwork = false)
        val diskJson = runCatching {
            if (cacheFile.isFile && cacheFile.length() in 1L..262_144L) {
                JSONObject(cacheFile.readText())
            } else null
        }.getOrNull() ?: return null
        return parseManifestSnapshot(diskJson, fromNetwork = false).also {
            cachedManifest = it
            cachedManifestAtMs = now
        }
    }

    private fun parseManifestSnapshot(manifest: JSONObject, fromNetwork: Boolean): VercelManifestSnapshot {
        val releaseTag = manifest.optString("release_tag").takeIf { it.isNotBlank() } ?: DEFAULT_RELEASE_TAG
        val retiredFiles = mutableListOf<String>()
        val retiredArr = manifest.optJSONArray("retired_files")
        if (retiredArr != null) {
            for (i in 0 until retiredArr.length()) {
                retiredArr.optString(i).takeIf { it.isNotBlank() }?.let { retiredFiles += it }
            }
        }
        val entries = linkedMapOf<String, VercelModelManifestEntry>()
        val models = manifest.optJSONArray("models")
        if (models != null) {
            for (i in 0 until models.length()) {
                val item = models.optJSONObject(i) ?: continue
                val file = item.optString("file").takeIf { it.isNotBlank() } ?: continue
                val bytes = item.optLong("exact_bytes", -1L).takeIf { it > 0L }
                    ?: item.optLong("bytes", -1L).takeIf { it > 0L }
                val sha = item.optString("sha256").trim().lowercase().takeIf { it.length == 64 }
                val url = item.optString("download_url").takeIf { it.startsWith("https://") }
                entries[file] = VercelModelManifestEntry(
                    fileName = file,
                    expectedBytes = bytes,
                    expectedSha256 = sha,
                    downloadUrl = url,
                )
            }
        }
        return VercelManifestSnapshot(
            releaseTag = releaseTag,
            entriesByFile = entries,
            retiredFiles = retiredFiles,
            fromNetwork = fromNetwork,
        )
    }

    private fun fetchRemoteManifest(baseUrl: String, fast: Boolean = false): JSONObject {
        val request = Request.Builder()
            .url("$baseUrl/api/aui2/manifest")
            .header("Accept", "application/json")
            .build()
        val client = if (fast) fastManifestClient else Http.client
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, "Manifest HTTP ${response.code}")
            }
            val body = response.body?.string() ?: throw IOException("Empty manifest response")
            return JSONObject(body)
        }
    }

    fun isBrainTokenizerReady(context: Context): Boolean {
        val app = context.applicationContext
        val local = File(Aui2ModelCatalog.localStorageDir(app), "smollm2_135m_tokenizer.json")
        if (isLocallyVerified(local, Aui2ModelCatalog.SMOLLM2_TOKENIZER_BYTES, Aui2ModelCatalog.SMOLLM2_TOKENIZER_SHA256)) {
            return true
        }
        return isBundledAssetVerified(
            app,
            Aui2ModelCatalog.SMOLLM2_TOKENIZER_ASSET_PATH,
            Aui2ModelCatalog.SMOLLM2_TOKENIZER_BYTES,
            Aui2ModelCatalog.SMOLLM2_TOKENIZER_SHA256,
        )
    }

    private fun isLocallyVerified(file: File, expectedBytes: Long?, expectedSha256: String?): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (expectedBytes != null && file.length() != expectedBytes) return false
        if (expectedSha256 != null) {
            val actual = runCatching { Aui2ModelCatalog.sha256Of(file) }.getOrNull() ?: return false
            if (actual != expectedSha256) return false
        }
        return true
    }

    private fun isBundledAssetVerified(
        context: Context,
        assetPath: String,
        expectedBytes: Long?,
        expectedSha256: String?,
    ): Boolean = runCatching {
        context.assets.open(assetPath).use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                digest.update(buffer, 0, count)
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            total > 0L &&
                (expectedBytes == null || total == expectedBytes) &&
                (expectedSha256 == null || sha256 == expectedSha256)
        }
    }.getOrDefault(false)

    private fun downloadAndVerify(
        url: String,
        partFile: File,
        destFile: File,
        expectedBytes: Long?,
        expectedSha256: String?,
        onProgress: (Long) -> Unit,
        onVerifying: (Long) -> Unit,
    ) {
        val request = Request.Builder().url(url).build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, "HTTP ${response.code} for ${destFile.name}")
            }
            val body = response.body ?: throw IOException("Empty body for ${destFile.name}")
            val md = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var lastReported = 0L
            body.byteStream().use { input ->
                partFile.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (expectedBytes != null && total > expectedBytes) {
                            throw IntegrityException("Payload exceeded expected bytes for ${destFile.name}")
                        }
                        output.write(buf, 0, n)
                        md.update(buf, 0, n)
                        if (total - lastReported >= 128 * 1024) {
                            lastReported = total
                            onProgress(total)
                        }
                    }
                }
            }
            onVerifying(total)
            if (total <= 0L) throw IntegrityException("Zero-byte download for ${destFile.name}")
            if (expectedBytes != null && total != expectedBytes) {
                throw IntegrityException("Size mismatch for ${destFile.name}: got $total, expected $expectedBytes")
            }
            val sha = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (expectedSha256 != null && sha != expectedSha256) {
                throw IntegrityException("SHA-256 mismatch for ${destFile.name}")
            }
            if (!partFile.renameTo(destFile)) {
                if (!destFile.delete() || !partFile.renameTo(destFile)) {
                    throw StorageException("Unable to install verified model ${destFile.name}")
                }
            }
        }
    }
}
