// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.aurelis.sharedui.resources.Res
import com.music.aurelis.sharedui.resources.ic_logo
import com.music.aurelis.ui.screens.LocalArtworkMotion
import com.music.aurelis.ui.screens.LocalArtworkScrolling
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.painterResource
import kotlin.math.PI
import kotlin.math.sin

private val ElectricBlueGlow = Color(0xFF4F8BFF)
private val VioletGlassGlow = Color(0xFF9B5CFF)
private val IceGlassHighlight = Color(0xFFE6F0FF)

/** Full orbit period for the prismatic Liquid Glass rim refraction. */
private const val ORBIT_PERIOD_MS = 7_200L

/** Duration of one specular light glint sweeping across the glass orb. */
private const val GLINT_DURATION_MS = 1_450L

/** Rest window between specular glints so the orb stays calm and battery-friendly. */
private const val GLINT_REST_MS = 3_600L

private const val GLINT_IDLE = -1f

/**
 * Circular Liquid Glass home button housing the Aurelis Music mark.
 *
 * Designed for Compose Multiplatform (:sharedUi) with the same motion discipline
 * as [com.music.aurelis.ui.festive.GoldenLogo]:
 * - paces animations at [MOTION_FRAME_GAP_MS] (~30fps) instead of every vsync;
 * - pauses automatically while [isScrolling] reports an active scroll
 *   or when [motionEnabled] is disabled;
 * - reads animated values strictly inside draw/graphicsLayer phases so frames
 *   never trigger recomposition.
 */
