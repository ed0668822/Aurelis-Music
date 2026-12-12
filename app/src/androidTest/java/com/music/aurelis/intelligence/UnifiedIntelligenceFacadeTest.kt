// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.data.lyrics.LyricsSource
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.unified.UnifiedExecutionPath
import com.music.aurelis.intelligence.unified.UnifiedStudentStage
import com.music.aurelis.streamintelligence.android.AsiExperimentalModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UnifiedIntelligenceFacadeTest {
    @Test
    fun unifiedFacadeWrapsAsiAndNeverFabricatesStudentReadiness() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val args = InstrumentationRegistry.getArguments()
        val runId = args.getString("aurelisRun") ?: "local"
        val previousEnabled = AppSettings.intelligenceEnabled.value
        try {
            AppSettings.setIntelligenceEnabled(true)
            val snapshot = AurelisUnifiedIntelligence.refresh(context)
            val verifiedCatalogState = AndroidFusionCore.state.value
            assertEquals(
                "approvedPackageReady must reflect AUI's verified catalog state, not require every optional specialist",
                verifiedCatalogState.verifiedCurrent,
                snapshot.approvedPackageReady,
            )
            val stagedManifest = java.io.File(context.applicationContext.noBackupFilesDir, "aurelis-unified/manifest.json")
            if (!stagedManifest.isFile) {
                assertEquals(UnifiedStudentStage.NOT_INSTALLED, snapshot.student.stage)
                assertFalse(snapshot.student.canServeProduction)
            } else {
                assertTrue(
                    snapshot.student.stage == UnifiedStudentStage.READY ||
                        snapshot.student.stage == UnifiedStudentStage.DEGRADED,
                )
                val probeVec = FloatArray(256) { idx -> if (idx == 0) 1f else 0f }
                val parity = AurelisUnifiedIntelligence.shadowCompareEmbedding(probeVec)
                assertTrue(parity != null && parity.cosineSimilarity.isFinite())
                if (snapshot.student.canServeProduction) {
                    val eq = AurelisUnifiedIntelligence.suggestAcousticEq(probeVec.toList())
                    assertEquals(UnifiedExecutionPath.UNIFIED_NEURAL, eq.path)
                    assertEquals(7, eq.value.size)
                    assertTrue(eq.value.all { it in -6f..6f })
                }
                android.util.Log.i(
                    "AurelisUnifiedBench",
                    "run=$runId stage=${snapshot.student.stage} precision=${snapshot.student.precision} " +
                        "promoted=${snapshot.student.promoted} cosine=${parity?.cosineSimilarity} " +
                        "studentLatencyMs=${parity?.latencyMs}",
                )
            }
            assertTrue(snapshot.computeLimit in 2..IntelligenceComputeBudget.MAX_THREADS)

            val routeKey = "source_unified_facade_test"
            val before = AurelisUnifiedIntelligence.scoreProviderRoute(routeKey)
            assertTrue(
                before.path == UnifiedExecutionPath.ASI_WRAPPED ||
                    (snapshot.student.canServeProduction && before.path == UnifiedExecutionPath.UNIFIED_NEURAL),
            )
            assertTrue(before.value.isFinite())

            AurelisUnifiedIntelligence.recordProviderOutcome(
                routeKey = routeKey,
                elapsedMs = 120L,
                succeeded = true,
                observedKbps = 320,
            )
            val stats = AurelisUnifiedIntelligence.providerRouteSnapshots()[routeKey]
            assertTrue(stats != null && stats.attempts >= 1 && stats.successes >= 1)

            assertEquals(
                AsiExperimentalModel.Result.PASSED,
                AurelisUnifiedIntelligence.runAsiSelfTest(context),
            )
        } finally {
            AppSettings.setIntelligenceEnabled(previousEnabled)
        }
    }

    @Test
    fun unifiedFacadeTracksConsumerLanesWithinThreadBudget() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val beforeDecisions = AurelisUnifiedIntelligence.decisionActivity.value[IntelligenceWorker.SEARCH]
            ?.get(DecisionMode.RULES) ?: 0L
        val beforeActivity = AurelisUnifiedIntelligence.workerActivity.value[IntelligenceWorker.SEARCH] ?: 0L

        AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.SEARCH, DecisionMode.RULES)
        AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.SEARCH)

        val afterDecisions = AurelisUnifiedIntelligence.decisionActivity.value[IntelligenceWorker.SEARCH]
            ?.get(DecisionMode.RULES) ?: 0L
        val afterActivity = AurelisUnifiedIntelligence.workerActivity.value[IntelligenceWorker.SEARCH] ?: 0L
        assertTrue(afterDecisions > beforeDecisions)
        assertTrue(afterActivity > beforeActivity)

        val selected = AurelisUnifiedIntelligence.selectedAcousticThreads(context, 4)
        assertTrue(selected in 1..IntelligenceComputeBudget.MAX_THREADS)
        assertEquals(null, AurelisUnifiedIntelligence.shadowCompareEmbedding(FloatArray(256)))
    }

    @Test
    fun unifiedFacadeRanksLyricsAndMusicProvidersDynamically() {
        val previousEnabled = AppSettings.intelligenceEnabled.value
        try {
            AppSettings.setIntelligenceEnabled(true)
            repeat(3) {
                AurelisUnifiedIntelligence.recordLyricsOutcome(
                    source = LyricsSource.LRCLIB,
                    elapsedMs = 95L,
                    succeeded = true,
                    synced = true,
                )
                AurelisUnifiedIntelligence.recordLyricsOutcome(
                    source = LyricsSource.GENIUS,
                    elapsedMs = 2400L,
                    succeeded = false,
                    synced = false,
                )
            }

            val baseOrder = listOf(LyricsSource.GENIUS, LyricsSource.LRCLIB)
            val ranked = AurelisUnifiedIntelligence.rankLyricsSources(baseOrder, preferred = null)
            assertEquals(LyricsSource.LRCLIB, ranked.first())

            val withPreferred = AurelisUnifiedIntelligence.rankLyricsSources(
                baseOrder,
                preferred = LyricsSource.GENIUS,
            )
            assertEquals(LyricsSource.GENIUS, withPreferred.first())

            val bestLyrics = AurelisUnifiedIntelligence.bestLyricsProvider()
            assertTrue(bestLyrics != null && bestLyrics.first.startsWith("lyrics_"))

            AurelisUnifiedIntelligence.recordProviderOutcome(
                routeKey = "innertubex",
                elapsedMs = 140L,
                succeeded = true,
                observedKbps = 256,
            )
            val bestMusic = AurelisUnifiedIntelligence.bestMusicProvider()
            assertTrue(bestMusic != null && !bestMusic.first.startsWith("lyrics_"))
        } finally {
            AppSettings.setIntelligenceEnabled(previousEnabled)
        }
    }
}
