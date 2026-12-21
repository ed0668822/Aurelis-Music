// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui

import androidx.compose.ui.graphics.Color
import com.music.aurelis.ui.screens.contrastRatio
import com.music.aurelis.ui.screens.detailActionPillColors
import com.music.aurelis.ui.screens.formatDetailTrackMeta
import com.music.aurelis.ui.screens.resolveDetailPalette
import com.music.aurelis.ui.screens.rgbSaturationAndHue
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.ArtworkPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailScreenStylingTest {

    private fun rawPalette(bg: Color, wash: Color = bg, accent: Color = AccentRed): ArtworkPalette =
        ArtworkPalette(
            background = bg,
            wash = wash,
            elevated = bg,
            accent = accent,
            onBackground = Color.White,
            onBackgroundVariant = Color.Gray,
            divider = Color.White.copy(alpha = 0.12f),
        )

    @Test
    fun disabledFullBleedPreservesThemeBackgroundWithoutTint() {
        val cases = listOf(
            Triple(true, Color(0xFF0B0B0D), Color.White),
            Triple(true, Color.Black, Color.White),
            Triple(false, Color.White, Color.Black),
        )
        for ((isDark, themeBg, themeOnBg) in cases) {
            val resolved = resolveDetailPalette(
                raw = rawPalette(bg = Color(0xFFFA2D48), wash = Color(0xFFFF4FA3)),
                fullBleedTinted = false,
                isDarkTheme = isDark,
                themeBackground = themeBg,
                themeSurfaceContainerHigh = Color(0xFF1C1C21),
                themeOnBackground = themeOnBg,
                themeOnSurfaceVariant = Color(0xFFA1A1AA),
                themeOutlineVariant = Color(0xFF26262C),
            )
            assertEquals(themeBg, resolved.background)
            assertEquals(themeBg, resolved.wash)
            assertEquals(themeOnBg, resolved.onBackground)
            assertEquals(AccentRed, resolved.accent)
        }
    }

    @Test
    fun tintedExtremeCoversMaintainMinimumTextContrastInDarkAndLightModes() {
        val extremeCovers = listOf(
            Color.White,
            Color.Black,
            Color(0xFFFA2D48),
            Color(0xFFFF4FA3),
            Color(0xFFFFEE00),
            Color(0xFF00F5FF),
            Color(0xFF0A1540),
        )
        for (isDark in listOf(true, false)) {
            for (cover in extremeCovers) {
                val resolved = resolveDetailPalette(
                    raw = rawPalette(bg = cover, wash = cover, accent = cover),
                    fullBleedTinted = true,
                    isDarkTheme = isDark,
                    themeBackground = if (isDark) Color(0xFF0B0B0D) else Color.White,
                    themeSurfaceContainerHigh = if (isDark) Color(0xFF1C1C21) else Color(0xFFEBEBF0),
                    themeOnBackground = if (isDark) Color.White else Color.Black,
                    themeOnSurfaceVariant = if (isDark) Color(0xFFA1A1AA) else Color(0xFF636368),
                    themeOutlineVariant = if (isDark) Color(0xFF26262C) else Color(0xFFE0E0E6),
                )
                assertTrue(
                    "onBackground vs bg for $cover dark=$isDark",
                    contrastRatio(resolved.onBackground, resolved.background) >= 4.5f,
                )
                assertTrue(
                    "onBackground vs wash for $cover dark=$isDark",
                    contrastRatio(resolved.onBackground, resolved.wash) >= 4.5f,
                )
                assertTrue(
                    "onBackgroundVariant vs bg for $cover dark=$isDark",
                    contrastRatio(resolved.onBackgroundVariant, resolved.background) >= 4.5f,
                )
                assertTrue(
                    "onBackgroundVariant vs wash for $cover dark=$isDark",
                    contrastRatio(resolved.onBackgroundVariant, resolved.wash) >= 4.5f,
                )
                assertTrue(
                    "accent vs bg for $cover dark=$isDark",
                    contrastRatio(resolved.accent, resolved.background) >= 4.5f,
                )
            }
        }
    }

    @Test
    fun tintedActionPillsStayOpaqueNeutralWithReadableAccentRed() {
        val covers = listOf(Color(0xFFFA2D48), Color(0xFFFF4FA3), Color.White, Color(0xFF102050))
        for (cover in covers) {
            val pill = detailActionPillColors(
                pageBackground = cover,
                pageWash = cover,
                isDarkTheme = false,
                fullBleedTinted = true,
                themeContainer = Color(0xFFEBEBF0),
                themeBorder = Color(0xFFE0E0E6),
            )
            val (sat, _) = rgbSaturationAndHue(pill.container)
            assertEquals(1f, pill.container.alpha, 0.001f)
            assertTrue("pill should stay neutral, got sat=$sat", sat < 0.15f)
            assertTrue(
                "AccentRed on pill must reach >=4.5:1, got ${contrastRatio(AccentRed, pill.container)}",
                contrastRatio(AccentRed, pill.container) >= 4.5f,
            )
        }

        val themeContainer = Color(0xFFEBEBF0)
        val themeBorder = Color(0xFFE0E0E6)
        val plain = detailActionPillColors(
            pageBackground = Color.White,
            pageWash = Color.White,
            isDarkTheme = false,
            fullBleedTinted = false,
            themeContainer = themeContainer,
            themeBorder = themeBorder,
        )
        assertEquals(themeContainer, plain.container)
        assertEquals(themeBorder, plain.border)
    }

    @Test
    fun trackMetaAvoidsPartialPlaytimeJumpWhileContinuationIsPending() {
        assertEquals(
            listOf("100+ Tracks"),
            formatDetailTrackMeta(100, hasMoreTracks = true, pluralTrackLabel = "100 Tracks", playtime = "4h 33m"),
        )
        assertEquals(
            listOf("167 Tracks", "8h 5m"),
            formatDetailTrackMeta(167, hasMoreTracks = false, pluralTrackLabel = "167 Tracks", playtime = "8h 5m"),
        )
        assertTrue(
            formatDetailTrackMeta(0, hasMoreTracks = true, pluralTrackLabel = "0 Tracks", playtime = null).isEmpty(),
        )
    }
}
