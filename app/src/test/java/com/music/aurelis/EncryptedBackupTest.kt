// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupEncryption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class EncryptedBackupTest {
    private val password = "Frase para mi copia número 1".toCharArray()
    private val payload = """{"app":"aurelis","version":1,"settings":{},"listening":[],"localProfileName":"Test Persona"}"""
        .encodeToByteArray()

    private fun encrypted() = ByteArrayOutputStream().also { out ->
        BackupEncryption.encrypt(out, password, 4096) { it.write(payload) }
    }.toByteArray()

    @Test
    fun sameBackupCanBeOpenedElsewhereAndExistingJsonStillWorks() {
        val ciphertext = encrypted()
        assertTrue(BackupEncryption.hasMagic(ciphertext.inputStream()))
        assertFalse(ciphertext.decodeToString().contains("Test Persona"))
        assertFalse(ciphertext.contentEquals(encrypted()))
        assertArrayEquals(payload, BackupEncryption.decrypt(ciphertext.inputStream(), password, 4096))
        val open = Backup.parseDocument(ciphertext.inputStream(), password)
        assertEquals("Test Persona", open.localProfileName)
        assertEquals(open, Backup.parseDocument(payload.inputStream()))
    }

    @Test
    fun noPreviewUntilPasswordAndTagVerified() {
        val ciphertext = encrypted()
        assertThrows(BackupEncryption.PasswordRequired::class.java) {
            Backup.parseDocument(ciphertext.inputStream())
        }
        assertThrows(BackupEncryption.AuthenticationFailed::class.java) {
            Backup.parseDocument(ciphertext.inputStream(), "A different passphrase".toCharArray())
        }
        assertThrows(BackupEncryption.AuthenticationFailed::class.java) {
            Backup.parseDocument(payload.inputStream(), password)
        }
        for (offset in listOf(8, 25, ciphertext.lastIndex)) {
            val edited = ciphertext.copyOf()
            edited[offset] = (edited[offset].toInt() xor 1).toByte()
            assertThrows(BackupEncryption.AuthenticationFailed::class.java) {
                Backup.parseDocument(edited.inputStream(), password)
            }
        }
        assertThrows(BackupEncryption.AuthenticationFailed::class.java) {
            Backup.parseDocument(ciphertext.copyOf(ciphertext.size - 1).inputStream(), password)
        }
    }

    @Test
    fun oversizedArchivesDoNotExportOrDecrypt() {
        assertThrows(IOException::class.java) {
            BackupEncryption.encrypt(ByteArrayOutputStream(), password, 4) { it.write(payload) }
        }
        assertThrows(IOException::class.java) {
            BackupEncryption.decrypt(encrypted().inputStream(), password, 4)
        }
    }
}
