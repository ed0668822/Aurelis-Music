// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import ai.onnxruntime.OrtEnvironment
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.intelligence.model.ApprovedAcousticModel
import com.music.aurelis.intelligence.model.BalancedMusicRanker
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RankingOnnxArm64Test {
    @Test
    fun verifiedCandidateMatchesReferenceOnArm64() {
        verifyCandidate(requireNative = true)
    }

    @Test
    fun verifiedCandidateMatchesReferenceInArm64Apk() {
        verifyCandidate(requireNative = false)
    }

    private fun verifyCandidate(requireNative: Boolean) {
        val arguments = InstrumentationRegistry.getArguments()
        val expectedHash = arguments.getString("aurelisRankerSha256")
        val threads = arguments.getString("aurelisThreads")?.toIntOrNull() ?: 1
        val arena = arguments.getString("aurelisArena") == "true"
        val run = arguments.getString("aurelisRun").orEmpty()
        assumeTrue("Requires the private balanced candidate and its recorded SHA-256", expectedHash != null)
        assertEquals(BalancedMusicRanker.SHA256, expectedHash)
        if (requireNative) assertEquals("arm64-v8a", Build.SUPPORTED_ABIS.firstOrNull())
        assertTrue("ARM64 ABI not advertised", "arm64-v8a" in Build.SUPPORTED_ABIS)
        assertTrue("Ranking must run in a 64-bit process", Process.is64Bit())

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.filesDir, "ranking-verification")
        val pssBefore = Debug.getPss()
        runBlocking { ApprovedRankingStore.refresh(context) }
        assertTrue(ApprovedRankingStore.verifiedInstallation.value)
        val model = ApprovedRankingStore.file(context)
        val fixture = JSONObject(File(directory, "fixture.json").readText())
        assertEquals(expectedHash, fixture.getString("sha256"))

        val fixturePss = Debug.getPss()
        OrtEnvironment.getEnvironment()
        val initializedOrtPss = Debug.getPss()
        // This explicit benchmark runs off playback, including the four-thread variant.
        // Refresh can configure a two-thread production budget; restore it even on failure.
        val previousBudget = IntelligenceComputeBudget.workerLimit()
        // The app may still be finishing a background inference from earlier instrumentation
        // tests. This benchmark needs an exclusive 1/2/4-thread window; never clear another
        // worker's reservation or weaken the production admission checks.
        ApprovedAcousticModel.releaseIdle()
        awaitComputeBudgetIdle()
        IntelligenceComputeBudget.configure(maxOf(previousBudget, threads))
        try {
            val opened = BalancedMusicRanker.openDetailed(model, threads, useArena = arena)
            val candidate = checkNotNull(opened.ranker) {
                "Could not open the verified balanced candidate: ${opened.status} ${opened.detail}"
            }
            val loadedPss = Debug.getPss()
            var inferPss = 0L
            var latency = emptyList<Double>()
            candidate.use { ranker ->
                assertNull(ranker.infer(FloatArray(255)))
                assertEquals(BalancedMusicRanker.InferenceStatus.INVALID_INPUT, ranker.lastInferenceStatus)
                assertNull(ranker.infer(FloatArray(256) { Float.NaN }))
                val examples = fixture.getJSONArray("examples")
                assertTrue(examples.length() > 0)
                for (i in 0 until examples.length()) {
                    val sample = examples.getJSONObject(i)
                    val embedding = floats(sample.getJSONArray("input"))
                    val actual = checkNotNull(ranker.infer(embedding)) { "Inference failed: ${ranker.lastInferenceStatus}" }
                    assertEquals(BalancedMusicRanker.InferenceStatus.SUCCESS, ranker.lastInferenceStatus)
                    compare("tag_logits", actual.tagLogits, floats(sample.getJSONArray("tag_logits")))
                    val expected = floats(sample.getJSONArray("vector"))
                    compare("vector", actual.vector, expected)
                    compare("deployed_vector_only", checkNotNull(ranker.embedding(embedding)), expected)
                }
                val benchmarkInput = floats(examples.getJSONObject(1).getJSONArray("input"))
                repeat(8) { checkNotNull(ranker.embedding(benchmarkInput)) }
                latency = List(64) {
                    val start = SystemClock.elapsedRealtimeNanos()
                    checkNotNull(ranker.embedding(benchmarkInput))
                    (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                }.sorted()
                inferPss = Debug.getPss()
                val limit = IntelligenceComputeBudget.workerLimit()
                val slots = IntelligenceComputeBudget.reserveUpTo(limit)
                assertEquals(limit, slots)
                try {
                    assertNull(ranker.infer(FloatArray(256)))
                    assertEquals(BalancedMusicRanker.InferenceStatus.RESOURCES_BUSY, ranker.lastInferenceStatus)
                    val blocked = BalancedMusicRanker.openDetailed(model, threads, useArena = arena)
                    assertEquals(BalancedMusicRanker.OpenStatus.RESOURCES_BUSY, blocked.status)
                    assertNull(blocked.ranker)
                    assertEquals(limit, IntelligenceComputeBudget.reservedSlots())
                } finally {
                    IntelligenceComputeBudget.release(slots)
                }
            }
            assertNull(candidate.infer(FloatArray(256)))
            assertEquals(BalancedMusicRanker.InferenceStatus.CLOSED, candidate.lastInferenceStatus)
            Log.i("AurelisRankingBench", "run=$run hostAbi=${Build.SUPPORTED_ABIS.firstOrNull()} nativeRequired=$requireNative " +
                "threads=$threads arena=$arena p50Ms=${latency[31]} p95Ms=${latency[60]} p99Ms=${latency.last()} " +
                "processPssBeforeKiB=$pssBefore fixturePssKiB=$fixturePss initializedOrtPssKiB=$initializedOrtPss loadedPssKiB=$loadedPss " +
                "inferencePssKiB=$inferPss closedPssKiB=${Debug.getPss()} nativeHeapKiB=${Debug.getNativeHeapAllocatedSize() / 1024}")
        } finally {
            ApprovedAcousticModel.releaseIdle()
            IntelligenceComputeBudget.configure(previousBudget)
        }
    }

    private fun awaitComputeBudgetIdle(timeoutMs: Long = 30_000L) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (IntelligenceComputeBudget.reservedSlots() > 0 &&
            SystemClock.elapsedRealtime() < deadline
        ) {
            SystemClock.sleep(50L)
        }
        assertEquals(
            "Compute budget did not become idle before isolated ranker benchmark",
            0,
            IntelligenceComputeBudget.reservedSlots(),
        )
    }

    private fun compare(name: String, actual: FloatArray, expected: FloatArray) {
        assertEquals(expected.size, actual.size)
        for (j in expected.indices) {
            assertTrue("$name[$j] differs from CPU reference",
                actual[j].isFinite() && abs(actual[j] - expected[j]) <= 1e-4f + 1e-4f * abs(expected[j]))
        }
    }

    private fun floats(values: JSONArray) = FloatArray(values.length()) { values.getDouble(it).toFloat() }
}
