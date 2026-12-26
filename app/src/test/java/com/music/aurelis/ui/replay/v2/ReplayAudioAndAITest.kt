// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.audio

import com.music.aurelis.data.lyrics.LyricLine
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Metric
import com.music.aurelis.ui.replay.v2.data.PersonalityTraitKind
import com.music.aurelis.ui.replay.v2.data.ReplayComebackFact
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
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        clipReq: Boolean = false,
        clipAvail: Boolean = false,
        heldOrPaused: Boolean = false,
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
        clipRequested = clipReq,
        clipAvailable = clipAvail,
        heldOrPaused = heldOrPaused,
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
    fun audioArbitratorClipModeYieldsToGuardsAndHoldOrPause() {
        assertEquals(ReplayAudioMode.CLIP, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, ambient = AmbientAudioSource.Silent)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, mainPlaying = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, visible = false)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, muted = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, exporting = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, noisy = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = true, heldOrPaused = true)))
        assertEquals(ReplayAudioMode.SILENT, ReplayAudioArbitrator.decide(baseInputs(clipReq = true, clipAvail = false, ambient = AmbientAudioSource.Silent)))
    }

    @Test
    fun bestPartParsesHeatmapIgnoresHeadAndTailAndFindsSustainedPeak() {
        val tooShortJson = """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[{"payload":{"macroMarkersListEntity":{"markersList":{"markerType":"MARKER_TYPE_HEATMAP","markers":[
              {"startMillis":"0","durationMillis":"2000","intensityScoreNormalized":0.9},
              {"startMillis":"2000","durationMillis":"2000","intensityScoreNormalized":0.2}
            ]}}}}]}}}
        """.trimIndent()
        assertNull(ReplayBestPart.parseHeatmap(Json.parseToJsonElement(tooShortJson).jsonObject))

        // Build a 100-segment (200s) curve: loud opening 0..4s, flat 0.20, sustained chorus bump at 80..98s, tail spike at 185s.
        val markersJson = (0 until 100).joinToString(",") { i ->
            val heat = when (i) {
                0, 1 -> 1.0f
                in 40..48 -> 0.85f
                in 92..98 -> 0.95f
                else -> 0.20f
            }
            """{"startMillis":"${i * 2000}","durationMillis":"2000","intensityScoreNormalized":$heat}"""
        }
        val validJson = """
            {"onResponseReceivedEndpoints":[{"frameworkUpdates":{"macroMarkersListEntity":{"markersList":{"markerType":"MARKER_TYPE_HEATMAP","markers":[$markersJson]}}}}]}
        """.trimIndent()
        val parsed = ReplayBestPart.parseHeatmap(Json.parseToJsonElement(validJson).jsonObject)
        assertNotNull(parsed)
        val peak = ReplayBestPart.peakMs(parsed!!, durationMs = 200_000L)
        assertNotNull(peak)
        assertTrue("Expected peak near 80s chorus bump, got $peak", peak!! in 70_000L..90_000L)

        // Short interlude (< 60s) never yields a heatmap peak.
        assertNull(ReplayBestPart.peakMs(parsed, durationMs = 45_000L))
    }

    @Test
    fun bestPartFindsRepeatedChorusAndSnapsToLyricLine() {
        val lines = listOf(
            LyricLine(timeMs = 4_000L, text = "Intro verse line"),
            LyricLine(timeMs = 30_000L, text = "We run into the light"),
            LyricLine(timeMs = 34_000L, text = "Hold on through the night"),
            LyricLine(timeMs = 60_000L, text = "Second verse goes on"),
            LyricLine(timeMs = 88_000L, text = "We run into the light"),
            LyricLine(timeMs = 92_000L, text = "Hold on through the night"),
        )
        val chorus = ReplayBestPart.chorusMs(lines, durationMs = 180_000L)
        assertEquals(30_000L, chorus)

        assertEquals(29_750L, ReplayBestPart.snap(31_000L, listOf(22_000L, 30_000L, 45_000L)))
        assertEquals(49_000L, ReplayBestPart.snap(50_000L, listOf(10_000L, 80_000L)))
    }

    @Test
    fun bestPartPickPriorityAndClipSeekClamp() {
        val heat = ReplayBestHeatmap(
            segmentMs = 2_000L,
            intensity = List(100) { i -> if (i in 45..52) 0.9f else 0.2f },
        )
        val lines = listOf(
            LyricLine(timeMs = 28_000L, text = "Repeated chorus line"),
            LyricLine(timeMs = 32_000L, text = "Second chorus line"),
            LyricLine(timeMs = 90_000L, text = "Repeated chorus line"),
            LyricLine(timeMs = 94_000L, text = "Second chorus line"),
        )
        val fromHeat = ReplayBestPart.pick(heat, lines, durationMs = 200_000L)
        assertEquals(ReplayBestPartStart.Source.HEATMAP, fromHeat.source)

        val fromLyrics = ReplayBestPart.pick(null, lines, durationMs = 200_000L)
        assertEquals(ReplayBestPartStart.Source.LYRICS, fromLyrics.source)
        assertEquals(27_750L, fromLyrics.startMs)

        val fromFallback = ReplayBestPart.pick(null, emptyList(), durationMs = 200_000L)
        assertEquals(ReplayBestPartStart.Source.FALLBACK, fromFallback.source)
        assertEquals(60_000L, fromFallback.startMs)

        assertEquals(0L, ReplayBestPart.clipSeekMs(ReplayBestPartStart(500L, ReplayBestPartStart.Source.FALLBACK), 1_500L))
        assertEquals(26_750L, ReplayBestPart.clipSeekMs(fromLyrics, 1_250L))
    }

    @Test
    fun networkPolicyEnforcesOfflineMeteredAndSourceSettings() {
        val offline = ReplayAudioNetworkPolicy.State(
            meteredConnection = null,
            wifiOnlyDownloads = false,
            youtubeEnabled = true,
            syncedLyricsEnabled = true,
            hasLyricsSources = true,
        )
        assertFalse(ReplayAudioNetworkPolicy.canFetchRemoteHeatmap(offline))
        assertFalse(ReplayAudioNetworkPolicy.canFetchRemoteLyrics(offline))
        assertFalse(ReplayAudioNetworkPolicy.canStreamClip(offline, isLocalOrDownloaded = false, isYouTubeId = true))
        assertFalse(ReplayAudioNetworkPolicy.canPreloadClip(offline, isLocalOrDownloaded = false, isYouTubeId = true))
        assertTrue(ReplayAudioNetworkPolicy.canStreamClip(offline, isLocalOrDownloaded = true, isYouTubeId = false))
        assertTrue(ReplayAudioNetworkPolicy.canPreloadClip(offline, isLocalOrDownloaded = true, isYouTubeId = false))

        val meteredWifiOnly = offline.copy(meteredConnection = true, wifiOnlyDownloads = true)
        assertFalse(ReplayAudioNetworkPolicy.canFetchRemoteHeatmap(meteredWifiOnly))
        assertFalse(ReplayAudioNetworkPolicy.canFetchRemoteLyrics(meteredWifiOnly))
        assertFalse(ReplayAudioNetworkPolicy.canStreamClip(meteredWifiOnly, isLocalOrDownloaded = false, isYouTubeId = true))
        assertTrue(ReplayAudioNetworkPolicy.canStreamClip(meteredWifiOnly, isLocalOrDownloaded = true, isYouTubeId = false))

        val meteredAllowed = offline.copy(meteredConnection = true, wifiOnlyDownloads = false)
        assertTrue(ReplayAudioNetworkPolicy.canFetchRemoteHeatmap(meteredAllowed))
        assertTrue(ReplayAudioNetworkPolicy.canStreamClip(meteredAllowed, isLocalOrDownloaded = false, isYouTubeId = true))
        // Never preload speculative remote slides over metered cellular data.
        assertFalse(ReplayAudioNetworkPolicy.canPreloadClip(meteredAllowed, isLocalOrDownloaded = false, isYouTubeId = true))

        val wifiYtDisabled = offline.copy(meteredConnection = false, youtubeEnabled = false)
        assertFalse(ReplayAudioNetworkPolicy.canFetchRemoteHeatmap(wifiYtDisabled))
        assertFalse(ReplayAudioNetworkPolicy.canStreamClip(wifiYtDisabled, isLocalOrDownloaded = false, isYouTubeId = true))
        assertTrue(ReplayAudioNetworkPolicy.canStreamClip(wifiYtDisabled, isLocalOrDownloaded = true, isYouTubeId = false))

        val wifiFull = offline.copy(meteredConnection = false)
        assertTrue(ReplayAudioNetworkPolicy.canFetchRemoteHeatmap(wifiFull))
        assertTrue(ReplayAudioNetworkPolicy.canFetchRemoteLyrics(wifiFull))
        assertTrue(ReplayAudioNetworkPolicy.canStreamClip(wifiFull, isLocalOrDownloaded = false, isYouTubeId = true))
        assertTrue(ReplayAudioNetworkPolicy.canPreloadClip(wifiFull, isLocalOrDownloaded = false, isYouTubeId = true))
    }

    @Test
    fun clipPlannerMapsShowcaseScenesAvoidsAdjacentDuplicatesAndHandlesEmpty() {
        val s1 = Song("yt_track_01", "Top Song", "Artist A", null, albumName = "Other Album")
        val s2 = Song("yt_track_02", "Artist Hit", "Artist B", null, albumName = "Alpha")
        val s3 = Song("yt_track_03", "Album Cut", "Artist C", null, albumName = "Top Album")
        val s4 = Song("yt_track_04", "Return Song", "Artist D", null, albumName = "Beta")
        val rows = listOf(
            ReplayRow("yt_track_01", s1.title, 300_000L, 5, s1.artist, playable = true, song = s1),
            ReplayRow("yt_track_02", s2.title, 240_000L, 4, s2.artist, playable = true, song = s2),
            ReplayRow("yt_track_03", s3.title, 200_000L, 3, s3.artist, playable = true, song = s3),
            ReplayRow("yt_track_04", s4.title, 180_000L, 2, s4.artist, playable = true, song = s4),
        )
        val scenes = listOf(
            ReplaySceneKind.INTRO,
            ReplaySceneKind.TIME,
            ReplaySceneKind.ARTIST,
            ReplaySceneKind.TRACK,
            ReplaySceneKind.ALBUM,
            ReplaySceneKind.COMEBACK,
            ReplaySceneKind.FINAL,
        ).map { kind -> SceneSpec(id = kind.stableId, factIds = listOf("f:${kind.stableId}"), durationMs = kind.baseDurationMs, kind = kind) }

        val snapshot = ReplaySnapshot(
            key = "THIS_YEAR:2026",
            range = ReplayRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 26)),
            totalMs = Metric.complete(920_000L),
            plays = Metric.complete(14L),
            tracks = rows,
            artists = listOf(ReplayRow("a_b", "Artist B", 240_000L, 4)),
            albums = listOf(ReplayRow("alb_top", "Top Album", 200_000L, 3)),
            genres = Metric.unavailable(),
            days = Metric.complete(emptyMap()),
            hours = Metric.complete(List(24) { 0L }),
            period = ReplayPeriod.THIS_YEAR,
            qualifiedMs = Metric.complete(920_000L),
            comeback = Metric.complete(
                ReplayComebackFact("yt_track_04", s4.title, s4.artist, null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 5, 1), 120),
            ),
        )

        val plan = planSceneClips(snapshot, scenes)
        assertEquals("yt_track_01", plan[ReplaySceneKind.TRACK]?.videoId)
        assertEquals("yt_track_01", plan[ReplaySceneKind.FINAL]?.videoId)
        assertEquals("yt_track_02", plan[ReplaySceneKind.ARTIST]?.videoId)
        assertEquals("yt_track_03", plan[ReplaySceneKind.ALBUM]?.videoId)
        assertEquals("yt_track_04", plan[ReplaySceneKind.COMEBACK]?.videoId)

        for (i in 1 until scenes.size) {
            val prev = plan[scenes[i - 1].kind]?.videoId
            val cur = plan[scenes[i].kind]?.videoId
            assertTrue("Adjacent scenes ${scenes[i - 1].kind} and ${scenes[i].kind} should not share $cur", prev != cur)
        }

        val emptyPlan = planSceneClips(snapshot.copy(tracks = emptyList()), scenes)
        assertTrue(emptyPlan.isEmpty())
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
