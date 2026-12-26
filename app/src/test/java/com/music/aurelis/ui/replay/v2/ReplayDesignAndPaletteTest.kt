// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayDesignAndPaletteTest {

    @Test
    fun neutralAndAmoledPalettesMeetWcagContrastThresholds() {
        listOf(false, true).forEach { amoled ->
            val p = ReplayDefaultPalettes.neutral(amoled)
            assertTrue(ReplayContrast.contrastRatio(p.primaryInk, p.background) >= ReplayContrast.MIN_NORMAL_TEXT)
            assertTrue(ReplayContrast.contrastRatio(p.secondaryInk, p.background) >= ReplayContrast.MIN_NORMAL_TEXT)
            assertTrue(ReplayContrast.contrastRatio(p.accentInk, p.accent) >= ReplayContrast.MIN_NORMAL_TEXT)
            assertTrue(ReplayContrast.contrastRatio(p.chartAccent, p.surface) >= ReplayContrast.MIN_LARGE_TEXT_OR_ICON)
            assertFalse(p.derivedFromArtwork)
        }
    }

    @Test
    fun monochromeCoverWithLowChromaUsesNeutralFallback() {
        val swatches = listOf(
            PaletteSwatchSample(argb = 0xFF1A1A1A.toInt(), population = 800),
            PaletteSwatchSample(argb = 0xFF888888.toInt(), population = 190),
            PaletteSwatchSample(argb = 0xFFE53935.toInt(), population = 10), // only 1% < 2% threshold
        )
        val palette = ArtworkPaletteResolver.resolvePaletteFromSwatches(swatches, amoled = false)
        assertFalse(palette.derivedFromArtwork)
    }

    @Test
    fun monochromeCoverProtectsGenuineChromaticAccentAtTwoPercent() {
        val swatches = listOf(
            PaletteSwatchSample(argb = 0xFF1C1C1E.toInt(), population = 960),
            PaletteSwatchSample(argb = 0xFF2E86DE.toInt(), population = 40), // 4% >= 2%
        )
        val palette = ArtworkPaletteResolver.resolvePaletteFromSwatches(swatches, amoled = true)
        assertTrue(palette.derivedFromArtwork)
        assertEquals(Color(0xFF000000), palette.background)
        assertTrue(ReplayContrast.contrastRatio(palette.primaryInk, palette.background) >= ReplayContrast.MIN_NORMAL_TEXT)
        assertTrue(ReplayContrast.contrastRatio(palette.accentInk, palette.accent) >= ReplayContrast.MIN_NORMAL_TEXT)
    }

    @Test
    fun extremeLightBackgroundForcesDarkHighContrastInk() {
        val brightBg = Color(0xFFFDFDFD)
        val adjusted = ReplayContrast.ensureMinContrast(Color(0xFFEEEEEE), brightBg, ReplayContrast.MIN_NORMAL_TEXT)
        assertTrue(ReplayContrast.contrastRatio(adjusted, brightBg) >= ReplayContrast.MIN_NORMAL_TEXT)
    }

    @Test
    fun paletteCacheIsBoundedLruAt24Entries() {
        ArtworkPaletteResolver.clearCache()
        val p = ReplayDefaultPalettes.neutral(false)
        repeat(30) { idx ->
            ArtworkPaletteResolver.putCached(
                ArtworkPaletteResolver.buildCacheKey("https://img/$idx", "v1", false),
                p,
            )
        }
        assertEquals(24, ArtworkPaletteResolver.cacheSizeForTest())
    }
}
