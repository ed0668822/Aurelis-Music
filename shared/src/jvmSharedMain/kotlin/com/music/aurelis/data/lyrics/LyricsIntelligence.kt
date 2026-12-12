// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.data.lyrics

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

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

    /**
     * The same eager, enabled providers have already started. A slow one no longer
     * blocks a well-timed answer from a lower slot. Once there is decent timing,
     * give the other requests a short grace period; source order still breaks ties.
     */
    suspend fun fromRace(
        race: List<Pair<LyricsSource, Deferred<LyricsRepository.Result?>>>,
        durationMs: Long,
        prioritizeSyllables: Boolean,
        order: List<LyricsSource>,
        graceMs: Long = 180L,
        title: String = "",
        artist: String = "",
        reliability: Map<LyricsSource, Int> = emptyMap(),
        preferred: LyricsSource? = null,
    ): LyricsRepository.Result? {
        val eager = race.filterNot { it.first == LyricsSource.GENIUS }.map { it.second }
        val notifications = Channel<Deferred<LyricsRepository.Result?>>(eager.size.coerceAtLeast(1))
        val handles = eager.map { job -> job.invokeOnCompletion { notifications.trySend(job) } }
        val answers = mutableListOf<LyricsRepository.Result>()
        var remaining = eager.size
        suspend fun collectOne(): LyricsRepository.Result? {
            remaining--
            return notifications.receive().await()?.also(answers::add)
        }
        try {
            while (remaining > 0) {
                val candidate = collectOne() ?: continue
                val quality = timing(candidate.lines, durationMs)
                if (quality.timed && quality.coverage >= 1) {
                    val waitMs = if (prioritizeSyllables && quality.level == 1) graceMs * 3 else graceMs
                    withTimeoutOrNull(waitMs) { while (remaining > 0) collectOne() }
                    break
                }
            }
            // Genius is still lazy and runs only as a genuine last resort, never to
            // compare with a usable answer. Never start a disabled provider.
            if (answers.none { it.lines.any { line -> line.text.isNotBlank() } }) {
                race.firstOrNull { it.first == LyricsSource.GENIUS }?.second?.await()?.let(answers::add)
            }
        } finally {
            handles.forEach { it.dispose() }
            notifications.cancel()
        }
        return best(answers, durationMs, prioritizeSyllables, order, title, artist, reliability, preferred)
    }

    fun best(
        candidates: List<LyricsRepository.Result>,
        durationMs: Long,
        prioritizeSyllables: Boolean,
        order: List<LyricsSource>,
        title: String = "",
        artist: String = "",
        reliability: Map<LyricsSource, Int> = emptyMap(),
        preferred: LyricsSource? = null,
    ): LyricsRepository.Result? {
        val assessed = candidates.distinctBy { it.source }.map { it to timing(it.lines, durationMs) }
            .filter { (_, quality) -> quality.textLines > 0 }
        val winner = assessed.maxWithOrNull(compareBy<Pair<LyricsRepository.Result, Timing>> { (_, quality) ->
            quality.timed
        }.thenBy { (_, quality) ->
            quality.coverage
        }.thenBy { (result, _) ->
            recordingMatch(title, artist, durationMs, result.title, result.artist, result.durationMs)
        }.thenBy { (result, quality) ->
            quality.timed && result.verifiedRecording
        }.thenBy { (_, quality) ->
            if (prioritizeSyllables) quality.level else 0
        }.thenBy { (result, quality) ->
            // At comparable coverage and configured timing quality, prefer a source
            // keyed by this video instead of a fuzzy title shared by multiple editions.
            quality.timed && (result.source == LyricsSource.YOUTUBE_TRANSCRIPT || result.source == LyricsSource.SIMP_MUSIC)
        }.thenBy { (result, quality) ->
            !quality.timed && result.lines.all { it.timeMs == 0L && it.words.isEmpty() && it.sungUntilMs == null }
        }.thenBy { (result, _) ->
            result.source == preferred
        }.thenBy { (result, _) ->
            reliability[result.source] ?: 0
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

    private val accents = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val bracketedQualifier = Regex("""\(([^()]*)\)|\[([^\[\]]*)\]""")
    private val dashSplit = Regex("""\s+[-–—]\s+""")
    private val artistFeaturingSplit = Regex("""\b(?:feat|ft|featuring|with)\b.*""", RegexOption.IGNORE_CASE)
    private val multiArtistDelimiter = Regex("""(?:\s*(?:,|;|&)\s*|\s+(?:/|x)\s+)""", RegexOption.IGNORE_CASE)

    private val structuralKeywords = setOf(
        "live", "acoustic", "remix", "instrumental", "karaoke", "extended",
        "sped", "slowed", "demo", "reprise", "commentary", "cover", "medley", "unplugged",
    )
    private val benignEditionKeywords = setOf(
        "remaster", "remastered", "feat", "ft", "featuring", "with", "explicit",
        "clean", "official", "audio", "video", "lyric", "lyrics", "visualizer",
        "hd", "hq", "mono", "stereo", "deluxe", "anniversary", "edition", "bonus",
    )

    private data class TitleProfile(
        val literal: String,
        val canonical: String,
        val structural: Set<String>,
    )

    private fun stripAccents(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(accents, "")

    private fun comparable(text: String): String =
        stripAccents(text).replace(separators, " ").trim()

    private fun parseTitleProfile(raw: String): TitleProfile {
        val literal = comparable(raw)
        val lowered = stripAccents(raw).trim()
        val qualifiers = ArrayList<String>(4)
        val withoutBrackets = bracketedQualifier.replace(lowered) { match ->
            val inner = match.groupValues[1].ifEmpty { match.groupValues[2] }
            if (inner.isNotBlank()) qualifiers.add(inner)
            " "
        }
        val dashParts = dashSplit.split(withoutBrackets)
        val baseRaw = if (dashParts.isNotEmpty() && comparable(dashParts[0]).isNotEmpty()) {
            for (i in 1 until dashParts.size) qualifiers.add(dashParts[i])
            dashParts[0]
        } else {
            withoutBrackets
        }

        val structural = LinkedHashSet<String>()
        val extraTitleParts = ArrayList<String>(2)
        for (q in qualifiers) {
            val words = q.replace(separators, " ").trim().split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            var hasStructural = false
            for (w in words) {
                if (w in structuralKeywords) {
                    structural.add(w)
                    hasStructural = true
                }
            }
            if (words.contains("radio") && words.contains("edit")) {
                structural.add("radio_edit")
                hasStructural = true
            }
            if (hasStructural) continue

            val isBenignEdition = words.any { it in benignEditionKeywords } ||
                (words.contains("version") && (words.contains("album") || words.contains("single") || words.contains("original"))) ||
                (words.contains("mix") && words.contains("original"))
            if (!isBenignEdition) {
                extraTitleParts.add(words.joinToString(" "))
            }
        }

        val baseComparable = baseRaw.replace(separators, " ").trim()
            .replace(artistFeaturingSplit, "")
            .trim()
        val canonicalParts = buildList {
            if (baseComparable.isNotEmpty()) add(baseComparable)
            addAll(extraTitleParts)
        }
        val canonical = canonicalParts.joinToString(" ").trim().ifEmpty { literal }
        return TitleProfile(literal = literal, canonical = canonical, structural = structural)
    }

    private fun titleScore(expected: String, actual: String?): Int {
        if (expected.isBlank() || actual.isNullOrBlank()) return 0
        val exp = parseTitleProfile(expected)
        val act = parseTitleProfile(actual)
        if (exp.literal == act.literal) return 16
        if (exp.structural != act.structural) return -16
        return if (exp.canonical.isNotEmpty() && exp.canonical == act.canonical) 14 else -16
    }

    private fun artistWithoutFeaturing(raw: String): String =
        stripAccents(raw).replace(bracketedQualifier, " ").replace(artistFeaturingSplit, " ")
            .replace(separators, " ").trim()

    private fun leadArtistIfMulti(raw: String): String? {
        val cleaned = stripAccents(raw).replace(bracketedQualifier, " ").replace(artistFeaturingSplit, " ").trim()
        val parts = multiArtistDelimiter.split(cleaned).map { it.replace(separators, " ").trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        if (parts[1].startsWith("the ") || parts[1] == "the") return null
        return parts[0].takeIf { it.length >= 3 }
    }

    private fun artistScore(expected: String, actual: String?): Int {
        if (expected.isBlank() || actual.isNullOrBlank()) return 0
        val expFull = comparable(expected)
        val actFull = comparable(actual)
        if (expFull == actFull) return 12
        val expBase = artistWithoutFeaturing(expected)
        val actBase = artistWithoutFeaturing(actual)
        if (expBase.isNotEmpty() && expBase == actBase) return 11
        val expLead = leadArtistIfMulti(expected)
        val actLead = leadArtistIfMulti(actual)
        if ((expLead != null && expLead == actBase) || (actLead != null && actLead == expBase)) return 10
        return -12
    }

    internal fun recordingMatch(
        title: String, artist: String, durationMs: Long,
        candidateTitle: String?, candidateArtist: String?, candidateDurationMs: Long?,
    ): Int {
        val difference = if (durationMs > 0 && candidateDurationMs != null) {
            (abs(durationMs - candidateDurationMs) / 1_000).coerceIn(0, 24).toInt()
        } else 0
        return titleScore(title, candidateTitle) + artistScore(artist, candidateArtist) - difference
    }

    private fun validWordTiming(line: LyricLine): Boolean =
        line.words.all { it.startMs >= 0L && it.endMs > it.startMs } &&
            line.words.zipWithNext().none { (first, second) -> second.startMs < first.startMs }
}
