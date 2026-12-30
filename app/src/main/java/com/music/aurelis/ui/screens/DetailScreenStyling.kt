// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.aurelis.ui.components.CompactCatalog
import com.music.aurelis.ui.components.TopBarContentHeight
import com.music.aurelis.ui.components.topBarHeight
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.ArtworkPalette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Neutral container and border colors for DetailScreen Play/Shuffle/+ action controls. */
internal data class DetailActionPillColors(
    val container: Color,
    val border: Color,
)

private val OPAQUE_DARK_PILL_CONTAINER = Color(0xFF18181D)
private val OPAQUE_DARK_PILL_BORDER = Color.White.copy(alpha = 0.14f)
private val DARK_TINT_FLOOR = Color(0xFF0B0B0D)
private const val MIN_TEXT_CONTRAST = 4.5f

/** WCAG 2.1 relative luminance computed purely from Compose [Color] sRGB channels. */
internal fun srgbRelativeLuminance(color: Color): Float {
    fun linear(channel: Float): Float {
        val c = channel.coerceIn(0f, 1f)
        return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }
    return 0.2126f * linear(color.red) +
        0.7152f * linear(color.green) +
        0.0722f * linear(color.blue)
}

/** WCAG 2.1 contrast ratio between two opaque colors (always >= 1.0). */
internal fun contrastRatio(foreground: Color, background: Color): Float {
    val l1 = srgbRelativeLuminance(foreground)
    val l2 = srgbRelativeLuminance(background)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/** Returns HSL saturation (0..1) and hue (0..360) without Android framework dependencies. */
internal fun rgbSaturationAndHue(color: Color): Pair<Float, Float> {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    if (delta <= 1e-5f) return 0f to 0f
    val lightness = (cMax + cMin) / 2f
    val saturation = delta / (1f - abs(2f * lightness - 1f)).coerceAtLeast(1e-5f)
    val hue = when (cMax) {
        r -> ((g - b) / delta).mod(6f) * 60f
        g -> (((b - r) / delta) + 2f) * 60f
        else -> (((r - g) / delta) + 4f) * 60f
    }
    return saturation.coerceIn(0f, 1f) to hue
}

/** Moves [color] toward [target] until it meets [minRatio] against both [bg1] and [bg2]. */
internal fun ensureMinContrast(
    color: Color,
    target: Color,
    bg1: Color,
    bg2: Color,
    minRatio: Float = MIN_TEXT_CONTRAST,
): Color {
    fun ok(candidate: Color) =
        contrastRatio(candidate, bg1) >= minRatio && contrastRatio(candidate, bg2) >= minRatio
    if (ok(color)) return color
    for (step in 1..20) {
        val candidate = lerp(color, target, step / 20f)
        if (ok(candidate)) return candidate
    }
    return target
}

/**
 * Resolves the effective [ArtworkPalette] for [DetailScreen]:
 * - When [fullBleedTinted] is `false`, returns the exact neutral theme palette (Light, Dark, AMOLED).
 * - When [fullBleedTinted] is `true`, clamps extreme artwork washes/backgrounds and guarantees
 *   at least 4.5:1 contrast for primary text, secondary metadata (duration/credits), and accent.
 */
internal fun resolveDetailPalette(
    raw: ArtworkPalette,
    fullBleedTinted: Boolean,
    isDarkTheme: Boolean,
    themeBackground: Color,
    themeSurfaceContainerHigh: Color,
    themeOnBackground: Color,
    themeOnSurfaceVariant: Color,
    themeOutlineVariant: Color,
): ArtworkPalette {
    if (!fullBleedTinted) {
        return ArtworkPalette(
            background = themeBackground,
            wash = themeBackground,
            elevated = themeSurfaceContainerHigh,
            accent = AccentRed,
            onBackground = themeOnBackground,
            onBackgroundVariant = themeOnSurfaceVariant,
            divider = themeOutlineVariant,
        )
    }

    var safeBackground = raw.background
    var safeWash = raw.wash
    if (isDarkTheme) {
        if (srgbRelativeLuminance(safeWash) > 0.10f) {
            safeWash = clampLuminance(safeWash, DARK_TINT_FLOOR, maxLuminance = 0.10f, isDarkTarget = true)
        }
        if (srgbRelativeLuminance(safeBackground) > 0.06f) {
            safeBackground = clampLuminance(safeBackground, DARK_TINT_FLOOR, maxLuminance = 0.06f, isDarkTarget = true)
        }
    } else {
        if (srgbRelativeLuminance(safeWash) < 0.76f) {
            safeWash = clampLuminance(safeWash, Color.White, maxLuminance = 0.76f, isDarkTarget = false)
        }
        if (srgbRelativeLuminance(safeBackground) < 0.82f) {
            safeBackground = clampLuminance(safeBackground, Color.White, maxLuminance = 0.82f, isDarkTarget = false)
        }
    }

    val whiteMin = min(contrastRatio(Color.White, safeBackground), contrastRatio(Color.White, safeWash))
    val blackMin = min(contrastRatio(Color.Black, safeBackground), contrastRatio(Color.Black, safeWash))
    val onBackground = if (whiteMin >= blackMin) Color.White else Color.Black
    val onBackgroundVariant = ensureMinContrast(raw.onBackgroundVariant, onBackground, safeBackground, safeWash)
    val accent = ensureMinContrast(AccentRed, onBackground, safeBackground, safeWash)

    return ArtworkPalette(
        background = safeBackground,
        wash = safeWash,
        elevated = raw.elevated,
        accent = accent,
        onBackground = onBackground,
        onBackgroundVariant = onBackgroundVariant,
        divider = onBackground.copy(alpha = 0.12f),
    )
}

private fun clampLuminance(
    source: Color,
    target: Color,
    maxLuminance: Float,
    isDarkTarget: Boolean,
): Color {
    for (step in 1..20) {
        val candidate = lerp(source, target, step / 20f)
        val lum = srgbRelativeLuminance(candidate)
        if (if (isDarkTarget) lum <= maxLuminance else lum >= maxLuminance) return candidate
    }
    return target
}

/**
 * Computes neutral, non-tinted Play/Shuffle/+ pill colors for [DetailScreen].
 * An opaque neutral fill isolates dark controls from the artwork wash.
 */
internal fun detailActionPillColors(
    pageBackground: Color,
    pageWash: Color,
    isDarkTheme: Boolean,
    fullBleedTinted: Boolean,
    themeContainer: Color,
    themeBorder: Color,
): DetailActionPillColors {
    if (!fullBleedTinted) {
        return DetailActionPillColors(container = themeContainer, border = themeBorder)
    }
    return DetailActionPillColors(
        container = OPAQUE_DARK_PILL_CONTAINER,
        border = OPAQUE_DARK_PILL_BORDER,
    )
}

/**
 * Formats the track count and playtime meta segments for [DetailScreen].
 * While [hasMoreTracks] is true (continuation still pending), shows a non-jumping lower-bound
 * count (e.g. "100+ Tracks") and omits partial playtime until all pages finish loading.
 */
internal fun formatDetailTrackMeta(
    trackCount: Int,
    hasMoreTracks: Boolean,
    pluralTrackLabel: String,
    playtime: String?,
): List<String> {
    if (trackCount <= 0) return emptyList()
    return if (hasMoreTracks) {
        listOf(pluralTrackLabel.replaceFirst(trackCount.toString(), "${trackCount}+"))
    } else {
        listOfNotNull(pluralTrackLabel, playtime)
    }
}

/** The list keeps its measured height. Only the drawn artwork contracts as it leaves. */
internal fun LazyListState.artProgress(heightPx: Float): Float =
    if (firstVisibleItemIndex > 0) 1f
    else (firstVisibleItemScrollOffset / heightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)

/** Hand off to the small title in the space left by the real actions and back button. */
@Composable
internal fun DetailBarTitle(title: String, listState: LazyListState, actionsWidthPx: Int) {
    if (actionsWidthPx <= 0) return
    val height = topBarHeight()
    val actionsWidth = with(LocalDensity.current) { actionsWidthPx.toDp() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer {
                val header = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "header" }
                alpha = when {
                    listState.firstVisibleItemIndex > 0 -> 1f
                    header == null -> 0f
                    else -> ((size.height - header.offset - header.size + 48.dp.toPx()) / 48.dp.toPx())
                        .coerceIn(0f, 1f)
                }
            }
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            .padding(start = 72.dp, end = actionsWidth + 24.dp, top = height - TopBarContentHeight),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            style = CompactCatalog.itemTitle,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // The expanded title is already a heading in the list.
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}
