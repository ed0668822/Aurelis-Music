// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import com.music.aurelis.ui.screens.AppleMusicRedesignCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMusicRedesignCoordinatorTest {

    @Test
    fun resolveEffectiveArtists_usesAiWhenEnabledAndFallsBackDeterministicallyWhenDisabled() {
        val aiOn = AppleMusicRedesignCoordinator.resolveEffectiveArtists(
            aiEnabled = true,
            explicitArtists = emptySet(),
            aiPublishedArtists = setOf("Linkin Park", "Daft Punk"),
            fallbackTrackArtists = listOf("Vicente Fernández"),
        )
        assertEquals(setOf("Linkin Park", "Daft Punk"), aiOn)

        val aiOff = AppleMusicRedesignCoordinator.resolveEffectiveArtists(
            aiEnabled = false,
            explicitArtists = emptySet(),
            aiPublishedArtists = setOf("Linkin Park", "Daft Punk"),
            fallbackTrackArtists = listOf("Vicente Fernández", "  ", "Vicente Fernández"),
        )
        assertEquals(setOf("Vicente Fernández"), aiOff)
    }

    @Test
    fun resolveEffectiveGenres_excludesAiGenresWhenAiIsDisabled() {
        val aiOff = AppleMusicRedesignCoordinator.resolveEffectiveGenres(
            aiEnabled = false,
            explicitGenres = listOf("Rock"),
            aiPublishedGenres = listOf("Synthwave"),
            replayGenres = listOf("rock", "Regional Mexicano"),
        )
        assertEquals(listOf("Rock", "Regional Mexicano"), aiOff)
    }

    @Test
    fun selectFeaturedArtworkUrl_fallsBackToChartsThenReleases() {
        assertEquals(
            "https://cdn.example/chart.jpg",
            AppleMusicRedesignCoordinator.selectFeaturedArtworkUrl(
                primaryUrl = "   ",
                chartFallbackUrls = listOf(null, "https://cdn.example/chart.jpg"),
                releaseFallbackUrls = listOf("https://cdn.example/release.jpg"),
            ),
        )
        assertNull(
            AppleMusicRedesignCoordinator.selectFeaturedArtworkUrl(
                primaryUrl = null,
                chartFallbackUrls = emptyList(),
                releaseFallbackUrls = listOf(""),
            ),
        )
    }

    @Test
    fun cosineEaseVolume_isMonotonicAndClamped() {
        val start = AppleMusicRedesignCoordinator.cosineEaseVolume(0f, 1f, 0, 12)
        val mid = AppleMusicRedesignCoordinator.cosineEaseVolume(0f, 1f, 6, 12)
        val end = AppleMusicRedesignCoordinator.cosineEaseVolume(0f, 1f, 12, 12)
        assertEquals(0f, start, 0.001f)
        assertEquals(0.5f, mid, 0.001f)
        assertEquals(1f, end, 0.001f)
        assertTrue(start < mid && mid < end)
    }

    @Test
    fun isLowSampleCalibration_softensSingleFailureInSmallSample() {
        assertTrue(AppleMusicRedesignCoordinator.isLowSampleCalibration(successes = 1, reviews = 0, failures = 1))
        assertFalse(AppleMusicRedesignCoordinator.isLowSampleCalibration(successes = 1, reviews = 0, failures = 2))
        assertFalse(AppleMusicRedesignCoordinator.isLowSampleCalibration(successes = 4, reviews = 0, failures = 1))
    }

    @Test
    fun localPinnedKeys_enforcesMaxSixAndTogglesCleanly() {
        var keys = AppleMusicRedesignCoordinator.parseLocalPinnedKeys("a|b|c|d|e|f|g")
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), keys)
        keys = AppleMusicRedesignCoordinator.toggleLocalPinnedKey(keys, "new_item")
        assertEquals(listOf("new_item", "a", "b", "c", "d", "e"), keys)
        keys = AppleMusicRedesignCoordinator.toggleLocalPinnedKey(keys, "a")
        assertEquals(listOf("new_item", "b", "c", "d", "e"), keys)
    }
}
