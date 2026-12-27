// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.HEADER_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.rememberArtworkPalette

/**
 * Centralized neutral geometry, sizing, and color tokens for shared editorial controls
 * (chips, segmented controls, and search fields).
 */
object EditorialTokens {
    // Chips
    val ChipShape = RoundedCornerShape(8.dp)
    val ChipMinHeight = 36.dp
    val ChipHorizontalPadding = 14.dp
    val ChipVerticalPadding = 8.dp
    val ChipSpacing = 8.dp
    const val ChipUnselectedFillAlpha = 0.10f

    @Composable
    fun chipContainerColor(selected: Boolean): Color =
        if (selected) {
            if (LocalCrimsonList.current != null) CrimsonAction else MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = ChipUnselectedFillAlpha)
        }

    @Composable
    fun chipContentColor(selected: Boolean): Color =
        if (selected) {
            if (LocalCrimsonList.current != null) Color.White else MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.onSurface
        }

    // Segmented control
    val SegmentedTrackShape = RoundedCornerShape(10.dp)
    val SegmentedThumbShape = RoundedCornerShape(8.dp)
    val SegmentedTrackPadding = 3.dp
    val SegmentedItemGap = 2.dp
    val SegmentedMinHeight = 36.dp
    const val SegmentedTrackAlpha = 0.08f

    @Composable
    fun segmentedTrackColor(): Color =
        MaterialTheme.colorScheme.onSurface.copy(alpha = SegmentedTrackAlpha)

    @Composable
    fun segmentedSelectedContainerColor(): Color =
        if (LocalCrimsonList.current != null) CrimsonAction else if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        }

    @Composable
    fun segmentedContentColor(selected: Boolean): Color =
        if (selected) {
            if (LocalCrimsonList.current != null) Color.White else MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    // Search field
    val SearchFieldShape = RoundedCornerShape(12.dp)
    val SearchFieldMinHeight = 48.dp
    val SearchClearTouchTarget = 48.dp
    val SearchClearBadgeSize = 26.dp

    @Composable
    fun searchUnfocusedContainerColor(): Color =
        MaterialTheme.colorScheme.surfaceContainerHigh

    @Composable
    fun searchFocusedContainerColor(): Color =
        MaterialTheme.colorScheme.surfaceContainerHighest

    @Composable
    fun searchContentColor(): Color =
        MaterialTheme.colorScheme.onSurface

    @Composable
    fun searchPlaceholderColor(): Color =
        MaterialTheme.colorScheme.onSurfaceVariant

    @Composable
    fun searchClearBadgeColor(): Color =
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
}

/**
 * Computes responsive grid column count for phones, landscape handsets, foldables, and tablets
 * so editorial cards keep generous artwork proportions across orientations and font scales.
 */
fun editorialAdaptiveColumns(
    maxWidth: Dp,
    compactColumns: Int = 2,
    maxColumns: Int = 4,
): Int {
    val safeCompact = compactColumns.coerceAtLeast(1)
    val safeMax = maxColumns.coerceAtLeast(safeCompact)
    return when {
        maxWidth >= 840.dp -> safeMax
        maxWidth >= 560.dp -> minOf(maxOf(safeCompact + 1, 3), safeMax)
        else -> safeCompact
    }
}

/**
 * Returns true when a shelf is predominantly composed of artist channel items (`UC…`),
 * allowing Home and Explore to render an Apple Music–style circular artist row.
 */
fun isEditorialArtistShelf(items: List<ShelfItem>): Boolean {
    if (items.size < 2) return false
    val artistCount = items.count { it.browseId?.startsWith("UC") == true }
    return artistCount * 5 >= items.size * 3
}

/**
 * Clean circular tonal icon button used in page headers without Liquid Glass chrome,
 * keeping Liquid Glass exclusively on the protected bottom navigation bar.
 */
@Composable
fun EditorialTonalIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    size: Dp = 38.dp,
    iconSize: Dp = 18.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .pressScale()
            .clip(CircleShape)
            .background(containerColor)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Neutral rounded-rectangle filter chip using [EditorialTokens].
 * Uses faint ink when unselected and solid ink with surface text when selected.
 */
