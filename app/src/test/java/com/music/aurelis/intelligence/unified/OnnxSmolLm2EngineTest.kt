// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OnnxSmolLm2EngineTest {

    @Before
    fun setUp() {
        Aui2BrainRuntimeTelemetry.reset()
    }

    @Test
    fun bpeTokenizerEncodesChatPromptAndDecodesBackCleanly() {
        val sampleTokenizerJson = """
            {
              "added_tokens": [
                {"id": 0, "content": "<|endoftext|>"},
                {"id": 1, "content": "<|im_start|>"},
                {"id": 2, "content": "<|im_end|>"}
              ],
              "model": {
                "vocab": {
                  "a": 3,
                  "b": 4,
                  "ab": 5,
                  "c": 6,
                  "abc": 7,
                  "Ġ": 8
                },
                "merges": [
                  "a b",
                  ["ab", "c"]
                ]
              }
            }
        """.trimIndent()

        val tokenizer = SmolLm2BpeTokenizer.fromJsonString(sampleTokenizerJson)
        assertNotNull(tokenizer)
        tokenizer!!
        assertEquals(1, tokenizer.imStartId)
        assertEquals(2, tokenizer.imEndId)
        assertEquals(0, tokenizer.eosId)
        assertTrue(tokenizer.isStopToken(2))
        assertTrue(tokenizer.isStopToken(0))
        assertFalse(tokenizer.isStopToken(5))

        val encoded = tokenizer.encodePlainText("abc")
        assertEquals(listOf(7), encoded)
        assertEquals("abc", tokenizer.decode(encoded))
    }

    @Test
    fun runtimeTelemetryTracksLiveTransitions() {
        Aui2BrainRuntimeTelemetry.update {
            it.copy(
                state = Aui2BrainExecutionState.RUNNING,
                backend = "ONNX_CPU",
                modelLoaded = true,
                tokenizerLoaded = true,
                activeThreads = 2,
                totalInferences = 3L,
                lastLatencyMs = 42.5,
            )
        }
        val snapshot = Aui2BrainRuntimeTelemetry.status.value
        assertEquals(Aui2BrainExecutionState.RUNNING, snapshot.state)
        assertEquals("ONNX_CPU", snapshot.backend)
        assertTrue(snapshot.modelLoaded)
        assertTrue(snapshot.tokenizerLoaded)
        assertEquals(2, snapshot.activeThreads)
        assertEquals(3L, snapshot.totalInferences)
        assertEquals(42.5, snapshot.lastLatencyMs ?: 0.0, 0.01)
    }
}
