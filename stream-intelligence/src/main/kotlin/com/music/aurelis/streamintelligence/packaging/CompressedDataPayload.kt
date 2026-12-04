// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.packaging

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Streaming verification for app-bundled non-executable data only.
 * Caller supplies a trusted, signed-build manifest and a disposable staging sink.
 * Never pass arbitrary downloaded content, libraries, DEX, scripts or executables.
 * This helper does not load or install any runtime.
 */
object CompressedDataPayload {
    const val MAX_DATA_BYTES = 32L * 1024 * 1024

    data class Manifest(val uncompressedBytes: Long, val sha256: String) {
        init {
            require(uncompressedBytes in 1..MAX_DATA_BYTES)
            require(sha256.matches(Regex("[0-9a-f]{64}")))
        }
    }

    /** Staging output is untrusted until this returns; caller must discard on failure. */
    fun inflateVerified(input: InputStream, staging: OutputStream, manifest: Manifest): Long {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        GZIPInputStream(input).use { gzip ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = gzip.read(buffer)
                if (n < 0) break
                if (n == 0) continue
                count += n
                check(count <= manifest.uncompressedBytes) { "Payload exceeds verified size" }
                digest.update(buffer, 0, n)
                staging.write(buffer, 0, n)
            }
        }
        check(count == manifest.uncompressedBytes) { "Payload size mismatch" }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        check(actual == manifest.sha256) { "Payload integrity mismatch" }
        return count
    }
}