@Composable
fun LiquidGlassHomeIconButton(
    modifier: Modifier = Modifier,
    painter: Painter = painterResource(Res.drawable.ic_logo),
    size: Dp = 44.dp,
    motionEnabled: Boolean = LocalArtworkMotion.current,
    isScrolling: () -> Boolean = LocalArtworkScrolling.current,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "liquidGlassHomeIconPressScale",
    )

    val orbitProgress = remember { mutableFloatStateOf(0f) }
    val glintProgress = remember { mutableFloatStateOf(GLINT_IDLE) }

    LaunchedEffect(motionEnabled, isScrolling) {
        if (!motionEnabled) {
            glintProgress.floatValue = GLINT_IDLE
            return@LaunchedEffect
        }
        var lastFrameNs = Long.MIN_VALUE
        var accumulatedOrbitMs = (orbitProgress.floatValue * ORBIT_PERIOD_MS).toLong()
        while (true) {
            if (isScrolling()) {
                lastFrameNs = Long.MIN_VALUE
                snapshotFlow { isScrolling() }.first { !it }
            }
            val nowNs = withFrameNanos { it }
            if (lastFrameNs != Long.MIN_VALUE) {
                val deltaMs = ((nowNs - lastFrameNs) / 1_000_000L).coerceIn(0L, 120L)
                accumulatedOrbitMs = (accumulatedOrbitMs + deltaMs) % ORBIT_PERIOD_MS
                orbitProgress.floatValue = accumulatedOrbitMs / ORBIT_PERIOD_MS.toFloat()
            }
            lastFrameNs = nowNs
            delay(MOTION_FRAME_GAP_MS)
        }
    }

    LaunchedEffect(motionEnabled, isScrolling) {
        glintProgress.floatValue = GLINT_IDLE
        if (!motionEnabled) return@LaunchedEffect
        while (true) {
            delay(GLINT_REST_MS)
            if (isScrolling()) snapshotFlow { isScrolling() }.first { !it }
            var startNs = Long.MIN_VALUE
            while (true) {
                if (isScrolling()) break
                val elapsedMs = withFrameNanos { now ->
                    if (startNs == Long.MIN_VALUE) startNs = now
                    (now - startNs) / 1_000_000L
                }
                if (elapsedMs >= GLINT_DURATION_MS) break
                glintProgress.floatValue = elapsedMs / GLINT_DURATION_MS.toFloat()
                delay(MOTION_FRAME_GAP_MS)
            }
            glintProgress.floatValue = GLINT_IDLE
        }
    }

    val prismaticRim = remember {
        Brush.sweepGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.85f),
                ElectricBlueGlow.copy(alpha = 0.62f),
                IceGlassHighlight.copy(alpha = 0.16f),
                VioletGlassGlow.copy(alpha = 0.56f),
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.85f),
            ),
        )
    }

    val glassOrbFill = remember {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF2E3544).copy(alpha = 0.74f),
                Color(0xFF10131A).copy(alpha = 0.86f),
                Color(0xFF06070B).copy(alpha = 0.92f),
            ),
        )
    }

    val topSpecularDome = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                IceGlassHighlight.copy(alpha = 0.08f),
                Color.Transparent,
            ),
        )
    }

    val innerSquircleFill = remember {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF282E3A).copy(alpha = 0.92f),
                Color(0xFF0F1218).copy(alpha = 0.96f),
                Color(0xFF1F2633).copy(alpha = 0.92f),
            ),
        )
    }

    val innerSquircleRim = remember {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.72f),
                ElectricBlueGlow.copy(alpha = 0.38f),
                VioletGlassGlow.copy(alpha = 0.35f),
                IceGlassHighlight.copy(alpha = 0.65f),
            ),
        )
    }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .drawBehind {
                // Soft ambient breathing halo behind the circular Liquid Glass orb.
                val breath = 0.5f + 0.5f * sin(orbitProgress.floatValue * 2f * PI.toFloat())
                val glint = glintProgress.floatValue
                val glintBoost = if (glint == GLINT_IDLE) 0f else sin(glint * PI.toFloat()) * 0.22f
                val alpha = (0.20f + 0.16f * breath + glintBoost).coerceIn(0f, 0.52f)
                val radius = this.size.minDimension * (0.76f + 0.06f * breath)
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to ElectricBlueGlow.copy(alpha = alpha),
                        0.55f to VioletGlassGlow.copy(alpha = alpha * 0.45f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (com.music.aurelis.ui.haptics.HapticsSettings.enabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick?.invoke()
                },
            )
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                val diameter = this.size.minDimension
                val radius = diameter / 2f

                // Outer circular Liquid Glass base.
                drawCircle(brush = glassOrbFill, radius = radius)

                // Inner glass squircle badge housing the note (mirrors the app icon).
                val tileSize = diameter * 0.68f
                val tileOffset = (diameter - tileSize) / 2f
                val tileCorner = tileSize * 0.29f
                drawRoundRect(
                    brush = innerSquircleFill,
                    topLeft = Offset(tileOffset, tileOffset),
                    size = Size(tileSize, tileSize),
                    cornerRadius = CornerRadius(tileCorner, tileCorner),
                )
                drawRoundRect(
                    brush = innerSquircleRim,
                    topLeft = Offset(tileOffset, tileOffset),
                    size = Size(tileSize, tileSize),
                    cornerRadius = CornerRadius(tileCorner, tileCorner),
                    style = Stroke(width = 1.dp.toPx()),
                )

                // White Aurelis musical note centered inside the glass tile.
                drawContent()

                // Upper curved specular reflection over the glass dome.
                drawCircle(
                    brush = topSpecularDome,
                    radius = radius * 0.88f,
                    center = Offset(center.x, center.y - diameter * 0.14f),
                )

                // Periodic specular glint sweeping diagonally across the glass orb.
                val glint = glintProgress.floatValue
                if (glint != GLINT_IDLE) {
                    val band = diameter * 0.34f
                    val x = -band + glint * (diameter + 2f * band)
                    drawRect(
                        brush = Brush.linearGradient(
                            0f to Color.Transparent,
                            0.5f to Color.White.copy(alpha = 0.42f),
                            1f to Color.Transparent,
                            start = Offset(x - band, 0f),
                            end = Offset(x + band, diameter * 0.72f),
                        ),
                        blendMode = BlendMode.SrcAtop,
                    )
                }

                // Rotating prismatic Liquid Glass rim.
                val borderWidth = 1.4.dp.toPx()
                rotate(degrees = orbitProgress.floatValue * 360f) {
                    drawCircle(
                        brush = prismaticRim,
                        radius = radius - borderWidth / 2f,
                        style = Stroke(width = borderWidth),
                    )
                }

                // Fine inner glass thickness hairline.
                drawCircle(
                    color = Color.White.copy(alpha = 0.16f),
                    radius = radius - 2.4.dp.toPx(),
                    style = Stroke(width = 0.75.dp.toPx()),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier
                .size(size * 0.50f)
                .padding(1.dp),
        )
    }
}
