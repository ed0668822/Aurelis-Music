// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.components.LocalLiquidGlassEnabled
import com.music.aurelis.ui.components.backdrop.Backdrop
import com.music.aurelis.ui.components.backdrop.drawBackdrop
import com.music.aurelis.ui.components.backdrop.effects.blur
import com.music.aurelis.ui.components.backdrop.effects.colorControls
import com.music.aurelis.ui.components.backdrop.effects.lens
import com.music.aurelis.ui.components.backdrop.highlight.Highlight
import com.music.aurelis.ui.components.liquidGlassRim

private const val API_BLUR_MIN = 31
private const val API_AGSL_MIN = 33
private const val FULL_GLASS_BLUR_DP = 8f
private const val FULL_GLASS_MAX_BLUR_PX = 24f
private const val FROST_GLASS_BLUR_DP = 14f
private const val FROST_GLASS_MAX_BLUR_PX = 20f
private const val FULL_GLASS_SCALE = 0.33f
private const val FROST_GLASS_SCALE = 0.25f

/**
 * Three-tier degradation ladder for Layer 2 floating Replay controls.
 * Content cards (Layer 1) always remain opaque via [Modifier.replaySolidCard].
 */
internal enum class ReplayGlassTier {
    FULL_LIQUID_GLASS,
    HARDWARE_FROSTED,
    OPAQUE_ACCESSIBLE,
}

/**
 * Pure tier resolver kept independent of Android framework stub constants for JVM unit tests.
 */
internal fun resolveReplayGlassTier(
    sdkInt: Int,
    liquidGlassEnabled: Boolean,
    reduceDynamicBlur: Boolean,
    crossWindowBlurEnabled: Boolean,
    glassPerformanceMode: Boolean,
    thermalThrottled: Boolean,
    deterministicExport: Boolean = false,
    powerSaveMode: Boolean = false,
): ReplayGlassTier = when {
    deterministicExport ||
        powerSaveMode ||
        reduceDynamicBlur ||
        !liquidGlassEnabled ||
        !crossWindowBlurEnabled ||
        sdkInt < API_BLUR_MIN -> ReplayGlassTier.OPAQUE_ACCESSIBLE
    sdkInt >= API_AGSL_MIN &&
        !glassPerformanceMode &&
        !thermalThrottled -> ReplayGlassTier.FULL_LIQUID_GLASS
    else -> ReplayGlassTier.HARDWARE_FROSTED
}

private fun isCrossWindowBlurEnabled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching {
            context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        }.getOrDefault(false)
    } else {
        false
    }

private fun isThermallyThrottled(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            val status = context.getSystemService(PowerManager::class.java)?.currentThermalStatus
                ?: PowerManager.THERMAL_STATUS_NONE
            status >= PowerManager.THERMAL_STATUS_MODERATE
        }.getOrDefault(false)
    } else {
        false
    }

private fun isPowerSaveModeEnabled(context: Context): Boolean =
    runCatching {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }.getOrDefault(false)

@Composable
internal fun rememberReplayGlassTier(forceOpaque: Boolean = false): ReplayGlassTier {
    val context = LocalContext.current
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val glassPerformance by AppSettings.glassPerformance.collectAsStateWithLifecycle()
    return resolveReplayGlassTier(
        sdkInt = Build.VERSION.SDK_INT,
        liquidGlassEnabled = liquidGlassEnabled,
        reduceDynamicBlur = reduceDynamicBlur,
        crossWindowBlurEnabled = isCrossWindowBlurEnabled(context),
        glassPerformanceMode = glassPerformance,
        thermalThrottled = isThermallyThrottled(context),
        deterministicExport = forceOpaque,
        powerSaveMode = isPowerSaveModeEnabled(context),
    )
}

/**
 * Safe Layer 2 glass surface for floating Replay controls (never for Layer 1 content cards).
 *
 * Pass [backdrop] only when the caller provides a sibling recorded backdrop layer.
 * Leave [backdrop] null inside `ReplayScreen` (which sits inside `layerBackdrop(appBackdrop)`)
 * and over the 60 fps `ReplayStories` Canvas to avoid self-sampling feedback or capture overhead.
 */
@Composable
internal fun Modifier.replayGlassSurface(
    shape: CornerBasedShape,
    tokens: ReplayColorTokens,
    backdrop: Backdrop? = null,
    forceOpaque: Boolean = false,
): Modifier {
    val tier = rememberReplayGlassTier(forceOpaque = forceOpaque)
    if (tier == ReplayGlassTier.OPAQUE_ACCESSIBLE) {
        return this
            .clip(shape)
            .background(tokens.surfaceContainerHigh, shape)
            .border(1.dp, tokens.outlineVariant, shape)
    }
    if (backdrop != null) {
        val density = LocalDensity.current
        if (tier == ReplayGlassTier.FULL_LIQUID_GLASS) {
            val blurPx = (with(density) { FULL_GLASS_BLUR_DP.dp.toPx() } * FULL_GLASS_SCALE)
                .coerceAtMost(FULL_GLASS_MAX_BLUR_PX)
            val lensPx = with(density) { 18.dp.toPx() } * FULL_GLASS_SCALE
            return this
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        colorControls(saturation = 1.25f)
                        blur(blurPx)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            lens(
                                refractionHeight = lensPx,
                                refractionAmount = lensPx,
                                depthEffect = true,
                                chromaticAberration = false,
                            )
                        }
                    },
                    highlight = { Highlight.Default },
                    onDrawSurface = {
                        drawRect(color = tokens.glassFill, size = size)
                    },
                    backdropScale = FULL_GLASS_SCALE,
                )
                .replayDualLobeRim(shape, tokens)
        } else {
            val blurPx = (with(density) { FROST_GLASS_BLUR_DP.dp.toPx() } * FROST_GLASS_SCALE)
                .coerceAtMost(FROST_GLASS_MAX_BLUR_PX)
            return this
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        blur(blurPx)
                    },
                    onDrawSurface = {
                        drawRect(color = tokens.glassFill, size = size)
                    },
                    backdropScale = FROST_GLASS_SCALE,
                )
                .replayDualLobeRim(shape, tokens)
        }
    }
    return this
        .clip(shape)
        .background(tokens.glassFill, shape)
        .replayDualLobeRim(shape, tokens)
        .liquidGlassRim(shape)
}

private fun Modifier.replayDualLobeRim(
    shape: CornerBasedShape,
    tokens: ReplayColorTokens,
): Modifier = drawWithCache {
    val strokeWidth = 1.25.dp.toPx()
    val outline = shape.createOutline(size, layoutDirection, this)
    val brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to tokens.glassSpecular,
            0.45f to tokens.glassBorder,
            1.0f to tokens.glassBorder,
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height),
    )
    onDrawWithContent {
        drawContent()
        drawOutline(
            outline = outline,
            brush = brush,
            style = Stroke(width = strokeWidth),
        )
    }
}

@Composable
internal fun replayGlassContentColor(
    tokens: ReplayColorTokens,
    tier: ReplayGlassTier = rememberReplayGlassTier(),
): Color = if (tier == ReplayGlassTier.OPAQUE_ACCESSIBLE) tokens.onSurface else tokens.glassOnSurface
