// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.music.aurelis.ui.theme.LocalAmoledTheme
import com.music.aurelis.ui.theme.LocalAurelisGlassTokens
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Supported appearance modes for Aurelis Replay.
 * Mirrors the app-wide Light, Dark, and pitch-black AMOLED themes.
 */
internal enum class ReplayColorMode { LIGHT, DARK, AMOLED }

/**
 * Canonical Aurelis Replay brand palette tokens shared across stories, hub, and export surfaces.
 */
internal object ReplayBrandPalette {
    const val CRIMSON_ARGB: Int = 0xFFFA243C.toInt()
    const val ROSE_GLOW_ARGB: Int = 0xFFFF5E7A.toInt()
    const val DEEP_BURGUNDY_ARGB: Int = 0xFF3D0410.toInt()
    const val OFF_WHITE_ARGB: Int = 0xFFF5F5F7.toInt()
    const val PURE_BLACK_ARGB: Int = 0xFF000000.toInt()
    const val ELEVATED_DARK_ARGB: Int = 0xFF1C1C1E.toInt()
}

/**
 * Pure ARGB specification backing [ReplayColorTokens].
 * Kept free of Android/Compose runtime graphics calls so JVM unit tests verify exact
 * WCAG 2.x contrast ratios and ambient halo clamping without drifting from production.
 */
@Immutable
internal data class ReplayColorSpec(
    val mode: ReplayColorMode,
    val backgroundArgb: Int,
    val surfaceContainerArgb: Int,
    val surfaceContainerHighArgb: Int,
    val outlineVariantArgb: Int,
    val onSurfaceArgb: Int,
    val onSurfaceVariantArgb: Int,
    val labelMutedArgb: Int,
    val accentArgb: Int,
    val ctaContainerArgb: Int,
    val onCtaArgb: Int,
    val ambientHaloAlpha: Float,
    val ambientMaxSaturation: Float,
    val glassFillArgb: Int,
    val glassBorderArgb: Int,
    val glassSpecularArgb: Int,
    val glassOnSurfaceArgb: Int,
    val heroScrimBaseArgb: Int,
    val heroScrimStopAlphas: List<Pair<Float, Float>>,
    val heroPillScrimArgb: Int,
    val heroFallbackSurfaceArgb: Int,
    val heroSecondaryButtonBgArgb: Int,
    val heroSecondaryButtonBorderArgb: Int,
    val onHeroPrimaryArgb: Int,
    val onHeroSecondaryArgb: Int,
)

private val LightColorSpec = ReplayColorSpec(
    mode = ReplayColorMode.LIGHT,
    backgroundArgb = ReplayBrandPalette.OFF_WHITE_ARGB,
    surfaceContainerArgb = 0xFFFFFFFF.toInt(),
    surfaceContainerHighArgb = 0xFFEFEFF4.toInt(),
    outlineVariantArgb = 0x14111114,
    onSurfaceArgb = 0xFF111114.toInt(),
    onSurfaceVariantArgb = 0xFF52525B.toInt(),
    labelMutedArgb = 0xFF63636E.toInt(),
    accentArgb = 0xFFD7002F.toInt(),
    ctaContainerArgb = 0xFFD7002F.toInt(),
    onCtaArgb = 0xFFFFFFFF.toInt(),
    ambientHaloAlpha = 0.12f,
    ambientMaxSaturation = 0.45f,
    glassFillArgb = 0xD1FFFFFF.toInt(),
    glassBorderArgb = 0x1A111114,
    glassSpecularArgb = 0xCCFFFFFF.toInt(),
    glassOnSurfaceArgb = 0xFF111114.toInt(),
    heroScrimBaseArgb = 0xFF0B0B0F.toInt(),
    heroScrimStopAlphas = listOf(0.0f to 0.46f, 0.22f to 0.62f, 0.55f to 0.76f, 1.0f to 0.86f),
    heroPillScrimArgb = 0xAD0B0B0F.toInt(),
    heroFallbackSurfaceArgb = 0xFF18181C.toInt(),
    heroSecondaryButtonBgArgb = 0xC718181C.toInt(),
    heroSecondaryButtonBorderArgb = 0x2EFFFFFF,
    onHeroPrimaryArgb = 0xFFFFFFFF.toInt(),
    onHeroSecondaryArgb = 0xFFE4E4EC.toInt(),
)

