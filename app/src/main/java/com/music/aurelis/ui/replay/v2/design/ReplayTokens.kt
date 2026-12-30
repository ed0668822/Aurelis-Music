// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.theme.LocalAmoledTheme
import kotlin.math.max
import kotlin.math.min

/**
 * Semantic design tokens for Experimental Aurelis ("Órbita editorial").
 *
 * Liquid Glass is reserved strictly for floating control pills/chrome; text blocks always sit on
 * solid or scrim-protected contrast surfaces meeting WCAG >= 4.5:1 (normal) / >= 3.0:1 (large).
 */
@Immutable
data class ReplayPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val accent: Color,
    val accentInk: Color,
    val chartAccent: Color,
    val divider: Color,
    val statusScrim: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val derivedFromArtwork: Boolean,
    val isAmoled: Boolean,
)

/** Shared sRGB values for Compose and Android Canvas. */
internal object ReplayBrand {
    const val CrimsonArgb = 0xFFBE123C
    const val RoseArgb = 0xFFFF647E
    const val InkArgb = 0xFF120D14
    val Crimson = Color(CrimsonArgb)
    val Rose = Color(RoseArgb)
    val Ink = Color(InkArgb)
}

object ReplayLayoutTokens {
    val Grid: Dp = 8.dp
    val PhoneMargin: Dp = 24.dp
    val WideMargin: Dp = 32.dp
    val MinTouchTarget: Dp = 48.dp
    val WideBreakpoint: Dp = 720.dp
    val CardRadius: Dp = 24.dp
    val PillRadius: Dp = 999.dp
    val ArtworkRadius: Dp = 28.dp
    val ScrimAlphaMin: Float = 0.52f
    val ScrimAlphaMax: Float = 0.88f
}

object ReplayTypographyTokens {
    val DisplayFamily: FontFamily = FontFamily(
        Font(R.font.plus_jakarta_sans, FontWeight.Normal),
        Font(R.font.plus_jakarta_sans, FontWeight.Medium),
        Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
        Font(R.font.plus_jakarta_sans, FontWeight.Bold),
        Font(R.font.plus_jakarta_sans, FontWeight.ExtraBold),
    )

    val BodyFamily: FontFamily = FontFamily(
        Font(R.font.inter, FontWeight.Normal),
        Font(R.font.inter, FontWeight.Medium),
        Font(R.font.inter, FontWeight.SemiBold),
        Font(R.font.inter, FontWeight.Bold),
    )

    /**
     * Scales hero figure size between 56sp and 96sp according to text length and system fontScale
     * without shrinking below readable bounds.
     */
    fun heroFigureSize(textLength: Int, fontScale: Float = 1f): TextUnit {
        val base = when {
            textLength <= 3 -> 96f
            textLength <= 5 -> 84f
            textLength <= 7 -> 72f
            textLength <= 10 -> 62f
            else -> 56f
        }
        val compensated = if (fontScale > 1.35f) (base / (fontScale / 1.35f)).coerceAtLeast(44f) else base
        return compensated.sp
    }

    fun titleSize(compact: Boolean = false): TextUnit = if (compact) 24.sp else 32.sp
    fun bodySize(large: Boolean = false): TextUnit = if (large) 18.sp else 16.sp
    fun labelSize(): TextUnit = 13.sp
}

/** Pure WCAG 2.1 luminance/contrast helpers usable from JVM tests and runtime rendering. */
object ReplayContrast {
    const val MIN_NORMAL_TEXT: Double = 4.5
    const val MIN_LARGE_TEXT_OR_ICON: Double = 3.0

    fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * Returns [preferred] when it meets [minRatio] against [background], otherwise shifts toward
     * high-contrast monochrome ink (white or near-black) until readable.
     */
    fun ensureMinContrast(
        preferred: Color,
        background: Color,
        minRatio: Double = MIN_NORMAL_TEXT,
    ): Color {
        if (contrastRatio(preferred, background) >= minRatio) return preferred
        val white = Color(0xFFF6F7F9)
        val nearBlack = Color(0xFF0A0C10)
        val target = if (contrastRatio(white, background) >= contrastRatio(nearBlack, background)) {
            white
        } else {
            nearBlack
        }
        var step = 0.15f
        while (step <= 1.0f) {
            val blended = lerpColor(preferred, target, step)
            if (contrastRatio(blended, background) >= minRatio) return blended
            step += 0.10f
        }
        return target
    }

    /** Chooses crisp on-accent ink guaranteeing >= 4.5:1 against [accent]. */
    fun bestInkOn(accent: Color): Color {
        val light = Color(0xFFF8F9FB)
        val dark = Color(0xFF090B0E)
        return if (contrastRatio(light, accent) >= contrastRatio(dark, accent)) light else dark
    }

    /** Adaptive dark scrim alpha derived from underlying backdrop luminance. */
    fun adaptiveScrimAlpha(underlying: Color): Float {
        val lum = underlying.luminance()
        return (ReplayLayoutTokens.ScrimAlphaMin + lum * 0.42f)
            .coerceIn(ReplayLayoutTokens.ScrimAlphaMin, ReplayLayoutTokens.ScrimAlphaMax)
    }

    fun lerpColor(start: Color, end: Color, fraction: Float): Color {
        val t = fraction.coerceIn(0f, 1f)
        return Color(
            red = start.red + (end.red - start.red) * t,
            green = start.green + (end.green - start.green) * t,
            blue = start.blue + (end.blue - start.blue) * t,
            alpha = start.alpha + (end.alpha - start.alpha) * t,
        )
    }
}

object ReplayDefaultPalettes {
    /** Approved neutral Experimental Aurelis palette when no artwork or chromatic accent exists. */
    fun neutral(amoled: Boolean): ReplayPalette {
        val bg = if (amoled) Color(0xFF000000) else ReplayBrand.Ink
        val surface = if (amoled) Color(0xFF0D0F14) else Color(0xFF211820)
        val elevated = if (amoled) Color(0xFF171A22) else Color(0xFF32232E)
        val accent = ReplayBrand.Rose
        val accentInk = ReplayContrast.bestInkOn(accent)
        val chartAccent = Color(0xFFFFACBA)
        return ReplayPalette(
            background = bg,
            surface = surface,
            surfaceElevated = elevated,
            primaryInk = ReplayContrast.ensureMinContrast(Color(0xFFF4F6FA), bg, ReplayContrast.MIN_NORMAL_TEXT),
            secondaryInk = ReplayContrast.ensureMinContrast(Color(0xFFB4BDCB), bg, ReplayContrast.MIN_NORMAL_TEXT),
            accent = accent,
            accentInk = accentInk,
            chartAccent = ReplayContrast.ensureMinContrast(chartAccent, surface, ReplayContrast.MIN_LARGE_TEXT_OR_ICON),
            divider = Color(0x28FFFFFF),
            statusScrim = Color.Black.copy(alpha = ReplayLayoutTokens.ScrimAlphaMin),
            orbPrimary = Color(0xFF70213A),
            orbSecondary = Color(0xFF341728),
            derivedFromArtwork = false,
            isAmoled = amoled,
        )
    }
}

@Composable
fun rememberDefaultReplayPalette(): ReplayPalette {
    val amoled = LocalAmoledTheme.current
    return ReplayDefaultPalettes.neutral(amoled = amoled)
}
