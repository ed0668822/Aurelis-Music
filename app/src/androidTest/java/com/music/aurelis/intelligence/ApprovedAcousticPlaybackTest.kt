// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.intelligence.model.ApprovedAcousticModel
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.playback.smart.LocalAudioSource
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ApprovedAcousticPlaybackTest {
    @Test
    fun playbackOverlapsRealLocalDecodeAndOnnx() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val native = args.getString("aurelisPhysical") == "true"
        val run = args.getString("aurelisRun").orEmpty()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (native) {
            assertEquals("arm64-v8a", Build.SUPPORTED_ABIS.first())
            assertNull("Disable mobile data and Wi-Fi before the USB diagnostic",
                context.getSystemService(ConnectivityManager::class.java)?.activeNetwork)
        }
        val wave = File.createTempFile("acoustic-diagnostic", ".wav", context.cacheDir)
        try {
            ApprovedRankingStore.refresh(context)
            assertTrue(ApprovedRankingStore.verifiedInstallation.value)
            wave.writeBytes(testWave())
            val uri = Uri.fromFile(wave)
            val player = withContext(Dispatchers.Main) { ExoPlayer.Builder(context).build() }
            try {
                withContext(Dispatchers.Main) {
                    var underruns = 0
                    var buffering = 0
                    var monitoring = false
                    player.addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioUnderrun(
                            eventTime: AnalyticsListener.EventTime, bufferSize: Int,
                            bufferSizeMs: Long, elapsedSinceLastFeedMs: Long,
                        ) {
                            if (monitoring) underruns++
                        }
                    })
                    player.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            if (monitoring && state == Player.STATE_BUFFERING) buffering++
                        }
                    })
                    player.setMediaItem(MediaItem.fromUri(uri))
                    player.repeatMode = Player.REPEAT_MODE_ONE
                    player.prepare()
                    player.play()
                    withTimeout(20_000) {
                        while (!player.isPlaying || player.currentPosition < 1_000L) {
                            player.playerError?.let { throw AssertionError("Audio could not start", it) }
                            delay(100)
                        }
                    }
                    monitoring = true
                    val positions = mutableListOf<Long>()
                    val result = async(Dispatchers.IO) {
                        val start = SystemClock.elapsedRealtime()
                        val vectors = List(3) { infer(context, uri, threads = 2) }
                        vectors to (SystemClock.elapsedRealtime() - start)
                    }
                    withTimeout(90_000) {
                        while (!result.isCompleted) {
                            positions += player.currentPosition
                            assertNull(player.playerError)
                            delay(80)
                        }
                    }
                    val (vectors, wallMs) = result.await()
                    val positionBefore = positions.firstOrNull() ?: player.currentPosition
                    val overlapMs = (positions.lastOrNull() ?: positionBefore) - positionBefore
                    vectors.forEach { vector ->
                        assertEquals(256, vector.size)
                        assertTrue(vector.all(Float::isFinite))
                    }
                    assertTrue("Playback did not advance during acoustic inference", overlapMs >= 160L)
                    assertEquals("Unexpected audio sink underruns during inference", 0, underruns)
                    assertEquals("Unexpected rebuffering during inference", 0, buffering)
                    assertTrue(player.isPlaying)
                    Log.i("AurelisAcousticBench", "run=$run native=$native overlapMs=$overlapMs " +
                        "playbackThreads=2 inferenceWallMs=$wallMs underruns=$underruns buffering=$buffering")
                    player.stop()
                }
            } finally {
                withContext(Dispatchers.Main) { player.release() }
            }
            withContext(Dispatchers.IO) {
                // Explicit offline benchmark; do not raise the production playback budget.
                val previousBudget = IntelligenceComputeBudget.workerLimit()
                try {
                    for (threads in listOf(1, 2, 4)) {
                        ApprovedAcousticModel.releaseIdle()
                        IntelligenceComputeBudget.configure(maxOf(previousBudget, threads))
                        val before = Debug.getPss()
                        val times = List(4) {
                            val start = SystemClock.elapsedRealtimeNanos()
                            val vector = infer(context, uri, threads)
                            assertEquals("Acoustic benchmark threads=$threads", 256, vector.size)
                            (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                        }
                        val warm = times.drop(1).sorted()
                        val active = Debug.getPss()
                        ApprovedAcousticModel.releaseIdle()
                        Log.i("AurelisAcousticBench", "run=$run native=$native threads=$threads " +
                            "coldMs=${times.first()} warmSamples=${warm.size} medianMs=${warm[1]} maxMs=${warm.last()} " +
                            "processPssBeforeKiB=$before activePssKiB=$active releasedPssKiB=${Debug.getPss()}")
                    }
                } finally {
                    IntelligenceComputeBudget.configure(previousBudget)
                }
            }
            if (native) assertNull(context.getSystemService(ConnectivityManager::class.java)?.activeNetwork)
        } finally {
            withContext(Dispatchers.IO) {
                ApprovedAcousticModel.releaseIdle()
                wave.delete()
                ApprovedRankingStore.refresh(context)
            }
        }
    }

    private fun infer(context: Context, uri: Uri, threads: Int): List<Float> =
        LocalAudioSource.Recording(context, uri) { false }.use { source ->
            var fallback: ApprovedAcousticModel.FallbackReason? = null
            ApprovedAcousticModel.analyze(context, source::open, abort = { Thread.currentThread().isInterrupted },
                threads = threads, onFallback = { fallback = it }).also { vector ->
                assertEquals("Acoustic inference threads=$threads fallback=$fallback limit=${IntelligenceComputeBudget.workerLimit()}", 256, vector.size)
            }
        }

    private fun testWave(): ByteArray {
        val rate = 16_000
        val frames = rate * 45
        val output = ByteBuffer.allocate(44 + frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        output.put("RIFF".toByteArray()).putInt(36 + frames * 2).put("WAVEfmt ".toByteArray())
        output.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        output.put("data".toByteArray()).putInt(frames * 2)
        repeat(frames) { index ->
            output.putShort((4_000 * kotlin.math.sin(2.0 * kotlin.math.PI * 220 * index / rate)).toInt().toShort())
        }
        return output.array()
    }
}