private val DarkColorSpec = ReplayColorSpec(
    mode = ReplayColorMode.DARK,
    backgroundArgb = 0xFF0E0E11.toInt(),
    surfaceContainerArgb = ReplayBrandPalette.ELEVATED_DARK_ARGB,
    surfaceContainerHighArgb = 0xFF232329.toInt(),
    outlineVariantArgb = 0x17FFFFFF,
    onSurfaceArgb = ReplayBrandPalette.OFF_WHITE_ARGB,
    onSurfaceVariantArgb = 0xFFAEAEB6.toInt(),
    labelMutedArgb = 0xFF9898A2.toInt(),
    accentArgb = ReplayBrandPalette.ROSE_GLOW_ARGB,
    ctaContainerArgb = 0xFFD7002F.toInt(),
    onCtaArgb = 0xFFFFFFFF.toInt(),
    ambientHaloAlpha = 0.20f,
    ambientMaxSaturation = 0.55f,
    glassFillArgb = 0xCC121216.toInt(),
    glassBorderArgb = 0x1FFFFFFF,
    glassSpecularArgb = 0x52FFFFFF,
    glassOnSurfaceArgb = 0xFFF5F5F7.toInt(),
    heroScrimBaseArgb = 0xFF0B0B0F.toInt(),
    heroScrimStopAlphas = listOf(0.0f to 0.46f, 0.22f to 0.62f, 0.55f to 0.76f, 1.0f to 0.86f),
    heroPillScrimArgb = 0xAD0B0B0F.toInt(),
    heroFallbackSurfaceArgb = 0xFF18181C.toInt(),
    heroSecondaryButtonBgArgb = 0xC718181C.toInt(),
    heroSecondaryButtonBorderArgb = 0x2EFFFFFF,
    onHeroPrimaryArgb = 0xFFFFFFFF.toInt(),
    onHeroSecondaryArgb = 0xFFE4E4EC.toInt(),
)

private val AmoledColorSpec = ReplayColorSpec(
    mode = ReplayColorMode.AMOLED,
    backgroundArgb = ReplayBrandPalette.PURE_BLACK_ARGB,
    surfaceContainerArgb = 0xFF121215.toInt(),
    surfaceContainerHighArgb = ReplayBrandPalette.ELEVATED_DARK_ARGB,
    outlineVariantArgb = 0x1FFFFFFF,
    onSurfaceArgb = 0xFFFFFFFF.toInt(),
    onSurfaceVariantArgb = 0xFFAEAEB6.toInt(),
    labelMutedArgb = 0xFF9898A2.toInt(),
    accentArgb = ReplayBrandPalette.ROSE_GLOW_ARGB,
    ctaContainerArgb = 0xFFD7002F.toInt(),
    onCtaArgb = 0xFFFFFFFF.toInt(),
    ambientHaloAlpha = 0.14f,
    ambientMaxSaturation = 0.55f,
    glassFillArgb = 0xD60D0D10.toInt(),
    glassBorderArgb = 0x24FFFFFF,
    glassSpecularArgb = 0x5CFFFFFF,
    glassOnSurfaceArgb = 0xFFFFFFFF.toInt(),
    heroScrimBaseArgb = 0xFF000000.toInt(),
    heroScrimStopAlphas = listOf(0.0f to 0.50f, 0.22f to 0.68f, 0.55f to 0.80f, 1.0f to 0.90f),
    heroPillScrimArgb = 0xBD000000.toInt(),
    heroFallbackSurfaceArgb = 0xFF0A0A0D.toInt(),
    heroSecondaryButtonBgArgb = 0xD6121215.toInt(),
    heroSecondaryButtonBorderArgb = 0x33FFFFFF,
    onHeroPrimaryArgb = 0xFFFFFFFF.toInt(),
    onHeroSecondaryArgb = 0xFFE4E4EC.toInt(),
)

