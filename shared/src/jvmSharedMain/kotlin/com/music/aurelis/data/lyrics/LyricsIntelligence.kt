// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.data.lyrics

/** Local, deterministic assessment of the provider data already available for this recording. */
internal object LyricsIntelligence {
    internal data class Timing(val textLines: Int, val level: Int, val coverage: Int) {
        val timed get() = level > 0
    }

    fun timing(lines: List<LyricLine>, durationMs: Long): Timing {
        val text = lines.filterNot { it.text.isBlank() }
        if (text.isEmpty()) return Timing(0, 0, 0)
        val starts = text.map(LyricLine::timeMs)
        val limit = durationMs.takeIf { it in 1..86_400_000L }?.let { it + (it / 40L).coerceIn(1_500L, 5_000L) }
        val ends = text.flatMap { listOfNotNull(it.sungUntilMs, it.words.lastOrNull()?.endMs) }
        val valid = starts.none { it < 0L } && starts.zipWithNext().none { (a, b) -> b < a } &&
            (limit == null || starts.all { it <= limit } && ends.all { it <= limit })
        val unique = starts.distinct().size
        if (!valid || starts.none { it > 0L } || (text.size >= 4 && unique * 3 < text.size)) {
            return Timing(text.size, 0, 0)
        }
        val wordLines = text.count { it.words.isNotEmpty() && validWordTiming(it) }
        val level = if (wordLines > 0 && wordLines * 2 >= text.size) 2 else 1
        // Avoid identifying an incomplete transcript as a full song merely because a few
        // captions have timecodes. Don't penalize normal intros or instrumental outros.
        val coverage = if (durationMs <= 0L) 1 else when {
            starts.last() - starts.first() >= durationMs / 2 -> 2
            starts.last() - starts.first() >= durationMs / 5 -> 1
            else -> 0
        }
        return Timing(text.size, level, coverage)
    }

    fun best(
        candidates: List<LyricsRepository.Result>,
        durationMs: Long,
        prioritizeSyllables: Boolean,
        order: List<LyricsSource>,
    ): LyricsRepository.Result? {
        val assessed = candidates.distinctBy { it.source }.map { it to timing(it.lines, durationMs) }
            .filter { (_, quality) -> quality.textLines > 0 }
        val winner = assessed.maxWithOrNull(compareBy<Pair<LyricsRepository.Result, Timing>> { (_, quality) ->
            quality.timed
        }.thenBy { (_, quality) ->
            quality.coverage
        }.thenBy { (_, quality) ->
            if (prioritizeSyllables) quality.level else 0
        }.thenBy { (result, quality) ->
            // At comparable coverage and configured timing quality, prefer a source
            // keyed by this video instead of a fuzzy title shared by multiple editions.
            quality.timed && (result.source == LyricsSource.YOUTUBE_TRANSCRIPT || result.source == LyricsSource.SIMP_MUSIC)
        }.thenBy { (result, quality) ->
            !quality.timed && result.lines.all { it.timeMs == 0L && it.words.isEmpty() && it.sungUntilMs == null }
        }.thenBy { (result, _) ->
            -(order.indexOf(result.source).takeIf { it >= 0 } ?: Int.MAX_VALUE)
        }) ?: return null
        if (winner.second.timed) {
            if (winner.first.lines.all(::validWordTiming)) return winner.first
            return winner.first.copy(lines = winner.first.lines.map {
                if (validWordTiming(it)) it else it.copy(words = emptyList())
            })
        }
        if (winner.first.lines.none { it.timeMs != 0L || it.words.isNotEmpty() || it.sungUntilMs != null }) return winner.first
        // Don't invent replacement timing for a mismatched recording. The player uses
        // zero starts with no word or end timestamps to represent ordinary readable text.
        return winner.first.copy(lines = winner.first.lines.map { LyricLine(0L, it.text) })
    }

    private fun validWordTiming(line: LyricLine): Boolean =
        line.words.all { it.startMs >= 0L && it.endMs > it.startMs } &&
            line.words.zipWithNext().none { (first, second) -> second.startMs < first.startMs }
}
