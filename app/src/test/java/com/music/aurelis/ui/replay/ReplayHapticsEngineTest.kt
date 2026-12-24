// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayHapticsEngineTest {

    private val allPrimitives = setOf(
        ReplayHapticsPlanner.PRIMITIVE_CLICK,
        ReplayHapticsPlanner.PRIMITIVE_THUD,
        ReplayHapticsPlanner.PRIMITIVE_SPIN,
        ReplayHapticsPlanner.PRIMITIVE_TICK,
        ReplayHapticsPlanner.PRIMITIVE_LOW_TICK,
    )

    @Test
    fun api26_isAlwaysSilent() {
        for (cue in ReplayHapticCue.entries) {
            val plan = ReplayHapticsPlanner.plan(
                cue = cue,
                sdkInt = 26,
                supportedPrimitives = allPrimitives,
                reducedMotion = false,
                hapticsEnabled = true,
                deviceSupportsPwle = true,
            )
            assertTrue("API 26 must be silent for $cue", plan.isSilent)
            assertFalse(plan.usePwleEnvelope)
        }
    }

    @Test
    fun api30_usesOnlyTickOrClickNeverApi31Primitives() {
        val allowedApi30 = setOf(
            ReplayHapticsPlanner.PRIMITIVE_TICK,
            ReplayHapticsPlanner.PRIMITIVE_CLICK,
        )
        for (cue in ReplayHapticCue.entries) {
            val plan = ReplayHapticsPlanner.plan(
                cue = cue,
                sdkInt = 30,
                supportedPrimitives = allPrimitives,
                reducedMotion = false,
                hapticsEnabled = true,
                deviceSupportsPwle = true,
            )
            assertFalse("API 30 should emit primitives when TICK/CLICK supported for $cue", plan.isSilent)
            assertFalse("PWLE must never activate on API 30", plan.usePwleEnvelope)
            for (step in plan.steps) {
                assertTrue(
                    "API 30 emitted disallowed primitive ${step.primitiveId} for $cue",
                    step.primitiveId in allowedApi30,
                )
            }
        }
    }

    @Test
    fun api31_usesLowTickThudSpinAndHandlesPartialSupport() {
        val fullChapter = ReplayHapticsPlanner.plan(
            cue = ReplayHapticCue.CHAPTER_ENTER,
            sdkInt = 31,
            supportedPrimitives = allPrimitives,
            reducedMotion = false,
            hapticsEnabled = true,
            deviceSupportsPwle = true,
        )
        assertEqualsIds(
            listOf(ReplayHapticsPlanner.PRIMITIVE_LOW_TICK, ReplayHapticsPlanner.PRIMITIVE_THUD),
            fullChapter.steps.map { it.primitiveId },
        )
        assertFalse("PWLE must remain disabled below API 36", fullChapter.usePwleEnvelope)

        val fullSummary = ReplayHapticsPlanner.plan(
            cue = ReplayHapticCue.SUMMARY_REVEAL,
            sdkInt = 31,
            supportedPrimitives = allPrimitives,
            reducedMotion = false,
            hapticsEnabled = true,
        )
        assertEqualsIds(
            listOf(ReplayHapticsPlanner.PRIMITIVE_SPIN, ReplayHapticsPlanner.PRIMITIVE_THUD),
            fullSummary.steps.map { it.primitiveId },
        )

        // Partial support: only CLICK is supported on device
        val partial = ReplayHapticsPlanner.plan(
            cue = ReplayHapticCue.CHAPTER_ENTER,
            sdkInt = 31,
            supportedPrimitives = setOf(ReplayHapticsPlanner.PRIMITIVE_CLICK),
            reducedMotion = false,
            hapticsEnabled = true,
        )
        assertFalse(partial.isSilent)
        assertTrue(partial.steps.all { it.primitiveId == ReplayHapticsPlanner.PRIMITIVE_CLICK })

        // Zero primitives supported -> silent
        val noneSupported = ReplayHapticsPlanner.plan(
            cue = ReplayHapticCue.CHAPTER_ENTER,
            sdkInt = 31,
            supportedPrimitives = emptySet(),
            reducedMotion = false,
            hapticsEnabled = true,
        )
        assertTrue(noneSupported.isSilent)
    }

    @Test
    fun api36_enablesPwleGuardOnlyWhenSupported() {
        val supported = ReplayHapticsPlanner.plan(
            cue = ReplayHapticCue.SUMMARY_REVEAL,
            sdkInt = 36,
            supportedPrimitives = allPrimitives,
            reducedMotion = false,
            hapticsEnabled = true,
            deviceSupportsPwle = true,
        )
        assertTrue(supported.usePwleEnvelope)

        val unsupported = ReplayHapticsPlanner.plan(
            cue = ReplayHapticCue.SUMMARY_REVEAL,
            sdkInt = 36,
            supportedPrimitives = allPrimitives,
            reducedMotion = false,
            hapticsEnabled = true,
            deviceSupportsPwle = false,
        )
        assertFalse(unsupported.usePwleEnvelope)
    }

    @Test
    fun multiStepCompositions_enforceMinimumPauseAndScaleRatio() {
        for (sdk in listOf(30, 31, 36)) {
            for (cue in ReplayHapticCue.entries) {
                val plan = ReplayHapticsPlanner.plan(
                    cue = cue,
                    sdkInt = sdk,
                    supportedPrimitives = allPrimitives,
                    reducedMotion = false,
                    hapticsEnabled = true,
                )
                if (plan.steps.size >= 2) {
                    for (i in 1 until plan.steps.size) {
                        assertTrue(
                            "Pause between steps must be >= 50 ms for $cue on API $sdk",
                            plan.steps[i].delayMs >= ReplayHapticsPlanner.MIN_PAUSE_MS,
                        )
                    }
                    val minScale = plan.steps.minOf { it.scale }
                    val maxScale = plan.steps.maxOf { it.scale }
                    val ratio = maxScale / minScale
                    assertTrue(
                        "Scale ratio must be >= 1.4x for $cue on API $sdk, got $ratio",
                        ratio >= ReplayHapticsPlanner.MIN_SCALE_RATIO,
                    )
                }
            }
        }
    }

    @Test
    fun reducedMotionOrDisabledHaptics_alwaysSilent() {
        for (sdk in listOf(30, 31, 36)) {
            for (cue in ReplayHapticCue.entries) {
                assertTrue(
                    ReplayHapticsPlanner.plan(
                        cue = cue,
                        sdkInt = sdk,
                        supportedPrimitives = allPrimitives,
                        reducedMotion = true,
                        hapticsEnabled = true,
                        deviceSupportsPwle = true,
                    ).isSilent,
                )
                assertTrue(
                    ReplayHapticsPlanner.plan(
                        cue = cue,
                        sdkInt = sdk,
                        supportedPrimitives = allPrimitives,
                        reducedMotion = false,
                        hapticsEnabled = false,
                        deviceSupportsPwle = true,
                    ).isSilent,
                )
            }
        }
    }

    private fun assertEqualsIds(expected: List<Int>, actual: List<Int>) {
        assertTrue("Expected $expected but got $actual", expected == actual)
    }
}
