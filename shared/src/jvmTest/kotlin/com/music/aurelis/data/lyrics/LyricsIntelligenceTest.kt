// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.data.lyrics

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricsIntelligenceTest {
    private val duration = 120_000L
    private val sourceOrder = listOf(LyricsSource.LRCLIB, LyricsSource.YOUTUBE_TRANSCRIPT, LyricsSource.GENIUS)
    private fun lyrics(source: LyricsSource, vararg times: Long) =
        LyricsRepository.Result(source, times.mapIndexed { index, time -> LyricLine(time, "Line ${index + 1}") })

    @Test
    fun genuineTimingOutranksTextAndTruncatedCaptions() {
        val plain = lyrics(LyricsSource.GENIUS, 0, 0, 0)
        val fragment = lyrics(LyricsSource.YOUTUBE_TRANSCRIPT, 10_000, 12_000, 15_000)
        val full = lyrics(LyricsSource.LRCLIB, 2_000, 38_000, 85_000)
        assertEquals(full, LyricsIntelligence.best(listOf(plain, fragment, full), duration, false, sourceOrder))
    }

    @Test
    fun exactRecordingWinsComparableTimingButCanDeferToSyllablePreference() {
        val fuzzy = lyrics(LyricsSource.LRCLIB, 2_000, 38_000, 85_000)
        val timedFuzzy = fuzzy.copy(lines = fuzzy.lines.map { line ->
            line.copy(words = listOf(LyricWord(line.timeMs, line.timeMs + 450, line.text)))
        })
        val exact = lyrics(LyricsSource.YOUTUBE_TRANSCRIPT, 2_000, 38_000, 85_000)
        assertEquals(exact, LyricsIntelligence.best(listOf(timedFuzzy, exact), duration, false, sourceOrder))
        assertEquals(timedFuzzy, LyricsIntelligence.best(listOf(timedFuzzy, exact), duration, true, sourceOrder))
    }

    @Test
    fun mismatchedTimingDegradesToPlainTextWhenNoOtherTextExists() {
        val wrongRecording = lyrics(LyricsSource.YOUTUBE_TRANSCRIPT, 1_000, 80_000, 160_000)
        assertFalse(LyricsIntelligence.timing(wrongRecording.lines, duration).timed)
        val fallback = LyricsIntelligence.best(listOf(wrongRecording), duration, true, sourceOrder)
        assertEquals(wrongRecording.lines.map(LyricLine::text), fallback?.lines?.map(LyricLine::text))
        assertTrue(fallback?.lines?.all { it.timeMs == 0L && it.words.isEmpty() } == true)
    }

    @Test
    fun invalidIntervalsDoNotCountAsSyllableSync() {
        val line = LyricLine(2_000, "Words", words = listOf(LyricWord(2_500, 2_400, "Words")))
        assertEquals(1, LyricsIntelligence.timing(listOf(line), duration).level)
        val candidate = LyricsRepository.Result(LyricsSource.LRCLIB, listOf(line))
        assertEquals(
            listOf(line.copy(words = emptyList())),
            LyricsIntelligence.best(listOf(candidate), duration, true, sourceOrder)?.lines,
        )
    }

    @Test
    fun comparableFuzzySourcesKeepTheirConfiguredPriority() {
        val a = lyrics(LyricsSource.LRCLIB, 2_000, 38_000, 85_000)
        val b = a.copy(source = LyricsSource.MUSIXMATCH)
        assertEquals(b, LyricsIntelligence.best(listOf(a, b), duration, false, listOf(b.source, a.source)))
    }

    @Test
    fun verifiedRecordingBeatsFuzzyWordTimingAtComparableCoverage() {
        val exact = lyrics(LyricsSource.LRC_RED, 2_000, 38_000, 85_000).copy(verifiedRecording = true)
        val fuzzy = lyrics(LyricsSource.BETTER_LYRICS, 2_000, 38_000, 85_000)
        val words = fuzzy.copy(lines = fuzzy.lines.map { line ->
            line.copy(words = listOf(LyricWord(line.timeMs, line.timeMs + 450, line.text)))
        })
        assertEquals(exact, LyricsIntelligence.best(listOf(words, exact), duration, true, listOf(words.source, exact.source)))
    }

    @Test
    fun slowPriorityProviderCannotBlockAnAlreadyTimedCandidate() = runBlocking {
        val lyrics = lyrics(LyricsSource.LRCLIB, 2_000, 38_000, 85_000)
        val slow = CompletableDeferred<LyricsRepository.Result?>()
        val fast = CompletableDeferred<LyricsRepository.Result?>(lyrics)
        var geniusStarted = false
        val genius = async(start = CoroutineStart.LAZY) {
            geniusStarted = true
            null
        }
        try {
            val race = listOf(LyricsSource.BETTER_LYRICS to slow, lyrics.source to fast, LyricsSource.GENIUS to genius)
            val found = withTimeout(1_000) {
                LyricsIntelligence.fromRace(race, duration, false, race.map { it.first }, graceMs = 5)
            }
            assertEquals(lyrics, found)
            assertFalse(geniusStarted)
        } finally {
            slow.cancel()
            genius.cancel()
        }
    }


    @Test
    fun availableRecordingMetadataOutweighsProviderOrderAndEarlierMisses() {
        val wrong = lyrics(LyricsSource.LRCLIB, 2_000, 38_000, 85_000)
            .copy(title = "Coração (Live)", artist = "Another artist", durationMs = 148_000)
        val exact = wrong.copy(source = LyricsSource.MUSIXMATCH, title = "Coração", artist = "Artista",
            durationMs = duration)
        assertEquals(exact, LyricsIntelligence.best(listOf(wrong, exact), duration, false,
            sourceOrder, "Coracao", "Artista", mapOf(LyricsSource.MUSIXMATCH to -8)))
    }

    @Test
    fun remasterAndFeaturingVariantsMatchWhileStructuralEditionsRemainPenalized() {
        val remasterMatch = LyricsIntelligence.recordingMatch(
            title = "Heroes - 2017 Remaster",
            artist = "David Bowie",
            durationMs = duration,
            candidateTitle = "Heroes",
            candidateArtist = "David Bowie",
            candidateDurationMs = duration,
        )
        val featuringMatch = LyricsIntelligence.recordingMatch(
            title = "Get Lucky (feat. Pharrell Williams)",
            artist = "Daft Punk feat. Pharrell Williams",
            durationMs = duration,
            candidateTitle = "Get Lucky",
            candidateArtist = "Daft Punk",
            candidateDurationMs = duration,
        )
        val liveMismatch = LyricsIntelligence.recordingMatch(
            title = "Heroes - 2017 Remaster",
            artist = "David Bowie",
            durationMs = duration,
            candidateTitle = "Heroes (Live)",
            candidateArtist = "David Bowie",
            candidateDurationMs = duration,
        )
        val partMismatch = LyricsIntelligence.recordingMatch(
            title = "Shine On (Part 1)",
            artist = "Band",
            durationMs = duration,
            candidateTitle = "Shine On (Part 2)",
            candidateArtist = "Band",
            candidateDurationMs = duration,
        )
        val bandTheMismatch = LyricsIntelligence.recordingMatch(
            title = "EARFQUAKE",
            artist = "Tyler, The Creator",
            durationMs = duration,
            candidateTitle = "EARFQUAKE",
            candidateArtist = "Tyler",
            candidateDurationMs = duration,
        )

        assertTrue(remasterMatch >= 26)
        assertTrue(featuringMatch >= 24)
        assertTrue(liveMismatch < 0)
        assertTrue(partMismatch < 0)
        assertTrue(bandTheMismatch < 12)
    }
}
