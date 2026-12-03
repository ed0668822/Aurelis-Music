// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import android.net.Uri
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The built-in release manifest pins the only ranker the app can activate. */
internal object ApprovedRankingStore {
    const val VERSION = 1
    const val PARAMETERS = 156_770
    const val MAX_BYTES = 1_000_000L

    fun file(context: Context): File =
        File(context.noBackupFilesDir, "intelligence/ranking-v$VERSION.onnx")

    suspend fun install(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val current = file(context)
        val root = checkNotNull(current.parentFile)
        if (!root.isDirectory && !root.mkdirs()) return@withContext false
        val staged = try {
            File.createTempFile("ranking-", ".onnx", root)
        } catch (_: IOException) {
            return@withContext false
        }
        try {
            val source = context.contentResolver.openInputStream(uri) ?: return@withContext false
            source.use { input ->
                staged.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) break
                        if (output.channel.position() + size > MAX_BYTES) return@withContext false
                        output.write(buffer, 0, size)
                    }
                    output.fd.sync()
                }
            }
            BalancedMusicRanker.open(staged)?.use { } ?: return@withContext false
            Os.rename(staged.absolutePath, current.absolutePath)
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: ErrnoException) {
            false
        } finally {
            staged.delete()
        }
    }
}
