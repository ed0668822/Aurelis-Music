// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.equalizer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import kotlin.math.abs
import kotlin.math.round

internal val MORNYE_CARD_INSET = 16.dp
internal val MORNYE_ROW_INSET = 16.dp
internal val MORNYE_CARD_RADIUS = 12.dp

internal fun snapStep(value: Double, step: Double): Double =
    if (step <= 0.0) value else round(value / step) * step

@Composable
fun MornyeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMornyeEqPalette.current
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
        ),
        color = palette.onSurfaceVariant,
        modifier = modifier.padding(
            start = MORNYE_CARD_INSET + 14.dp,
            end = MORNYE_CARD_INSET + 14.dp,
            top = 22.dp,
            bottom = 7.dp,
        ),
    )
}

@Composable
fun MornyeFootnote(
    text: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMornyeEqPalette.current
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
        ),
        color = palette.onSurfaceVariant,
        modifier = modifier.padding(
            start = MORNYE_CARD_INSET + 14.dp,
            end = MORNYE_CARD_INSET + 14.dp,
            top = 6.dp,
            bottom = 4.dp,
        ),
    )
}

@Composable
fun MornyeGroupedCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MORNYE_CARD_INSET),
        shape = RoundedCornerShape(MORNYE_CARD_RADIUS),
        color = palette.cardSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
fun MornyeDivider(
    indent: Dp = MORNYE_ROW_INSET,
) {
    val palette = LocalMornyeEqPalette.current
    HorizontalDivider(
        modifier = Modifier.padding(start = indent, end = MORNYE_ROW_INSET),
        thickness = 0.5.dp,
        color = palette.divider,
    )
}

@Composable
fun MornyeSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = LocalMornyeEqPalette.current
    val haptics = rememberHaptics()
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.switchOn else palette.switchOff,
        animationSpec = tween(180),
        label = "mornyeSwitchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "mornyeSwitchThumb",
    )
    Box(
        modifier = modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(trackColor.copy(alpha = if (enabled) 1f else 0.45f))
            .clickable(enabled = enabled, role = Role.Switch) {
                haptics.play(if (!checked) Haptic.ToggleOn else Haptic.ToggleOff)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(27.dp)
                .shadow(elevation = 2.dp, shape = CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

@Composable
fun MornyeSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    showDivider: Boolean = false,
) {
    val palette = LocalMornyeEqPalette.current
    val haptics = rememberHaptics()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .clickable(enabled = enabled) {
                    haptics.play(if (!checked) Haptic.ToggleOn else Haptic.ToggleOff)
                    onCheckedChange(!checked)
                }
                .padding(horizontal = MORNYE_ROW_INSET, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = palette.primaryBlue,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                    color = palette.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                        color = palette.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            MornyeSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
        if (showDivider) MornyeDivider()
    }
}

@Composable
fun MornyeActionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    enabled: Boolean = true,
    showDivider: Boolean = false,
) {
    val palette = LocalMornyeEqPalette.current
    val color = when {
        !enabled -> palette.onSurfaceVariant.copy(alpha = 0.45f)
        destructive -> palette.destructive
        else -> palette.primaryBlue
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = MORNYE_ROW_INSET, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) MornyeDivider()
    }
}

@Composable
fun MornyeValueRow(
    title: String,
    value: String,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showChevron: Boolean = onClick != null,
    showDivider: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = LocalMornyeEqPalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = MORNYE_ROW_INSET, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                    color = palette.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = palette.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (value.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = palette.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                trailing()
            } else if (showChevron) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = palette.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (showDivider) MornyeDivider()
    }
}

/**
 * iOS / Mornye segmented control pill with animated sliding thumb.
 */
