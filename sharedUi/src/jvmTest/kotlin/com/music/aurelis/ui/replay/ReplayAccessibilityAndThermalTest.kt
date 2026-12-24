// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayAccessibilityAndThermalTest {
    @Test
    fun chapterNarrativeFormatsSpokenDescriptionForAllTenChapters() {
        val chapters = ReplayChapterId.entries
        assertEquals(10, chapters.size)
        chapters.forEachIndexed { idx, chapter ->
            val narrative = buildChapterNarrative(
                chapterId = chapter,
                chapterIndex = idx + 1,
                totalChapters = chapters.size,
                title = "  Título ${idx + 1}  ",
                headline = "  Resumen ${idx + 1}  ",
                details = listOf("Detalle A", "   ", "Detalle B"),
            )
            val spoken = narrative.toSpokenDescription()
            assertTrue(spoken.startsWith("Capítulo ${idx + 1} de 10: Título ${idx + 1}"))
            assertTrue(spoken.contains("Resumen ${idx + 1}"))
            assertTrue(spoken.contains("Detalle A"))
            assertTrue(spoken.contains("Detalle B"))
            assertEquals(2, narrative.details.size)
        }
    }

    @Test
    fun reducedMotionDisablesAutoAdvanceParallaxAndUses180msSpring() {
        val normal = resolveReplayMotionPolicy(
            reduceMotionPreference = false,
            animatorDurationScale = 1f,
            transitionAnimationScale = 1f,
        )
        assertFalse(normal.reducedMotion)
        assertTrue(normal.autoAdvanceEnabled)
        assertTrue(normal.enableParallaxAndRotation)
        assertEquals(360, normal.transitionDurationMs)
        assertFalse(normal.showExplicitNavButtons)

        val byPreference = resolveReplayMotionPolicy(
            reduceMotionPreference = true,
            animatorDurationScale = 1f,
            transitionAnimationScale = 1f,
        )
        val byAnimatorScale = resolveReplayMotionPolicy(
            reduceMotionPreference = false,
            animatorDurationScale = 0f,
            transitionAnimationScale = 1f,
        )
        val byTransitionScale = resolveReplayMotionPolicy(
            reduceMotionPreference = false,
            animatorDurationScale = 1f,
            transitionAnimationScale = 0f,
        )

        listOf(byPreference, byAnimatorScale, byTransitionScale).forEach { policy ->
            assertTrue(policy.reducedMotion)
            assertFalse(policy.autoAdvanceEnabled)
            assertFalse(policy.enableParallaxAndRotation)
            assertEquals(180, policy.transitionDurationMs)
            assertTrue(policy.showExplicitNavButtons)
        }
    }

    @Test
    fun thermalModerateOrPowerSaveDegradesGlassAndSecondaryAnimation() {
        val cool = resolveReplayThermalPolicy(thermalStatus = 0, isPowerSaveMode = false)
        assertFalse(cool.degradeGlass)
        assertFalse(cool.disableSecondaryAnimation)
        assertFalse(cool.isThrottled)

        val light = resolveReplayThermalPolicy(thermalStatus = 1, isPowerSaveMode = false)
        assertFalse(light.degradeGlass)
        assertFalse(light.disableSecondaryAnimation)

        val moderate = resolveReplayThermalPolicy(thermalStatus = 2, isPowerSaveMode = false)
        assertTrue(moderate.degradeGlass)
        assertTrue(moderate.disableSecondaryAnimation)
        assertTrue(moderate.isThrottled)

        val severe = resolveReplayThermalPolicy(thermalStatus = 3, isPowerSaveMode = false)
        assertTrue(severe.degradeGlass)
        assertTrue(severe.disableSecondaryAnimation)

        val powerSave = resolveReplayThermalPolicy(thermalStatus = 0, isPowerSaveMode = true)
        assertTrue(powerSave.degradeGlass)
        assertTrue(powerSave.disableSecondaryAnimation)
        assertTrue(powerSave.isThrottled)
    }
}
