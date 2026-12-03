// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.intelligence.model.BalancedMusicRanker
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
        val arguments = InstrumentationRegistry.getArguments()
        val expectedHash = arguments.getString("aurelisRankerSha256")
        assumeTrue("Requires the private balanced candidate and its recorded SHA-256", expectedHash != null)
        assertEquals(BalancedMusicRanker.SHA256, expectedHash)
        assertEquals("arm64-v8a", Build.SUPPORTED_ABIS.firstOrNull())

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.filesDir, "ranking-verification")
        val model = File(directory, "candidate.onnx")
        val fixture = JSONObject(File(directory, "fixture.json").readText())
        assertEquals(expectedHash, fixture.getString("sha256"))

        val candidate = checkNotNull(BalancedMusicRanker.open(model)) { "Could not open the verified balanced candidate" }
        candidate.use { ranker ->
            assertNull(ranker.infer(FloatArray(255)))
            assertNull(ranker.infer(FloatArray(256) { Float.NaN }))
            val examples = fixture.getJSONArray("examples")
            assertTrue(examples.length() > 0)
            for (i in 0 until examples.length()) {
                val sample = examples.getJSONObject(i)
                val embedding = floats(sample.getJSONArray("input"))
                val actual = checkNotNull(ranker.infer(embedding))
                compare("tag_logits", actual.tagLogits, floats(sample.getJSONArray("tag_logits")))
                compare("vector", actual.vector, floats(sample.getJSONArray("vector")))
            }
            val slots = IntelligenceComputeBudget.reserveUpTo(IntelligenceComputeBudget.MAX_THREADS)
            assertEquals(IntelligenceComputeBudget.MAX_THREADS, slots)
            try {
                assertNull(ranker.infer(FloatArray(256)))
            } finally {
                IntelligenceComputeBudget.release(slots)
            }
        }
        assertNull(candidate.infer(FloatArray(256)))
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
