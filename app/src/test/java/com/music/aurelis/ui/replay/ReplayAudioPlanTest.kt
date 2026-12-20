// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.replay

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.RankedSong
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayAudioPlanTest {
    private val pages = ReplayStoryPage.ordered

    private fun song(id: String) = Song(videoId = id, title = id, artist = "Artist", thumbnailUrl = null)

    /** Songs in listening order: the first id has the most minutes. */
    private fun summary(vararg ids: String) = ReplaySummary(
        period = ReplayPeriod.THIS_YEAR,
        label = "2026",
        totalMs = 60_000L,
        totalPlays = ids.size,
        songs = ids.mapIndexed { index, id -> RankedSong(song(id), ms = (100 - index).toLong(), plays = 1) },
        artists = emptyList(),
        albums = emptyList(),
        genres = emptyList(),
        hourOfDay = List(24) { 0L },
        busiestDay = null,
        busiestDayMs = 0L,
        distinctSongs = ids.size,
        distinctArtists = 1,
        distinctAlbums = 1,
        since = null,
    )

    private fun cached(vararg ids: String) = ids.associateWith { "aurelis://replay?key=$it" }

    @Test fun videoIncludesAllFramesInTheApprovedTimeline() {
        assertEquals(1305, pages.sumOf { it.exportFrameCount() })
        assertEquals(114, pages.first().exportFrameCount())
        assertEquals(138, pages.last().exportFrameCount())
    }

    @Test fun exportSegmentsPreserveTimingAndMergeIdenticalAdjacentSongs() {
        val track = ReplayTrack(song("a"), "file:///a.mp3")
        val segments = replayAudioSegments(pages, mapOf(pages[0] to track, pages[1] to track))
        assertEquals(2, segments.size)
        assertEquals(0L, segments[0].startMs)
        assertEquals(8000L, segments[0].durationMs)
        assertEquals(2, segments[0].pages.size)
        assertEquals(8000L, segments[1].startMs)
        assertEquals(35500L, segments[1].durationMs)
        assertEquals(null, segments[1].track)
    }

    @Test fun exportFadeUsesTheApproved800Milliseconds() {
        assertEquals(800L, REPLAY_EXPORT_FADE_MS)
        assertEquals(0f, replayExportFadeIn(0, 38400), 0.0001f)
        assertEquals(0.5f, replayExportFadeIn(19200, 38400), 0.0001f)
        assertEquals(1f, replayExportFadeIn(38400, 38400), 0.0001f)
    }

    @Test fun approvedTimelineHasTenSectionsAndFinishesInAbout44Seconds() {
        assertEquals(10, pages.size)
        assertEquals(43_500L, pages.sumOf { it.durationMillis() })
        assertTrue(pages.sumOf { it.durationMillis() } <= 44_000L)
        assertEquals(ReplayStoryPage.ARTISTS, pages[2])
        assertEquals(ReplayStoryPage.SONGS, pages[3])
        assertEquals(ReplayStoryPage.AI_PERSONALITY, pages[7])
        assertEquals(ReplayStoryPage.DISCOVERIES, pages[8])
        assertEquals(ReplayStoryPage.SUMMARY, pages.last())
    }

    @Test fun aiPersonalityAndDiscoveriesSyncTheirAssignedTracks() {
        val ids = arrayOf("top", "aiTrack", "discTrack", "other")
        val soundtrack = replaySoundtrack(
            summary = summary(*ids),
            pages = pages,
            library = emptyMap(),
            cachedSources = cached(*ids),
            aiPreferredTrackId = "aiTrack",
            discoveryTrackId = "discTrack",
        )
        assertEquals("aiTrack", soundtrack.getValue(ReplayStoryPage.AI_PERSONALITY).song.videoId)
        assertEquals("discTrack", soundtrack.getValue(ReplayStoryPage.DISCOVERIES).song.videoId)
    }

    @Test fun unavailableWinnerDoesNotPlayAnUnrelatedSong() {
        val soundtrack = replaySoundtrack(summary("winner", "other"), pages, emptyMap(), cached("other"))
        assertTrue(ReplayStoryPage.SONGS !in soundtrack)
    }

    @Test fun everyCardGetsMusicEvenWithFewerSongsThanCards() {
        val ids = arrayOf("a", "b")
        val soundtrack = replaySoundtrack(summary(*ids), pages, emptyMap(), cached(*ids))
        assertEquals(pages.toSet(), soundtrack.keys)
    }

    @Test fun topSongCardPlaysTheMostListenedSong() {
        val ids = arrayOf("top", "second", "third")
        val soundtrack = replaySoundtrack(summary(*ids), pages, emptyMap(), cached(*ids))
        assertEquals("top", soundtrack.getValue(ReplayStoryPage.SONGS).song.videoId)
        assertEquals("top", soundtrack.getValue(ReplayStoryPage.INTRO).song.videoId)
        assertEquals("top", soundtrack.getValue(ReplayStoryPage.SUMMARY).song.videoId)
    }

    @Test fun distinctRecordingsAreUsedBeforeAnyIsRepeated() {
        val ids = arrayOf("a", "b", "c", "d")
        val soundtrack = replaySoundtrack(summary(*ids), pages, emptyMap(), cached(*ids))
        val firstFour = pages.mapNotNull { soundtrack[it]?.song?.videoId }.distinct()
        assertTrue(firstFour.containsAll(ids.toList()))
    }

    @Test fun neighbouringCardsDoNotPlayTheSameRecording() {
        val ids = arrayOf("a", "b", "c")
        val soundtrack = replaySoundtrack(summary(*ids), pages, emptyMap(), cached(*ids))
        pages.zipWithNext().forEach { (first, second) ->
            assertTrue(
                "$first and $second share a recording",
                soundtrack.getValue(first).song.videoId != soundtrack.getValue(second).song.videoId,
            )
        }
    }

    @Test fun aSingleSongPlaysOnEveryCard() {
        val soundtrack = replaySoundtrack(summary("only"), pages, emptyMap(), cached("only"))
        assertEquals(pages.toSet(), soundtrack.keys)
        assertEquals(setOf("only"), soundtrack.values.map { it.song.videoId }.toSet())
    }

    @Test fun nothingPlayableMeansSilenceRatherThanInventedMusic() {
        // Songs that are in the history but neither on the device nor in the cache.
        val soundtrack = replaySoundtrack(summary("a", "b"), pages, emptyMap(), emptyMap())
        assertTrue(soundtrack.isEmpty())
    }

    @Test fun previewStartSkipsTheIntroWithoutRunningOutOfSong() {
        // 3:30 → 28% in.
        assertEquals(58_800L, replayPreviewStartMs(210_000L))
        // Very long recordings are capped rather than starting ten minutes in.
        assertEquals(70_000L, replayPreviewStartMs(1_200_000L))
        // Short ones still leave the whole preview window to play.
        assertEquals(12_000L, replayPreviewStartMs(40_000L))
        assertTrue(replayPreviewStartMs(40_000L) + REPLAY_PREVIEW_WINDOW_MS <= 40_000L)
    }

    @Test fun previewStartFallsBackToTheBeginning() {
        // C.TIME_UNSET is negative.
        assertEquals(0L, replayPreviewStartMs(Long.MIN_VALUE + 1))
        assertEquals(0L, replayPreviewStartMs(0L))
        // Shorter than the preview window.
        assertEquals(0L, replayPreviewStartMs(15_000L))
    }

    @Test fun exportAudioAndVideoDurationsMatchExactly() {
        val totalVideoFrames = pages.sumOf { it.exportFrameCount(REPLAY_EXPORT_FPS) }
        val videoDurationMs = (totalVideoFrames * 1000L) / REPLAY_EXPORT_FPS
        val totalAudioFrames = replayExportTotalAudioFrames(pages)
        val audioDurationMs = (totalAudioFrames.toLong() * 1000L) / REPLAY_EXPORT_SAMPLE_RATE
        assertEquals(43_500L, videoDurationMs)
        assertEquals(videoDurationMs, audioDurationMs)
    }

    @Test fun exportResamplingPreservesRealTimePlaybackSpeed() {
        // 1 second of 48 kHz output must consume exactly 44,100 source frames from a 44.1 kHz track
        val at1sFrom44k = replayExportSourceFramePosition(
            startUs = 12_000_000L,
            targetFrame = REPLAY_EXPORT_SAMPLE_RATE,
            bufferPresentationTimeUs = 12_000_000L,
            sourceSampleRate = 44_100,
        )
        assertEquals(44_100.0, at1sFrom44k, 0.01)

        // 1 second of 48 kHz output must consume exactly 48,000 source frames from a 48 kHz track
        val at1sFrom48k = replayExportSourceFramePosition(
            startUs = 0L,
            targetFrame = REPLAY_EXPORT_SAMPLE_RATE,
            bufferPresentationTimeUs = 0L,
            sourceSampleRate = 48_000,
        )
        assertEquals(48_000.0, at1sFrom48k, 0.01)
    }
}
