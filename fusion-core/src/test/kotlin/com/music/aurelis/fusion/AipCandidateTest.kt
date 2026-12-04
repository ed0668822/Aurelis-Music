// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AipCandidateTest {
    private fun sandbox(check: (Path) -> Unit) {
        val directory = Files.createTempDirectory("aurelis-aip")
        try { check(directory) } finally { directory.toFile().deleteRecursively() }
    }

    private fun archive(directory: Path, label: String): Pair<Path, AipExpectation> {
        val files = linkedMapOf("configuration.json" to "{}", "manifest.json" to "{\"id\":\"$label\"}")
        files["SHA256SUMS"] = files.entries.joinToString("\n", postfix = "\n") { (name, value) ->
            val bytes = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())
            "${bytes.joinToString("") { "%02x".format(it.toInt() and 255) }}  $name"
        }
        val path = directory.resolve("$label.aip")
        ZipOutputStream(Files.newOutputStream(path)).use { out ->
            for ((name, value) in files) {
                out.putNextEntry(ZipEntry(name))
                out.write(value.encodeToByteArray())
                out.closeEntry()
            }
        }
        return path to AipExpectation(hash(path), Files.size(path), files.values.sumOf { it.encodeToByteArray().size.toLong() })
    }

    @Test fun interruptedUpgradePreservesTheVerifiedGeneration() = sandbox { root ->
        val (first, expectation) = archive(root, "one")
        val (second, update) = archive(root, "two")
        val installer = AipInstaller(root.resolve("private"))
        val installed = installer.install(expectation) { Files.newInputStream(first) }
        assertEquals(installed, installer.install(expectation) { error("A valid payload should be reused") })
        assertFailsWith<IllegalStateException> { installer.install(update) { InputStream.nullInputStream() } }
        assertEquals(installed, installer.recoverActive())
        val newer = installer.install(update) { Files.newInputStream(second) }
        assertEquals(newer, installer.recoverActive())
        Files.writeString(newer.resolve("configuration.json"), "{corrupt}")
        assertEquals(installed, installer.recoverActive())
        assertEquals(newer, installer.install(update) { Files.newInputStream(second) })
        assertEquals(newer, installer.recoverActive())
    }

    @Test fun privateListeningDataRecoversLastGoodRevisionAndRequiresEraseConfirmation() = sandbox { root ->
        val profile = LocalProfile(root)
        profile.record(ListeningEvent("Artist", action = ListeningAction.FAVORITE, time = 1))
        profile.record(ListeningEvent("Artist", action = ListeningAction.SKIP, time = 2))
        assertEquals(2L, profile.read().revision)
        assertEquals(1, profile.read().observations().single().skips)
        Files.writeString(root.resolve("listening.json"), "corrupt")
        assertEquals(1L, profile.read().revision)
        assertEquals(1, profile.read().observations().single().rating)
        assertFailsWith<IllegalArgumentException> { profile.erase(false) }
        profile.erase(true)
        assertTrue(profile.read().events.isEmpty())
        assertNull(root.toFile().listFiles()?.firstOrNull())
    }

    @Test fun automaticModeHonorsDeviceConstraintsAndPlayback() {
        assertEquals(2, DeviceCapacity(12, 2048, hot = true).workers(Mode.AUTOMATIC))
        assertEquals(4, DeviceCapacity(6, 768).workers(Mode.AUTOMATIC))
        assertEquals(6, DeviceCapacity(12, 2048).workers(Mode.AUTOMATIC))
        Scheduler(2).use { scheduler ->
            scheduler.playback(true)
            assertFailsWith<CancellationException> { scheduler.submit(Priority.ANALYSIS, 1000) { true } }
            scheduler.playback(false)
            assertTrue(scheduler.await(scheduler.submit(Priority.ANALYSIS, 1000) { true }))
        }
    }
}
