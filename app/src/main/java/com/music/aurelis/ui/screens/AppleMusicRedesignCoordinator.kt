// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import kotlin.math.PI
import kotlin.math.cos

/**
 * Shared coordinator for Aurelis Music's Apple Music iOS 26 medium redesign:
 * - Deterministic AI-on vs Standard-algorithm routing (Home, Explore, Search)
 * - Local-only Pinned Library key management (max 6 items, independent of AURLBAK1 backup)
 * - Smooth equal-power cosine S-curve volume easing for provider/quality transitions
 * - Low-sample calibration guard for Aurelis Intelligence health scoring
 * - Featured Hero artwork fallback resolution
 */
object AppleMusicRedesignCoordinator {
    const val MAX_LOCAL_PINNED_ITEMS: Int = 6
    const val MIN_PROVIDER_RAMP_MS: Long = 180L
    const val LOCAL_PINS_PREFS_NAME: String = "aurelis_library_pins_local"
    const val LOCAL_PINS_KEY: String = "pinned_keys_v1"

    /**
     * Resolves effective artist affinities: blends Aurelis Intelligence artists when [aiEnabled]
     * is true, or falls back strictly to deterministic user/library artists when AI is off.
     */
    fun resolveEffectiveArtists(
        aiEnabled: Boolean,
        explicitArtists: Set<String>,
        aiPublishedArtists: Set<String>,
        fallbackTrackArtists: List<String>,
    ): Set<String> {
        if (explicitArtists.isNotEmpty()) return explicitArtists
        if (aiEnabled && aiPublishedArtists.isNotEmpty()) return aiPublishedArtists
        return fallbackTrackArtists
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /**
     * Resolves effective genre list: includes AI-published genres only when [aiEnabled] is true;
     * otherwise uses deterministic explicit + Replay genres.
     */
    fun resolveEffectiveGenres(
        aiEnabled: Boolean,
        explicitGenres: List<String>,
        aiPublishedGenres: List<String>,
        replayGenres: List<String>,
        keyNormalizer: (String) -> String = { it.trim().lowercase() },
    ): List<String> {
        val combined = buildList {
            addAll(explicitGenres)
            if (aiEnabled) addAll(aiPublishedGenres)
            addAll(replayGenres)
        }
        return combined
            .filter { it.isNotBlank() }
            .distinctBy(keyNormalizer)
    }

    /**
     * Resolves Featured Hero artwork so Explore never renders a blank card when the primary item
     * lacks a thumbnail URL.
     */
    fun selectFeaturedArtworkUrl(
        primaryUrl: String?,
        chartFallbackUrls: List<String?>,
        releaseFallbackUrls: List<String?>,
    ): String? {
        primaryUrl?.takeIf { it.isNotBlank() }?.let { return it }
        chartFallbackUrls.firstOrNull { !it.isNullOrBlank() }?.let { return it }
        return releaseFallbackUrls.firstOrNull { !it.isNullOrBlank() }
    }

    /**
     * Equal-power cosine S-curve volume interpolation for smooth provider/quality transitions.
     */
    fun cosineEaseVolume(
        from: Float,
        to: Float,
        step: Long,
        totalSteps: Long,
    ): Float {
        val safeTotal = totalSteps.coerceAtLeast(1L)
        val clampedStep = step.coerceIn(0L, safeTotal)
        val t = clampedStep.toDouble() / safeTotal.toDouble()
        val eased = (0.5 * (1.0 - cos(PI * t))).toFloat()
        return (from + (to - from) * eased).coerceIn(0f, 1f)
    }

    /**
     * Returns true when Aurelis Intelligence has too few samples (1..4 total with at most 1 failure)
     * to show a red "Needs review" alert, favoring a calm calibration state instead.
     */
    fun isLowSampleCalibration(
        successes: Int,
        reviews: Int,
        failures: Int,
    ): Boolean {
        val total = successes + reviews + failures
        return total in 1..4 && failures <= 1
    }

    /** Parses pipe-delimited local pinned keys (capped at [maxItems]). */
    fun parseLocalPinnedKeys(
        raw: String?,
        maxItems: Int = MAX_LOCAL_PINNED_ITEMS,
    ): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(maxItems.coerceAtLeast(1))
    }

    /** Toggles a key in the local-only pinned list while enforcing [maxItems]. */
    fun toggleLocalPinnedKey(
        current: List<String>,
        key: String,
        maxItems: Int = MAX_LOCAL_PINNED_ITEMS,
    ): List<String> {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return current.take(maxItems)
        return if (trimmed in current) {
            current.filterNot { it == trimmed }
        } else {
            (listOf(trimmed) + current).distinct().take(maxItems.coerceAtLeast(1))
        }
    }
}
