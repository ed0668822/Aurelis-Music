// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A portable, password-protected envelope. The original BackupFile schema stays unchanged. */
internal object BackupEncryption {
    private val magic = "AURLBAK1".encodeToByteArray()
    private const val saltSize = 16
    private const val nonceSize = 12
    private const val tagSize = 16
    private const val iterations = 600_000
    private val random = SecureRandom()

    class PasswordRequired : IOException()
    class AuthenticationFailed : IOException()

    fun hasMagic(input: InputStream): Boolean {
        val prefix = ByteArray(magic.size)
        return try {
            DataInputStream(input).readFully(prefix)
            prefix.contentEquals(magic)
        } catch (_: EOFException) {
            false
        }
    }

    fun encrypt(target: OutputStream, password: CharArray, maxBytes: Int, writeBody: (OutputStream) -> Unit) {
        val salt = ByteArray(saltSize).also(random::nextBytes)
        val nonce = ByteArray(nonceSize).also(random::nextBytes)
        val header = magic + salt + nonce
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, header)
        target.write(header)
        var written = 0
        val body = object : OutputStream() {
            override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                if (length > maxBytes - written) throw IOException("Backup exceeds the import limit")
                written += length
                cipher.update(bytes, offset, length)?.let { target.write(it) }
            }
        }
        writeBody(body)
        target.write(cipher.doFinal())
    }

    /** Verify every byte, including the authentication tag, before returning any plaintext. */
    fun decrypt(input: InputStream, password: CharArray, maxBytes: Int): ByteArray {
        val data = DataInputStream(input)
        val header = ByteArray(magic.size + saltSize + nonceSize)
        try {
            data.readFully(header)
        } catch (_: EOFException) {
            throw AuthenticationFailed()
        }
        require(header.copyOfRange(0, magic.size).contentEquals(magic)) { "Unsupported backup format" }
        val salt = header.copyOfRange(magic.size, magic.size + saltSize)
        val nonce = header.copyOfRange(magic.size + saltSize, header.size)
        val ciphertext = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val remaining = maxBytes + tagSize - ciphertext.size()
            val read = data.read(buffer, 0, minOf(buffer.size, remaining + 1))
            if (read < 0) break
            if (read > remaining) throw IOException("Backup exceeds the import limit")
            ciphertext.write(buffer, 0, read)
        }
        if (ciphertext.size() < tagSize) throw AuthenticationFailed()
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, nonce, header).doFinal(ciphertext.toByteArray())
        } catch (_: AEADBadTagException) {
            throw AuthenticationFailed()
        }
    }

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray, header: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val keyBytes = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(tagSize * 8, nonce))
                updateAAD(header)
            }
        } finally {
            keyBytes.fill(0)
        }
    }
}
