// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.routing

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/** Aggregate counters only; deliberately contains no track, account, or session identifiers. */
data class ProviderRouteSnapshot(
    val attempts: Int,
    val successes: Int,
    val latencyEwmaMs: Double,
    val qualityEwmaKbps: Double = 0.0,
)

/**
 * In-process contextual route advisor for the two already-integrated playback paths.
 *
 * It never discovers or authorizes providers. It only learns from completed resolver
 * attempts and may reorder the existing InnerTubeX/NewPipe choice. A cold start keeps
 * the conventional InnerTubeX-first policy. The Android host may restore and persist
 * aggregate counters through [onSnapshot].
 */
object PlaybackRouteIntelligence {
    private data class Stats(
        @Volatile var attempts: Int = 0,
        @Volatile var successes: Int = 0,
        @Volatile var latencyEwmaMs: Double = 0.0,
        @Volatile var qualityEwmaKbps: Double = 0.0,
    )

    private val stats = ConcurrentHashMap<String, Stats>()
    private val observers = CopyOnWriteArraySet<(Map<String, ProviderRouteSnapshot>) -> Unit>()
    private const val INNERTUBEX = "innertubex"
    private const val NEWPIPE = "newpipe"

    /** Called after a completed attempt; the payload is aggregate and safe to persist. */
    @Volatile
    var onSnapshot: ((Map<String, ProviderRouteSnapshot>) -> Unit)? = null

    @Synchronized
    fun record(providerId: String, elapsedMs: Long, success: Boolean, qualityKbps: Int = 0) {
        if (!providerId.matches(PROVIDER_ID_PATTERN)) return
        val sample = stats.getOrPut(providerId) { Stats() }
        sample.attempts = (sample.attempts + 1).coerceAtMost(MAX_COUNTER)
        if (success) sample.successes = (sample.successes + 1).coerceAtMost(sample.attempts)
        val latency = elapsedMs.coerceAtLeast(0).toDouble().coerceAtMost(MAX_LATENCY_MS)
        sample.latencyEwmaMs = if (sample.attempts == 1) latency
            else sample.latencyEwmaMs * 0.7 + latency * 0.3
        if (success && qualityKbps > 0) {
            val quality = qualityKbps.toDouble().coerceAtMost(1_000.0)
            sample.qualityEwmaKbps = if (sample.successes == 1) quality
                else sample.qualityEwmaKbps * 0.7 + quality * 0.3
        }
        publishSnapshot()
    }

    /** Restores only the two known providers and rejects malformed or unbounded values. */
    @Synchronized
    fun restore(snapshot: Map<String, ProviderRouteSnapshot>) {
        if (stats.isNotEmpty()) return
        snapshot.entries.take(MAX_PROVIDERS).forEach { (providerId, value) ->
            if (!providerId.matches(PROVIDER_ID_PATTERN)) return@forEach
            val attempts = value.attempts.coerceIn(0, MAX_COUNTER)
            val successes = value.successes.coerceIn(0, attempts)
            val latency = value.latencyEwmaMs.takeIf { it.isFinite() && it >= 0.0 }
                ?.coerceAtMost(MAX_LATENCY_MS) ?: 0.0
            val quality = value.qualityEwmaKbps.takeIf { it.isFinite() && it >= 0.0 }
                ?.coerceAtMost(1_000.0) ?: 0.0
            if (attempts > 0) stats[providerId] = Stats(attempts, successes, latency, quality)
        }
    }

    /** A bounded score for ordering source candidates; cold providers start neutral. */
    @Synchronized
    fun score(providerId: String): Double {
        val sample = stats[providerId] ?: return 0.5
        val reliability = (sample.successes + 1.0) / (sample.attempts + 2.0)
        val speed = 1.0 - (sample.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0)
        val quality = (sample.qualityEwmaKbps / 320.0).coerceIn(0.0, 1.0)
        return 0.65 * reliability + 0.25 * speed + 0.10 * quality
    }

    /** True only after both routes have evidence and NewPipe is materially better. */
    @Synchronized
    fun shouldPreferNewPipe(): Boolean {
        val primary = stats[INNERTUBEX] ?: return false
        val alternate = stats[NEWPIPE] ?: return false
        if (primary.attempts < 2 || alternate.attempts < 2) return false
        val primaryReliability = (primary.successes + 1.0) / (primary.attempts + 2.0)
        val alternateReliability = (alternate.successes + 1.0) / (alternate.attempts + 2.0)
        val primarySpeed = 1.0 - (primary.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0)
        val alternateSpeed = 1.0 - (alternate.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0)
        val primaryScore = score(INNERTUBEX)
        val alternateScore = score(NEWPIPE)
        return alternateScore > primaryScore + 0.08
    }

    @Synchronized
    fun reset() {
        stats.clear()
        publishSnapshot()
    }

    /** Registers a read-only observer for live diagnostic surfaces. */
    fun addObserver(observer: (Map<String, ProviderRouteSnapshot>) -> Unit) {
        observers.add(observer)
        observer(detailedSnapshot())
    }

    fun removeObserver(observer: (Map<String, ProviderRouteSnapshot>) -> Unit) {
        observers.remove(observer)
    }

    @Synchronized
    private fun publishSnapshot() {
        val current = detailedSnapshot()
        onSnapshot?.invoke(current)
        observers.forEach { observer -> runCatching { observer(current) } }
    }
    /** Backwards-compatible attempt-count snapshot. */
    @Synchronized
    fun snapshot(): Map<String, Int> = stats.mapValues { (_, value) -> value.attempts }

    @Synchronized
    fun detailedSnapshot(): Map<String, ProviderRouteSnapshot> =
        stats.mapValues { (_, value) ->
            ProviderRouteSnapshot(
                value.attempts, value.successes, value.latencyEwmaMs, value.qualityEwmaKbps,
            )
        }

    private val PROVIDER_ID_PATTERN = Regex("[a-z0-9_.-]{1,64}")
    private const val MAX_PROVIDERS = 64
    private const val MAX_COUNTER = 1_000_000
    private const val MAX_LATENCY_MS = 600_000.0
}
