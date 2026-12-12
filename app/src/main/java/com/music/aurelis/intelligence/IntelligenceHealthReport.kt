// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import java.util.Locale

internal enum class HealthLevel { SUCCESS, REVIEW, FAILURE }

internal enum class HealthKind {
    RECOMMENDATION_HOME,
    RECOMMENDATION_AUTOPLAY,
    MIX,
    MODEL_FAILED,
    MODEL_UNVERIFIED,
    STORAGE,
    PROVIDER_SLOW,
    PROVIDER_FAILING,
    BUFFERING,
    PLAYBACK_ERRORS,
}

/**
 * One line of the AI timeline. [first] and [second] carry the numbers the text needs
 * (candidates, latency, successes/attempts, counts); [subject] names a provider.
 */
internal data class HealthEvent(
    val level: HealthLevel,
    val kind: HealthKind,
    val timestamp: Long,
    val subject: String = "",
    val first: Long = 0,
    val second: Long = 0,
)

internal data class HealthProviderStat(val name: String, val attempts: Int, val successes: Int, val latencyMs: Double)

internal data class HealthInputs(
    val activity: List<IntelligenceActivity> = emptyList(),
    val mixTimestamps: List<Long> = emptyList(),
    val storageError: Boolean = false,
    val modelFailed: Boolean = false,
    val modelUnverified: Boolean = false,
    val providers: List<HealthProviderStat> = emptyList(),
    val bufferingEntries: Long = 0,
    val playbackErrors: Long = 0,
)

internal data class HealthReport(val events: List<HealthEvent>) {
    val successes: Int get() = events.count { it.level == HealthLevel.SUCCESS }
    val reviews: Int get() = events.count { it.level == HealthLevel.REVIEW }
    val failures: Int get() = events.count { it.level == HealthLevel.FAILURE }
    fun only(level: HealthLevel?): List<HealthEvent> = if (level == null) events else events.filter { it.level == level }
}

/** Turns what the AI already records into plain successes, things to review and failures. */
internal object IntelligenceHealth {
    const val MIN_SUCCESS_RATE = 0.8
    const val FAILING_SUCCESS_RATE = 0.5
    const val SLOW_LATENCY_MS = 2_800.0
    const val MIN_ATTEMPTS = 3
    const val BUFFERING_LIMIT = 5L
    const val ERRORS_FAILURE = 3L

    /**
     * Optional niche catalogs queried opportunistically during YouTube track substitution.
     * Returning zero matches for mainstream tracks is a normal catalog miss, not an outage.
     */
    private val OPTIONAL_NICHE_CATALOGS = setOf(
        "jiosaavn",
        "bandcamp",
        "internet archive",
        "internet_archive",
        "audius",
        "soundcloud",
    )

    private fun isOptionalNicheCatalog(name: String): Boolean {
        val normalized = name.trim().lowercase(Locale.ROOT).removePrefix("source_")
        return normalized in OPTIONAL_NICHE_CATALOGS
    }

    fun build(inputs: HealthInputs, now: Long): HealthReport {
        val events = ArrayList<HealthEvent>()
        inputs.activity.forEach {
            events += HealthEvent(
                HealthLevel.SUCCESS,
                if (it.home) HealthKind.RECOMMENDATION_HOME else HealthKind.RECOMMENDATION_AUTOPLAY,
                it.timestamp, first = it.candidates.toLong(),
            )
        }
        inputs.mixTimestamps.forEach { events += HealthEvent(HealthLevel.SUCCESS, HealthKind.MIX, it) }
        if (inputs.storageError) events += HealthEvent(HealthLevel.FAILURE, HealthKind.STORAGE, now)
        if (inputs.modelFailed) events += HealthEvent(HealthLevel.FAILURE, HealthKind.MODEL_FAILED, now)
        else if (inputs.modelUnverified) events += HealthEvent(HealthLevel.REVIEW, HealthKind.MODEL_UNVERIFIED, now)
        inputs.providers.filter { it.attempts >= MIN_ATTEMPTS }.forEach { provider ->
            val optionalCatalog = isOptionalNicheCatalog(provider.name)
            if (optionalCatalog && provider.successes == 0) {
                return@forEach
            }
            val rate = provider.successes.toDouble() / provider.attempts
            if (optionalCatalog && provider.successes > 0) {
                // Optional substitution catalogs (e.g. SoundCloud Go+ previews or niche catalogs)
                // legitimately return partial misses; never flag a red outage while tracks succeed.
                if (provider.latencyMs > SLOW_LATENCY_MS) {
                    events += HealthEvent(HealthLevel.REVIEW, HealthKind.PROVIDER_SLOW, now, provider.name, provider.latencyMs.toLong())
                }
                return@forEach
            }
            if (rate < MIN_SUCCESS_RATE) {
                events += HealthEvent(
                    if (rate < FAILING_SUCCESS_RATE) HealthLevel.FAILURE else HealthLevel.REVIEW,
                    HealthKind.PROVIDER_FAILING, now, provider.name,
                    provider.successes.toLong(), provider.attempts.toLong(),
                )
            } else if (provider.latencyMs > SLOW_LATENCY_MS) {
                events += HealthEvent(HealthLevel.REVIEW, HealthKind.PROVIDER_SLOW, now, provider.name, provider.latencyMs.toLong())
            }
        }
        if (inputs.bufferingEntries > BUFFERING_LIMIT) {
            events += HealthEvent(HealthLevel.REVIEW, HealthKind.BUFFERING, now, first = inputs.bufferingEntries)
        }
        if (inputs.playbackErrors > 0) {
            events += HealthEvent(
                if (inputs.playbackErrors >= ERRORS_FAILURE) HealthLevel.FAILURE else HealthLevel.REVIEW,
                HealthKind.PLAYBACK_ERRORS, now, first = inputs.playbackErrors,
            )
        }
        // Problems are stamped "now", so they lead; the rest follows newest first.
        return HealthReport(events.sortedByDescending { it.timestamp })
    }
}
