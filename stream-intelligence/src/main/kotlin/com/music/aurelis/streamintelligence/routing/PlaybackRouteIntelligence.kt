// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.routing

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * In-process contextual route advisor for the two already-integrated playback paths.
 *
 * It never discovers or authorizes providers. It only learns from completed resolver
 * attempts and may reorder the existing InnerTubeX/NewPipe choice. A cold start keeps
 * the conventional InnerTubeX-first policy.
 */
object PlaybackRouteIntelligence {
    private data class Stats(
        @Volatile var attempts: Int = 0,
        @Volatile var successes: Int = 0,
        @Volatile var latencyEwmaMs: Double = 0.0,
    )

    private val stats = ConcurrentHashMap<String, Stats>()
    private const val INNERTUBEX = "innertubex"
    private const val NEWPIPE = "newpipe"

    @Synchronized
    fun record(providerId: String, elapsedMs: Long, success: Boolean) {
        if (providerId != INNERTUBEX && providerId != NEWPIPE) return
        val sample = stats.getOrPut(providerId) { Stats() }
        sample.attempts++
        if (success) sample.successes++
        val latency = elapsedMs.coerceAtLeast(0).toDouble()
        sample.latencyEwmaMs = if (sample.attempts == 1) latency
            else sample.latencyEwmaMs * 0.7 + latency * 0.3
    }

    /** True only after both routes have evidence and NewPipe is materially better. */
    fun shouldPreferNewPipe(): Boolean {
        val primary = stats[INNERTUBEX] ?: return false
        val alternate = stats[NEWPIPE] ?: return false
        if (primary.attempts < 2 || alternate.attempts < 2) return false
        val primaryReliability = (primary.successes + 1.0) / (primary.attempts + 2.0)
        val alternateReliability = (alternate.successes + 1.0) / (alternate.attempts + 2.0)
        val primarySpeed = 1.0 - (primary.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0)
        val alternateSpeed = 1.0 - (alternate.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0)
        val primaryScore = 0.8 * primaryReliability + 0.2 * primarySpeed
        val alternateScore = 0.8 * alternateReliability + 0.2 * alternateSpeed
        return alternateScore > primaryScore + 0.12
    }

    @Synchronized
    fun reset() {
        stats.clear()
    }

    fun snapshot(): Map<String, Int> = stats.mapValues { (_, value) -> value.attempts }
}
