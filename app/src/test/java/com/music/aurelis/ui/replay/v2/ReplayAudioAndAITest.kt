// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.audio

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Metric
import com.music.aurelis.ui.replay.v2.data.PersonalityTraitKind
import com.music.aurelis.ui.replay.v2.data.ReplayFactCategory
import com.music.aurelis.ui.replay.v2.data.ReplayFactRef
import com.music.aurelis.ui.replay.v2.data.ReplayPersonalitySignal
import com.music.aurelis.ui.replay.v2.data.ReplayRange
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.data.buildExtendedM3uContent
import com.music.aurelis.ui.replay.v2.data.partitionReplayPlaylistTracks
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAIIntegration
import com.music.aurelis.ui.replay.v2.intelligence.ReplayAiRuntimeProbe
import com.music.aurelis.ui.replay.v2.intelligence.ReplayArchetypeKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReplayAudioAndAITest {

    private val verifiedAsset = AmbientAudioSource.VerifiedAsset(
        assetPath = "replay/ambient_verified.ogg",
        licenseId = "AURELIS-ORIGINAL-001",
        attribution = "Aurelis Original",
    )

    private fun baseInputs(
        mainPlaying: Boolean = false,
        visible: Boolean = true,
        muted: Boolean = false,
        exporting: Boolean = false,
        focusLoss: Boolean = false,
        noisy: Boolean = false,
        previewReq: Boolean = false,
        previewLocal: Boolean = false,
        ambient: AmbientAudioSource = verifiedAsset,
    ) = ReplayAudioInputs(
        mainPlaybackActive = mainPlaying,
        screenVisible = visible,
        muted = muted,
        exporting = exporting,
        hasFocusLossOrCall = focusLoss,
        headphonesDisconnected = noisy,
        previewRequested = previewReq,
        previewLocalUriAvailable = previewLocal,
        ambientSource = ambient,
    )

    @Test
    fun audioArbitratorAlwaysPrioritizesMainPlaybackAndSafeFallback() {
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(mainPlaying = true, previewReq = true, previewLocal = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(visible = false)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(muted = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(exporting = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(focusLoss = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(noisy = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(ambient = AmbientAudioSource.Silent)))
        assertEquals(ReplayAudioMode.AMBIENT, ReplayAudioArbitrator.decide(baseInputs()))
        assertEquals(ReplayAudioMode.PREVIEW, ReplayAudioArbitrator.decide(baseInputs(previewReq = true, previewLocal = true)))
        assertEquals(ReplayAudioMode.AMBIENT, ReplayAudioArbitrator.decide(baseInputs(previewReq = true, previewLocal = false)))
    }

    @Test
    fun aiIntegrationIsReadOnlyFiltersUnverifiedFactsAndFallsBackOn32Bit() {
        val snapshot = ReplaySnapshot(
            key = "THIS_YEAR:2026",
            range = ReplayRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 25)),
            totalMs = Metric.complete(600_000L),
            plays = Metric.complete(10L),
            tracks = emptyList(),
            artists = emptyList(),
            albums = emptyList(),
            genres = Metric.unavailable(),
            days = Metric.complete(emptyMap()),
            hours = Metric.complete(List(24) { if (it == 23) 600_000L else 0L }),
            period = ReplayPeriod.THIS_YEAR,
            qualifiedMs = Metric.complete(600_000L),
            personalitySignals = listOf(
                ReplayPersonalitySignal("night_owl", PersonalityTraitKind.NIGHT_OWL, listOf("metric:hours"), 0.9),
            ),
            factCatalog = mapOf(
                "signal:night_owl" to ReplayFactRef("signal:night_owl", ReplayFactCategory.PERSONALITY, "night"),
                "metric:hours" to ReplayFactRef("metric:hours", ReplayFactCategory.HOURS, "hours"),
            ),
        )

        val arm32Probe = object : ReplayAiRuntimeProbe {
            override fun readOnlyIsNeuralReady(): Boolean = true
            override fun is64BitSupported(): Boolean = false
        }
        val arm32Insight = ReplayAIIntegration(arm32Probe).resolve(
            snapshot,
            candidateFactIds = listOf("signal:night_owl", "fake:bpm:118"),
        )
        assertEquals(ReplayArchetypeKey.NOCTURNAL_CURATOR, arm32Insight.archetypeKey)
        assertTrue(arm32Insight.isLocalRuleFallback)
        assertFalse(arm32Insight.neuralRuntimeActive)
        assertEquals(listOf("signal:night_owl"), arm32Insight.verifiedFactIds)
    }

    @Test
    fun mixedPlaylistPartitionPreservesEveryTrackByProvenanceAndFormatsM3u() {
        val streamingSong = Song("yt1", "Stream Track", "Artist S", null)
        val localSong = Song("local:1", "Local Track", "Artist L", null, localUri = "content://media/audio/7", localPath = "/storage/Music/track.flac")
        val snapshot = ReplaySnapshot(
            key = "THIS_YEAR:2026",
            range = ReplayRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 25)),
            totalMs = Metric.complete(300_000L),
            plays = Metric.complete(3L),
            tracks = listOf(
                ReplayRow("yt1", "Stream Track", 100_000L, 1, playable = true, song = streamingSong),
                ReplayRow("local:1", "Local Track", 100_000L, 1, isLocal = true, playable = true, song = localSong),
                ReplayRow("local:missing", "Unresolved", 100_000L, 1, isLocal = true, playable = false, song = null),
            ),
            artists = emptyList(),
            albums = emptyList(),
            genres = Metric.unavailable(),
            days = Metric.complete(emptyMap()),
            hours = Metric.complete(List(24) { 0L }),
            period = ReplayPeriod.THIS_YEAR,
            qualifiedMs = Metric.complete(300_000L),
        )
        val partition = partitionReplayPlaylistTracks(snapshot)
        assertTrue(partition.isMixed)
        assertEquals(listOf("yt1"), partition.streamingSongs.map { it.videoId })
        assertEquals(listOf("local:1"), partition.localSongs.map { it.videoId })
        assertEquals(1, partition.unresolvedLocalCount)

        val m3u = buildExtendedM3uContent(partition.localSongs)
        assertTrue(m3u.startsWith("#EXTM3U"))
        assertTrue(m3u.contains("#EXTINF:-1,Artist L - Local Track"))
        assertTrue(m3u.contains("/storage/Music/track.flac"))
    }
}