@Composable
fun EditorialFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val haptics = rememberHaptics()
    val discovery = LocalCrimsonList.current != null
    val chipAnimSpec = if (!selected || reducedMotion) snap<Color>() else tween<Color>(120)
    val containerColor by animateColorAsState(
        targetValue = EditorialTokens.chipContainerColor(selected),
        animationSpec = chipAnimSpec,
        label = "editorialChipBg",
    )
    val contentColor by animateColorAsState(
        targetValue = EditorialTokens.chipContentColor(selected),
        animationSpec = chipAnimSpec,
        label = "editorialChipFg",
    )
    Box(
        modifier = modifier
            .pressScale()
            .clip(if (LocalCrimsonList.current != null) RoundedCornerShape(50) else EditorialTokens.ChipShape)
            .background(containerColor)
            .then(if (discovery) Modifier.semantics { this.selected = selected } else Modifier)
            .clickable {
                haptics.play(Haptic.Select)
                onClick()
            }
            .heightIn(min = EditorialTokens.ChipMinHeight)
            .padding(
                horizontal = EditorialTokens.ChipHorizontalPadding,
                vertical = EditorialTokens.ChipVerticalPadding,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (discovery && selected) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Reusable horizontal row of [EditorialFilterChip] items where tapping the active chip
 * clears the selection by passing `null` to [onSelect].
 */
@Composable
fun <T> EditorialChipRow(
    items: List<T>,
    selected: T?,
    onSelect: (T?) -> Unit,
    labelOf: (T) -> String,
    modifier: Modifier = Modifier,
    keyOf: ((T) -> Any)? = null,
    itemTestTag: ((T) -> String)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = CompactSpacing.PageMargin),
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(EditorialTokens.ChipSpacing),
    ) {
        items(
            items = items,
            key = keyOf,
        ) { item ->
            val isSelected = item == selected
            EditorialFilterChip(
                label = labelOf(item),
                selected = isSelected,
                onClick = { onSelect(if (isSelected) null else item) },
                modifier = itemTestTag?.let { Modifier.testTag(it(item)) } ?: Modifier,
            )
        }
    }
}

/**
 * Neutral rounded-rectangle segmented control built from [EditorialTokens].
 */