internal fun replayColorSpecFor(mode: ReplayColorMode): ReplayColorSpec = when (mode) {
    ReplayColorMode.LIGHT -> LightColorSpec
    ReplayColorMode.DARK -> DarkColorSpec
    ReplayColorMode.AMOLED -> AmoledColorSpec
}

/**
 * Resolved Compose color tokens for Aurelis Replay derived directly from [ReplayColorSpec].
 */
@Immutable
internal data class ReplayColorTokens(
    val spec: ReplayColorSpec,
    val mode: ReplayColorMode = spec.mode,
    val isLight: Boolean = spec.mode == ReplayColorMode.LIGHT,
    val background: Color = Color(spec.backgroundArgb),
    val surfaceContainer: Color = Color(spec.surfaceContainerArgb),
    val surfaceContainerHigh: Color = Color(spec.surfaceContainerHighArgb),
    val outlineVariant: Color = Color(spec.outlineVariantArgb),
    val onSurface: Color = Color(spec.onSurfaceArgb),
    val onSurfaceVariant: Color = Color(spec.onSurfaceVariantArgb),
    val labelMuted: Color = Color(spec.labelMutedArgb),
    val accent: Color = Color(spec.accentArgb),
    val ctaContainer: Color = Color(spec.ctaContainerArgb),
    val onCta: Color = Color(spec.onCtaArgb),
    val ambientHaloAlpha: Float = spec.ambientHaloAlpha,
    val ambientMaxSaturation: Float = spec.ambientMaxSaturation,
    val glassFill: Color = Color(spec.glassFillArgb),
    val glassBorder: Color = Color(spec.glassBorderArgb),
    val glassSpecular: Color = Color(spec.glassSpecularArgb),
    val glassOnSurface: Color = Color(spec.glassOnSurfaceArgb),
    val heroPillScrim: Color = Color(spec.heroPillScrimArgb),
    val heroFallbackSurface: Color = Color(spec.heroFallbackSurfaceArgb),
    val heroSecondaryButtonBg: Color = Color(spec.heroSecondaryButtonBgArgb),
    val heroSecondaryButtonBorder: Color = Color(spec.heroSecondaryButtonBorderArgb),
    val onHeroPrimary: Color = Color(spec.onHeroPrimaryArgb),
    val onHeroSecondary: Color = Color(spec.onHeroSecondaryArgb),
) {
    fun heroScrimBrush(): Brush {
        val base = Color(spec.heroScrimBaseArgb)
        return Brush.verticalGradient(
            *spec.heroScrimStopAlphas.map { (stop, alpha) ->
                stop to base.copy(alpha = alpha)
            }.toTypedArray(),
        )
    }
}

private val LightColorTokens = ReplayColorTokens(LightColorSpec)
private val DarkColorTokens = ReplayColorTokens(DarkColorSpec)
private val AmoledColorTokens = ReplayColorTokens(AmoledColorSpec)

internal fun replayColorTokensFor(mode: ReplayColorMode): ReplayColorTokens = when (mode) {
    ReplayColorMode.LIGHT -> LightColorTokens
    ReplayColorMode.DARK -> DarkColorTokens
    ReplayColorMode.AMOLED -> AmoledColorTokens
}

/**
 * Resolves the active [ReplayColorTokens] from the app theme (`LocalAmoledTheme`,
 * `MaterialTheme.colorScheme`, and `LocalAurelisGlassTokens`).
 */
@Composable
internal fun rememberReplayColorTokens(): ReplayColorTokens {
    val amoled = LocalAmoledTheme.current
    val isLight = !amoled && MaterialTheme.colorScheme.background.luminance() > 0.5f
    // Subscribe to glass tokens so theme-token transitions always recompute consistently.
    LocalAurelisGlassTokens.current
    return replayColorTokensFor(
        when {
            amoled -> ReplayColorMode.AMOLED
            isLight -> ReplayColorMode.LIGHT
            else -> ReplayColorMode.DARK
        },
    )
}

