// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.player

import com.music.aurelis.data.lyrics.LyricLine

/**
 * Index one immutable lyric sheet. The last equal start wins as before.
 * Unordered provider rows keep their original order, including after a seek.
 */
internal class LyricTimeline(private val lines: List<LyricLine>) {
    private val starts = LongArray(lines.size) { lines[it].timeMs }
    private val ordered = (1 until starts.size).all { starts[it - 1] <= starts[it] }
    val isSynced = starts.any { it > 0L }

    // The one-line preview only needs starts. Build the overlap index for the
    // full panel, where an earlier backing voice can outlast several lead rows.
    private val prefixEnds by lazy {
        var end = Long.MIN_VALUE
        LongArray(lines.size) { index ->
            val line = lines[index]
            if (!line.isGap && (line.hasKnownEnd || line.background?.hasKnownEnd == true)) {
                end = maxOf(end, line.endMs)
            }
            end
        }
    }
    private val singles by lazy { Array(lines.size) { listOf(it) } }

    fun latestAt(positionMs: Long): Int =
        if (ordered) starts.upperBound(positionMs) - 1 else starts.indexOfLast { it <= positionMs }

    private fun unfinished(index: Int, positionMs: Long): Boolean {
        val line = lines[index]
        return !line.isGap && (line.hasKnownEnd || line.background?.hasKnownEnd == true) &&
            line.timeMs <= positionMs && positionMs < line.endMs
    }

    fun firstActiveAt(positionMs: Long, latest: Int = latestAt(positionMs)): Int {
        if (latest <= 0 || prefixEnds[latest - 1] <= positionMs) return latest
        // At and before the last expired prefix nothing can still be singing.
        val first = prefixEnds.upperBound(positionMs)
        if (ordered) return first
        for (index in first until latest) if (unfinished(index, positionMs)) return index
        return latest
    }

    fun activeRowsAt(positionMs: Long): List<Int> {
        val latest = latestAt(positionMs)
        if (latest < 0) return emptyList()
        val first = firstActiveAt(positionMs, latest)
        if (first == latest) return singles[latest]
        return (first..latest).filter { it == latest || unfinished(it, positionMs) }
    }

    private fun LongArray.upperBound(positionMs: Long): Int {
        var low = 0
        var high = size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (this[mid] <= positionMs) low = mid + 1 else high = mid
        }
        return low
    }
}

/** One-off lookup for callers without a retained timeline. */
internal fun activeLyricRows(lines: List<LyricLine>, positionMs: Long): List<Int> =
    LyricTimeline(lines).activeRowsAt(positionMs)
