// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.data.stats

import java.io.File

/** One private workspace on the same filesystem as the listening directory. */
internal class RestoreTransaction(private val live: File, private val work: File) {
    val staged = File(work, "new")
    private val previous = File(work, "previous")
    private val journal = File(work, "rollback.json")

    fun prepare() {
        check(!journal.exists()) { "An earlier restore still needs recovery" }
        check(!work.exists() || work.deleteRecursively())
        check(staged.mkdirs()) { "Could not prepare restore storage" }
    }

    fun replace(snapshot: String, applySettings: () -> Unit, undoSettings: (String) -> Unit) {
        check(live.isDirectory || live.mkdirs())
        val temp = File(work, "rollback.tmp")
        temp.outputStream().use { it.write(snapshot.toByteArray()); it.fd.sync() }
        check(temp.renameTo(journal))
        try {
            check(live.renameTo(previous)) { "Could not preserve the current history" }
            check(staged.renameTo(live)) { "Could not install the restored history" }
            applySettings()
            check(journal.delete()) { "Could not finish restore" }
        } catch (e: Exception) {
            recover(undoSettings)
            throw e
        }
        work.deleteRecursively()
    }

    fun recover(undoSettings: (String) -> Unit) {
        if (journal.isFile) {
            if (previous.exists()) {
                check(!live.exists() || live.deleteRecursively())
                check(previous.renameTo(live)) { "Could not recover previous history" }
            }
            undoSettings(journal.readText())
            check(journal.delete())
        }
        if (work.exists()) work.deleteRecursively()
    }
}
