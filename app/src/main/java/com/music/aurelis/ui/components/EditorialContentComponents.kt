// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.HEADER_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.rememberArtworkPalette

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
 * Clean Apple Music iOS 26 editorial filter pill without glass rims.
 * Uses Aurelis Crimson when selected and a calm tonal surface with hairline stroke when unselected.
 */
@Composable
fun EditorialFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val containerColor by animateColorAsState(
        targetValue = if (selected) AccentRed else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = compactTweenOrSnap(190, reducedMotion),
        label = "editorialChipBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
        animationSpec = compactTweenOrSnap(180, reducedMotion),
        label = "editorialChipFg",
    )
    Box(
        modifier = modifier
            .pressScale()
            .clip(CompactShapes.Pill)
            .background(containerColor)
            .then(
                if (!selected) {
                    Modifier.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Pill)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 15.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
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

/**
 * Clean iOS 26–inspired segmented pill control built on Material 3 tonal containers.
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            val segBg by animateColorAsState(
                targetValue = if (active) AccentRed else Color.Transparent,
                animationSpec = compactTweenOrSnap(180, reducedMotion),
                label = "editorialSegBg",
            )
            val segFg by animateColorAsState(
                targetValue = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = compactTweenOrSnap(180, reducedMotion),
                label = "editorialSegFg",
            )
            val tagModifier = itemTestTag?.let { Modifier.testTag(it(value)) } ?: Modifier
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .pressScale()
                    .clip(CircleShape)
                    .background(segBg)
                    .clickable { onSelect(value) }
                    .padding(horizontal = CompactSpacing.GutterSm, vertical = 7.dp)
                    .then(tagModifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = segFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
) {
    val rowState = rememberLazyListState()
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
