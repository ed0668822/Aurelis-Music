// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind

/** Animate only a single frozen numeric field. Never infer values from compound durations. */
internal class ReplayTimeCounter private constructor(
    private val text: String,
    private val digits: IntRange,
    private val target: Long,
) {
    fun at(timeUs: Long): String {
        val ms = timeUs / 1_000f
        val start = ReplaySceneKind.TIME.revealAtMs
        if (ms >= start + ReplayTimeline.COUNT_MS) return text
        val value = ReplayTimeline.count(target, ms, start, ReplayTimeline.COUNT_MS)
        val first = text[digits.first]
        val zero = first.code - first.digitToInt()
        val localized = value.toString().map { (zero + it.digitToInt()).toChar() }.joinToString("")
        return text.replaceRange(digits, localized)
    }

    companion object {
        private val number = Regex("""\p{Nd}+""")

        fun parse(text: String): ReplayTimeCounter? {
            val match = number.findAll(text).singleOrNull() ?: return null
            val target = match.value.toLongOrNull() ?: return null
            if (target <= 0L) return null
            return ReplayTimeCounter(text, match.range, target)
        }
    }
}
