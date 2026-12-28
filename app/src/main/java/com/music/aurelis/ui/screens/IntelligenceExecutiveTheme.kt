// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.music.aurelis.ui.theme.AurelisPalette
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.NumberFormat
import kotlin.math.PI
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Unified native Settings Executive palette for Aurelis Intelligence.
 * Matches Settings Dark (#1C1C1E/#2C2C2E), AMOLED (#000000/#0B0B0E), and Light (#F2F2F7/#FFFFFF)
 * with Aurelis Crimson accent (#FA2D48/#E01E3A) and high-contrast semantic tones for enterprise charts.
 */
internal data class AurelisExecutivePalette(
    val dark: Boolean,
    val amoled: Boolean,
    val cardTop: Color,
    val cardBottom: Color,
    val cardInner: Color,
    val cardBorder: Color,
    val cardBorderAccent: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val accent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val secondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val violet: Color,
    val violetContainer: Color,
    val ok: Color,
    val okContainer: Color,
    val onOkContainer: Color,
    val review: Color,
    val reviewContainer: Color,
    val onReviewContainer: Color,
    val fail: Color,
    val failContainer: Color,
    val onFailContainer: Color,
    val trackBg: Color,
    val gridLine: Color,
    val chartSeries: List<Color>,
)

@Composable
internal fun rememberExecutivePalette(): AurelisExecutivePalette {
    val scheme = MaterialTheme.colorScheme
    val surfaceLum = scheme.surface.luminance()
    val dark = surfaceLum < 0.5f
    val nativeSettings = LocalSettingsSheetStyle.current
    val amoled = if (nativeSettings) LocalSettingsAmoled.current else dark && surfaceLum < 0.015f
    return remember(dark, amoled, nativeSettings, scheme) {
        if (dark) {
            val cardTop = if (nativeSettings) scheme.surfaceContainer else if (amoled) Color(0xFF0B0B0E) else Color(0xFF2C2C2E)
            val cardBottom = if (nativeSettings) cardTop else if (amoled) Color(0xFF07070A) else Color(0xFF242426)
            val cardInner = if (nativeSettings) scheme.surfaceContainerHigh else if (amoled) Color(0xFF141419) else Color(0xFF1C1C1E)
            val cardBorder = if (nativeSettings) scheme.outlineVariant else if (amoled) Color(0xFF222226) else Color(0xFF38383A)
            val accent = AurelisPalette.Accent
            val secondary = AurelisPalette.AccentSoft
            val ok = AurelisPalette.SuccessDark
            val violet = Color(0xFFBF5AF2)
            val review = AurelisPalette.WarningDark
            val fail = AurelisPalette.ErrorDark
            AurelisExecutivePalette(
                dark = true,
                amoled = amoled,
                cardTop = cardTop,
                cardBottom = cardBottom,
                cardInner = cardInner,
                cardBorder = cardBorder,
                cardBorderAccent = accent.copy(alpha = 0.42f),
                heroStart = if (nativeSettings) cardTop else if (amoled) AurelisPalette.HeroStartAmoled else AurelisPalette.HeroStartDark,
                heroEnd = cardTop,
                accent = accent,
                accentContainer = accent.copy(alpha = 0.18f),
                onAccentContainer = AurelisPalette.OnAccentContainerDark,
                secondary = secondary,
                secondaryContainer = secondary.copy(alpha = 0.16f),
                onSecondaryContainer = AurelisPalette.OnSecondaryContainerDark,
                violet = violet,
                violetContainer = violet.copy(alpha = 0.18f),
                ok = ok,
                okContainer = ok.copy(alpha = 0.16f),
                onOkContainer = Color(0xFF9DF0B4),
                review = review,
                reviewContainer = review.copy(alpha = 0.16f),
                onReviewContainer = Color(0xFFFFD89E),
                fail = fail,
                failContainer = fail.copy(alpha = 0.16f),
                onFailContainer = Color(0xFFFFB2AC),
                trackBg = if (amoled) Color(0xFF1C1C22) else Color(0xFF3A3A3C),
                gridLine = if (amoled) Color(0xFF26262E) else Color(0xFF48484A),
                chartSeries = listOf(accent, secondary, ok, violet, review),
            )
        } else {
            val accent = AurelisPalette.AccentLight
            val secondary = AurelisPalette.AccentSoftLight
            val ok = AurelisPalette.SuccessLight
            val violet = Color(0xFF8944AB)
            val review = AurelisPalette.WarningLight
            val fail = AurelisPalette.ErrorLight
            AurelisExecutivePalette(
                dark = false,
                amoled = false,
                cardTop = Color(0xFFFFFFFF),
                cardBottom = Color(0xFFFFFFFF),
                cardInner = Color(0xFFF2F2F7),
                cardBorder = Color(0xFFD1D1D6),
                cardBorderAccent = accent.copy(alpha = 0.30f),
                heroStart = AurelisPalette.HeroStartLight,
                heroEnd = Color(0xFFFFFFFF),
                accent = accent,
                accentContainer = accent.copy(alpha = 0.12f),
                onAccentContainer = AurelisPalette.OnAccentContainerLight,
                secondary = secondary,
                secondaryContainer = secondary.copy(alpha = 0.12f),
                onSecondaryContainer = AurelisPalette.OnSecondaryContainerLight,
                violet = violet,
                violetContainer = violet.copy(alpha = 0.12f),
                ok = ok,
                okContainer = ok.copy(alpha = 0.12f),
                onOkContainer = Color(0xFF14532D),
                review = review,
                reviewContainer = review.copy(alpha = 0.12f),
                onReviewContainer = Color(0xFF9A3412),
                fail = fail,
                failContainer = fail.copy(alpha = 0.12f),
                onFailContainer = Color(0xFF991B1B),
                trackBg = Color(0xFFE5E5EA),
                gridLine = Color(0xFFC6C6C8),
                chartSeries = listOf(accent, secondary, ok, violet, review),
            )
        }
    }
}

/**
 * Staggered entrance wrapper for executive cards. Respects reduceMotion.
 */
@Composable
internal fun ExecutiveStagger(
    index: Int,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (reduceMotion) {
        Box(modifier) { content() }
        return
    }
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay((index.coerceAtMost(6) * 40L))
        anim.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
    }
    Box(
        modifier.graphicsLayer {
            alpha = anim.value
            translationY = (1f - anim.value) * 12.dp.toPx()
        },
    ) {
        content()
    }
}

/**
 * Compact Executive card container aligned to native Settings surface hierarchy.
 */
@Composable
internal fun ExecutiveCard(
    modifier: Modifier = Modifier,
    accentBorder: Boolean = false,
    heroGradient: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val exec = rememberExecutivePalette()
    val nativeSettings = LocalSettingsSheetStyle.current
    val shape = if (nativeSettings) SettingsCardShape else RoundedCornerShape(22.dp)
    val brush = if (heroGradient) {
        Brush.linearGradient(listOf(exec.heroStart, exec.heroEnd))
    } else {
        Brush.verticalGradient(listOf(exec.cardTop, exec.cardBottom))
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(shape)
            .then(
                if (nativeSettings) Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                else Modifier.background(brush)
                    .border(1.dp, if (accentBorder) exec.cardBorderAccent else exec.cardBorder, shape),
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
        content = content,
    )
}

/**
 * Executive status badge pill with optional live radar pulse when active.
 */
@Composable
internal fun ExecutiveStatusPill(
    label: String,
    dotColor: Color,
    containerColor: Color,
    contentColor: Color,
    pulse: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val ringScale: Float
    val ringAlpha: Float
    if (pulse && !reduceMotion) {
        val statusTransition = rememberInfiniteTransition(label = "exec status pulse")
        ringScale = statusTransition.animateFloat(
            initialValue = 1f,
            targetValue = 2.1f,
            animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "ring scale",
        ).value
        ringAlpha = statusTransition.animateFloat(
            initialValue = 0.55f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
            label = "ring alpha",
        ).value
    } else {
        ringScale = 1f
        ringAlpha = 0f
    }

    Row(
        modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(10.dp), contentAlignment = Alignment.Center) {
            if (pulse && !reduceMotion) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(dotColor.copy(alpha = ringAlpha), radius = (size.minDimension / 2f) * ringScale)
                }
            }
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Animated numeric metric value with smooth vertical crossfade.
 */
@Composable
internal fun ExecutiveAnimatedCounter(
    value: String,
    color: Color,
    reduceMotion: Boolean,
    fontSizeSp: Int = 26,
) {
    val style = MaterialTheme.typography.headlineMedium.copy(
        fontSize = fontSizeSp.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    if (reduceMotion) {
        Text(value, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else {
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 }) togetherWith
                    (fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 3 })
            },
            label = "exec counter",
        ) { current ->
            Text(current, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Animated circular executive health / reliability ring chart.
 */
@Composable
internal fun ExecutiveScoreRingChart(
    ratio: Float?,
    centerValue: String,
    centerLabel: String,
    ringColor: Color,
    secondaryColor: Color,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 104.dp,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val target = (ratio ?: 0f).coerceIn(0f, 1f)
    var animatedTarget by remember { mutableStateOf(if (reduceMotion) target else 0f) }
    LaunchedEffect(target, reduceMotion) { animatedTarget = target }
    val sweepFraction by animateFloatAsState(
        targetValue = animatedTarget,
        animationSpec = if (reduceMotion) snap() else tween(650, easing = FastOutSlowInEasing),
        label = "exec ring sweep",
    )

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val strokePx = 10.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = exec.trackBg,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (sweepFraction > 0.005f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to ringColor,
                        0.55f to secondaryColor,
                        1.0f to ringColor,
                    ),
                    startAngle = -90f,
                    sweepAngle = 360f * sweepFraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Text(
                text = centerValue,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.onSurface,
                maxLines = 1,
            )
            Text(
                text = centerLabel,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Animated 4-node "How It Works" pipeline with live audio output equalizer bars on node 1,
 * light pulses traveling smoothly along the connecting rail, and refreshed status icons.
 */
@Composable
internal fun ExecutiveHowItWorksFlow(
    labels: List<String>,
    enabled: Boolean,
    learning: Boolean,
    processing: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val animateFlow = enabled && !reduceMotion

    val flowPhase: Float
    val eqPhase: Float
    if (animateFlow) {
        val flowTransition = rememberInfiniteTransition(label = "how it works flow")
        flowPhase = flowTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "rail pulse phase",
        ).value
        eqPhase = flowTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "audio eq phase",
        ).value
    } else {
        flowPhase = 0f
        eqPhase = 0f
    }

    val nodeColors = listOf(exec.accent, exec.violet, exec.secondary, exec.ok)
    val nodeIcons = listOf(null, Icons.Rounded.AutoAwesome, Icons.Rounded.Tune, Icons.Rounded.PlaylistPlay)

    Box(modifier.fillMaxWidth()) {
        // Horizontal connecting track with traveling light pulses behind the 4 nodes.
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 36.dp),
        ) {
            val cy = size.height / 2f
            val trackColor = if (enabled) exec.gridLine.copy(alpha = 0.85f) else exec.trackBg
            drawLine(
                color = trackColor,
                start = Offset(0f, cy),
                end = Offset(size.width, cy),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            if (animateFlow) {
                val pulseWidth = (size.width * 0.24f).coerceAtLeast(24.dp.toPx())
                listOf(flowPhase, (flowPhase + 0.5f) % 1f).forEach { phase ->
                    val centerX = size.width * phase
                    val startX = (centerX - pulseWidth / 2f).coerceAtLeast(0f)
                    val endX = (centerX + pulseWidth / 2f).coerceAtMost(size.width)
                    if (endX > startX) {
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    exec.accent.copy(alpha = 0.9f),
                                    exec.secondary,
                                    Color.Transparent,
                                ),
                                startX = startX,
                                endX = endX,
                            ),
                            start = Offset(startX, cy),
                            end = Offset(endX, cy),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    drawCircle(
                        color = exec.secondary.copy(alpha = 0.45f),
                        radius = 5.dp.toPx(),
                        center = Offset(centerX, cy),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.2.dp.toPx(),
                        center = Offset(centerX, cy),
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            labels.take(4).forEachIndexed { index, label ->
                val activeStep = enabled && ((index == 1 && learning) || (index == 2 && processing))
                val stepTint = nodeColors[index % nodeColors.size]
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                when {
                                    activeStep -> Brush.linearGradient(listOf(exec.accent, exec.secondary))
                                    enabled -> Brush.linearGradient(
                                        listOf(exec.cardTop, exec.cardInner),
                                    )
                                    else -> Brush.linearGradient(listOf(exec.cardInner, exec.cardInner))
                                },
                            )
                            .border(
                                width = if (activeStep) 1.5.dp else 1.dp,
                                color = if (enabled) stepTint.copy(alpha = if (activeStep) 0.85f else 0.42f) else exec.cardBorder,
                                shape = RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (index == 0) {
                            // Live animated audio output equalizer bars for the Listen node.
                            Canvas(Modifier.size(20.dp)) {
                                val barCount = 4
                                val gap = 2.2.dp.toPx()
                                val barW = (size.width - gap * (barCount - 1)) / barCount
                                val barTint = if (activeStep) Color.White else if (enabled) stepTint else colors.onSurfaceVariant
                                val staticHeights = listOf(0.45f, 0.88f, 0.62f, 0.78f)
                                repeat(barCount) { b ->
                                    val hRatio = if (animateFlow) {
                                        val wave = 0.5f + 0.5f * sin(eqPhase + b * 1.15f)
                                        0.28f + 0.68f * wave
                                    } else {
                                        staticHeights[b]
                                    }
                                    val barH = size.height * hRatio
                                    val x = b * (barW + gap)
                                    drawRoundRect(
                                        color = barTint,
                                        topLeft = Offset(x, size.height - barH),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                                    )
                                }
                            }
                        } else {
                            val icon = nodeIcons[index]
                            if (icon != null) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                    tint = when {
                                        activeStep -> Color.White
                                        enabled -> stepTint
                                        else -> colors.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (activeStep) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (activeStep) colors.onSurface else colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Animated 7-day executive column + smooth trend spline + gradient fill chart
 * with dashed average benchmark line, vertical glow guide, pulsing active beacon,
 * staggered reveal animation, and direct tap-to-select support.
 */
@Composable
internal fun ExecutiveWeeklyInsightChart(
    counts: List<Int>,
    selectedIndex: Int,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    secondaryColor: Color? = null,
    replayKey: Int = 0,
    onSelectIndex: ((Int) -> Unit)? = null,
) {
    val exec = rememberExecutivePalette()
    val primary = accentColor ?: exec.accent
    val secondary = secondaryColor ?: exec.secondary
    val reveal = remember { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(counts, reduceMotion, replayKey, primary) {
        if (reduceMotion) {
            reveal.snapTo(1f)
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, animationSpec = tween(720, easing = FastOutSlowInEasing))
        }
    }
    val pulse = if (!reduceMotion) {
        rememberInfiniteTransition(label = "exec weekly beacon").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "beacon phase",
        ).value
    } else 0.35f

    val tapModifier = if (onSelectIndex != null && counts.isNotEmpty()) {
        Modifier.pointerInput(counts.size, onSelectIndex) {
            detectTapGestures { offset ->
                val pad = 16.dp.toPx()
                val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
                val ratio = ((offset.x - pad) / usableW).coerceIn(0f, 1f)
                val nearest = round(ratio * (counts.size - 1)).toInt().coerceIn(0, counts.lastIndex)
                onSelectIndex(if (counts.size > 1) nearest else 0)
            }
        }
    } else Modifier

    Canvas(modifier.then(tapModifier)) {
        val count = counts.size.coerceAtLeast(1)
        val topPad = 18.dp.toPx()
        val bottomPad = 10.dp.toPx()
        val leftPad = 16.dp.toPx()
        val rightPad = 16.dp.toPx()
        val chartW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        val baseline = topPad + chartH
        val maxVal = (counts.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
        val avgVal = if (counts.isNotEmpty()) counts.average().toFloat() else 0f
        val progress = reveal.value

        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
        drawLine(exec.gridLine.copy(alpha = 0.45f), Offset(leftPad, topPad), Offset(size.width - rightPad, topPad), 1.dp.toPx(), pathEffect = dash)
        drawLine(exec.gridLine.copy(alpha = 0.45f), Offset(leftPad, topPad + chartH * 0.5f), Offset(size.width - rightPad, topPad + chartH * 0.5f), 1.dp.toPx(), pathEffect = dash)
        drawLine(exec.gridLine.copy(alpha = 0.85f), Offset(leftPad, baseline), Offset(size.width - rightPad, baseline), 1.dp.toPx())

        if (avgVal > 0f) {
            val avgNorm = (avgVal / maxVal).coerceIn(0f, 1f)
            val avgY = baseline - chartH * (0.14f + 0.86f * avgNorm)
            drawLine(
                color = secondary.copy(alpha = 0.48f * progress),
                start = Offset(leftPad, avgY),
                end = Offset(size.width - rightPad, avgY),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = dash,
            )
        }

        val stepX = if (count > 1) chartW / (count - 1) else 0f
        val barWidth = 17.dp.toPx()
        val points = counts.mapIndexed { idx, value ->
            val staggerStart = if (count > 1) (idx.toFloat() / (count - 1)) * 0.24f else 0f
            val localProgress = ((progress - staggerStart) / (1f - staggerStart)).coerceIn(0f, 1f)
            val x = leftPad + idx * stepX
            val normalized = (value / maxVal) * localProgress
            val y = baseline - chartH * (if (value > 0) (0.14f + 0.86f * normalized) else 0.04f)
            Offset(x, y)
        }

        points.forEachIndexed { idx, pt ->
            val barH = (baseline - pt.y).coerceAtLeast(5.dp.toPx())
            val isSelected = idx == selectedIndex
            val barBrush = if (isSelected) {
                Brush.verticalGradient(
                    colors = listOf(secondary, primary.copy(alpha = 0.42f)),
                    startY = pt.y,
                    endY = baseline,
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(primary.copy(alpha = 0.30f), primary.copy(alpha = 0.06f)),
                    startY = pt.y,
                    endY = baseline,
                )
            }
            drawRoundRect(
                brush = barBrush,
                topLeft = Offset(pt.x - barWidth / 2f, pt.y),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
            )
        }

        if (points.size >= 2) {
            val curvePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    val prev = points[i - 1]
                    val curr = points[i]
                    val midX = (prev.x + curr.x) / 2f
                    cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                }
            }
            val areaPath = Path().apply {
                addPath(curvePath)
                lineTo(points.last().x, baseline)
                lineTo(points.first().x, baseline)
                close()
            }
            drawPath(
                areaPath,
                Brush.verticalGradient(
                    colors = listOf(secondary.copy(alpha = 0.28f * progress), Color.Transparent),
                    startY = topPad,
                    endY = baseline,
                ),
            )
            drawPath(
                curvePath,
                brush = Brush.horizontalGradient(listOf(primary, secondary)),
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        points.forEachIndexed { idx, pt ->
            if (idx == selectedIndex) {
                drawLine(
                    brush = Brush.verticalGradient(
                        colors = listOf(secondary.copy(alpha = 0.7f), Color.Transparent),
                        startY = pt.y + 6.dp.toPx(),
                        endY = baseline,
                    ),
                    start = Offset(pt.x, pt.y + 6.dp.toPx()),
                    end = Offset(pt.x, baseline),
                    strokeWidth = 1.6.dp.toPx(),
                )
                val beaconRadius = (8.5f + pulse * 6.5f).dp.toPx()
                drawCircle(secondary.copy(alpha = 0.30f - pulse * 0.22f), radius = beaconRadius, center = pt)
                drawCircle(exec.cardInner, radius = 6.2.dp.toPx(), center = pt)
                drawCircle(Color.White, radius = 4.6.dp.toPx(), center = pt)
                drawCircle(secondary, radius = 3.2.dp.toPx(), center = pt)
            } else {
                drawCircle(exec.cardInner, radius = 4.2.dp.toPx(), center = pt)
                drawCircle(primary, radius = 2.8.dp.toPx(), center = pt)
            }
        }
    }
}

/**
 * Animated multi-segment donut chart for Top Genres with clean legend.
 */
@Composable
internal fun ExecutiveGenreDonutChart(
    items: List<Pair<String, Float>>,
    centerTitle: String,
    centerSubtitle: String,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    var target by remember { mutableStateOf(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(items, reduceMotion) { target = 1f }
    val reveal by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduceMotion) snap() else tween(700, easing = FastOutSlowInEasing),
        label = "genre donut reveal",
    )
    val percentFmt = remember { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 } }

    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(Modifier.size(116.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val strokePx = 13.dp.toPx()
                val inset = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                val topLeft = Offset(inset, inset)
                drawArc(
                    color = exec.trackBg,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )
                val total = items.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(0.001f)
                var startAngle = -90f
                val gapDegrees = if (items.size > 1) 3.5f else 0f
                items.forEachIndexed { idx, (_, weight) ->
                    val rawSweep = (weight / total) * 360f * reveal
                    val sweep = (rawSweep - gapDegrees).coerceAtLeast(0f)
                    if (sweep > 0.5f) {
                        drawArc(
                            color = exec.chartSeries[idx % exec.chartSeries.size],
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                    startAngle += rawSweep
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Text(
                    text = centerTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = centerSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEachIndexed { idx, (label, ratio) ->
                val swatch = exec.chartSeries[idx % exec.chartSeries.size]
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(swatch))
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = percentFmt.format(ratio.toDouble().coerceIn(0.0, 1.0)),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = swatch,
                    )
                }
            }
        }
    }
}

/**
 * Enterprise Acoustic Signature horizontal bar profile (BPM tempo, acoustic coverage, positive affinity).
 */
@Composable
internal fun ExecutiveAcousticSignatureChart(
    metrics: List<Triple<String, String, Float>>,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    var target by remember { mutableStateOf(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(metrics, reduceMotion) { target = 1f }
    val reveal by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduceMotion) snap() else tween(620, easing = FastOutSlowInEasing),
        label = "acoustic signature reveal",
    )

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        metrics.forEachIndexed { idx, (label, displayValue, ratio) ->
            val swatch = exec.chartSeries[idx % exec.chartSeries.size]
            val fill = (ratio.coerceIn(0f, 1f) * reveal).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = displayValue,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = swatch,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(exec.trackBg),
                ) {
                    if (fill > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxWidth(fill)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(listOf(swatch.copy(alpha = 0.72f), swatch)),
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact enterprise sparkline showing recent learning cadence over the last 7 days.
 */
@Composable
internal fun ExecutiveLearningPaceSparkline(
    dailyCounts: List<Int>,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    val maxVal = (dailyCounts.maxOrNull() ?: 1).coerceAtLeast(1).toDouble()
    ExecutiveSmoothAreaChart(
        values = dailyCounts.map { it.toDouble() },
        scaleMax = maxVal,
        lineColor = if (reduceMotion) exec.accent else exec.secondary,
        modifier = modifier,
    )
}

/**
 * Ranked horizontal affinity bars for top artists or genres in Tastes.
 */
@Composable
internal fun ExecutiveAffinityBars(
    items: List<Pair<String, Float>>,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val percentFmt = remember { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 } }
    var target by remember { mutableStateOf(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(items, reduceMotion) { target = 1f }
    val reveal by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduceMotion) snap() else tween(580, easing = FastOutSlowInEasing),
        label = "affinity bars reveal",
    )

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        items.forEachIndexed { idx, (label, ratio) ->
            val swatch = exec.chartSeries[idx % exec.chartSeries.size]
            val fill = (ratio.coerceIn(0f, 1f) * reveal).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = percentFmt.format(ratio.toDouble().coerceIn(0.0, 1.0)),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = swatch,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(exec.trackBg),
                ) {
                    if (fill > 0.01f) {
                        Box(
                            Modifier
                                .fillMaxWidth(fill)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(swatch),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Animated horizontal stacked bar explaining Liked / Played / Skipped signals in plain language.
 */
@Composable
internal fun ExecutiveTasteBalanceBar(
    likedCount: Int,
    playedCount: Int,
    skippedCount: Int,
    likedLabel: String,
    playedLabel: String,
    skippedLabel: String,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    val colors = MaterialTheme.colorScheme
    val total = (likedCount + playedCount + skippedCount).coerceAtLeast(1)
    var target by remember { mutableStateOf(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(likedCount, playedCount, skippedCount, reduceMotion) { target = 1f }
    val reveal by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduceMotion) snap() else tween(550, easing = FastOutSlowInEasing),
        label = "taste balance reveal",
    )

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(CircleShape)
                .background(exec.trackBg),
        ) {
            if (likedCount + playedCount + skippedCount > 0) {
                Row(
                    Modifier
                        .fillMaxWidth(reveal.coerceIn(0.02f, 1f))
                        .fillMaxHeight(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (likedCount > 0) {
                        Box(Modifier.fillMaxHeight().weight(likedCount.toFloat() / total).background(exec.ok))
                    }
                    if (playedCount > 0) {
                        Box(Modifier.fillMaxHeight().weight(playedCount.toFloat() / total).background(exec.accent))
                    }
                    if (skippedCount > 0) {
                        Box(Modifier.fillMaxHeight().weight(skippedCount.toFloat() / total).background(exec.review))
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExecutiveLegendItem(likedLabel, likedCount, exec.ok, colors.onSurface, colors.onSurfaceVariant)
            ExecutiveLegendItem(playedLabel, playedCount, exec.accent, colors.onSurface, colors.onSurfaceVariant)
            ExecutiveLegendItem(skippedLabel, skippedCount, exec.review, colors.onSurface, colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ExecutiveLegendItem(
    label: String,
    count: Int,
    dotColor: Color,
    valueColor: Color,
    labelColor: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        Text(
            text = "$label · ${(count.toFloat()).roundToInt()}",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = if (count > 0) valueColor else labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Smooth cubic-bezier gradient area sparkline for live telemetry & resource trends.
 */
@Composable
internal fun ExecutiveSmoothAreaChart(
    values: List<Double?>,
    scaleMax: Double,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    val exec = rememberExecutivePalette()
    Canvas(modifier) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
        repeat(3) { i ->
            val y = size.height * (i + 1) / 4f
            drawLine(exec.gridLine.copy(alpha = 0.45f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
        }
        drawLine(exec.gridLine.copy(alpha = 0.8f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())

        val safeMax = scaleMax.coerceAtLeast(0.001)
        val pts = mutableListOf<Offset>()
        val denom = (values.size - 1).coerceAtLeast(1)
        values.forEachIndexed { idx, v ->
            if (v != null) {
                val x = size.width * idx / denom
                val y = size.height * (0.94f - 0.88f * (v / safeMax).toFloat().coerceIn(0f, 1f))
                pts.add(Offset(x, y))
            }
        }
        if (pts.size >= 2) {
            val curve = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val curr = pts[i]
                    val midX = (prev.x + curr.x) / 2f
                    cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                }
            }
            val fill = Path().apply {
                addPath(curve)
                lineTo(pts.last().x, size.height)
                lineTo(pts.first().x, size.height)
                close()
            }
            drawPath(
                fill,
                Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)),
            )
            drawPath(
                curve,
                color = lineColor,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        pts.lastOrNull()?.let { latest ->
            drawCircle(lineColor.copy(alpha = 0.24f), radius = 7.dp.toPx(), center = latest)
            drawCircle(lineColor, radius = 3.5.dp.toPx(), center = latest)
        }
    }
}
