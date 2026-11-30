// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis

import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.RestoreTransaction
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class BackupRestoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val legacy = """{"app":"aurelis","version":1,"settings":{},"listening":[]}"""

    @Test fun requiresAnExplicitEnvelopeAndValidContents() {
        val empty = Backup.parse(legacy)
        assertNull(empty.localProfileName)
        assertTrue(empty.listening.isEmpty())
        val month = """{"month":"2026-11"}"""
        for (invalid in listOf("{}", legacy.replace("\"settings\":{},", ""),
            legacy.replace("\"app\":\"aurelis\",", ""), legacy.replace("\"version\":1,", ""),
            legacy.replace(",\"listening\":[]", ""), legacy.replace("aurelis", "other"),
            legacy.replace(":1,", ":0,"), legacy.replace(":1,", ":2,"),
            legacy.replace("[]", "[$month,$month]"),
            legacy.replace("[]", """[{"month":"2026-13"}]"""),
            legacy.replace("{}", """{"volume":{"type":"int","value":"wrong"}}""")
        )) assertTrue(invalid, runCatching { Backup.parse(invalid) }.isFailure)
    }

    @Test fun streamedBackupAcceptsExactLimitAndRejectsLargerInput() {
        val bytes = legacy.encodeToByteArray()
        val limit = bytes.size.toLong()
        assertTrue(Backup.parseStream(bytes.inputStream(), limit).listening.isEmpty())
        assertTrue(runCatching { Backup.parseStream(bytes.inputStream(), limit - 1) }.isFailure)
        assertTrue(runCatching { Backup.parseStream((legacy + " ").byteInputStream(), limit) }.isFailure)
    }

    private fun populatedHistory() = folder.newFolder("listening").apply {
        File(this, "first.json").writeText("old data")
    }

    @Test fun interruptedStagingLeavesTheOriginalHistoryAndSettings() {
        val live = populatedHistory()
        val work = File(folder.root, "work")
        val tx = RestoreTransaction(live, work)
        tx.prepare()
        File(tx.staged, "first.json").writeText("staged month")
        // A second month could not be staged. No install or preference write has started.
        RestoreTransaction(live, work).recover { fail() }
        assertEquals("old data", File(live, "first.json").readText())
        assertFalse(work.exists())
    }

    @Test fun settingsFailureRestoresBothStores() {
        val live = populatedHistory()
        val tx = RestoreTransaction(live, File(folder.root, "work"))
        tx.prepare()
        File(tx.staged, "second.json").writeText("new data")
        var settings = "old"
        val failure = runCatching {
            tx.replace(settings, { settings = "new"; throw IOException("disk full") }, { settings = it })
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertEquals("old", settings)
        assertEquals("old data", File(live, "first.json").readText())
        assertFalse(File(live, "second.json").exists())
    }

    @Test fun restartRecoversAnInterruptedSwitchAndAllowsRetry() {
        val live = populatedHistory()
        val work = File(folder.root, "work")
        val tx = RestoreTransaction(live, work)
        tx.prepare()
        File(tx.staged, "second.json").writeText("new data")
        // An Error models abrupt process termination, bypassing ordinary exception rollback.
        var settings = "old"
        try {
            tx.replace(settings, { settings = "new"; throw InterruptedProcess() }, { fail() })
            fail()
        } catch (_: InterruptedProcess) { }
        val restarted = RestoreTransaction(live, work)
        restarted.recover { settings = it }
        restarted.recover { fail() }
        assertEquals("old", settings)
        assertEquals("old data", File(live, "first.json").readText())
        restarted.prepare()
        restarted.replace(settings, { settings = "new" }, { fail() })
        assertTrue(live.listFiles()!!.isEmpty())
        assertEquals("new", settings)
    }

    private class InterruptedProcess : Error()
}