/**
 * Layer 1 solid editorial card surface with crisp 1 dp hairline border.
 * Never applies backdrop blur or translucency to content cards.
 */
internal fun Modifier.replaySolidCard(
    shape: Shape,
    tokens: ReplayColorTokens,
    elevated: Boolean = false,
): Modifier = this
    .clip(shape)
    .background(if (elevated) tokens.surfaceContainerHigh else tokens.surfaceContainer)
    .border(1.dp, tokens.outlineVariant, shape)

/**
 * Pure Porter-Duff src-over compositing of [foregroundArgb] onto an opaque [backgroundArgb].
 * Returns an opaque ARGB (`0xFFRRGGBB`) integer suitable for WCAG contrast calculations.
 */
internal fun compositeOverArgb(foregroundArgb: Int, backgroundArgb: Int): Int {
    val alpha = ((foregroundArgb ushr 24) and 0xFF) / 255.0
    val inv = 1.0 - alpha
    val fr = (foregroundArgb ushr 16) and 0xFF
    val fg = (foregroundArgb ushr 8) and 0xFF
    val fb = foregroundArgb and 0xFF
    val br = (backgroundArgb ushr 16) and 0xFF
    val bg = (backgroundArgb ushr 8) and 0xFF
    val bb = backgroundArgb and 0xFF
    val r = (fr * alpha + br * inv).roundToInt().coerceIn(0, 255)
    val g = (fg * alpha + bg * inv).roundToInt().coerceIn(0, 255)
    val b = (fb * alpha + bb * inv).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/** Pure Kotlin RGB-to-HSL conversion returning `[hue (0..360), saturation (0..1), lightness (0..1)]`. */
internal fun rgbToHsl(argb: Int): FloatArray {
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) * 0.5f
    val s = if (delta == 0f) {
        0f
    } else {
        delta / (1f - abs(2f * l - 1f))
    }.coerceIn(0f, 1f)
    val h = when {
        delta == 0f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    val wrappedH = if (h < 0f) h + 360f else h
    return floatArrayOf(wrappedH, s, l)
}

/** Pure Kotlin HSL-to-ARGB conversion. */
internal fun hslToArgb(h: Float, s: Float, l: Float, alpha: Int = 0xFF): Int {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val light = l.coerceIn(0f, 1f)
    val c = (1f - abs(2f * light - 1f)) * sat
    val x = c * (1f - abs((hue / 60f) % 2f - 1f))
    val m = light - c * 0.5f
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return ((alpha.coerceIn(0, 255)) shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Clamps an artwork-derived halo color's saturation and lightness so Light, Dark, and AMOLED
 * headers share one calm atmospheric wash without pure white/black covers turning harsh or invisible.
 */
internal fun clampAmbientHaloArgb(sourceArgb: Int, mode: ReplayColorMode): Int {
    val spec = replayColorSpecFor(mode)
    val hsl = rgbToHsl(sourceArgb)
    val clampedS = hsl[1].coerceAtMost(spec.ambientMaxSaturation)
    val clampedL = when (mode) {
        ReplayColorMode.LIGHT -> hsl[2].coerceIn(0.35f, 0.70f)
        ReplayColorMode.DARK, ReplayColorMode.AMOLED -> hsl[2].coerceIn(0.28f, 0.58f)
    }
    return hslToArgb(hsl[0], clampedS, clampedL, alpha = 0xFF)
}

/** Resolves the clamped unified ambient halo color for the active theme. */
internal fun ReplayColorTokens.ambientHaloColor(artworkColor: Color?): Color {
    val sourceArgb = artworkColor?.toArgb() ?: spec.ctaContainerArgb
    return Color(clampAmbientHaloArgb(sourceArgb, mode))
}
