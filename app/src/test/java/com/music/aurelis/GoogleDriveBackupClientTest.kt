// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupEncryption
import com.music.aurelis.data.stats.drive.DriveBackupMetadata
import com.music.aurelis.data.stats.drive.DriveBackupStorageLocation
import com.music.aurelis.data.stats.drive.DriveInsufficientScopeException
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
import org.junit.Assert.assertNull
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
    fun multipartUploadSendsEncryptedPayloadAndOpaqueAppProperties() {
        val ciphertext = encryptedPayload()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"id":"file_123","name":"Aurelis-Recovery.aurelisbackup","modifiedTime":"2026-12-13T10:00:00Z","size":"${ciphertext.size}","appProperties":{"container":"aurelis_recovery","format":"AURLBAK1"}}""",
                ),
        )

        val meta = client.uploadBackup(
            accessToken = "tok_abc",
            fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
            encryptedBytes = ciphertext,
            appProperties = mapOf("container" to "aurelis_recovery", "format" to "AURLBAK1"),
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.path!!.contains("uploadType=multipart"))
        assertEquals("Bearer tok_abc", recorded.getHeader("Authorization"))
        val rawBody = recorded.body.readByteArray()
        val bodyText = rawBody.decodeToString()
        assertTrue(bodyText.contains("appDataFolder"))
        assertTrue(bodyText.contains("Aurelis-Recovery.aurelisbackup"))
        assertTrue(bodyText.contains("AURLBAK1"))
        assertEquals("file_123", meta.id)
        assertEquals("aurelis_recovery", meta.appProperties["container"])
        assertEquals(DriveBackupStorageLocation.HIDDEN_APP_DATA, meta.storageLocation)
    }

    @Test
    fun ensureVisibleBackupFolderReusesExistingOrCreatesAurelisBackupsFolder() {
        // 1) Reuses existing folder
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"files":[{"id":"folder_existing","name":"Aurelis Backups"}]}"""),
        )
        assertEquals("folder_existing", client.ensureVisibleBackupFolder("tok_folder"))
        val lookupReq = server.takeRequest()
        assertTrue(lookupReq.path!!.contains("spaces=drive"))

        // 2) Creates folder when absent
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[]}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"folder_new","name":"Aurelis Backups"}"""),
        )
        assertEquals("folder_new", client.ensureVisibleBackupFolder("tok_folder"))
        server.takeRequest() // empty lookup
        val createReq = server.takeRequest()
        assertEquals("POST", createReq.method)
        val createBody = createReq.body.readUtf8()
        assertTrue(createBody.contains("Aurelis Backups"))
        assertTrue(createBody.contains(GoogleDriveBackupClient.DRIVE_FOLDER_MIME_TYPE))
    }

    @Test
    fun uploadBackupToVisibleFolderParsesWebViewLinkAndSha256() {
        val ciphertext = encryptedPayload()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"id":"vis_456","name":"Aurelis-Recovery.aurelisbackup","modifiedTime":"2026-12-17T06:00:00Z","size":"${ciphertext.size}","webViewLink":"https://drive.google.com/file/d/vis_456/view","sha256Checksum":"a8f491c2deadbeef","appProperties":{"container":"aurelis_recovery","format":"AURLBAK1"}}""",
                ),
        )

        val meta = client.uploadBackup(
            accessToken = "tok_vis",
            fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
            encryptedBytes = ciphertext,
            appProperties = mapOf("container" to "aurelis_recovery", "format" to "AURLBAK1"),
            parentFolderId = "folder_new",
        )

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        val bodyText = recorded.body.readByteArray().decodeToString()
        assertTrue(bodyText.contains("folder_new"))
        assertEquals("vis_456", meta.id)
        assertEquals("https://drive.google.com/file/d/vis_456/view", meta.webViewLink)
        assertEquals("a8f491c2deadbeef", meta.sha256Checksum)
        assertEquals(DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER, meta.storageLocation)
    }

    @Test
    fun listVisibleBackupsParsesDriveSpaceMetadataAndThrowsOn403() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"files":[{"id":"vis_1","name":"Aurelis-Recovery.aurelisbackup","modifiedTime":"2026-12-17T06:10:00Z","size":"304128","webViewLink":"https://drive.google.com/file/d/vis_1/view","sha256Checksum":"abc123"}]}""",
                ),
        )
        val list = client.listVisibleBackups("tok_vis", folderId = "folder_1")
        val req = server.takeRequest()
        assertTrue(req.path!!.contains("spaces=drive"))
        assertEquals(1, list.size)
        assertEquals("vis_1", list.first().id)
        assertEquals("abc123", list.first().sha256Checksum)
        assertEquals(DriveBackupStorageLocation.VISIBLE_DRIVE_FOLDER, list.first().storageLocation)

        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        assertThrows(DriveInsufficientScopeException::class.java) {
            client.listVisibleBackups("tok_legacy_only")
        }
    }

    @Test
    fun verifyRemoteBackupReturnsMetadataOrNullWhenMissingOrTrashed() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"id":"vis_1","name":"Aurelis-Recovery.aurelisbackup","modifiedTime":"2026-12-17T06:10:00Z","size":"304128","webViewLink":"https://drive.google.com/file/d/vis_1/view","sha256Checksum":"abc123","trashed":false}""",
                ),
        )
        val ok = client.verifyRemoteBackup("tok_v", "vis_1")
        assertEquals("vis_1", ok?.id)
        assertEquals("abc123", ok?.sha256Checksum)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id":"vis_1","name":"Aurelis-Recovery.aurelisbackup","trashed":true}"""),
        )
        assertNull(client.verifyRemoteBackup("tok_v", "vis_1"))

        server.enqueue(MockResponse().setResponseCode(404).setBody("{}"))
        assertNull(client.verifyRemoteBackup("tok_v", "vis_missing"))
    }

    @Test
    fun listBackupsParsesAppDataFolderMetadataAndResolvesSingleContainer() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"files":[{"id":"f_legacy","name":"aurelis-cloud-backup.aurelisbackup","modifiedTime":"2026-12-12T11:00:00Z","size":"256"},{"id":"f_new","name":"Aurelis-Recovery.aurelisbackup","modifiedTime":"2026-12-13T11:00:00Z","size":"512","appProperties":{"container":"aurelis_recovery"}}]}""",
                ),
        )

        val list = client.listBackups("tok_list")
        val req = server.takeRequest()
        assertTrue(req.path!!.contains("spaces=appDataFolder"))
        assertEquals(2, list.size)
        val resolved = client.findRecoveryContainer(list)
        assertEquals("f_new", resolved?.id)
        assertEquals(512L, resolved?.sizeBytes)

        // Falls back cleanly to legacy container when canonical name is not yet present.
        val legacyOnly = listOf(
            DriveBackupMetadata("f_legacy", GoogleDriveBackupClient.LEGACY_BACKUP_FILENAME, null, 256L),
        )
        assertEquals("f_legacy", client.findRecoveryContainer(legacyOnly)?.id)
    }

    @Test
    fun deleteBackupIssuesAuthenticatedDeleteAndTreats404AsIdempotent() {
        server.enqueue(MockResponse().setResponseCode(204))
        client.deleteBackup("tok_del", "f_del")
        val req = server.takeRequest()
        assertEquals("DELETE", req.method)
        assertTrue(req.path!!.endsWith("/files/f_del"))
        assertEquals("Bearer tok_del", req.getHeader("Authorization"))

        server.enqueue(MockResponse().setResponseCode(404))
        client.deleteBackup("tok_del", "f_missing")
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
                fileName = GoogleDriveBackupClient.DEFAULT_BACKUP_FILENAME,
                encryptedBytes = plaintextJson,
            )
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun fetchStorageQuotaParsesUsageLimitAndAccountIdentity() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"storageQuota":{"limit":"16106127360","usage":"11918534246","usageInDrive":"8589934592","usageInDriveTrash":"1048576"},"user":{"emailAddress":"listener@example.com","displayName":"Aurelis Listener"}}""",
                ),
        )

        val quota = client.fetchStorageQuota("tok_about")
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertTrue(req.path!!.contains("/about"))
        assertTrue(req.path!!.contains("storageQuota"))
        assertEquals("Bearer tok_about", req.getHeader("Authorization"))
        assertEquals(16106127360L, quota.limitBytes)
        assertEquals(11918534246L, quota.usageBytes)
        assertEquals(74, quota.usagePercent())
        assertEquals("listener@example.com", quota.userEmail)
        assertEquals("Aurelis Listener", quota.userDisplayName)

        // Unlimited Workspace accounts omit storageQuota.limit
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"storageQuota":{"usage":"5368709120"},"user":{"emailAddress":"pro@workspace.test"}}"""),
        )
        val unlimited = client.fetchStorageQuota("tok_unlimited")
        assertNull(unlimited.limitBytes)
        assertNull(unlimited.usagePercent())
        assertEquals(5368709120L, unlimited.usageBytes)
        assertEquals("pro@workspace.test", unlimited.userEmail)
    }

    @Test
    fun unauthorizedResponsesThrowDriveUnauthorizedException() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        assertThrows(DriveUnauthorizedException::class.java) {
            client.listBackups("expired_tok")
        }
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        assertThrows(DriveUnauthorizedException::class.java) {
            client.fetchStorageQuota("expired_tok")
        }
    }
}