@Composable
fun MornyeSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMornyeEqPalette.current
    val haptics = rememberHaptics()
    if (labels.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, labels.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(palette.segmentedTrack)
            .padding(2.dp),
    ) {
        val segmentWidth = maxWidth / labels.size
        val pillOffset by animateDpAsState(
            targetValue = segmentWidth * clampedIndex,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium),
            label = "mornyeSegmentOffset",
        )
        Box(
            modifier = Modifier
                .offset(x = pillOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .shadow(elevation = if (palette.isDark) 0.dp else 1.5.dp, shape = RoundedCornerShape(7.dp))
                .background(palette.segmentedSelected, RoundedCornerShape(7.dp)),
        )
        Row(modifier = Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, label ->
                val selected = index == clampedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(7.dp))
                        .clickable {
                            if (!selected) {
                                haptics.play(Haptic.Select)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (selected) palette.onSurface else palette.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Mornye iOS-style level slider: 4 dp rounded track, blue active fill growing from [origin]
 * (or [min] when null), white shadowed circular knob, and haptic tick when crossing [origin].
 *
 * Vertical mode claims only vertical drags (`detectVerticalDragGestures`) so a dense horizontal
 * row of 15 or 31 faders still scrolls sideways effortlessly.
 */
@Composable
fun MornyeLevelSlider(
    value: Double,
    min: Double,
    max: Double,
    onValueChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    origin: Double? = null,
    vertical: Boolean = false,
    step: Double = 0.5,
    knobRadius: Dp = 12.dp,
    enabled: Boolean = true,
    semanticLabel: String = "",
    semanticValue: String = "",
) {
    val palette = LocalMornyeEqPalette.current
    val haptics = rememberHaptics()
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)

    val effectiveOrigin = (origin ?: min).coerceIn(min, max)
    val range = (max - min).coerceAtLeast(1e-6)
    val fraction = ((value - min) / range).coerceIn(0.0, 1.0).toFloat()
    val originFraction = ((effectiveOrigin - min) / range).coerceIn(0.0, 1.0).toFloat()

    val activeColor = if (enabled) palette.primaryBlue else palette.onSurfaceVariant.copy(alpha = 0.45f)
    val trackColor = palette.sliderTrack
    val knobColor = palette.knobSurface

    fun emit(newValue: Double) {
        val snapped = snapStep(newValue, step).coerceIn(min, max)
        val prev = latestValue
        if (origin != null && abs(snapped - prev) > 1e-6) {
            val prevSide = (prev - effectiveOrigin)
            val nextSide = (snapped - effectiveOrigin)
            if ((prevSide < 0 && nextSide >= 0) || (prevSide > 0 && nextSide <= 0)) {
                haptics.play(Haptic.Tick)
            }
        }
        if (abs(snapped - prev) > 1e-6) {
            latestOnChange(snapped)
        }
    }

    val gestureModifier = if (!enabled) {
        Modifier
    } else if (vertical) {
        Modifier
            .pointerInput(min, max, step, knobRadius) {
                detectTapGestures { offset ->
                    val r = knobRadius.toPx()
                    val extent = (size.height - r * 2f).coerceAtLeast(1f)
                    val frac = 1f - ((offset.y - r) / extent).coerceIn(0f, 1f)
                    emit(min + frac * range)
                }
            }
            .pointerInput(min, max, step, knobRadius) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val r = knobRadius.toPx()
                    val extent = (size.height - r * 2f).coerceAtLeast(1f)
                    val frac = 1f - ((change.position.y - r) / extent).coerceIn(0f, 1f)
                    emit(min + frac * range)
                }
            }
    } else {
        Modifier
            .pointerInput(min, max, step, knobRadius) {
                detectTapGestures { offset ->
                    val r = knobRadius.toPx()
                    val extent = (size.width - r * 2f).coerceAtLeast(1f)
                    val frac = ((offset.x - r) / extent).coerceIn(0f, 1f)
                    emit(min + frac * range)
                }
            }
            .pointerInput(min, max, step, knobRadius) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val r = knobRadius.toPx()
                    val extent = (size.width - r * 2f).coerceAtLeast(1f)
                    val frac = ((change.position.x - r) / extent).coerceIn(0f, 1f)
                    emit(min + frac * range)
                }
            }
    }

    Canvas(
        modifier = modifier
            .then(if (vertical) Modifier else Modifier.fillMaxWidth().height(40.dp))
            .semantics {
                if (semanticLabel.isNotEmpty()) contentDescription = semanticLabel
                if (semanticValue.isNotEmpty()) stateDescription = semanticValue
            }
            .then(gestureModifier),
    ) {
        val r = knobRadius.toPx()
        val trackThickness = 4.dp.toPx()
        if (vertical) {
            val usable = (size.height - r * 2f).coerceAtLeast(1f)
            val cx = size.width / 2f
            val knobY = r + usable * (1f - fraction)
            val originY = r + usable * (1f - originFraction)

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(cx - trackThickness / 2f, r),
                size = Size(trackThickness, usable),
                cornerRadius = CornerRadius(trackThickness / 2f),
            )
            val fillTop = minOf(originY, knobY)
            val fillHeight = abs(originY - knobY)
            if (fillHeight > 0.5f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(cx - trackThickness / 2f, fillTop),
                    size = Size(trackThickness, fillHeight),
                    cornerRadius = CornerRadius(trackThickness / 2f),
                )
            }
            drawCircle(
                color = Color.Black.copy(alpha = 0.18f),
                radius = r + 1.5f,
                center = Offset(cx, knobY + 1.5f),
            )
            drawCircle(color = knobColor, radius = r, center = Offset(cx, knobY))
        } else {
            val usable = (size.width - r * 2f).coerceAtLeast(1f)
            val cy = size.height / 2f
            val knobX = r + usable * fraction
            val originX = r + usable * originFraction

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(r, cy - trackThickness / 2f),
                size = Size(usable, trackThickness),
                cornerRadius = CornerRadius(trackThickness / 2f),
            )
            val fillLeft = minOf(originX, knobX)
            val fillWidth = abs(originX - knobX)
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(fillLeft, cy - trackThickness / 2f),
                    size = Size(fillWidth, trackThickness),
                    cornerRadius = CornerRadius(trackThickness / 2f),
                )
            }
            drawCircle(
                color = Color.Black.copy(alpha = 0.18f),
                radius = r + 1.5f,
                center = Offset(knobX, cy + 1.5f),
            )
            drawCircle(color = knobColor, radius = r, center = Offset(knobX, cy))
        }
    }
}

@Composable
fun MornyeSliderRow(
    title: String,
    valueText: String,
    value: Double,
    min: Double,
    max: Double,
    onValueChange: (Double) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    origin: Double? = null,
    step: Double = 0.5,
    showDivider: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val palette = LocalMornyeEqPalette.current
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MORNYE_ROW_INSET, end = MORNYE_ROW_INSET, top = 10.dp, bottom = 4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                        color = palette.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = palette.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = valueText,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.primaryBlue,
                        maxLines = 1,
                    )
                    if (trailingAction != null) {
                        Spacer(Modifier.width(4.dp))
                        trailingAction()
                    }
                }
            }
            MornyeLevelSlider(
                value = value,
                min = min,
                max = max,
                origin = origin,
                step = step,
                semanticLabel = title,
                semanticValue = valueText,
                onValueChange = onValueChange,
            )
        }
        if (showDivider) MornyeDivider()
    }
}
