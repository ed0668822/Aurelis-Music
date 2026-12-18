// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.playback.EqLayout
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Aui2EqAndCatalogTest {

    @Test
    fun eqEngineUsesZeroModelsAndProducesBounded10BandCurves() {
        for (preset in EqPresetId.entries) {
            val (resolvedPreset, curve) = Aui2EqEngine.resolveCurve(preset)
            assertEquals(EqLayout.SLOTS, curve.gainsDb.size)
            assertTrue(curve.gainsDb.all { it.isFinite() && it in -Aui2EqEngine.MAX_ADAPTIVE_GAIN_DB..Aui2EqEngine.MAX_ADAPTIVE_GAIN_DB })
            assertTrue(curve.preampDb.isFinite() && curve.preampDb <= 0f)
            assertTrue(resolvedPreset in EqPresetId.entries)
        }
        assertEquals(EqPresetId.ROCK, Aui2EqEngine.suggestPresetForTags(listOf("alternative rock", "guitar")))
        assertEquals(EqPresetId.ELECTRONIC, Aui2EqEngine.suggestPresetForTags(listOf("melodic techno", "synth")))
        assertEquals(EqPresetId.VOCAL_CLARITY, Aui2EqEngine.suggestPresetForTags(listOf("vocal", "acoustic")))
    }

    @Test
    fun bundledAutoMixModelsMatchPinnedSizesAndSha256Offline() {
        val assetsDir = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.isDirectory }
        requireNotNull(assetsDir) { "Could not locate app/src/main/assets directory" }

        val beatThis = File(assetsDir, "beat_this_final0_q8.onnx")
        val beatStatus = Aui2ModelCatalog.verifyFile(beatThis, Aui2ModelCatalog.spec(Aui2ModelId.BEAT_THIS_AUTOMIX))
        assertTrue("beat_this_final0_q8.onnx must be SHA-256 verified offline", beatStatus.isReady)
        assertEquals(Aui2ModelCatalog.BEAT_THIS_BYTES, beatStatus.actualBytes)
        assertEquals(Aui2ModelCatalog.BEAT_THIS_SHA256, beatStatus.actualSha256)

        val vocals = File(assetsDir, "vocals_umxhq_int8.onnx")
        val vocalStatus = Aui2ModelCatalog.verifyFile(vocals, Aui2ModelCatalog.spec(Aui2ModelId.VOCALS_UMXHQ_AUTOMIX))
        assertTrue("vocals_umxhq_int8.onnx must be SHA-256 verified offline", vocalStatus.isReady)
        assertEquals(Aui2ModelCatalog.VOCALS_UMXHQ_BYTES, vocalStatus.actualBytes)
        assertEquals(Aui2ModelCatalog.VOCALS_UMXHQ_SHA256, vocalStatus.actualSha256)
    }

    @Test
    fun catalogDefinesFiveStreamlinedModelsWithZeroEqModels() {
        assertEquals(5, Aui2ModelCatalog.specs.size)
        assertEquals(2, Aui2ModelCatalog.specs.count { it.reusedFromAutomix })
        assertTrue(Aui2ModelCatalog.specs.none { "eq" in it.fileName.lowercase() })
    }

    @Test
    fun stagedAui2OnnxModelsMatchPinnedSizesAndSha256Offline() {
        val stagingDir = listOf(
            File("aui2-models"),
            File("app/aui2-models"),
        ).firstOrNull { it.isDirectory }
        requireNotNull(stagingDir) { "Could not locate app/aui2-models directory" }

        val stagedIds = listOf(
            Aui2ModelId.CED_TINY,
            Aui2ModelId.BALANCED_MUSIC_RANKER,
        )
        for (id in stagedIds) {
            val spec = Aui2ModelCatalog.spec(id)
            val file = File(stagingDir, spec.fileName)
            val status = Aui2ModelCatalog.verifyFile(file, spec)
            if (file.isFile) {
                assertTrue("${spec.fileName} must be VERIFIED offline when staged", status.isReady)
                assertEquals(spec.exactBytes, status.actualBytes)
                assertEquals(spec.pinnedSha256, status.actualSha256)
            } else {
                // Lightweight on-demand builds host AUI 2.0 weights remotely instead of committing binaries.
                assertEquals(Aui2ArtifactState.NOT_PACKAGED, status.state)
            }
        }
    }

    @Test
    fun aui2ManifestMatchesCatalogPinsAndOnDemandContract() {
        val noticesDir = listOf(
            File("model-notices/aui2"),
            File("app/model-notices/aui2"),
        ).firstOrNull { it.isDirectory }
        requireNotNull(noticesDir) { "Could not locate app/model-notices/aui2 directory" }

        val manifestFile = File(noticesDir, "manifest.json")
        val noticesFile = File(noticesDir, "NOTICES.txt")
        assertTrue("manifest.json must exist", manifestFile.isFile)
        assertTrue("NOTICES.txt must exist", noticesFile.isFile)

        val root = Json.parseToJsonElement(manifestFile.readText()).jsonObject
        val schema = root["schema"]?.jsonPrimitive?.content
        assertTrue(
            "Unexpected AUI 2.0 manifest schema: $schema",
            schema in setOf("aurelis-aui2-catalog-v1", "aurelis-aui2-catalog-v2"),
        )
        assertEquals("on_demand_remote", root["mode"]?.jsonPrimitive?.content)

        val modelsByFile = root["models"]!!.jsonArray.associate { element ->
            val obj = element.jsonObject
            obj["file"]!!.jsonPrimitive.content to obj
        }
        assertEquals(Aui2ModelCatalog.specs.size, modelsByFile.size)
        for (spec in Aui2ModelCatalog.specs) {
            val entry = modelsByFile[spec.fileName]
            assertNotNull("Manifest missing entry for ${spec.fileName}", entry)
            assertEquals(spec.exactBytes, entry!!["exact_bytes"]!!.jsonPrimitive.long)
            assertEquals(spec.pinnedSha256, entry["sha256"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun bundledKaraokeStemsModelMatchesPinnedSizeAndSha256Offline() {
        val assetsDir = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        ).firstOrNull { it.isDirectory }
        requireNotNull(assetsDir) { "Could not locate app/src/main/assets directory" }

        val stems = File(assetsDir, "stems_scnet_q8.onnx")
        assertTrue("stems_scnet_q8.onnx must be bundled in app/src/main/assets", stems.isFile)
        assertEquals(26_844_182L, stems.length())
        assertEquals(
            "2b7ea1b451dc18a4c51d25ffbd4e4b3d4570bd9a1798425ba421f05b29abede5",
            Aui2ModelCatalog.sha256Of(stems),
        )
    }

    @Test
    fun toolExecutorDispatchesPlaybackControlAndAutoPlayRefreshBindings() {
        val seenActions = mutableListOf<PlaybackAction>()
        var autoPlayRefreshed = false
        Aui2ToolExecutor.updateBindings { prev ->
            prev.copy(
                onPlaybackControl = { call ->
                    seenActions += call.action
                    true
                },
                onAutoPlayRefresh = {
                    autoPlayRefreshed = true
                    true
                },
            )
        }

        kotlinx.coroutines.runBlocking {
            for (action in PlaybackAction.entries) {
                val decision = Aui2RouteDecision(
                    call = Aui2ToolCall.PlaybackControl(action = action),
                    path = UnifiedExecutionPath.DETERMINISTIC_RULES,
                    latencyMs = 0.2,
                    backend = "test",
                )
                val res = Aui2ToolExecutor.execute(decision)
                assertTrue("Expected PlaybackControl($action) to execute", res.executed)
            }
            val apDecision = Aui2RouteDecision(
                call = Aui2ToolCall.AutoPlaySelectNext(seedTrackId = "track-1"),
                path = UnifiedExecutionPath.DETERMINISTIC_RULES,
                latencyMs = 0.2,
                backend = "test",
            )
            val apRes = Aui2ToolExecutor.execute(apDecision)
            assertTrue("Expected AutoPlaySelectNext binding to execute", apRes.executed)
        }
        assertEquals(PlaybackAction.entries, seenActions)
        assertTrue(autoPlayRefreshed)
    }

    @Test
    fun catalogSummaryReportsFourVerifiedSpecialistsWhenBrainModelIsNotPackaged() {
        val statuses = Aui2ModelCatalog.specs.associate { spec ->
            val state = if (spec.id == Aui2ModelId.SMOLLM2_135M_INSTRUCT) {
                Aui2ArtifactState.NOT_PACKAGED
            } else {
                Aui2ArtifactState.VERIFIED
            }
            spec.id to Aui2ModelStatus(
                spec = spec,
                state = state,
                actualBytes = if (state == Aui2ArtifactState.VERIFIED) spec.exactBytes else null,
            )
        }
        val summary = Aui2ModelCatalog.summarize(statuses)
        assertEquals(4, summary.verifiedCount)
        assertEquals(5, summary.totalCount)
        assertTrue(summary.allSpecialistsReady)
        assertEquals(false, summary.brainModelReady)
        assertEquals(listOf(Aui2ModelId.SMOLLM2_135M_INSTRUCT), summary.missingModelIds)
    }
}
