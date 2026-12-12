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
        if (sample.attempts >= ROLLING_DECAY_THRESHOLD) {
            sample.attempts = (sample.attempts / 2).coerceAtLeast(1)
            sample.successes = (sample.successes / 2).coerceIn(0, sample.attempts)
        }
        sample.attempts = (sample.attempts + 1).coerceAtMost(MAX_COUNTER)
        if (success) sample.successes = (sample.successes + 1).coerceAtMost(sample.attempts)
        val latency = elapsedMs.coerceAtLeast(0).toDouble().coerceAtMost(MAX_LATENCY_MS)
        sample.latencyEwmaMs = if (sample.attempts == 1) latency
            else sample.latencyEwmaMs * 0.7 + latency * 0.3
        if (success && qualityKbps > 0) {
            val quality = qualityKbps.toDouble().coerceAtMost(MAX_QUALITY_KBPS)
            sample.qualityEwmaKbps = if (sample.successes == 1) quality
                else sample.qualityEwmaKbps * 0.7 + quality * 0.3
        }
        publishSnapshot()
    }

    /** Restores bounded aggregate stats for known route IDs and source categories. */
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
                ?.coerceAtMost(MAX_QUALITY_KBPS) ?: 0.0
            if (attempts > 0) stats[providerId] = Stats(attempts, successes, latency, quality)
        }
    }

    /**
     * Maps observed quality (kbps-equivalent) onto [0.0, 1.0] across lossy, CD lossless,
     * and Hi-Res / Dolby Atmos tiers so 320 kbps, FLAC 16/44.1, and Hi-Res 24/96+ stay distinct.
     */
    fun qualityScore(qualityEwmaKbps: Double, maxKbps: Int? = null): Double {
        if (!qualityEwmaKbps.isFinite() || qualityEwmaKbps <= 0.0) return 0.0
        if (maxKbps != null && maxKbps > 0) {
            return (qualityEwmaKbps / maxKbps.toDouble()).coerceIn(0.0, 1.0)
        }
        return when {
            qualityEwmaKbps <= 320.0 -> (qualityEwmaKbps / 320.0) * 0.65
            qualityEwmaKbps <= 1_411.0 -> 0.65 + ((qualityEwmaKbps - 320.0) / (1_411.0 - 320.0)) * 0.23
            else -> 0.88 + ((qualityEwmaKbps - 1_411.0) / (MAX_QUALITY_KBPS - 1_411.0)).coerceIn(0.0, 1.0) * 0.12
        }.coerceIn(0.0, 1.0)
    }

    /** Returns the learned EWMA quality (kbps-equivalent) for [providerId], or 0.0 when cold. */
    @Synchronized
    fun qualityEwmaKbps(providerId: String): Double = stats[providerId]?.qualityEwmaKbps ?: 0.0

    /** A bounded quality-aware score for ordering source candidates; cold providers start neutral. */
    @Synchronized
    fun score(providerId: String): Double =
        scoreForQuality(providerId, preferLossless = false, maxKbps = null)

    /**
     * Quality-adaptive ASI route score:
     * - [preferLossless] = true: heavily favors Hi-Res / Lossless providers (55% quality).
     * - [maxKbps] != null (metered cap): favors speed and reliability while saturating at [maxKbps].
     * - default (Best): strongly values audio quality (40%) alongside reliability (45%) and speed (15%).
     */
    @Synchronized
    fun scoreForQuality(
        providerId: String,
        preferLossless: Boolean,
        maxKbps: Int? = null,
    ): Double {
        val sample = stats[providerId] ?: return 0.5
        val reliability = (sample.successes + 1.0) / (sample.attempts + 2.0)
        val speed = 1.0 - (sample.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0)
        val quality = qualityScore(sample.qualityEwmaKbps, maxKbps)
        return when {
            maxKbps != null -> 0.55 * reliability + 0.30 * speed + 0.15 * quality
            preferLossless -> 0.35 * reliability + 0.10 * speed + 0.55 * quality
            else -> 0.45 * reliability + 0.15 * speed + 0.40 * quality
        }
    }

    /** True only after both routes have evidence and NewPipe is materially better. */
    @Synchronized
    fun shouldPreferNewPipe(): Boolean {
        val primary = stats[INNERTUBEX] ?: return false
        val alternate = stats[NEWPIPE] ?: return false
        if (primary.attempts < 2 || alternate.attempts < 2) return false
        val primaryScore = score(INNERTUBEX)
        val alternateScore = score(NEWPIPE)
        val primaryRate = primary.successes.toDouble() / primary.attempts.toDouble()
        val alternateRate = alternate.successes.toDouble() / alternate.attempts.toDouble()
        if (primary.attempts >= 3 && primaryRate < 0.80 && alternateRate >= 0.85) {
            return alternateScore > primaryScore + 0.04
        }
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
    private const val ROLLING_DECAY_THRESHOLD = 40
    private const val MAX_COUNTER = 1_000_000
    private const val MAX_LATENCY_MS = 600_000.0
    private const val MAX_QUALITY_KBPS = 2_400.0
}
