// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayThemeContrastTest {

    @Test
    fun allThemesMeetWcagContrastForTextAndAccents() {
        ReplayColorMode.entries.forEach { mode ->
            val spec = replayColorSpecFor(mode)
            val surfaces = listOf(
                "background" to spec.backgroundArgb,
                "surfaceContainer" to spec.surfaceContainerArgb,
                "surfaceContainerHigh" to spec.surfaceContainerHighArgb,
            )

            surfaces.forEach { (name, surface) ->
                val onSurfaceRatio = ReplayMotionMath.contrastRatio(spec.onSurfaceArgb, surface)
                assertTrue(
                    "Expected $mode onSurface over $name >= 7.0, got $onSurfaceRatio",
                    onSurfaceRatio >= 7.0,
                )

                val secondaryRatio = ReplayMotionMath.contrastRatio(spec.onSurfaceVariantArgb, surface)
                assertTrue(
                    "Expected $mode onSurfaceVariant over $name >= 4.5, got $secondaryRatio",
                    secondaryRatio >= 4.5,
                )

                val mutedRatio = ReplayMotionMath.contrastRatio(spec.labelMutedArgb, surface)
                assertTrue(
                    "Expected $mode labelMuted over $name >= 4.5, got $mutedRatio",
                    mutedRatio >= 4.5,
                )

                val accentRatio = ReplayMotionMath.contrastRatio(spec.accentArgb, surface)
                assertTrue(
                    "Expected $mode accent over $name >= 4.5, got $accentRatio",
                    accentRatio >= 4.5,
                )
            }

            val ctaRatio = ReplayMotionMath.contrastRatio(spec.onCtaArgb, spec.ctaContainerArgb)
            assertTrue(
                "Expected $mode onCta over ctaContainer >= 5.3, got $ctaRatio",
                ctaRatio >= 5.3,
            )
        }
    }

    @Test
    fun glassControlsMeetContrastOverPureWhiteAndPureBlackWorstCases() {
        val pureWhite = 0xFFFFFFFF.toInt()
        val pureBlack = 0xFF000000.toInt()

        ReplayColorMode.entries.forEach { mode ->
            val spec = replayColorSpecFor(mode)
            listOf("white" to pureWhite, "black" to pureBlack).forEach { (name, backdrop) ->
                val composited = compositeOverArgb(spec.glassFillArgb, backdrop)
                val ratio = ReplayMotionMath.contrastRatio(spec.glassOnSurfaceArgb, composited)
                assertTrue(
                    "Expected $mode glassOnSurface over $name backdrop >= 7.0, got $ratio",
                    ratio >= 7.0,
                )
            }
        }
    }

    @Test
    fun heroScrimAndPillMeetContrastOverPureWhiteCover() {
        val pureWhite = 0xFFFFFFFF.toInt()

        ReplayColorMode.entries.forEach { mode ->
            val spec = replayColorSpecFor(mode)
            val pillSurface = compositeOverArgb(spec.heroPillScrimArgb, pureWhite)
            val pillRatio = ReplayMotionMath.contrastRatio(spec.onHeroPrimaryArgb, pillSurface)
            assertTrue(
                "Expected $mode hero pill contrast over white >= 4.5, got $pillRatio",
                pillRatio >= 4.5,
            )

            listOf(0.55f, 1.0f).forEach { stop ->
                val alpha = spec.heroScrimStopAlphas.first { it.first == stop }.second
                val alphaInt = (alpha * 255f).toInt().coerceIn(0, 255)
                val scrimAtStop = ReplayMotionMath.withAlphaArgb(spec.heroScrimBaseArgb, alphaInt)
                val composited = compositeOverArgb(scrimAtStop, pureWhite)

                val primaryRatio = ReplayMotionMath.contrastRatio(spec.onHeroPrimaryArgb, composited)
                assertTrue(
                    "Expected $mode hero primary text at stop $stop over white >= 7.0, got $primaryRatio",
                    primaryRatio >= 7.0,
                )

                val secondaryRatio = ReplayMotionMath.contrastRatio(spec.onHeroSecondaryArgb, composited)
                assertTrue(
                    "Expected $mode hero secondary text at stop $stop over white >= 5.8, got $secondaryRatio",
                    secondaryRatio >= 5.8,
                )
            }
        }
    }

    @Test
    fun ambientHaloClampsSaturationAcrossThemes() {
        val covers = listOf(
            0xFFFF0000.toInt(),
            0xFF00FF00.toInt(),
            0xFF0000FF.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF000000.toInt(),
        )

        ReplayColorMode.entries.forEach { mode ->
            val spec = replayColorSpecFor(mode)
            val minL = if (mode == ReplayColorMode.LIGHT) 0.34f else 0.27f
            val maxL = if (mode == ReplayColorMode.LIGHT) 0.71f else 0.59f
            covers.forEach { cover ->
                val halo = clampAmbientHaloArgb(cover, mode)
                val hsl = rgbToHsl(halo)
                assertTrue(
                    "Expected $mode halo saturation <= ${spec.ambientMaxSaturation}, got ${hsl[1]} for ${cover.toUInt().toString(16)}",
                    hsl[1] <= spec.ambientMaxSaturation + 0.01f,
                )
                assertTrue(
                    "Expected $mode halo lightness in [$minL, $maxL], got ${hsl[2]} for ${cover.toUInt().toString(16)}",
                    hsl[2] in minL..maxL,
                )
            }
        }
    }

    @Test
    fun glassTierSelectionMatrixCoversApiAndFallbackConditions() {
        // API 33/36 standard -> FULL_LIQUID_GLASS
        assertEquals(
            ReplayGlassTier.FULL_LIQUID_GLASS,
            resolveReplayGlassTier(
                sdkInt = 33,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.FULL_LIQUID_GLASS,
            resolveReplayGlassTier(
                sdkInt = 36,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )

        // API 33 + performance or thermal throttling -> HARDWARE_FROSTED
        assertEquals(
            ReplayGlassTier.HARDWARE_FROSTED,
            resolveReplayGlassTier(
                sdkInt = 33,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = true,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.HARDWARE_FROSTED,
            resolveReplayGlassTier(
                sdkInt = 33,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = true,
            ),
        )

        // API 31 & 32 -> HARDWARE_FROSTED
        assertEquals(
            ReplayGlassTier.HARDWARE_FROSTED,
            resolveReplayGlassTier(
                sdkInt = 31,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.HARDWARE_FROSTED,
            resolveReplayGlassTier(
                sdkInt = 32,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )

        // API 30 & 26 -> OPAQUE_ACCESSIBLE
        assertEquals(
            ReplayGlassTier.OPAQUE_ACCESSIBLE,
            resolveReplayGlassTier(
                sdkInt = 30,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.OPAQUE_ACCESSIBLE,
            resolveReplayGlassTier(
                sdkInt = 26,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )

        // API 35 with blur off, reduce blur, glass disabled, or deterministic export -> OPAQUE_ACCESSIBLE
        assertEquals(
            ReplayGlassTier.OPAQUE_ACCESSIBLE,
            resolveReplayGlassTier(
                sdkInt = 35,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = false,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.OPAQUE_ACCESSIBLE,
            resolveReplayGlassTier(
                sdkInt = 35,
                liquidGlassEnabled = true,
                reduceDynamicBlur = true,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.OPAQUE_ACCESSIBLE,
            resolveReplayGlassTier(
                sdkInt = 35,
                liquidGlassEnabled = false,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
            ),
        )
        assertEquals(
            ReplayGlassTier.OPAQUE_ACCESSIBLE,
            resolveReplayGlassTier(
                sdkInt = 35,
                liquidGlassEnabled = true,
                reduceDynamicBlur = false,
                crossWindowBlurEnabled = true,
                glassPerformanceMode = false,
                thermalThrottled = false,
                deterministicExport = true,
            ),
        )
    }
}
