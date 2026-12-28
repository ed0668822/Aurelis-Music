// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.ui.replay.v2.render.ReplayRenderScene
import com.music.aurelis.ui.replay.v2.render.ReplaySceneAudioClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ReplayExportAudioMixerTest {
    @Test fun timedCountdownPreservesDurationAndMissingCues() {
        val a = ReplaySceneAudioClip("a")
        val b = ReplaySceneAudioClip("b")
        val scene = ReplayRenderScene(
            "TRACK", "TRACK", "Top", "A", "", durationMs = 7_700L, startOffsetMs = 900L,
            audioClip = a, rankAudio = listOf(b, null, a),
        )
        val slots = ReplayExportAudioTimeline.planSceneAudioSlots(listOf(scene))
        assertEquals(listOf(900L, 4_500L, 6_900L), slots.map { it.startOffsetMs })
        assertEquals(listOf(3_600L, 2_400L, 1_700L), slots.map { it.durationMs })
        assertEquals(7_700L * 48, slots.sumOf { it.frameCount })
    }


    @Test
    fun sceneAudioSlotsAlignExactlyAtNormalSpeedAndAdvanceRepeatedClips() {
        val clipSame = ReplaySceneAudioClip(
            videoId = "yt_same_001",
            startMs = 25_000L,
            trackDurationMs = 180_000L,
        )
        val clipOther = ReplaySceneAudioClip(
            videoId = "yt_other_02",
            startMs = 10_000L,
            trackDurationMs = 60_000L,
        )
        val scenes = listOf(
            ReplayRenderScene("INTRO", "INTRO", "K", "2026", "", durationMs = 3_000L, startOffsetMs = 0L, audioClip = clipSame),
            ReplayRenderScene("TIME", "TIME", "K", "2 h", "", durationMs = 5_000L, startOffsetMs = 3_000L, audioClip = clipSame),
            ReplayRenderScene("ACTIVITY", "ACTIVITY", "K", "10", "", durationMs = 4_000L, startOffsetMs = 8_000L, audioClip = null),
            ReplayRenderScene("TRACK", "TRACK", "K", "Song", "", durationMs = 6_000L, startOffsetMs = 12_000L, audioClip = clipOther),
        )

        val slots = ReplayExportAudioTimeline.planSceneAudioSlots(scenes)
        assertEquals(4, slots.size)
        assertEquals(0L, slots[0].startFrame)
        assertEquals(3_000L * 48L, slots[0].frameCount)
        assertEquals(25_000L, slots[0].effectiveStartMs)
        assertEquals(1.0f, slots[0].playbackSpeed, 0.0001f)

        assertEquals(3_000L * 48L, slots[1].startFrame)
        assertEquals(5_000L * 48L, slots[1].frameCount)
        assertEquals(28_000L, slots[1].effectiveStartMs)
        assertEquals(1.0f, slots[1].playbackSpeed, 0.0001f)

        assertEquals(8_000L * 48L, slots[2].startFrame)
        assertEquals(4_000L * 48L, slots[2].frameCount)
        assertEquals(0L, slots[2].effectiveStartMs)

        assertEquals(12_000L * 48L, slots[3].startFrame)
        assertEquals(6_000L * 48L, slots[3].frameCount)
        assertEquals(10_000L, slots[3].effectiveStartMs)

        val totalFrames = slots.sumOf { it.frameCount }
        assertEquals(18_000L, ReplayExportAudioTimeline.durationMsForFrames(totalFrames))
        assertEquals(0L, ReplayExportAudioTimeline.clampClipStartMs(20_000L, 6_000L, 5_000L))
        assertEquals(54_000L, ReplayExportAudioTimeline.clampClipStartMs(90_000L, 6_000L, 60_000L))
        assertEquals(15_000L, ReplayExportAudioTimeline.clampClipStartMs(15_000L, 6_000L, 0L))
    }

    @Test
    fun resamplerPreservesExact1xSpeedAndFrequencyAcrossRatesAndChunks() {
        val targetRate = 48_000
        val testRates = listOf(24_000, 44_100, 48_000, 96_000)
        val toneHz = 440.0
        val durationSec = 0.5

        for (srcRate in testRates) {
            val inFrames = (srcRate * durationSec).toInt()
            val expectedOutFrames = (targetRate * durationSec).toInt()
            val srcLeft = FloatArray(inFrames) { i ->
                sin(2.0 * PI * toneHz * i.toDouble() / srcRate.toDouble()).toFloat() * 0.8f
            }
            val srcRight = srcLeft.copyOf()

            val outLeft = FloatArray(expectedOutFrames + 64)
            val outRight = FloatArray(expectedOutFrames + 64)
            val resampler = ReplayPcmResampler(targetSampleRate = targetRate)

            var inOffset = 0
            var outOffset = 0
            val chunkSize = 513 // Intentionally odd chunk size to exercise cross-boundary interpolation.
            while (inOffset < inFrames) {
                val n = minOf(chunkSize, inFrames - inOffset)
                val chunkL = srcLeft.copyOfRange(inOffset, inOffset + n)
                val chunkR = srcRight.copyOfRange(inOffset, inOffset + n)
                outOffset += resampler.process(
                    inLeft = chunkL,
                    inRight = chunkR,
                    inFrames = n,
                    srcSampleRate = srcRate,
                    outLeft = outLeft,
                    outRight = outRight,
                    outOffset = outOffset,
                    maxOutFrames = outLeft.size - outOffset,
                )
                inOffset += n
            }
            outOffset += resampler.flush(outLeft, outRight, outOffset, outLeft.size - outOffset)

            assertTrue(
                "srcRate=$srcRate produced $outOffset frames (expected ~$expectedOutFrames)",
                abs(outOffset - expectedOutFrames) <= 2,
            )

            // Verify positive zero-crossing frequency matches 440 Hz (proves no sped-up or slowed audio).
            var crossings = 0
            for (i in 1 until outOffset) {
                if (outLeft[i - 1] < 0f && outLeft[i] >= 0f) crossings++
            }
            val measuredHz = crossings.toDouble() / durationSec
            assertTrue(
                "srcRate=$srcRate measured $measuredHz Hz (expected ~$toneHz Hz)",
                abs(measuredHz - toneHz) <= 6.0,
            )
        }
    }

    @Test
    fun wavWriterMatchesExactDurationAndPadsMissingScenesWithSilence() {
        val dir = Files.createTempDirectory("aurelis-wav-test").toFile()
        try {
            val wavFile = dir.resolve("soundtrack.wav")
            val scene1Frames = ReplayExportAudioTimeline.frameCountForMs(1_000L).toInt()
            val scene2Frames = ReplayExportAudioTimeline.frameCountForMs(1_000L)
            val totalFrames = scene1Frames.toLong() + scene2Frames

            val left = FloatArray(scene1Frames) { 0.5f }
            val right = FloatArray(scene1Frames) { -0.5f }
            applySceneFadeEnvelope(left, right, scene1Frames, fadeInMs = 100L, fadeOutMs = 100L)
            assertTrue(abs(left.first()) < 0.01f)
            assertTrue(abs(left.last()) < 0.01f)
            assertTrue(abs(left[scene1Frames / 2] - 0.5f) < 0.001f)

            ReplayWavWriter(wavFile, totalFrames = totalFrames).use { writer ->
                writer.writeStereoFrames(left, right, scene1Frames)
                writer.writeSilence(scene2Frames)
            }

            val bytes = wavFile.readBytes()
            assertEquals(44L + totalFrames * 4L, bytes.size.toLong())
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
            assertEquals(1, buf.getShort(20).toInt()) // PCM
            assertEquals(2, buf.getShort(22).toInt()) // Stereo
            assertEquals(48_000, buf.getInt(24))
            assertEquals(16, buf.getShort(34).toInt())
            assertEquals((totalFrames * 4L).toInt(), buf.getInt(40))

            // Verify scene 2 silence starts cleanly at frame 48_000 with zero bleed or shift.
            val scene2StartByte = 44 + scene1Frames * 4
            for (i in 0 until 200) {
                assertEquals(0, buf.getShort(scene2StartByte + i * 2).toInt())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
