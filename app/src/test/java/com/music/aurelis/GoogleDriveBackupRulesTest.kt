// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupEncryption
import com.music.aurelis.data.stats.BackupScope
import com.music.aurelis.data.stats.drive.GoogleDriveAuthManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GoogleDriveBackupRulesTest {

    private fun resolveAppFile(relative: String): File {
        val direct = File(relative)
        if (direct.exists()) return direct
        val fromRoot = File("app/$relative")
        if (fromRoot.exists()) return fromRoot
        error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun driveSecurePrefsExcludedFromAutoBackupAndDeviceTransfer() {
        val expectedPrefFile = "${GoogleDriveAuthManager.SECURE_PREFS_NAME}.xml"
        val backupRules = resolveAppFile("src/main/res/xml/backup_rules.xml").readText()
        val extractionRules = resolveAppFile("src/main/res/xml/data_extraction_rules.xml").readText()
        assertTrue("backup_rules.xml must exclude $expectedPrefFile", backupRules.contains(expectedPrefFile))
        val occurrences = Regex(Regex.escape(expectedPrefFile)).findAll(extractionRules).count()
        assertTrue(
            "data_extraction_rules.xml must exclude $expectedPrefFile in both cloud-backup and device-transfer",
            occurrences >= 2,
        )
    }

    @Test
    fun proguardKeepsWorkManagerListenableWorkerConstructors() {
        val proguard = resolveAppFile("proguard-rules.pro").readText()
        assertTrue(
            "proguard-rules.pro must keep ListenableWorker constructors for WorkManager",
            proguard.contains("extends androidx.work.ListenableWorker"),
        )
    }

    @Test
    fun backupFileSchemaV1RemainsBackwardsCompatibleWithOptionalFields() {
        val legacyJson = """{"app":"aurelis","version":1,"settings":{},"listening":[]}"""
        val legacy = Backup.parse(legacyJson)
        assertNull(legacy.deviceModel)
        assertNull(legacy.localPlaylistsJson)
        assertNull(legacy.offlinePlaylistsJson)
        assertNull(legacy.intelligenceMemoryJson)

        val extendedJson = """{
            "app":"aurelis",
            "version":1,
            "settings":{},
            "listening":[],
            "localProfileName":"User",
            "deviceModel":"Google Pixel",
            "localPlaylistsJson":"[]",
            "offlinePlaylistsJson":"[]",
            "intelligenceMemoryJson":"{}"
        }"""
        val extended = Backup.parse(extendedJson)
        assertEquals("Google Pixel", extended.deviceModel)
        assertEquals("[]", extended.localPlaylistsJson)
        assertEquals("[]", extended.offlinePlaylistsJson)
        assertEquals("{}", extended.intelligenceMemoryJson)

        assertThrows(BackupEncryption.AuthenticationFailed::class.java) {
            Backup.parseDocument(legacyJson.byteInputStream(), password = null, requireEncrypted = true)
        }
    }

    @Test
    fun passphraseBoundsAndBackupScopeSelectionWorkAsExpected() {
        assertEquals(8, Backup.MIN_PASSPHRASE_LENGTH)
        assertEquals(128, Backup.MAX_PASSPHRASE_LENGTH)
        assertTrue(BackupScope.ALL.hasAnySelection())
        assertFalse(
            BackupScope(
                includeHistoryAndMinutes = false,
                includePlaylistsAndAlbums = false,
                includeLikes = false,
                includeSettings = false,
                includeIntelligenceProfile = false,
            ).hasAnySelection(),
        )
    }
}
