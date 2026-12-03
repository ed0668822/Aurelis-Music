// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.data.presence

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import org.bouncycastle.asn1.sec.SECNamedCurves
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.hash2curve.HashToCurveProfile
import org.bouncycastle.crypto.hash2curve.HashToEllipticCurve
import org.bouncycastle.crypto.hash2curve.OPRFHashToScalar
import org.bouncycastle.math.ec.ECPoint
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

/** RFC 9497 VOPRF P256-SHA256, one input per request. No identifier leaves the device
 * before blinding. A failed proof must never fall back to a public-handle hash. */
internal object PrivateAccountIdentity {
    private const val URL = "https://aurelis-presence.ed0668822.workers.dev/v2/identity"
    private const val PINNED_PUBLIC_KEY = "031285222bfb804ab98b11e54bfb61771c14f29339e3e0083b24b1f023a4b847b2"
    private const val CONTEXT = "OPRFV1-\u0001-P256-SHA256"
    private val params by lazy { SECNamedCurves.getByName("secp256r1") }
    private val random = SecureRandom()
    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun text(value: String) = value.toByteArray(Charsets.UTF_8)
    private fun frame(bytes: ByteArray): ByteArray =
        byteArrayOf((bytes.size ushr 8).toByte(), bytes.size.toByte()) + bytes
    private fun scalar(bytes: ByteArray) = BigInteger(1, bytes).also {
        require(it < params.n)
    }
    private fun hScalar(bytes: ByteArray): BigInteger =
        OPRFHashToScalar(params.curve, SHA256Digest(), 128)
            .process(bytes, text("HashToScalar-" + CONTEXT))
    private fun point(bytes: ByteArray): ECPoint {
        require(bytes.size == 33 && (bytes[0].toInt() == 2 || bytes[0].toInt() == 3))
        return params.curve.decodePoint(bytes).also { require(!it.isInfinity && it.isValid) }
    }
    private fun encode(p: ECPoint) = p.normalize().getEncoded(true)
    internal fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    internal fun unhex(value: String, length: Int): ByteArray {
        require(value.length == length * 2 && value.all { it in '0'..'9' || it in 'a'..'f' })
        return ByteArray(length) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
    internal data class Blind(val input: ByteArray, val secret: BigInteger, val element: ByteArray)
    internal fun blind(input: ByteArray, secret: BigInteger? = null): Blind {
        val b = secret ?: generateSequence { BigInteger(params.n.bitLength(), random) }
            .first { it.signum() > 0 && it < params.n }
        require(b.signum() > 0 && b < params.n)
        val p = HashToEllipticCurve.getInstance(HashToCurveProfile.P256_XMD_SHA_256, "HashToGroup-" + CONTEXT)
            .hashToCurve(input)
        require(!p.isInfinity)
        return Blind(input, b, encode(p.multiply(b)))
    }
    internal fun finish(blind: Blind, publicKey: ByteArray, evaluated: ByteArray, proof: ByteArray): ByteArray {
        require(proof.size == 64)
        val b = point(publicKey)
        val c = scalar(proof.copyOfRange(0, 32))
        val s = scalar(proof.copyOfRange(32, 64))
        val x = point(blind.element)
        val y = point(evaluated)
        val seed = sha(frame(publicKey) + frame(text("Seed-" + CONTEXT)))
        val d = hScalar(frame(seed) + byteArrayOf(0, 0) + frame(blind.element) +
            frame(evaluated) + text("Composite"))
        val m = x.multiply(d)
        val z = y.multiply(d)
        require(!m.isInfinity && !z.isInfinity)
        val t2 = params.g.multiply(s).add(b.multiply(c))
        val t3 = m.multiply(s).add(z.multiply(c))
        require(!t2.isInfinity && !t3.isInfinity)
        val expected = hScalar(frame(publicKey) + frame(encode(m)) + frame(encode(z)) +
            frame(encode(t2)) + frame(encode(t3)) + text("Challenge"))
        require(c == expected)
        val unblinded = y.multiply(blind.secret.modInverse(params.n))
        return sha(frame(blind.input) + frame(encode(unblinded)) + text("Finalize"))
    }
    fun derive(client: OkHttpClient, stableProfileId: String): String? = runCatching {
        require(stableProfileId.isNotBlank() && stableProfileId.length <= 256)
        val request = blind(text("aurelis-youtube-profile-v1:" + stableProfileId))
        // The pinned public key is independent of the network response. Key rotation
        // requires an intentional client update; no weaker identity fallback.
        val body = JSONObject().put("blinded", hex(request.element)).toString()
        val http = Request.Builder().url(URL).post(body.toRequestBody("application/json".toMediaType())).build()
        client.newCall(http).execute().use { response ->
            require(response.isSuccessful)
            val result = JSONObject(response.body?.string() ?: error("Missing evaluation"))
            require(result.getString("publicKey") == PINNED_PUBLIC_KEY)
            hex(finish(request, unhex(PINNED_PUBLIC_KEY, 33),
                unhex(result.getString("evaluated"), 33), unhex(result.getString("proof"), 64)))
        }
    }.getOrNull()
}
