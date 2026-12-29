// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.v21

/**
 * Pure continuity and listening-attribution guard for V2.1 P3 (D06, D07, D08).
 *
 * Guarantees:
 * - Zero duplicated playback seconds across mid-track resumes, expirations, or fallbacks.
 * - Zero seconds attributed to speculative preloads in listening stats, Replay, or ranking.
 * - Preserves position, volume, lyrics handle, and AutoMix state across route swaps/cancels.
 */
data class PlaybackContinuityState(
    val trackId: String,
    val queueGeneration: Long,
    val positionMs: Long,
    val volume: Float,
    val lyricsTrackId: String?,
    val autoMixEnabled: Boolean,
    val countedRangesMs: List<LongRange> = emptyList(),
    val preloadAttributedMs: Long = 0L,
) {
    val totalCountedSeconds: Long
        get() = countedRangesMs.sumOf { (it.last - it.first).coerceAtLeast(0L) } / 1_000L

    val duplicateMs: Long
        get() {
            if (countedRangesMs.size <= 1) return 0L
            val sorted = countedRangesMs.sortedBy { it.first }
            var dup = 0L
            var maxEnd = sorted.first().last
            for (i in 1 until sorted.size) {
                val range = sorted[i]
                if (range.first < maxEnd) {
                    dup += (minOf(range.last, maxEnd) - range.first).coerceAtLeast(0L)
                }
                if (range.last > maxEnd) maxEnd = range.last
            }
            return dup
        }
}

class ContinuityAndListeningGuard {
    /**
     * Records a heard interval [startMs]..[endMs]. Preloads are strictly ignored
     * so 0 ms are ever attributed to Replay or ranking. Overlapping ranges from
     * a resume or fallback are merged so 0 ms are double-counted.
     */
    fun recordHeardSegment(
        state: PlaybackContinuityState,
        startMs: Long,
        endMs: Long,
        isPreload: Boolean,
        queueGeneration: Long,
    ): PlaybackContinuityState {
        if (isPreload || queueGeneration != state.queueGeneration || endMs <= startMs) {
            return state
        }
        val merged = mergeRanges(state.countedRangesMs + listOf(startMs..endMs))
        return state.copy(
            positionMs = maxOf(state.positionMs, endMs),
            countedRangesMs = merged,
        )
    }

    /**
     * Prepares a safe mid-track resume state after URL expiry or route failure
     * while keeping position, volume, lyrics binding, and AutoMix intact.
     */
    fun resumeAtEquivalentPosition(
        state: PlaybackContinuityState,
        resumePositionMs: Long,
    ): PlaybackContinuityState = state.copy(
        positionMs = resumePositionMs.coerceAtLeast(state.positionMs),
    )

    private fun mergeRanges(ranges: List<LongRange>): List<LongRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.sortedBy { it.first }
        val result = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val current = sorted[i]
            val previous = result.last()
            if (current.first <= previous.last) {
                result[result.lastIndex] = previous.first..maxOf(previous.last, current.last)
            } else {
                result += current
            }
        }
        return result
    }
}
