// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelManifestTest {
    private val host = "example.public.blob.vercel-storage.com"
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val b64 = Base64.getEncoder()
    private val trustedKey = b64.encodeToString(keys.public.encoded)
    private val sample = ModelManifest(1, 4, "https://$host/audio-v4.onnx", 42_000_000, "a".repeat(64), 100, 10_000_000, "FP32")

    private fun verify(manifest: ModelManifest, replace: ModelManifest? = null): ModelManifest? {
        fun payload(m: ModelManifest) = Json.encodeToString(ModelManifest.serializer(), m).encodeToByteArray()
        val original = payload(manifest)
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(original)
            sign()
        }
        val chosen = replace?.let(::payload) ?: original
        val json = """{"payload":"${b64.encodeToString(chosen)}","signature":"${b64.encodeToString(signature)}"}"""
        return ModelManifest.verify(json.encodeToByteArray(), trustedKey, host, 100)
    }

    @Test fun acceptsSignedCompatibleMetadata() {
        assertEquals(sample, verify(sample))
    }

    @Test fun refusesModifiedPayloadAndUntrustedDestination() {
        assertNull(verify(sample, sample.copy(version = 5)))
        assertNull(verify(sample.copy(url = "https://$host.example.org/audio.onnx")))
        assertNull(verify(sample.copy(url = "http://$host/audio.onnx")))
        assertNull(verify(sample.copy(url = "https://$host/audio.onnx?secret=example")))
    }

    @Test fun refusesIncompatibleArtifactsEvenIfSigned() {
        assertNull(verify(sample.copy(minAppVersionCode = 101)))
        assertNull(verify(sample.copy(bytes = 2_000)))
        assertNull(verify(sample.copy(bytes = ModelManifest.MAX_MODEL_BYTES + 1)))
        assertNull(verify(sample.copy(precision = "FP64")))
        assertNull(verify(sample.copy(sha256 = "invalid")))
    }
}
