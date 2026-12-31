// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.equalizer

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Exact visual palette from Mornye's `MornyeTheme` (`mornye_theme.dart`, commit 9a11d22).
 *
 * Keeps Mornye's signature iOS/Cupertino blue accent (`#0071E3` light / `#0A84FF` dark)
 * independent of Aurelis's crimson accent (Decision D02).
 */
@Immutable
data class MornyeEqPalette(
    val isDark: Boolean,
    val primaryBlue: Color,
    val onPrimary: Color,
    val pageBackground: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val segmentedTrack: Color,
    val segmentedSelected: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val divider: Color,
    val sliderTrack: Color,
    val knobSurface: Color,
    val switchOn: Color,
    val switchOff: Color,
    val destructive: Color,
    val warningContainer: Color,
    val warningContent: Color,
)

private val MornyeLightPalette = MornyeEqPalette(
    isDark = false,
    primaryBlue = Color(0xFF0071E3),
    onPrimary = Color.White,
    pageBackground = Color(0xFFF2F2F7),
    cardSurface = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFE5E5EA),
    segmentedTrack = Color(0xFFE3E3E8),
    segmentedSelected = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    onSurfaceVariant = Color(0xFF6C6C70),
    divider = Color(0xFFC6C6C8),
    sliderTrack = Color(0x28787880),
    knobSurface = Color(0xFFFFFFFF),
    switchOn = Color(0xFF34C759),
    switchOff = Color(0x29787880),
    destructive = Color(0xFFFF3B30),
    warningContainer = Color(0x1AFF9500),
    warningContent = Color(0xFFB25E00),
)

private val MornyeDarkPalette = MornyeEqPalette(
    isDark = true,
    primaryBlue = Color(0xFF0A84FF),
    onPrimary = Color.White,
    pageBackground = Color(0xFF000000),
    cardSurface = Color(0xFF1C1C1E),
    elevatedSurface = Color(0xFF2C2C2E),
    segmentedTrack = Color(0xFF2C2C2E),
    segmentedSelected = Color(0xFF48484A),
    onSurface = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF98989F),
    divider = Color(0xFF38383A),
    sliderTrack = Color(0x52787880),
    knobSurface = Color(0xFFFFFFFF),
    switchOn = Color(0xFF30D158),
    switchOff = Color(0x52787880),
    destructive = Color(0xFFFF453A),
    warningContainer = Color(0x26FF9F0A),
    warningContent = Color(0xFFFFB340),
)

val LocalMornyeEqPalette = staticCompositionLocalOf { MornyeDarkPalette }

@Composable
fun MornyeEqualizerTheme(
    darkTheme: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f || isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Derive darkness strictly from the active MaterialTheme background so Light/Dark/AMOLED stay consistent.
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = if (isDark) MornyeDarkPalette else MornyeLightPalette
    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = palette.primaryBlue,
            onPrimary = palette.onPrimary,
            secondary = palette.primaryBlue,
            onSecondary = palette.onPrimary,
            background = palette.pageBackground,
            onBackground = palette.onSurface,
            surface = palette.cardSurface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.elevatedSurface,
            onSurfaceVariant = palette.onSurfaceVariant,
            outline = palette.onSurfaceVariant,
            outlineVariant = palette.divider,
            error = palette.destructive,
        )
    } else {
        lightColorScheme(
            primary = palette.primaryBlue,
            onPrimary = palette.onPrimary,
            secondary = palette.primaryBlue,
            onSecondary = palette.onPrimary,
            background = palette.pageBackground,
            onBackground = palette.onSurface,
            surface = palette.cardSurface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.elevatedSurface,
            onSurfaceVariant = palette.onSurfaceVariant,
            outline = palette.onSurfaceVariant,
            outlineVariant = palette.divider,
            error = palette.destructive,
        )
    }
    CompositionLocalProvider(LocalMornyeEqPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaterialTheme.typography,
            content = content,
        )
    }
}
