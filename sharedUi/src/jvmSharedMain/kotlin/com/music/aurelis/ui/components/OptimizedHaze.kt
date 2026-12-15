// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeEffectScope
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Keeps Haze's visual style while allowing it to reduce its sampling resolution.
 * Haze 1.x otherwise processes every effect at full resolution, even when a
 * large blur makes those extra source pixels invisible.
 *
 * A third rather than [HazeInputScale.Auto]. Auto only steps the resolution down
 * once the blur radius is large enough for it to be confident, which left the
 * mini player and the nav bar sampling at full resolution on every frame of
 * every scroll. A third is what the liquid glass surfaces already sample at, and
 * what [com.music.aurelis.ui.components.TopFadeBlur] was moved to for the same
 * reason: the blur is what hides the upscale, so the pixels that were being paid
 * for could not be seen either way. [block] can still override it per call site.
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.optimizedHazeEffect(
    state: HazeState,
    style: HazeStyle = HazeStyle.Unspecified,
    block: (HazeEffectScope.() -> Unit)? = null,
): Modifier = hazeEffect(state, style) {
    inputScale = HazeInputScale.Fixed(0.33f)
    block?.invoke(this)
}

/**
 * The frost of the iOS menu panel: what is behind blurred well past legibility,
 * under [fill] at the alpha the panel's slab takes — so a page or the player
 * shows through as colour, not as a page seen through tinted glass. One style
 * for the menu and the player's drawers and popups alike, so they read as
 * the same material.
 *
 * [fill] alone stands in where the blur can't be drawn.
 */
fun menuFrost(fill: Color, alpha: Float = MENU_FROST_ALPHA): HazeStyle {
    // Translucent glass surfaces (e.g. Liquid Glass player discs with low alpha)
    // must keep backgroundColor transparent and preserve alpha on fallbackTint;
    // passing opaque `fill` there paints a solid slab that hides the blur and icons.
    val translucent = alpha < 0.5f
    return HazeStyle(
        backgroundColor = if (translucent) Color.Transparent else fill,
        tints = listOf(HazeTint(fill.copy(alpha = alpha))),
        blurRadius = if (translucent) 18.dp else 24.dp,
        noiseFactor = 0f,
        fallbackTint = HazeTint(if (translucent) fill.copy(alpha = alpha) else fill),
    )
}

/**
 * [menuFrost] blurred live off [state] rather than off a still — for a panel
 * over something that keeps moving under it, the player's full-screen Spotify
 * Canvas. Heavy slabs sample at a tenth; translucent glass surfaces keep
 * [optimizedHazeEffect]'s default 0.33f scale so small controls stay crisp.
 */
fun Modifier.liveMenuFrost(state: HazeState, fill: Color, alpha: Float = MENU_FROST_ALPHA): Modifier =
    optimizedHazeEffect(state = state, style = menuFrost(fill, alpha)) {
        if (alpha >= 0.5f) {
            inputScale = HazeInputScale.Fixed(LIVE_FROST_INPUT_SCALE)
        }
    }

private const val LIVE_FROST_INPUT_SCALE = 0.10f

/** How much of the slab covers the frost on the player's drawers and popups. */
const val MENU_FROST_ALPHA = 0.80f

/** The menu panel's charcoal, and the player's — which is dark whatever the theme. */
val MenuFrostDark = Color(0xFF1C1C1E)
