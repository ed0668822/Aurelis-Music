// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import com.music.aurelis.data.model.Song

/** The result changes presentation only: the caller keeps the conventional list for playback. */
internal object IntelligenceLibraryRanker {
    fun rank(
        conventional: List<Song>,
        snapshot: IntelligenceSnapshot,
        budget: IntelligenceBudget,
        nowMs: Long,
        onDecision: (DecisionMode) -> Unit = {},
    ): List<Song> {
        if (conventional.size < 2 || snapshot.tracks.isEmpty()) return conventional
        val local = conventional.asSequence().filter { !it.localUri.isNullOrBlank() }
        // Prefer explicit evidence wherever it occurs, even beyond the candidate cap.
        val cap = LocalMusicIntelligence.MAX_CANDIDATES
        val evidence = local.filter { it.localUri in snapshot.tracks }.distinctBy { it.localUri }.take(cap).toList()
        val ranked = LocalMusicIntelligence.prepare(snapshot, enabled = true, nowMs = nowMs, budget = budget)
            .rank(
                MusicRankingRequest(
                    goal = MusicRankingGoal.LIBRARY,
                    candidates = (evidence.asSequence() + local).distinctBy { it.localUri }.take(cap)
                        .map { MusicCandidate(it.localUri.orEmpty(), it.artist, it.albumName) }.toList(),
                    limit = cap,
                ),
            )
        val scores = ranked.filter { it.confidence != MusicConfidence.NONE && it.score != 0.0 }
            .associate { it.candidate.id to it.score }
        if (scores.isEmpty()) return conventional
        onDecision(ranked.decisionMode())
        // Do not move rows without direct or inherited taste evidence relative to each other.
        return conventional.sortedWith(
            compareBy<Song> { snapshot.tracks[it.localUri]?.rating == -1 }
                .thenByDescending { scores[it.localUri] ?: 0.0 },
        )
    }
}
