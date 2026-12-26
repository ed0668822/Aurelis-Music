// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import android.view.ViewTreeObserver
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppFont

// Aurelis Music's unified Crimson accent, shared with KMP `sharedUi` via [AurelisPalette].
val AccentRed = AurelisPalette.Accent
val AccentRedOnDark = Color(0xFF1B1B1B)
val AurelisSuccessGreen = AurelisPalette.SuccessDark
val AurelisWarningAmber = AurelisPalette.WarningDark

/** Exposes whether the true pitch-black AMOLED theme is currently active. */
val LocalAmoledTheme = staticCompositionLocalOf { false }

/**
 * Adaptive Apple Liquid Glass surface tokens calibrated for all three themes
 * (Dark, AMOLED pitch-black, and Light), modeled on AudioOutputSheet's translucent
 * cards, circular icon wells, and hairline specular rims.
 */
@Immutable
data class AurelisGlassTokens(
    val cardFill: Color,
    val cardFillElevated: Color,
    val chipFill: Color,
    val iconWellFill: Color,
    val specularBorder: Color,
    val specularBorderSubtle: Color,
    val ambientGlowAlpha: Float,
)

private val DarkGlassTokens = AurelisGlassTokens(
    cardFill = Color.White.copy(alpha = 0.06f),
    cardFillElevated = Color.White.copy(alpha = 0.10f),
    chipFill = Color.White.copy(alpha = 0.08f),
    iconWellFill = Color.White.copy(alpha = 0.09f),
    specularBorder = Color.White.copy(alpha = 0.13f),
    specularBorderSubtle = Color.White.copy(alpha = 0.08f),
    ambientGlowAlpha = 0.11f,
)

private val AmoledGlassTokens = AurelisGlassTokens(
    cardFill = Color.White.copy(alpha = 0.045f),
    cardFillElevated = Color.White.copy(alpha = 0.085f),
    chipFill = Color.White.copy(alpha = 0.065f),
    iconWellFill = Color.White.copy(alpha = 0.08f),
    specularBorder = Color.White.copy(alpha = 0.11f),
    specularBorderSubtle = Color.White.copy(alpha = 0.065f),
    ambientGlowAlpha = 0.065f,
)

private val LightGlassTokens = AurelisGlassTokens(
    cardFill = Color.Black.copy(alpha = 0.04f),
    cardFillElevated = Color.White.copy(alpha = 0.82f),
    chipFill = Color.Black.copy(alpha = 0.055f),
    iconWellFill = Color.Black.copy(alpha = 0.06f),
    specularBorder = Color.Black.copy(alpha = 0.08f),
    specularBorderSubtle = Color.Black.copy(alpha = 0.05f),
    ambientGlowAlpha = 0.08f,
)

val LocalAurelisGlassTokens = staticCompositionLocalOf { DarkGlassTokens }

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    secondary = AccentRed,
    onSecondary = Color.White,
    background = AurelisPalette.DarkBackground,
    onBackground = Color.White,
    surface = AurelisPalette.DarkSurface,
    onSurface = Color.White,
    surfaceVariant = AurelisPalette.DarkSurfaceVariant,
    onSurfaceVariant = AurelisPalette.DarkOnSurfaceVariant,
    surfaceContainer = AurelisPalette.DarkSurfaceContainer,
    surfaceContainerLow = AurelisPalette.DarkSurfaceContainerLow,
    surfaceContainerLowest = AurelisPalette.DarkSurfaceContainerLowest,
    surfaceContainerHigh = AurelisPalette.DarkSurfaceContainerHigh,
    surfaceContainerHighest = AurelisPalette.DarkSurfaceContainerHighest,
    outline = AurelisPalette.DarkOutline,
    outlineVariant = AurelisPalette.DarkOutlineVariant,
    error = AurelisPalette.ErrorDark,
    onError = Color(0xFF242424),
)

// True pitch-black AMOLED theme sharing Aurelis Music's unified Crimson accent & semantic palette.
private val AmoledColors = DarkColors.copy(
    background = AurelisPalette.AmoledBackground,
    surface = AurelisPalette.AmoledSurface,
    surfaceVariant = AurelisPalette.AmoledSurfaceVariant,
    surfaceContainer = AurelisPalette.AmoledSurfaceContainer,
    surfaceContainerLow = AurelisPalette.AmoledSurfaceContainerLow,
    surfaceContainerLowest = AurelisPalette.AmoledSurfaceContainerLowest,
    surfaceContainerHigh = AurelisPalette.AmoledSurfaceContainerHigh,
    surfaceContainerHighest = AurelisPalette.AmoledSurfaceContainerHighest,
    outline = AurelisPalette.AmoledOutline,
    outlineVariant = AurelisPalette.AmoledOutlineVariant,
)

private val LightColors = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    secondary = AurelisPalette.AccentLight,
    onSecondary = Color.White,
    background = AurelisPalette.LightBackground,
    onBackground = Color.Black,
    surface = AurelisPalette.LightSurface,
    onSurface = Color.Black,
    surfaceVariant = AurelisPalette.LightSurfaceVariant,
    onSurfaceVariant = AurelisPalette.LightOnSurfaceVariant,
    surfaceContainer = AurelisPalette.LightSurfaceContainer,
    surfaceContainerLow = AurelisPalette.LightSurfaceContainerLow,
    surfaceContainerLowest = AurelisPalette.LightSurfaceContainerLowest,
    surfaceContainerHigh = AurelisPalette.LightSurfaceContainerHigh,
    surfaceContainerHighest = AurelisPalette.LightSurfaceContainerHighest,
    outline = AurelisPalette.LightOutline,
    outlineVariant = AurelisPalette.LightOutlineVariant,
    error = AurelisPalette.ErrorLight,
    onError = Color.White,
)

