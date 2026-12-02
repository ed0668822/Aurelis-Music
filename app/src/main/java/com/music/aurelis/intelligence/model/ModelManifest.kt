// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import java.net.URI
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class ModelManifest(
    val schema: Int,
    val version: Int,
    val url: String,
    val bytes: Long,
    val sha256: String,
    val minAppVersionCode: Int,
    val parameters: Long,
    val precision: String,
) {
    companion object {
        const val MAX_MODEL_BYTES = 96L * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 32 * 1024

        @Serializable
        private data class Envelope(val payload: String, val signature: String)

        /** The signature covers the original payload bytes, not re-encoded JSON. */
        fun verify(raw: ByteArray, publicKey: String, assetHost: String, appVersion: Int): ModelManifest? =
            runCatching {
                require(raw.size in 1..MAX_MANIFEST_BYTES)
                val envelope = Json.decodeFromString<Envelope>(raw.decodeToString(throwOnInvalidSequence = true))
                val decoder = Base64.getDecoder()
                val payload = decoder.decode(envelope.payload)
                require(payload.size in 1..MAX_MANIFEST_BYTES)
                val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoder.decode(publicKey)))
                val signed = Signature.getInstance("SHA256withECDSA").apply { initVerify(key); update(payload) }
                require(signed.verify(decoder.decode(envelope.signature)))
                val model = Json.decodeFromString<ModelManifest>(payload.decodeToString(throwOnInvalidSequence = true))
                require(model.schema == 1 && model.version > 0 && model.minAppVersionCode in 1..appVersion)
                require(model.precision == "FP32" && model.parameters in 8_000_000..12_000_000)
                require(model.bytes in (4 * model.parameters)..MAX_MODEL_BYTES && SHA256.matches(model.sha256))
                require(trustedHttps(model.url, assetHost)?.path?.endsWith(".onnx") == true)
                model
            }.getOrNull()

        private val SHA256 = Regex("[0-9a-f]{64}")

        fun trustedHttps(url: String, host: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf {
            host.isNotBlank() && it.scheme.equals("https", true) && it.host.equals(host, true) &&
                it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null &&
                (it.port == -1 || it.port == 443)
        }
    }
}