@Composable
fun <T> EditorialSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    itemTestTag: ((T) -> String)? = null,
) {
    val reducedMotion = rememberReducedMotion()
    val haptics = rememberHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(EditorialTokens.SegmentedTrackShape)
            .background(EditorialTokens.segmentedTrackColor())
            .padding(EditorialTokens.SegmentedTrackPadding),
        horizontalArrangement = Arrangement.spacedBy(EditorialTokens.SegmentedItemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            val segBg by animateColorAsState(
                targetValue = if (active) {
                    EditorialTokens.segmentedSelectedContainerColor()
                } else {
                    Color.Transparent
                },
                animationSpec = compactTweenOrSnap(180, reducedMotion),
                label = "editorialSegBg",
            )
            val segFg by animateColorAsState(
                targetValue = EditorialTokens.segmentedContentColor(active),
                animationSpec = compactTweenOrSnap(180, reducedMotion),
                label = "editorialSegFg",
            )
            val tagModifier = itemTestTag?.let { Modifier.testTag(it(value)) } ?: Modifier
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = EditorialTokens.SegmentedMinHeight)
                    .pressScale()
                    .clip(EditorialTokens.SegmentedThumbShape)
                    .background(segBg)
                    .clickable {
                        if (!active) {
                            haptics.play(Haptic.Select)
                        }
                        onSelect(value)
                    }
                    .padding(horizontal = CompactSpacing.GutterSm, vertical = 7.dp)
                    .then(tagModifier)
                    .semantics { this.selected = active },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (LocalCrimsonList.current != null) {
                        androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                            drawCircle(
                                color = segFg,
                                radius = size.minDimension * 0.40f,
                                style = if (active) androidx.compose.ui.graphics.drawscope.Fill
                                    else androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                            )
                            if (active) {
                                val ink = if (segBg.luminance() < 0.5f) segBg else CrimsonAction
                                val joint = Offset(size.width * .44f, size.height * .62f)
                                drawLine(ink, Offset(size.width * .30f, center.y), joint, 1.5.dp.toPx())
                                drawLine(ink, joint, Offset(size.width * .70f, size.height * .36f), 1.5.dp.toPx())
                            }
                        }
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = segFg,
                        maxLines = if (LocalCrimsonList.current != null) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Neutral rounded-rectangle search field with subtle focus fill shift, neutral cursor,
 * and a 48 dp clear/dismiss touch target. Built from [EditorialTokens].
 */
@Composable
fun EditorialSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onSubmit: (() -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    alwaysShowClearButton: Boolean = false,
    leadingIcon: ImageVector = Icons.Rounded.Search,
    clearContentDescription: String? = null,
    unfocusedContainerColor: Color = EditorialTokens.searchUnfocusedContainerColor(),
    focusedContainerColor: Color = EditorialTokens.searchFocusedContainerColor(),
    contentColor: Color = EditorialTokens.searchContentColor(),
    placeholderColor: Color = EditorialTokens.searchPlaceholderColor(),
    clearBadgeColor: Color = EditorialTokens.searchClearBadgeColor(),
    inputTestTag: String? = null,
    clearTestTag: String? = null,
) {
    val reducedMotion = rememberReducedMotion()
    var focused by remember { mutableStateOf(false) }
    val showClear = query.isNotEmpty() || alwaysShowClearButton
    val containerColor by animateColorAsState(
        targetValue = if (focused) focusedContainerColor else unfocusedContainerColor,
        animationSpec = compactTweenOrSnap(180, reducedMotion),
        label = "editorialSearchBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EditorialTokens.SearchFieldMinHeight)
            .clip(EditorialTokens.SearchFieldShape)
            .background(containerColor)
            .padding(start = 12.dp, end = if (showClear) 2.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = placeholderColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(CompactSpacing.GutterSm))
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = placeholderColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = contentColor,
                ),
                cursorBrush = SolidColor(contentColor),
                keyboardOptions = KeyboardOptions(
                    imeAction = if (onSubmit != null) ImeAction.Search else ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onSearch = { onSubmit?.invoke() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        focused = it.isFocused
                        onFocusChanged?.invoke(it.isFocused)
                    }
                    .then(inputTestTag?.let { Modifier.testTag(it) } ?: Modifier),
            )
        }
        if (showClear) {
            Box(
                modifier = Modifier
                    .size(EditorialTokens.SearchClearTouchTarget)
                    .clip(CircleShape)
                    .clickable {
                        if (onClear != null) {
                            onClear()
                        } else {
                            onQueryChange("")
                        }
                    }
                    .then(clearTestTag?.let { Modifier.testTag(it) } ?: Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(EditorialTokens.SearchClearBadgeSize)
                        .clip(CircleShape)
                        .background(clearBadgeColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = clearContentDescription,
                        tint = placeholderColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Artwork-forward editorial spotlight card inspired by Apple Music iOS 26/27 featured banners.
 * Extends the cover's dominant color into a smooth, high-contrast bottom dissolve without glass rims.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorialSpotlightCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    onLongPress: (() -> Unit)? = null,
    playContentDescription: String? = null,
    aspectRatio: Float = 16f / 10f,
    fallbackColors: List<Color> = listOf(Color(0xFF23262F), Color(0xFF121318)),
) {
    val shape = CompactShapes.ExtraLarge
    val palette = rememberArtworkPalette(
        imageUrl = artworkUrl,
        dark = true,
        artPx = HEADER_ART_PX,
    )
    val washTint = if (!artworkUrl.isNullOrBlank()) palette.wash else fallbackColors.first()
    val request = rememberArtworkRequest(artworkUrl = artworkUrl, artPx = HEADER_ART_PX)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(shape)
            .background(Brush.linearGradient(fallbackColors))
            .thumbnailBorder(shape)
            .pressScale(pressedScale = 0.985f)
            .longPressMenuClickable(
                onClick = onClick,
                onLongClick = onLongPress,
            ),
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.14f),
                        0.38f to Color.Transparent,
                        0.66f to washTint.copy(alpha = 0.68f),
                        1.0f to Color.Black.copy(alpha = 0.90f),
                    ),
                ),
        )
        if (!eyebrow.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(CompactSpacing.GutterMd)
                    .clip(CompactShapes.Pill)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), CompactShapes.Pill)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.84f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(CompactSpacing.GutterMd))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .pressScale()
                    .clip(CircleShape)
                    .background(AccentRed)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = playContentDescription,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * Centered circular artist portrait shelf inspired by Apple Music artist spotlights.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorialArtistSpotlightRow(
    items: List<ShelfItem>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    modifier: Modifier = Modifier,
    keyPrefix: String = "artist_row",
    cardWidth: Dp = 124.dp,
    rowState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
) {
    LazyRow(
        state = rowState,
        flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterLg),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(
            items = items,
            key = { "$keyPrefix:${it.browseId ?: it.videoId ?: it.title}:${it.subtitle}" },
            contentType = { "artist_circle_card" },
        ) { item ->
            Column(
                modifier = Modifier
                    .width(cardWidth)
                    .clip(CompactShapes.Medium)
                    .pressScale()
                    .longPressMenuClickable(
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongPress(item) },
                    )
                    .padding(bottom = CompactSpacing.GutterXs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CompactArtworkBox(
                    artworkUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    shape = CircleShape,
                    fallbackIcon = Icons.Rounded.Mic,
                    artPx = CARD_ART_PX,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
 * Wide horizontal release cards pairing prominent artwork with side metadata on clean tonal surfaces.
 * Used to vary shelf rhythm across Home and Explore so consecutive rows never feel monotonous.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorialCompactReleaseRow(
    items: List<ShelfItem>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    modifier: Modifier = Modifier,
    keyPrefix: String = "compact_release",
) {
    val rowState = rememberLazyListState()
    LazyRow(
        state = rowState,
        flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(
            items = items,
            key = { "$keyPrefix:${it.browseId ?: it.videoId ?: it.title}:${it.subtitle}" },
            contentType = { "compact_release_card" },
        ) { item ->
            val shape = CompactShapes.Large
            Row(
                modifier = Modifier
                    .width(276.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    .pressScale(pressedScale = 0.985f)
                    .longPressMenuClickable(
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongPress(item) },
                    )
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CompactArtworkBox(
                    artworkUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    shape = if (item.browseId?.startsWith("UC") == true) CircleShape else CompactShapes.TrackArt,
                    artPx = CARD_ART_PX,
                    modifier = Modifier.size(74.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.subtitle.isNotBlank()) {
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
