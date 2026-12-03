// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
        assumeTrue("Requires an approved private candidate and its recorded SHA-256", expectedHash != null)
        assertEquals("arm64-v8a", Build.SUPPORTED_ABIS.firstOrNull())

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.filesDir, "ranking-verification")
        val model = File(directory, "candidate.onnx")
        val fixture = JSONObject(File(directory, "fixture.json").readText())
        assertEquals(expectedHash, fixture.getString("sha256"))
        assertEquals(expectedHash, sha256(model))

        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(1)
            options.setInterOpNumThreads(1)
            env.createSession(model.absolutePath, options).use { session ->
                val input = session.inputInfo.getValue("ced_embedding").info as TensorInfo
                assertEquals(OnnxJavaType.FLOAT, input.type)
                assertTrue(input.shape.contentEquals(longArrayOf(1, 256)))
                val examples = fixture.getJSONArray("examples")
                for (i in 0 until examples.length()) {
                    val sample = examples.getJSONObject(i)
                    val values = floats(sample.getJSONArray("input"))
                    assertEquals(256, values.size)
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(values), longArrayOf(1, 256)).use { tensor ->
                        session.run(mapOf("ced_embedding" to tensor)).use { output ->
                            for (name in listOf("tag_logits", "vector")) {
                                val info = session.outputInfo.getValue(name).info as TensorInfo
                                assertEquals(OnnxJavaType.FLOAT, info.type)
                                val expected = floats(sample.getJSONArray(name))
                                val actual = (output.get(name).get().value as Array<*>).single() as FloatArray
                                assertEquals(expected.size, actual.size)
                                for (j in expected.indices) {
                                    assertTrue("$name[$j] differs from CPU reference",
                                        actual[j].isFinite() && abs(actual[j] - expected[j]) <= 1e-4f + 1e-4f * abs(expected[j]))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun floats(values: JSONArray) = FloatArray(values.length()) { values.getDouble(it).toFloat() }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val size = stream.read(buffer)
                if (size < 0) break
                digest.update(buffer, 0, size)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
