// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.music.aurelis.ui.components.SearchPlayingBars
import com.music.aurelis.ui.components.longPressMenuClickable
import com.music.aurelis.ui.components.pressScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Precision
import coil3.size.Size
import com.music.aurelis.R
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.rememberArtworkPalette

/** Spacing scale for the Aurelis Music Compact design system. */
object CompactSpacing {
    val GutterXs = 4.dp
    val GutterSm = 8.dp
    val GutterMd = 12.dp
    val GutterLg = 16.dp
    val GutterXl = 24.dp
    val Section = 24.dp
    val PageMargin = 16.dp
    val TrackArtSize = 56.dp
    val TrackTextGap = 14.dp
    val TrackDividerInset = 86.dp
    val RankedTrackDividerInset = 112.dp
}

/** Corner radii for the Aurelis Music Compact design system. */
object CompactShapes {
    val Small = RoundedCornerShape(6.dp)
    val Default = RoundedCornerShape(8.dp)
    val TrackArt = RoundedCornerShape(12.dp)
    val Medium = RoundedCornerShape(12.dp)
    val Large = RoundedCornerShape(16.dp)
    val ExtraLarge = RoundedCornerShape(20.dp)
    val Pill = CircleShape
}

/** Compact screen title header matching Apple Music editorial rhythm. */
@Composable
fun CompactPageHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    showBottomDivider: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val inCrimson = LocalCrimsonList.current != null
    val actionsWidth = if (inCrimson) LocalCrimsonTopBarActionsWidth.current else 0.dp
    val endClearance = if (actionsWidth > 0.dp) actionsWidth + 8.dp else 0.dp
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availableRowWidth = maxWidth - endClearance
        val stackActions = trailing != null && inCrimson &&
            (LocalDensity.current.fontScale >= 1.25f || availableRowWidth < 460.dp)
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (inCrimson) Modifier.heightIn(min = TopBarContentHeight) else Modifier)
                    .padding(
                        start = CompactSpacing.PageMargin,
                        end = CompactSpacing.PageMargin + endClearance,
                        top = if (inCrimson) 4.dp else CompactSpacing.GutterSm,
                        bottom = if (stackActions) 2.dp else CompactSpacing.GutterSm,
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (!eyebrow.isNullOrBlank()) {
                        Text(
                            text = eyebrow.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.crimsonHeading().semantics { heading() },
                    )
                }
                if (!stackActions && trailing != null) {
                    Spacer(Modifier.width(CompactSpacing.GutterMd))
                    trailing()
                }
            }
            if (stackActions && trailing != null) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = CompactSpacing.PageMargin)
                        .padding(bottom = CompactSpacing.GutterSm),
                    contentAlignment = Alignment.CenterEnd,
                ) { trailing() }
            }
            if (showBottomDivider) {
                CompactHairlineDivider(
                    modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
                )
            }
        }
    }
}

/**
 * Compact section header with consistent 20 sp bold typography across sections.
 * When [large] is true (default), an actionable header places a 28 dp chevron beside
 * the title and makes the full title clickable instead of showing a red text link.
 * When [large] is false (or when an explicit [actionLabel] link is shown), [actionLabel] renders in [AccentRed] on the trailing edge.
 */
