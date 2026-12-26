// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Private durable export storage, TTL cleanup, pre-flight free-space guard, and MediaStore /
 * FileProvider publication (API 29+ IS_PENDING, zero broad storage permissions).
 */
object ReplayExportStore {
    private const val EXPORTS_ROOT = "replay_v2_exports"
    private const val MANIFEST_FILE = "manifest.json"
    private const val SHARE_SUBDIR = "shared"
    private const val TEMP_TTL_MS = 24L * 60L * 60L * 1_000L
    const val MIN_FREE_BYTES_PNG: Long = 16L * 1024L * 1024L
    const val MIN_FREE_BYTES_MP4: Long = 96L * 1024L * 1024L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun exportDir(context: Context, requestId: String): File =
        File(File(context.filesDir, EXPORTS_ROOT), sanitizeId(requestId))

    fun manifestFile(context: Context, requestId: String): File =
        File(exportDir(context, requestId), MANIFEST_FILE)

    fun encodeManifest(manifest: ReplayExportManifest): String =
        json.encodeToString(ReplayExportManifest.serializer(), manifest)

    fun decodeManifestOrNull(raw: String?): ReplayExportManifest? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString(ReplayExportManifest.serializer(), raw)
        }.getOrNull()
    }

    fun saveManifest(context: Context, manifest: ReplayExportManifest) {
        val file = manifestFile(context, manifest.requestId)
        val dir = file.parentFile ?: return
        if (!(dir.isDirectory || dir.mkdirs() || dir.isDirectory)) return
        val tmp = File(dir, "$MANIFEST_FILE.tmp")
        tmp.writeText(encodeManifest(manifest), Charsets.UTF_8)
        if (file.exists()) file.delete()
        check(tmp.renameTo(file)) { "Could not atomically persist export manifest" }
    }

    fun readManifest(context: Context, requestId: String): ReplayExportManifest? {
        val file = manifestFile(context, requestId)
        if (!file.isFile) return null
        return decodeManifestOrNull(runCatching { file.readText(Charsets.UTF_8) }.getOrNull())
    }

    /** Pure free-space threshold check for deterministic unit testing. */
    fun hasEnoughStorageBytes(availableBytes: Long, format: ReplayExportFormat): Boolean {
        val required = if (format == ReplayExportFormat.MP4) MIN_FREE_BYTES_MP4 else MIN_FREE_BYTES_PNG
        return availableBytes >= required
    }

    fun checkDeviceFreeSpace(context: Context, format: ReplayExportFormat): Boolean {
        val bytes = runCatching {
            val stats = StatFs(context.filesDir.absolutePath)
            stats.availableBytes
        }.getOrDefault(0L)
        return hasEnoughStorageBytes(bytes, format)
    }

    /** Cleans expired temporary staging directories without touching user MediaStore outputs. */
    fun cleanupExpired(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val root = File(context.filesDir, EXPORTS_ROOT)
        if (!root.isDirectory) return
        root.listFiles()?.forEach { child ->
            if (child.isDirectory && nowMs - child.lastModified() > TEMP_TTL_MS) {
                child.deleteRecursively()
            }
        }
    }

    /** Removes temporary staging directories and `.tmp` files while preserving finalized outputs and manifest. */
    fun cleanTempArtifacts(workDir: File) {
        if (!workDir.isDirectory) return
        workDir.listFiles()?.forEach { child ->
            if (child.name == "scenes" || child.name == "art" || child.name == "audio" || child.name.endsWith(".tmp")) {
                child.deleteRecursively()
            }
        }
    }

    /** Removes the entire export work directory including staged assets, audio, partials, and manifest. */
    fun deleteWorkDirectory(workDir: File) {
        if (workDir.exists()) {
            workDir.deleteRecursively()
        }
    }

    fun deleteWorkArtifacts(context: Context, requestId: String) {
        deleteWorkDirectory(exportDir(context, requestId))
        val safeId = sanitizeId(requestId)
        val shareFolder = File(context.cacheDir, SHARE_SUBDIR)
        File(shareFolder, "replay-$safeId.png").delete()
        File(shareFolder, "replay-$safeId.mp4").delete()
    }

    suspend fun publishToGallery(
        context: Context,
        ready: ReplayExportState.Ready,
    ): Uri? = withContext(Dispatchers.IO) {
        val sourceFile = File(ready.outputFilePath)
        if (!sourceFile.isFile || sourceFile.length() <= 0L) return@withContext null
        val isVideo = ready.format == ReplayExportFormat.MP4
        val mime = if (isVideo) "video/mp4" else "image/png"
        val ext = if (isVideo) "mp4" else "png"
        val name = "aurelis-replay-${sanitizeId(ready.requestId)}.$ext"
        val resolver = context.contentResolver

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val relDir = if (isVideo) {
                "${Environment.DIRECTORY_MOVIES}/Aurelis"
            } else {
                "${Environment.DIRECTORY_PICTURES}/Aurelis"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val destUri = resolver.insert(collection, values) ?: return@withContext null
            try {
                sourceFile.inputStream().use { input ->
                    val out = resolver.openOutputStream(destUri) ?: error("Could not open MediaStore stream")
                    out.use { output -> input.copyTo(output) }
                }
                val commit = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                check(resolver.update(destUri, commit, null, null) == 1) { "Could not commit MediaStore entry" }
                destUri
            } catch (_: Throwable) {
                resolver.delete(destUri, null, null)
                null
            }
        } else {
            // API 26-28 fallback: stage in scoped FileProvider cache directory (no broad permission).
            stageForShareProvider(context, sourceFile, name)
        }
    }

    suspend fun createShareIntent(
        context: Context,
        ready: ReplayExportState.Ready,
    ): Intent? = withContext(Dispatchers.IO) {
        val sourceFile = File(ready.outputFilePath)
        if (!sourceFile.isFile || sourceFile.length() <= 0L) return@withContext null
        val isVideo = ready.format == ReplayExportFormat.MP4
        val ext = if (isVideo) "mp4" else "png"
        val mime = if (isVideo) "video/mp4" else "image/png"
        val uri = stageForShareProvider(context, sourceFile, "replay-${sanitizeId(ready.requestId)}.$ext")
            ?: return@withContext null
        Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("aurelis-replay", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun stageForShareProvider(context: Context, source: File, targetName: String): Uri? {
        return runCatching {
            val folder = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
            val dest = File(folder, targetName)
            source.copyTo(dest, overwrite = true)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
        }.getOrNull()
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48).lowercase(Locale.ROOT).ifBlank { "export" }
}
