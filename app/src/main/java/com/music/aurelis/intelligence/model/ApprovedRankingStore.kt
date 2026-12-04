// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The APK is the sole source of the frozen ranking model. */
internal object ApprovedRankingStore {
    const val VERSION = 1
    const val PARAMETERS = 156_770
    const val MAX_BYTES = 1_000_000L
    const val ASSET_PATH = "aurelis_models/ranking-fp32-v1.onnx"
    private val installed = MutableStateFlow(false)
    val verifiedInstallation = installed.asStateFlow()
    private val installLock = Mutex()

    fun file(context: Context): File =
        File(context.noBackupFilesDir, "intelligence/ranking-v$VERSION.onnx")

    private fun valid(file: File): Boolean {
        if (!file.isFile || file.length() !in 1..MAX_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) } == BalancedMusicRanker.SHA256
    }

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        installLock.withLock {
            val current = file(context)
            installed.value = try {
                valid(current) || restoreAsset(context, current)
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            } catch (_: ErrnoException) {
                false
            }
        }
    }

    private fun restoreAsset(context: Context, current: File): Boolean {
        val root = checkNotNull(current.parentFile)
        if (!root.isDirectory && !root.mkdirs()) return false
        val staged = File.createTempFile("ranking-", ".onnx", root)
        try {
            context.assets.open(ASSET_PATH).use { input ->
                staged.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.channel.position() + count > MAX_BYTES) return false
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            if (!valid(staged)) return false
            Os.rename(staged.absolutePath, current.absolutePath)
            return true
        } finally {
            staged.delete()
        }
    }
}