@Composable
fun CompactSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    leadingIconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    actionLabel: String? = null,
    showChevron: Boolean = false,
    onActionClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    large: Boolean = true,
) {
    val titleStyle = MaterialTheme.typography.titleLarge.copy(
        fontSize = if (large) 22.sp else 18.sp,
        lineHeight = if (large) 28.sp else 24.sp,
        fontWeight = FontWeight.Bold,
    )
    val inlineChevron = large && trailing == null && onActionClick != null && (showChevron || actionLabel == null)
    val passiveChevron = large && trailing == null && actionLabel == null && showChevron && onActionClick == null
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = if (inlineChevron) 48.dp else 32.dp)
                .then(
                    if (inlineChevron) {
                        Modifier
                            .clip(CompactShapes.Small)
                            .clickable(onClick = onActionClick!!)
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(leadingIconTint.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = leadingIconTint,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = 32.dp),
                ) {
                    Text(
                        text = title,
                        style = titleStyle,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .semantics { heading() },
                    )
                    if (inlineChevron || passiveChevron) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .offset(x = (-2).dp)
                                .size(28.dp),
                        )
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        when {
            trailing != null -> {
                Spacer(Modifier.width(CompactSpacing.GutterSm))
                trailing()
            }
            !inlineChevron && onActionClick != null && actionLabel != null -> {
                Row(
                    modifier = Modifier
                        .clip(CompactShapes.Pill)
                        .clickable(onClick = onActionClick)
                        .heightIn(min = 36.dp)
                        .padding(horizontal = 8.dp, vertical = CompactSpacing.GutterXs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = AccentRed,
                    )
                    if (showChevron) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Hairline tonal divider matching `#262629` in dark mode and `#E5E5EA` in light mode. */
@Composable
fun CompactHairlineDivider(
    modifier: Modifier = Modifier,
    startInset: Dp = 0.dp,
) {
    HorizontalDivider(
        modifier = modifier.padding(start = startInset),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

private enum class ArtworkVisualState { Loading, Ready, Fallback }

/**
 * Builds an explicitly sized, cache-first Coil [ImageRequest] so identical
 * covers across Home, Library, and Search share memory/disk entries and never
 * decode oversized bitmaps.
 */
@Composable
fun rememberArtworkRequest(
    artworkUrl: String?,
    artPx: Int,
    original: Boolean = false,
): ImageRequest? {
    val platformContext = LocalPlatformContext.current
    val sizedUrl = remember(artworkUrl, artPx, original) {
        val clean = artworkUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.startsWith("//")) "https:$it" else it }
        if (original) clean else clean.artworkAt(artPx)
    }
    return remember(platformContext, sizedUrl, artPx) {
        sizedUrl?.let { url ->
            ImageRequest.Builder(platformContext)
                .data(url)
                .size(Size(artPx, artPx))
                .precision(Precision.INEXACT)
                .memoryCacheKey(url)
                .diskCacheKey(url)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .build()
        }
    }
}

/**
 * Framed artwork container with instant memory-cache rendering, a draw-phase
 * Liquid Glass shimmer while loading from disk/network, and a music-note
 * fallback shown only when artwork is genuinely absent or fails to load.
 */
@Composable
fun CompactArtworkBox(
    artworkUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = CompactShapes.Medium,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
    fallbackColors: List<Color>? = null,
    artPx: Int = CARD_ART_PX,
) {
    val platformContext = LocalPlatformContext.current
    var retryOriginal by remember(artworkUrl, artPx) { mutableStateOf(false) }
    val request = rememberArtworkRequest(artworkUrl, artPx, retryOriginal)
    val sizedUrl = request?.data as? String
    var visualState by remember(sizedUrl) {
        val initial = when {
            sizedUrl.isNullOrBlank() -> ArtworkVisualState.Fallback
            SingletonImageLoader.get(platformContext)
                .memoryCache?.get(MemoryCache.Key(sizedUrl)) != null -> ArtworkVisualState.Ready
            else -> ArtworkVisualState.Loading
        }
        mutableStateOf(initial)
    }
    val bgColors = fallbackColors ?: listOf(
        MaterialTheme.colorScheme.surfaceVariant,
        MaterialTheme.colorScheme.surface,
    )
    val shimmerBase = bgColors.firstOrNull() ?: MaterialTheme.colorScheme.surfaceVariant
    val shimmerHighlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(bgColors))
            .liquidGlassShimmer(
                baseColor = shimmerBase.copy(alpha = 0.82f),
                highlightColor = shimmerHighlight,
                enabled = visualState == ArtworkVisualState.Loading,
            )
            .thumbnailBorder(shape),
        contentAlignment = Alignment.Center,
    ) {
        if (visualState == ArtworkVisualState.Fallback) {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(26.dp),
            )
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onState = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Success -> visualState = ArtworkVisualState.Ready
                        is AsyncImagePainter.State.Error -> {
                            if (!retryOriginal && sizedUrl != artworkUrl?.trim() && !artworkUrl.orEmpty().startsWith("//")) {
                                retryOriginal = true
                            } else visualState = ArtworkVisualState.Fallback
                        }
                        is AsyncImagePainter.State.Loading -> {
                            if (visualState != ArtworkVisualState.Ready) {
                                visualState = ArtworkVisualState.Loading
                            }
                        }
                        AsyncImagePainter.State.Empty -> visualState = ArtworkVisualState.Fallback
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Compact 4:5 portrait hero card used in Home's "Tus Mixes y Replay" shelf. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactHeroPortraitCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    badgeText: String? = null,
    fallbackColors: List<Color> = listOf(Color(0xFF5E1228), Color(0xFF141417)),
    width: Dp = 232.dp,
    showPlayBadge: Boolean = true,
) {
    val shape = CompactShapes.ExtraLarge
    val palette = rememberArtworkPalette(
        imageUrl = artworkUrl,
        dark = true,
        artPx = CARD_ART_PX,
    )
    val fallbackTint = fallbackColors.firstOrNull() ?: Color(0xFF5E1228)
    val tintColor = if (!artworkUrl.isNullOrBlank()) palette.wash else fallbackTint
    Box(
        modifier = modifier
            .width(width)
            .aspectRatio(4f / 5f)
            .clip(shape)
            .background(Brush.verticalGradient(fallbackColors))
            .thumbnailBorder(shape)
            .pressScale()
            .longPressMenuClickable(
                onClick = onClick,
                onLongClick = onLongPress,
            ),
    ) {
        val heroPlatformContext = LocalPlatformContext.current
        val heroSizedUrl = remember(artworkUrl) { artworkUrl.artworkAt(CARD_ART_PX) }
        val heroRequest = rememberArtworkRequest(artworkUrl = artworkUrl, artPx = CARD_ART_PX)
        var heroLoading by remember(heroSizedUrl) {
            val alreadyCached = !heroSizedUrl.isNullOrBlank() &&
                SingletonImageLoader.get(heroPlatformContext)
                    .memoryCache?.get(MemoryCache.Key(heroSizedUrl)) != null
            mutableStateOf(!heroSizedUrl.isNullOrBlank() && !alreadyCached)
        }
        if (heroLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .liquidGlassShimmer(
                        baseColor = tintColor.copy(alpha = 0.28f),
                        highlightColor = Color.White.copy(alpha = 0.14f),
                    ),
            )
        }
        if (heroRequest != null) {
            AsyncImage(
                model = heroRequest,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Success || state is AsyncImagePainter.State.Error) {
                        heroLoading = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Editorial multi-stop scrim derived from artwork palette so typography stays crisp on any cover.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.14f),
                        0.40f to Color.Transparent,
                        0.66f to tintColor.copy(alpha = 0.68f),
                        1.0f to Color.Black.copy(alpha = 0.90f),
                    ),
                ),
        )
        if (!badgeText.isNullOrBlank()) {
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
                    text = badgeText.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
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
            if (showPlayBadge) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AccentRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** Compact square artwork card for horizontal shelves and 2-column grids. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactSquareCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    isCircular: Boolean = false,
    badgeText: String? = null,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
) {
    val artShape = if (isCircular) CircleShape else CompactShapes.Medium
    val textAlign = if (isCircular) TextAlign.Center else TextAlign.Start
    Column(
        modifier = modifier
            .clip(CompactShapes.Medium)
            .pressScale()
            .longPressMenuClickable(
                onClick = onClick,
                onLongClick = onLongPress,
            )
            .padding(bottom = CompactSpacing.GutterXs),
        horizontalAlignment = if (isCircular) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            CompactArtworkBox(
                artworkUrl = artworkUrl,
                contentDescription = title,
                shape = artShape,
                fallbackIcon = fallbackIcon,
                modifier = Modifier.fillMaxSize(),
            )
            if (!badgeText.isNullOrBlank() && !isCircular) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(CompactShapes.Small)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = textAlign,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Compact track row with optional rank index, 60dp rounded artwork, and trailing more-options button. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactTrackRow(
    song: Song,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    rankNumber: Int? = null,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    showDuration: Boolean = true,
) {
    val artUrl = rememberRemoteArtworkUrl(song)
    val subtitleText = buildString {
        if (song.artist.isNotBlank()) append(song.artist)
        val duration = song.durationText?.takeIf { showDuration && it.isNotBlank() }
        if (duration != null) {
            if (isNotEmpty()) append(" · ")
            append(duration)
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .pressScale(pressedScale = 0.985f)
            .longPressMenuClickable(
                onClick = onClick,
                onLongClick = onMoreClick,
            )
            .padding(
                horizontal = CompactSpacing.PageMargin,
                vertical = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rankNumber != null) {
            Text(
                text = rankNumber.toString(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = if (isCurrent) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(22.dp),
            )
            Spacer(Modifier.width(CompactSpacing.GutterSm))
        }
        Box(modifier = Modifier.size(CompactSpacing.TrackArtSize)) {
            CompactArtworkBox(
                artworkUrl = artUrl,
                contentDescription = song.title,
                shape = CompactShapes.TrackArt,
                artPx = ROW_ART_PX,
                modifier = Modifier.fillMaxSize(),
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CompactShapes.TrackArt)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isPlaying) {
                        SearchPlayingBars(modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(CompactSpacing.TrackTextGap))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) AccentRed else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitleText.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(
            onClick = onMoreClick,
            modifier = Modifier
                .menuAnchor()
                .size(44.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = stringResource(R.string.more),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Reusable Apple Music–style Top Songs / Recommendations track list:
 * square artwork with soft corners, crisp title/artist hierarchy, optional rank index,
 * subtle inset hairline dividers, and quick play / more actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppleMusicTopSongsList(
    songs: List<Song>,
    isCurrentRow: (Song) -> Boolean,
    isPlaying: Boolean,
    onSongClick: (Int) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    modifier: Modifier = Modifier,
    showRank: Boolean = false,
    showDuration: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin),
    ) {
        songs.forEachIndexed { index, song ->
            val active = isCurrentRow(song)
            val artUrl = rememberRemoteArtworkUrl(song)
            val subtitleText = buildString {
                if (song.artist.isNotBlank()) append(song.artist)
                val duration = song.durationText?.takeIf { showDuration && it.isNotBlank() }
                if (duration != null) {
                    if (isNotEmpty()) append(" · ")
                    append(duration)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .clip(CompactShapes.Medium)
                    .then(
                        if (active) Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)) else Modifier,
                    )
                    .pressScale(pressedScale = 0.985f)
                    .longPressMenuClickable(
                        onClick = { onSongClick(index) },
                        onLongClick = { onSongMoreClick(song) },
                    )
                    .padding(horizontal = 4.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showRank) {
                    Text(
                        text = (index + 1).toString(),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (active) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(24.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Box(modifier = Modifier.size(54.dp)) {
                    CompactArtworkBox(
                        artworkUrl = artUrl,
                        contentDescription = song.title,
                        shape = RoundedCornerShape(9.dp),
                        artPx = ROW_ART_PX,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (active) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isPlaying) {
                                SearchPlayingBars(modifier = Modifier.size(16.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = AccentRed,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (active) AccentRed else MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleText.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = { onSongMoreClick(song) },
                    modifier = Modifier
                        .menuAnchor()
                        .size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (index < songs.lastIndex) {
                CompactHairlineDivider(startInset = if (showRank) 100.dp else 70.dp)
            }
        }
    }
}

/** Compact pill button with a red play icon, e.g. Quick Picks "Todo" action. */
@Composable
fun CompactPlayPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CompactShapes.Pill)
            .background(AccentRed.copy(alpha = 0.16f))
            .pressScale()
            .clickable(onClick = onClick)
            .heightIn(min = 34.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = AccentRed,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = AccentRed,
        )
    }
}

/** Compact offline strip shown cleanly inside feed lists when the device is offline. */
@Composable
fun CompactOfflineBanner(
    message: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CompactShapes.Medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Medium)
            .padding(horizontal = CompactSpacing.GutterMd, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Compact empty/error message block with optional retry or sign-in pill button. */
@Composable
fun CompactEmptyCard(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CompactShapes.Large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Large)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(CompactSpacing.GutterXs))
            Box(
                modifier = Modifier
                    .clip(CompactShapes.Pill)
                    .background(AccentRed)
                    .pressScale()
                    .clickable(onClick = onAction)
                    .padding(horizontal = CompactSpacing.GutterLg, vertical = 10.dp)
                    .testTag("compact_empty_action_button"),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }
    }
}

/** Draw-phase Liquid Glass shimmer placeholder shelf for loading states. */
@Composable
fun CompactSkeletonRow(
    cardWidth: Dp,
    cardAspectRatio: Float = 1f,
    count: Int = 4,
    modifier: Modifier = Modifier,
) {
    val baseColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
    val highlightColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
        userScrollEnabled = false,
    ) {
        items(count, contentType = { "skeleton_card" }) {
            Column(modifier = Modifier.width(cardWidth)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(cardAspectRatio)
                        .clip(CompactShapes.Medium)
                        .liquidGlassShimmer(baseColor = baseColor, highlightColor = highlightColor),
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .height(12.dp)
                        .clip(CompactShapes.Small)
                        .liquidGlassShimmer(baseColor = baseColor, highlightColor = highlightColor),
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.52f)
                        .height(10.dp)
                        .clip(CompactShapes.Small)
                        .liquidGlassShimmer(
                            baseColor = baseColor.copy(alpha = 0.48f),
                            highlightColor = highlightColor,
                        ),
                )
            }
        }
    }
}

/** Shared neutral pill action button with AccentRed icon and label (Library categories and Local music). */
@Composable
fun CategoryActionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    val contentColor = AccentRed
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale()
            .clip(CompactShapes.Pill)
            .background(containerColor)
            .border(0.5.dp, borderColor, CompactShapes.Pill)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = CompactSpacing.GutterMd, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(CompactSpacing.GutterSm))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
