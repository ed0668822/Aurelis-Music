// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import com.music.aurelis.fusion.AndroidFusionCore
import java.io.File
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
    private val installed = MutableStateFlow(false)
    val verifiedInstallation = installed.asStateFlow()
    private val installLock = Mutex()

    fun file(context: Context): File =
        AndroidFusionCore.ranker() ?: File(context.noBackupFilesDir, "intelligence/ranking-v$VERSION.onnx")

    private fun valid(file: File): Boolean {
        if (!file.isFile || file.length() !in 1..MAX_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) } == BalancedMusicRanker.SHA256
    }

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        installLock.withLock {
            AndroidFusionCore.refresh(context)
            installed.value = runCatching { valid(file(context)) }.getOrDefault(false)
        }
    }
}
