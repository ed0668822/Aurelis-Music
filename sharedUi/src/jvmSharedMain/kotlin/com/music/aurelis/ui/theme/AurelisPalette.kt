// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Shared Aurelis Music visual palette across Android (`app/`) and KMP (`sharedUi/`).
 *
 * Single brand accent ([Accent] / [AccentLight]) paired with balanced neutral Dark,
 * true pitch-black AMOLED, and clean Light surfaces. Semantic status hues remain
 * strictly reserved for health, warnings, and errors.
 */
object AurelisPalette {
    // Primary brand accent — Aurelis Crimson
    val Accent = Color(0xFFFA2D48)
    val AccentLight = Color(0xFFE01E3A)
    val AccentSoft = Color(0xFFFF647A)
    val AccentSoftLight = Color(0xFFC91832)
    val OnAccentContainerDark = Color(0xFFFF9EAB)
    val OnAccentContainerLight = Color(0xFF9B0F26)
    val OnSecondaryContainerDark = Color(0xFFFFC2CB)
    val OnSecondaryContainerLight = Color(0xFF7A0D1E)

    // Semantic status colors
    val SuccessDark = Color(0xFF30D158)
    val SuccessLight = Color(0xFF248A3D)
    val WarningDark = Color(0xFFFF9F0A)
    val WarningLight = Color(0xFFC93400)
    val ErrorDark = Color(0xFFFF453A)
    val ErrorLight = Color(0xFFD70015)

    // Dark theme neutral surfaces
    val DarkBackground = Color(0xFF0B0B0D)
    val DarkSurface = Color(0xFF141417)
    val DarkSurfaceVariant = Color(0xFF26262C)
    val DarkOnSurfaceVariant = Color(0xFFA1A1AA)
    val DarkSurfaceContainerLowest = Color(0xFF09090B)
    val DarkSurfaceContainerLow = Color(0xFF111114)
    val DarkSurfaceContainer = Color(0xFF141417)
    val DarkSurfaceContainerHigh = Color(0xFF1C1C21)
    val DarkSurfaceContainerHighest = Color(0xFF26262C)
    val DarkOutline = Color(0xFF38383E)
    val DarkOutlineVariant = Color(0xFF26262C)

    // True pitch-black AMOLED surfaces
    val AmoledBackground = Color.Black
    val AmoledSurface = Color.Black
    val AmoledSurfaceVariant = Color(0xFF0A0A0C)
    val AmoledSurfaceContainer = Color.Black
    val AmoledSurfaceContainerLow = Color.Black
    val AmoledSurfaceContainerLowest = Color.Black
    val AmoledSurfaceContainerHigh = Color(0xFF0A0A0C)
    val AmoledSurfaceContainerHighest = Color(0xFF121216)
    val AmoledOutline = Color(0xFF26262C)
    val AmoledOutlineVariant = Color(0xFF18181D)

    // Light theme neutral surfaces
    val LightBackground = Color.White
    val LightSurface = Color(0xFFF5F5F7)
    val LightSurfaceVariant = Color(0xFFE6E6EC)
    val LightOnSurfaceVariant = Color(0xFF636368)
    val LightSurfaceContainerLowest = Color.White
    val LightSurfaceContainerLow = Color(0xFFF7F7F9)
    val LightSurfaceContainer = Color(0xFFF2F2F7)
    val LightSurfaceContainerHigh = Color(0xFFEBEBF0)
    val LightSurfaceContainerHighest = Color(0xFFE0E0E6)
    val LightOutline = Color(0xFFC8C8CE)
    val LightOutlineVariant = Color(0xFFE0E0E6)

    // Neutral hero backdrops for editorial surfaces (crimson stays strictly on accents)
    val HeroStartDark = Color(0xFF16161B)
    val HeroStartAmoled = Color(0xFF0A0A0D)
    val HeroStartLight = Color(0xFFF2F2F7)
}