/** Plus Jakarta Sans bundled locally for display and editorial section headings. */
val PlusJakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.W400),
    Font(R.font.plus_jakarta_sans, FontWeight.W500),
    Font(R.font.plus_jakarta_sans, FontWeight.W600),
    Font(R.font.plus_jakarta_sans, FontWeight.W700),
    Font(R.font.plus_jakarta_sans, FontWeight.W800),
)

/** Inter bundled locally for crisp track titles, artist metadata, and compact UI labels. */
val InterFont = FontFamily(
    Font(R.font.inter, FontWeight.W400),
    Font(R.font.inter, FontWeight.W500),
    Font(R.font.inter, FontWeight.W600),
    Font(R.font.inter, FontWeight.W700),
)

/**
 * SF Pro Display, kept for legacy compatibility and components that reference it directly.
 */
val SFProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_regular, FontWeight.W500),
    Font(R.font.sf_pro_display_medium, FontWeight.W600),
    Font(R.font.sf_pro_display_semibold, FontWeight.W700),
    Font(R.font.sf_pro_display_bold, FontWeight.W800),
)

/**
 * Aurelis Music Compact typography pairing Plus Jakarta Sans (display/headlines)
 * with Inter (titles, body, and compact labels).
 */
private val AurelisTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W800,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W800,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W700,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W800,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W700,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W700,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.W700,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W600,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W600,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W400,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W400,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W400,
        fontSize = 13.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.15.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W600,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W600,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.15.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = InterFont,
        fontWeight = FontWeight.W600,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
    ),
)

/**
 * SF Pro Display as the app first shipped it, kept for [AppFont.LEGACY].
 */
val SFProDisplayLegacy = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_medium, FontWeight.W500),
    Font(R.font.sf_pro_display_semibold, FontWeight.W600),
    Font(R.font.sf_pro_display_bold, FontWeight.W700),
    Font(R.font.sf_pro_display_heavy, FontWeight.W800),
)

// Heavy, tight typography — the original scale [AppFont.LEGACY] restores.
private val LegacyTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.8).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp),
).withFamily(SFProDisplayLegacy)

/** Applies [family] to every style in the scale, so nothing is left on Roboto. */
private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

internal fun appTypography(font: AppFont): Typography = when (font) {
    AppFont.DEFAULT -> AurelisTypography
    AppFont.LEGACY -> LegacyTypography
}

@Composable
fun AurelisTheme(
    darkTheme: Boolean = true,
    font: AppFont = AppFont.LEGACY,
    amoled: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        amoled -> AmoledColors
        darkTheme -> DarkColors
        else -> LightColors
    }
    val percent by AppSettings.fontPercent.collectAsStateWithLifecycle()
    val system = androidx.compose.ui.platform.LocalDensity.current
    val scaled = androidx.compose.runtime.remember(system, percent) {
        if (percent == 100) system else androidx.compose.ui.unit.Density(
            system.density, system.fontScale * percent / 100f,
        )
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = appTypography(font),
    ) {
        val glassTokens = when {
            amoled -> AmoledGlassTokens
            darkTheme -> DarkGlassTokens
            else -> LightGlassTokens
        }
        CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides scaled,
            LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            LocalAmoledTheme provides amoled,
            LocalAurelisGlassTokens provides glassTokens,
            content = content,
        )
    }
}

/**
 * Draws the status and navigation bar glyphs dark or light.
 *
 * `enableEdgeToEdge()` decides this from the *system* dark-mode setting, which
 * is the wrong input the moment the in-app theme disagrees with it: Light theme
 * on a phone in dark mode left white icons on a white bar, invisible. The bars
 * have to follow the content the app is actually painting. The player supplies
 * its own stable light-icon value and paints contrast behind it; every other
 * surface follows the theme. Hence a parameter rather than reading it here.
 */
@Composable
fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = findWindow(view) ?: return
    val hideStatusBar by AppSettings.hideStatusBar.collectAsStateWithLifecycle()
    val hideStatusBarOverride by StatusBarHideOverride.active.collectAsStateWithLifecycle()
    val shouldHideStatusBar = hideStatusBar || hideStatusBarOverride
    val amoled = LocalAmoledTheme.current
    // When AMOLED pitch-black is active, force light glyphs on black bars even if ThemeMode was LIGHT.
    val lightSystemBars = dark && !amoled

    fun applySystemBars() {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightSystemBars
            isAppearanceLightNavigationBars = lightSystemBars
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (shouldHideStatusBar) {
                hide(WindowInsetsCompat.Type.statusBars())
            } else {
                show(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    SideEffect { applySystemBars() }

    DisposableEffect(view, shouldHideStatusBar, lightSystemBars) {
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) applySystemBars()
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        onDispose {
            view.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
        }
    }
}
