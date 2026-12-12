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
        includeOnline: Boolean = false,
        goal: MusicRankingGoal = MusicRankingGoal.LIBRARY,
        onDecision: (DecisionMode) -> Unit = {},
    ): List<Song> {
        if (conventional.size < 2 || snapshot.tracks.isEmpty()) return conventional
        fun Song.targetKey(): String? =
            if (includeOnline) localUri?.takeIf { it.isNotBlank() } ?: videoId.takeIf { it.isNotBlank() }
            else localUri?.takeIf { it.isNotBlank() }

        val eligible = conventional.asSequence().filter { it.targetKey() != null }
        // Prefer explicit evidence wherever it occurs, even beyond the candidate cap.
        val cap = LocalMusicIntelligence.MAX_CANDIDATES
        val evidence = eligible.filter { it.targetKey() in snapshot.tracks }.distinctBy { it.targetKey() }.take(cap).toList()
        val candidates = (evidence.asSequence() + eligible).distinctBy { it.targetKey() }.take(cap)
            .mapNotNull { song -> song.targetKey()?.let { MusicCandidate(it, song.artist, song.albumName) } }
            .toList()
        if (candidates.isEmpty()) return conventional
        val ranked = LocalMusicIntelligence.prepare(snapshot, enabled = true, nowMs = nowMs, budget = budget)
            .rank(
                MusicRankingRequest(
                    goal = goal,
                    candidates = candidates,
                    limit = cap,
                ),
            )
        val scores = ranked.filter { it.confidence != MusicConfidence.NONE && it.score != 0.0 }
            .associate { it.candidate.id to it.score }
        if (scores.isEmpty()) return conventional
        onDecision(ranked.decisionMode())
        // Do not move rows without direct or inherited taste evidence relative to each other.
        return conventional.sortedWith(
            compareBy<Song> { song -> song.targetKey()?.let { snapshot.tracks[it]?.rating == -1 } == true }
                .thenByDescending { song -> song.targetKey()?.let(scores::get) ?: 0.0 },
        )
    }
}
