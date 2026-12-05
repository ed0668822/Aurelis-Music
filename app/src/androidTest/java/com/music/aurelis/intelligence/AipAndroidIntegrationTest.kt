// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence

import android.os.Process
import com.github.luben.zstd.ZstdOutputStream
import com.music.aurelis.fusion.AipExpectation
import com.music.aurelis.fusion.AipInstaller
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.fusion.Evidence
import com.music.aurelis.fusion.Task
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AipAndroidIntegrationTest {
    @Test
    fun usesTheVerifiedPackageAndRunsEqWithoutTakingOverPlayback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = AndroidFusionCore.refresh(context, verifyAgain = true)
        check(state.verifiedCurrent) { "Bundled AIP installation failed: ${state.stage}: ${state.failure}" }
        assertEquals(true, state.archiveValid)
        val verified = checkNotNull(state.verifiedRoot)
        assertTrue(Process.is64Bit())
        assertEquals(verified, AndroidFusionCore.refresh(context).verifiedRoot)
        val layout = listOf("beat/beat.onnx", "yamnet/yamnet.onnx", "pitch/nmp.onnx", "musicnn/musicnn.onnx",
            "whisper/encoder.onnx", "whisper/decoder.onnx", "ced/ced.onnx", "ranker/ranker.onnx",
            "fusion/fusion.onnx", "eq/eq.onnx")
        assertEquals(55_881_316, AndroidFusionCore.PARAMETERS)
        assertTrue(layout.all { path -> verified.resolve(path).toFile().let { it.isFile && it.length() > 0L } })
        assertTrue(ApprovedRankingStore.file(context).isFile)
        AndroidFusionCore.checkOnnx()
        assertFalse(AndroidFusionCore.onnxState.value.version.isNullOrBlank())
        val rate = 16_000
        val pcm = FloatArray(rate) { (0.2 * sin(2 * PI * 440 * it / rate)).toFloat() }
        AndroidFusionCore.playback(context, false)
        try {
            val eq = AndroidFusionCore.analyze(context, pcm, rate, Task.EQ) as Evidence.Equalization
            assertEquals("Aurelis Neural EQ FP32", eq.method)
            assertTrue(eq.gainsDb.size == 7 && eq.gainsDb.all { it.isFinite() && it in -6.0..6.0 })
            assertTrue(eq.preampDb <= 0.0)
            assertTrue(AndroidFusionCore.residentParameters() >= 503_303L)
            assertTrue(AndroidFusionCore.onnxState.value.sessionReady)
            val inference = AndroidFusionCore.onnxState.value.lastInferenceMs
            assertTrue(inference != null && inference > 0L)
            AndroidFusionCore.analyze(context, pcm, rate, Task.EQ)
            assertEquals(inference, AndroidFusionCore.onnxState.value.lastInferenceMs)
            assertTrue("Packaged CED, ranker and EQ diagnostic must run", AndroidFusionCore.runDiagnostic(context))
            assertTrue((AndroidFusionCore.latencyMs.value ?: 0.0) > 0.0)
            assertNull(AndroidFusionCore.onnxState.value.initializationFailure)
            assertNull(AndroidFusionCore.onnxState.value.inferenceFailure)
            assertNull(AndroidFusionCore.onnxState.value.deferred)
            assertFalse(AndroidFusionCore.isProcessing.value)
            assertNull(AndroidFusionCore.analyze(context, floatArrayOf(Float.NaN), rate, Task.EQ))
            assertNull(AndroidFusionCore.analyze(context, pcm, 0, Task.EQ))

            // Lightweight Fusion is allowed only with real playback headroom.
            val enabled = AppSettings.intelligenceEnabled.value
            try {
                AppSettings.setIntelligenceEnabled(true)
                AndroidFusionCore.playback(context, requested = true, urgent = false)
                val uses = AndroidFusionCore.successfulInferenceCalls.value
                assertTrue(AndroidFusionCore.runReadinessProbe(context))
                assertEquals("Synthetic readiness must not count as a music use", uses,
                    AndroidFusionCore.successfulInferenceCalls.value)
                AndroidFusionCore.observeApproved(context, FloatArray(256) { 0.0625f })
                withTimeout(10_000L) {
                    while (AndroidFusionCore.successfulInferenceCalls.value <= uses ||
                        AndroidFusionCore.isProcessing.value) delay(25L)
                }
                assertNull(AndroidFusionCore.analyze(context, pcm, rate, Task.EQ))
                assertFalse(AndroidFusionCore.runDiagnostic(context))
                AndroidFusionCore.playback(context, requested = true, urgent = true)
                assertFalse(AndroidFusionCore.runReadinessProbe(context))
                assertEquals(AndroidFusionCore.Deferred.PLAYBACK, AndroidFusionCore.onnxState.value.deferred)
            } finally {
                AppSettings.setIntelligenceEnabled(enabled)
            }
        } finally {
            AndroidFusionCore.playback(context, true)
        }
        val lastInference = AndroidFusionCore.onnxState.value.lastInferenceMs
        assertEquals(null, AndroidFusionCore.analyze(context, pcm, rate, Task.EQ))
        assertFalse("Diagnostics must not compete with playback", AndroidFusionCore.runDiagnostic(context))
        assertEquals(AndroidFusionCore.Deferred.PLAYBACK, AndroidFusionCore.onnxState.value.deferred)
        assertEquals(lastInference, AndroidFusionCore.onnxState.value.lastInferenceMs)
        assertFalse(AndroidFusionCore.isProcessing.value)
        assertFalse(verified.resolve("configuration.json").toFile().readText()
            .contains(Regex("\"neural_ranking_enabled\"\\s*:\\s*true")))
    }

    @Test
    fun pausedLearningKeepsTasteButRejectsStaleAndDisabledListeningEvents() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        IntelligenceMemory.init(context)
        val enabled = AppSettings.intelligenceEnabled.value
        val song = Song("fusion-learning-${System.nanoTime()}", "Fusion test", "Test artist", null)
        try {
            AppSettings.setIntelligenceEnabled(true)
            IntelligenceMemory.play(song)
            val learned = IntelligenceMemory.snapshot.value
            val row = checkNotNull(learned.tracks[song.videoId])
            assertEquals(1, row.plays)
            AppSettings.setIntelligenceEnabled(false)
            IntelligenceMemory.play(song)
            IntelligenceMemory.rate(song, -1)
            val paused = IntelligenceMemory.snapshot.value
            assertEquals(row, paused.tracks[song.videoId])
            assertTrue(paused.resetEpoch > learned.resetEpoch)
            AppSettings.setIntelligenceEnabled(true)
            IntelligenceMemory.play(song, expectedEpoch = learned.resetEpoch)
            assertEquals(row, IntelligenceMemory.snapshot.value.tracks[song.videoId])
            IntelligenceMemory.play(song, expectedEpoch = IntelligenceMemory.snapshot.value.resetEpoch)
            assertEquals(2, IntelligenceMemory.snapshot.value.tracks[song.videoId]?.plays)
        } finally {
            IntelligenceMemory.editRememberedTrack(song.videoId, null)
            AppSettings.setIntelligenceEnabled(enabled)
        }
    }

    @Test
    fun installsBundledAipIntoAnEmptyPrivateStore() {
        withPrivateStore { store ->
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val stages = mutableListOf<AipInstaller.Stage>()
            val result = AipInstaller(store).install(AndroidFusionCore.expectation, onStage = { stages.add(it) }) {
                context.assets.open(AndroidFusionCore.ASSET)
            }
            assertTrue(stages.containsAll(listOf(AipInstaller.Stage.ARCHIVE, AipInstaller.Stage.EXTRACT, AipInstaller.Stage.PAYLOAD)))
            assertEquals(result, AipInstaller(store).recoverActive(AndroidFusionCore.expectation))
            assertFalse(Files.exists(store.resolve("stage-${AndroidFusionCore.SHA256}")))
        }
    }

    @Test
    fun keepsPreviousVersionWhenUpdateFailsAndRecoversAfterCorruption() {
        withPrivateStore { store ->
            val preserved = store.parent.resolve("user-data")
            Files.write(preserved, byteArrayOf(7))
            val installer = AipInstaller(store)
            val first = packageFixture("first")
            val second = packageFixture("second")
            val previous = installer.install(first.first) { first.second.inputStream() }
            val rejected = runCatching { installer.install(second.first) { first.second.inputStream() } }
            assertTrue(rejected.isFailure)
            assertEquals(previous, installer.recoverActive(second.first))

            val current = installer.install(second.first) { second.second.inputStream() }
            assertEquals(current, installer.recoverActive(second.first))
            val staging = Files.createDirectory(store.resolve("stage-${second.first.sha256}"))
            Files.write(staging.resolve("interrupted"), byteArrayOf(1))
            Files.write(current.resolve("manifest.json"), "damaged".toByteArray())
            assertEquals(previous, installer.recoverActive(second.first))
            val restored = installer.install(second.first) { second.second.inputStream() }
            assertEquals(current, restored)
            assertEquals(current, installer.recoverActive(second.first))
            assertFalse(Files.exists(staging))
            assertEquals(7, Files.readAllBytes(preserved)[0].toInt())

            // Modifying both a file and its local checksum does not bypass the signed release manifest.
            val manifest = current.resolve("manifest.json")
            val original = sha256(Files.readAllBytes(manifest))
            val forged = "forged".toByteArray()
            Files.write(manifest, forged)
            val sums = current.resolve("SHA256SUMS")
            Files.write(sums, sums.toFile().readText().replace(original, sha256(forged)).toByteArray())
            assertEquals(previous, installer.recoverActive(second.first))
        }
    }

    private fun withPrivateStore(test: (Path) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val parent = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "aip-test-")
        try {
            test(parent.resolve("models"))
        } finally {
            parent.toFile().deleteRecursively()
        }
    }

    private fun packageFixture(value: String): Pair<AipExpectation, ByteArray> {
        val payload = linkedMapOf(
            "manifest.json" to value.toByteArray(),
            "configuration.json" to "{}".toByteArray(),
        )
        val sums = payload.entries.joinToString("\n", postfix = "\n") { (name, bytes) ->
            "${sha256(bytes)}  $name"
        }.toByteArray()
        payload["SHA256SUMS"] = sums
        val output = ByteArrayOutputStream()
        TarArchiveOutputStream(ZstdOutputStream(output)).use { tar ->
            for ((name, bytes) in payload) {
                tar.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        val bytes = output.toByteArray()
        return AipExpectation(sha256(bytes), bytes.size.toLong(), payload.values.sumOf { it.size.toLong() }, sha256(sums)) to bytes
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
}
