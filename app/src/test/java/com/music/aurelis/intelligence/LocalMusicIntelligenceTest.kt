// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMusicIntelligenceTest {
    private val steady = IntelligenceBudget(100, 0)
    private val reduced = IntelligenceBudget(0, 0)
    private val songs = listOf(MusicCandidate("a", "Sun"), MusicCandidate("b", "Moon"), MusicCandidate("c", "Sun"))

    @Test
    fun coldAndPausedRankingPreserveOrderWithoutInventingEvidence() {
        val cold = LocalMusicIntelligence.prepare(IntelligenceSnapshot(), true, 0, steady)
        val paused = LocalMusicIntelligence.prepare(
            IntelligenceSnapshot(mapOf("b" to LearnedTrack("Moon", rating = 1))),
            false, 0, steady,
        )
        for (ranker in listOf(cold, paused)) {
            val rows = ranker.rank(MusicRankingRequest(MusicRankingGoal.HOME, songs))
            assertEquals(songs, rows.map { it.candidate })
            assertTrue(rows.all { it.signals.isEmpty() && it.confidence == MusicConfidence.NONE })
        }
    }

    @Test
    fun explicitDislikeBeatsConflictingHistoryAndExclusionsAreNeverOverridden() {
        val snapshot = IntelligenceSnapshot(
            mapOf("a" to LearnedTrack("Sun", plays = 50, rating = -1), "b" to LearnedTrack("Moon", rating = 1)),
            revision = 12,
        )
        val ranker = LocalMusicIntelligence.prepare(snapshot, true, 0, steady)
        val rows = ranker.rank(MusicRankingRequest(MusicRankingGoal.AUTOPLAY, songs + songs[2], setOf("b")))
        assertEquals(12L, ranker.sourceRevision)
        assertEquals(listOf("c", "a"), rows.map { it.candidate.id })
        assertEquals(MusicConfidence.HIGH, rows.last().confidence)
        assertTrue(rows.last().signals.any { it.reason == MusicReason.EXPLICIT_RATING && it.points < 0 })
    }

    @Test
    fun shortTermSignalsFavorRelatedMusicButAvoidRepeatingTheSameTrack() {
        val snapshot = IntelligenceSnapshot(session = IntelligenceSession().record("a", " sun ", true, 100))
        fun rank(time: Long, goal: MusicRankingGoal) = LocalMusicIntelligence.prepare(snapshot, true, time, steady)
            .rank(MusicRankingRequest(goal, songs))
        assertEquals(listOf("c", "b", "a"), rank(150, MusicRankingGoal.AUTOPLAY).map { it.candidate.id })
        assertTrue(rank(150, MusicRankingGoal.AUTOPLAY).first().signals.any { it.reason == MusicReason.THIS_SESSION })
        assertEquals(songs, rank(150, MusicRankingGoal.LIBRARY).map { it.candidate })
        assertEquals(songs, rank(2_000_000, MusicRankingGoal.AUTOPLAY).map { it.candidate })
        assertEquals(songs, LocalMusicIntelligence.prepare(IntelligenceSnapshot(resetEpoch = 1), true, 150, steady)
            .rank(MusicRankingRequest(MusicRankingGoal.AUTOPLAY, songs)).map { it.candidate })
    }

    @Test
    fun optionalAcousticMetadataAddsAFitHintNotAClaimAboutTaste() {
        val candidates = listOf(
            MusicCandidate("a", "Sun", acoustic = AcousticSignature(bpm = 160.0)),
            MusicCandidate("b", "Moon"),
            MusicCandidate("c", "Sun", acoustic = AcousticSignature(bpm = 120.0)),
        )
        val request = MusicRankingRequest(MusicRankingGoal.AUTOMIX, candidates, current = AcousticSignature(bpm = 120.0))
        val rows = LocalMusicIntelligence.prepare(IntelligenceSnapshot(), true, 0, steady).rank(request)
        assertEquals(listOf("c", "b", "a"), rows.map { it.candidate.id })
        assertEquals(MusicReason.TRANSITION_FIT, rows.first().signals.single().reason)
        assertEquals(MusicConfidence.NONE, rows.first().confidence)
        assertTrue(rows[1].signals.isEmpty())
        assertEquals(candidates, LocalMusicIntelligence.prepare(IntelligenceSnapshot(), true, 0, reduced)
            .rank(request).map { it.candidate })

        val harmonicCandidates = listOf(
            MusicCandidate("clash", "Sun", acoustic = AcousticSignature(bpm = 124.0, key = "C# major")),
            MusicCandidate("fifth", "Moon", acoustic = AcousticSignature(bpm = 124.0, key = "G major")),
        )
        val harmonicRows = LocalMusicIntelligence.prepare(IntelligenceSnapshot(), true, 0, steady).rank(
            MusicRankingRequest(
                goal = MusicRankingGoal.AUTOMIX,
                candidates = harmonicCandidates,
                current = AcousticSignature(bpm = 124.0, key = "C major"),
            ),
        )
        assertEquals(listOf("fifth", "clash"), harmonicRows.map { it.candidate.id })
    }

    @Test
    fun boundedSessionKeepsOneLatestSignalPerTrack() {
        var session = IntelligenceSession()
        repeat(40) { session = session.record("$it", "Artist", true, it.toLong()) }
        session = session.record("39", "ARTIST", false, 40)
        assertEquals(IntelligenceSession.MAX_EVENTS, session.recent(40).size)
        assertFalse(session.recent(40).last().played)
        assertEquals(1, session.recent(40).count { it.trackId == "39" })
        assertTrue(session.recent(39).isEmpty())
    }
}
