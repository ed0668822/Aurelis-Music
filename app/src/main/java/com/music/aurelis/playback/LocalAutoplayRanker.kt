// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.QueueTier
import com.music.aurelis.playback.QueueTimeline.asQueueEntry
import com.music.aurelis.intelligence.AdaptiveTasteModel
import kotlin.math.abs
import kotlin.math.ln

/**
 * B07: deterministic, pure ranking of already-known local tracks.
 * No decoding, database queries or network access. ARE adds a prefit taste signal.
 */
internal object LocalAutoplayRanker {
    fun suggest(
        seed: Song,
        candidates: List<Song>,
        existing: List<Song>,
        likedUris: Set<String>,
        playCounts: Map<String, Int>,
        limit: Int,
        taste: AdaptiveTasteModel = AdaptiveTasteModel.EMPTY,
        acousticBoost: (Song) -> Double = { 0.0 },
        learnedBoost: (Song) -> Double = { 0.0 },
        bpmFor: (Song) -> Double? = { null },
        intelligenceScores: Map<String, Double> = emptyMap(),
        dislikedUris: Set<String> = emptySet(),
    ): List<Song> {
        if (limit <= 0 || seed.localUri.isNullOrBlank()) return emptyList()
        val excluded = existing.mapNotNullTo(HashSet()) { it.localUri }
        seed.localUri?.let(excluded::add)
        val seen = HashSet<String>()
        val pool = candidates.asSequence().filter { song ->
            val uri = song.localUri
            !uri.isNullOrBlank() && uri !in excluded && seen.add(uri)
        }.take(850).toList()
        if (pool.isEmpty()) return emptyList()

        val recentArtists = existing.takeLast(8).map { it.artist.lowercase().trim() }
        val artistsSelected = ArrayList<String>()
        val chosen = ArrayList<Song>(minOf(limit, pool.size))
        val used = HashSet<String>()
        val seedBpm = bpmFor(seed)?.takeIf { it in 45.0..230.0 }
        val seedArtist = seed.artist.lowercase().trim()
        val candidateBpms = pool.associateWith(bpmFor)
        val tasteBoosts = pool.associateWith {
            taste.boost(it.artist, it.albumName) + acousticBoost(it).takeIf(Double::isFinite)?.coerceIn(-10.0, 10.0).orZeroDouble() +
                learnedBoost(it).takeIf(Double::isFinite)?.coerceIn(-72.0, 12.0).orZeroDouble() +
                intelligenceScores[it.localUri]?.takeIf(Double::isFinite)?.coerceIn(-96.0, 72.0).orZeroDouble()
        }
        repeat(minOf(limit, pool.size)) { index ->
            val previousBpm = chosen.lastOrNull()?.let { candidateBpms[it] }?.takeIf { it in 45.0..230.0 } ?: seedBpm
            val available = pool.asSequence().filter { it.localUri !in used }
            // Avoid explicit dislikes whenever alternatives remain. Don't let the
            // heuristic signals bury a deliberate rating under numeric boosts.
            val selectable = if (dislikedUris.isNotEmpty() && available.any { it.localUri !in dislikedUris }) {
                available.filter { it.localUri !in dislikedUris }
            } else available
            val best = selectable.maxByOrNull { song ->
                val artist = song.artist.lowercase().trim()
                val count = playCounts[song.videoId].orZero()
                val candidateBpm = candidateBpms[song]?.takeIf { it in 45.0..230.0 }
                val bpmDistance = if (previousBpm != null && candidateBpm != null) {
                    minOf(
                        abs(previousBpm - candidateBpm),
                        abs(previousBpm - candidateBpm * 2.0),
                        abs(previousBpm * 2.0 - candidateBpm),
                    )
                } else null
                val bpmAffinity = if (bpmDistance != null) (25.0 - bpmDistance).coerceAtLeast(0.0) else 0.0
                val favorite = if (song.localUri in likedUris) 18.0 else 0.0
                val history = ln(1.0 + count.coerceAtLeast(0)) * 4.0
                val artistAffinity = if (artist == seedArtist) 13.0 else 0.0
                val varietyPenalty = artistsSelected.count { it == artist } * 20.0 +
                    recentArtists.count { it == artist } * 7.0
                // Stable tie-break avoids always choosing alphabetic first.
                val rotation = (song.localUri.orEmpty().hashCode() xor
                    seed.videoId.hashCode() xor index).ushr(1) % 1000 / 1000.0
                favorite + history + artistAffinity + bpmAffinity +
                    tasteBoosts.getValue(song) - varietyPenalty + rotation
            } ?: return chosen.map { it.asQueueEntry(QueueTier.AUTOPLAY) }
            chosen += best
            artistsSelected += best.artist.lowercase().trim()
            used += best.localUri.orEmpty()
        }
        return chosen.map { it.asQueueEntry(QueueTier.AUTOPLAY) }
    }

    private fun Double?.orZeroDouble(): Double = this ?: 0.0
    private fun Int?.orZero(): Int = this ?: 0
}
