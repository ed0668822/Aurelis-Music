// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FusionCoreTest {
    private fun wave(directory: Path): AudioInput {
        val size = 16000
        val data = ByteBuffer.allocate(44 + size * 2).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".encodeToByteArray()).putInt(data.capacity() - 8).put("WAVEfmt ".encodeToByteArray())
        data.putInt(16).putShort(1).putShort(1).putInt(size).putInt(size * 2).putShort(2).putShort(16)
        data.put("data".encodeToByteArray()).putInt(size * 2)
        repeat(size) { data.putShort((sin(2 * PI * it * 440 / size) * 12000).toInt().toShort()) }
        val file = Files.write(directory.resolve("tone.wav"), data.array())
        return AudioInput(file)
    }

    private fun inTemp(action: (Path) -> Unit) {
        val directory = Files.createTempDirectory("fusion-test")
        try {
            action(directory)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test fun routesRequestedTasksAndExplainsFallback() = inTemp { directory ->
        FusionCore(directory).use { core ->
            val audio = wave(directory)
            val result = core.analyze(audio, setOf(Task.RHYTHM, Task.EQ, Task.TAGS), tempoHint = TempoHint(118.0, 0.8))
            assertEquals(setOf(ExpertId.BEAT, ExpertId.MUSICNN, ExpertId.EQ), result.runs.map { it.expert }.toSet())
            assertEquals(118.0, (result.decisions.first().evidence as Evidence.Rhythm).bpm)
            assertEquals(Status.UNAVAILABLE, result.runs.first().status)
            assertEquals(Status.UNAVAILABLE, result.decisions.first { it.task == Task.TAGS }.status)
            val eq = result.decisions.first { it.task == Task.EQ }
            assertEquals(Status.FALLBACK, eq.status)
            assertTrue((eq.evidence as Evidence.Equalization).gainsDb.all { it in -6.0..0.0 })
        }
    }

    @Test fun deduplicatesConcurrentAndRepeatedRequests() = inTemp { directory ->
        FusionCore(directory).use { core ->
            val audio = wave(directory)
            val callers = Executors.newFixedThreadPool(2)
            try {
                val a = callers.submit<Analysis> { core.analyze(audio, setOf(Task.EQ)) }
                val b = callers.submit<Analysis> { core.analyze(audio, setOf(Task.EQ)) }
                val results = listOf(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS))
                assertEquals(1, results.count { it.runs.single().cached })
                assertEquals(results[0].decisions, results[1].decisions)
                assertTrue(core.analyze(audio, setOf(Task.EQ)).runs.single().cached)
            } finally {
                callers.shutdownNow()
            }
        }
    }

    @Test fun cancelledInFlightJobDoesNotFreeAWorkerEarly() {
        for (mode in Mode.entries) {
            Scheduler(mode.workers).use { scheduler ->
                val started = CountDownLatch(mode.workers)
                val release = CountDownLatch(1)
                val jobs = List(mode.workers) {
                    scheduler.submit(Priority.ANALYSIS, 2000) {
                        started.countDown()
                        while (release.count > 0) runCatching { release.await() }
                    }
                }
                try {
                    assertTrue(started.await(1, TimeUnit.SECONDS))
                    scheduler.cancel(jobs.first())
                    val queued = scheduler.submit(Priority.INTERACTIVE, 100) { error("Extra AI worker") }
                    assertFailsWith<TimeoutException> { scheduler.await(queued) }
                    assertEquals(mode.workers, scheduler.peakWorkers)
                } finally {
                    release.countDown()
                }
            }
        }
    }

    @Test fun decodesWhisperVocabularyWithItsPaddingEntry() = inTemp { directory ->
        val path = Files.writeString(directory.resolve("vocab.tiktoken"), "IQ== 0\n= 50256\n")
        assertEquals("!!", decodeWhisperTokens(path, listOf(0L, 50256L, 0L)))
    }

    @Test fun approvedLearnerRunsWithinTheSchedulerAndRejectsOldRevisions() = inTemp { directory ->
        FusionCore(directory, Mode.REDUCED).use { core ->
            val evidence = listOf(
                Observation("Favorite", "First", plays = 6, rating = 1),
                Observation("Favorite", "Second", plays = 5, rating = 1),
                Observation("Avoid", "First", skips = 5, rating = -1),
                Observation("Avoid", "Second", skips = 5, rating = -1),
            )
            val learned = core.learn(evidence, 10)
            assertEquals(4, learned.examples)
            assertTrue(learned.parameters > 0)
            assertEquals(learned, core.learn(emptyList(), 9))
            assertEquals(0, core.learn(emptyList(), 11).parameters)
            assertTrue(core.metrics.peakWorkers <= 2)
        }
    }
}
