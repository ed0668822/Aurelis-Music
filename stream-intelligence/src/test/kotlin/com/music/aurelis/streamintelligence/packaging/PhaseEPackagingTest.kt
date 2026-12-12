// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.packaging

import com.music.aurelis.streamintelligence.providers.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.test.*

class PhaseEPackagingTest {
    private fun gzip(bytes: ByteArray) = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).use { it.write(bytes) }
    }.toByteArray()

    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    @Test fun noCandidateApprovedOrActivated() {
        assertEquals(4, PhaseECandidates.candidates.size)
        assertEquals(4, PhaseECandidates.candidates.map { it.id }.distinct().size)
        assertTrue(PhaseECandidates.candidates.all { it.status == CandidateStatus.NOT_APPROVED })
        assertTrue(PhaseECandidates.approvedIds.isEmpty())
    }

    @Test fun compressedFixtureRoundTrip() {
        val source = "ASI non-executable fixture\n".repeat(10_000).toByteArray()
        val compressed = gzip(source)
        assertTrue(compressed.size < source.size)
        val sink = ByteArrayOutputStream()
        assertEquals(source.size.toLong(), CompressedDataPayload.inflateVerified(
            ByteArrayInputStream(compressed), sink,
            CompressedDataPayload.Manifest(source.size.toLong(), hash(source))))
        assertContentEquals(source, sink.toByteArray())
    }

    @Test fun rejectsWrongHash() {
        val source = byteArrayOf(1, 2, 3)
        assertFailsWith<IllegalStateException> {
            CompressedDataPayload.inflateVerified(ByteArrayInputStream(gzip(source)),
                ByteArrayOutputStream(), CompressedDataPayload.Manifest(3, "0".repeat(64)))
        }
    }

    @Test fun rejectsOversizeBeforeWritingBeyondLimit() {
        val source = ByteArray(20_000)
        val sink = ByteArrayOutputStream()
        assertFailsWith<IllegalStateException> {
            CompressedDataPayload.inflateVerified(ByteArrayInputStream(gzip(source)), sink,
                CompressedDataPayload.Manifest(100, hash(source)))
        }
        assertTrue(sink.size() <= 100)
    }

    @Test fun rejectsTruncatedAndInvalidManifest() {
        val source = ByteArray(100) { 1 }
        val encoded = gzip(source)
        assertFails { CompressedDataPayload.inflateVerified(
            ByteArrayInputStream(encoded.copyOf(encoded.size - 5)), ByteArrayOutputStream(),
            CompressedDataPayload.Manifest(100, hash(source))) }
        assertFailsWith<IllegalArgumentException> { CompressedDataPayload.Manifest(0, hash(source)) }
        assertFailsWith<IllegalArgumentException> {
            CompressedDataPayload.Manifest(CompressedDataPayload.MAX_DATA_BYTES + 1, hash(source))
        }
    }
}
