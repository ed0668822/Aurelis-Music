// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class IntelligenceModelAudit(
    val installedBytes: Long?,
    val sha256: String?,
    val runtimeVersion: String?,
) {
    val assetValid: Boolean
        get() = installedBytes == BundledIntelligenceModel.SIZE_BYTES && sha256 == BundledIntelligenceModel.SHA_256

    companion object {
        suspend fun inspect(context: Context): IntelligenceModelAudit = withContext(Dispatchers.IO) {
            var count = 0L
            val sha = try {
                val digest = MessageDigest.getInstance("SHA-256")
                context.assets.open(BundledIntelligenceModel.ASSET_PATH).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        count += read
                    }
                }
                digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            } catch (_: IOException) {
                null
            }
            val version = try {
                OrtEnvironment.getEnvironment().version.takeIf(String::isNotBlank)
            } catch (_: LinkageError) {
                null
            } catch (_: Exception) {
                null
            }
            IntelligenceModelAudit(count.takeIf { sha != null }, sha, version)
        }
    }
}
