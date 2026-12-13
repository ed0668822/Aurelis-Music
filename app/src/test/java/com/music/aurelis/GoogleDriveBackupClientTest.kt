// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupEncryption
import com.music.aurelis.data.stats.drive.DriveUnauthorizedException
import com.music.aurelis.data.stats.drive.GoogleDriveBackupClient
import com.music.aurelis.data.stats.drive.UnencryptedBackupRejectedException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream

class GoogleDriveBackupClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GoogleDriveBackupClient
    private val password = "Frase segura de prueba Drive 2026".toCharArray()
    private val plaintextJson =
        """{"app":"aurelis","version":1,"settings":{},"listening":[],"localProfileName":"Aurelis Tester"}"""
            .encodeToByteArray()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/drive/v3").toString()
        val upload = server.url("/upload/drive/v3").toString()
        client = GoogleDriveBackupClient(
            httpClient = OkHttpClient(),
            apiBaseUrl = base,
            uploadBaseUrl = upload,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun encryptedPayload(): ByteArray = ByteArrayOutputStream().also { out ->
        BackupEncryption.encrypt(out, password, 16_384) { it.write(plaintextJson) }
    }.toByteArray()

    @Test
    fun multipartUploadSendsEncryptedPayloadAndAppProperties() {
        val ciphertext = encryptedPayload()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"id":"file_123","name":"aurelis-cloud-backup.aurelisbackup","modifiedTime":"2026-12-13T10:00:00Z","size":"${ciphertext.size}","appProperties":{"schemaVersion":"1","months":"3"}}""",
                ),
        )

        val meta = client.uploadBackup(
            accessToken = "tok_abc",
            fileName = "aurelis-cloud-backup.aurelisbackup",
            encryptedBytes = ciphertext,
            appProperties = mapOf("schemaVersion" to "1", "months" to "3"),
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.path!!.contains("uploadType=multipart"))
        assertEquals("Bearer tok_abc", recorded.getHeader("Authorization"))
        val rawBody = recorded.body.readByteArray()
        val bodyText = rawBody.decodeToString()
        assertTrue(bodyText.contains("appDataFolder"))
        assertTrue(bodyText.contains("AURLBAK1"))
        assertEquals("file_123", meta.id)
        assertEquals("3", meta.appProperties["months"])
    }

    @Test
    fun listBackupsParsesAppDataFolderMetadata() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"files":[{"id":"f_new","name":"aurelis-cloud-backup.aurelisbackup","modifiedTime":"2026-12-13T11:00:00Z","size":"512","appProperties":{"months":"12"}}]}""",
                ),
        )

        val list = client.listBackups("tok_list")
        val req = server.takeRequest()
        assertTrue(req.path!!.contains("spaces=appDataFolder"))
        assertEquals(1, list.size)
        assertEquals("f_new", list[0].id)
        assertEquals(512L, list[0].sizeBytes)
        assertEquals("12", list[0].appProperties["months"])
    }

    @Test
    fun downloadEncryptedBackupRoundTripsAndRejectsPlaintext() {
        val ciphertext = encryptedPayload()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(ciphertext)),
        )
        val downloaded = client.downloadBackup("tok_dl", "f_1")
        assertArrayEquals(ciphertext, downloaded)
        val parsed = Backup.parseDocument(downloaded.inputStream(), password, requireEncrypted = true)
        assertEquals("Aurelis Tester", parsed.localProfileName)

        // Plaintext payload from remote server must be rejected immediately.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(plaintextJson)),
        )
        assertThrows(UnencryptedBackupRejectedException::class.java) {
            client.downloadBackup("tok_dl", "f_plain")
        }
    }

    @Test
    fun uploadRejectsPlaintextBeforeNetworkCall() {
        assertThrows(UnencryptedBackupRejectedException::class.java) {
            client.uploadBackup(
                accessToken = "tok_x",
                fileName = "aurelis-cloud-backup.aurelisbackup",
                encryptedBytes = plaintextJson,
            )
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun unauthorizedResponsesThrowDriveUnauthorizedException() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        assertThrows(DriveUnauthorizedException::class.java) {
            client.listBackups("expired_tok")
        }
    }
}
