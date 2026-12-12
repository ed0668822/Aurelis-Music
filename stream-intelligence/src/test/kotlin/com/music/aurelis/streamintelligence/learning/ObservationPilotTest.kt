// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.learning

import com.music.aurelis.streamintelligence.validation.AudioValidationEngine
import com.music.aurelis.streamintelligence.validation.Evidence
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObservationPilotTest {
    @Test
    fun collectsOnlyOptedInApprovedTerminalAudioAndRequiresExplicitExport() {
        val directory = Files.createTempDirectory("asi-pilot-test").toFile()
        try {
            val provider = "innertubex"
            var approved = emptyMap<String, String>()
            val pilot = ObservationPilot(directory) { id, version -> approved[id] == version }
            val sample = PilotSample(provider, "fixture", UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), List(64) { 0.0 }, resolveMs = 150, requestStartedMs = 100)
            val audio = AudioValidationEngine()
            Evidence.entries.forEach(audio::record)
            assertFalse(pilot.record(sample, audio.snapshot()))
            audio.audioPositionAdvancing()
            audio.sample(400, 0, playing = true)
            audio.sample(900, 500, playing = true)
            audio.finish()
            assertFalse(pilot.record(sample, audio.snapshot()))
            pilot.enabled = true
            assertFalse(pilot.record(sample, audio.snapshot()))
            approved = mapOf(provider to "other-version")
            assertFalse(pilot.record(sample, audio.snapshot()))
            approved = mapOf(provider to "fixture")
            assertTrue(pilot.record(sample, audio.snapshot()))
            assertFalse(pilot.record(sample, audio.snapshot()))
            assertEquals(1, pilot.count())
            directory.resolve("pilot-draft-v1.jsonl").appendText("{incomplete")
            val reopened = ObservationPilot(directory) { id, version -> approved[id] == version }
            reopened.enabled = true
            assertEquals(1, reopened.count())
            assertFalse(reopened.record(sample, audio.snapshot()))
            val next = sample.copy(attemptId = UUID.randomUUID())
            assertTrue(reopened.record(next, audio.snapshot()))
            assertEquals(2, reopened.count())
            val output = ByteArrayOutputStream()
            assertTrue(reopened.export(output))
            assertTrue(output.toString(Charsets.UTF_8).contains("\"labels\":[1, 150, 800, 0"))
            assertFalse(reopened.clear(confirmed = false))
            assertTrue(reopened.clear(confirmed = true))
            assertEquals(0, reopened.count())
        } finally {
            directory.deleteRecursively()
        }
    }
}
