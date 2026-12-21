// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.music.aurelis.R
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.HEADER_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.radio.RadioGenre
import com.music.aurelis.data.radio.RadioUi
import com.music.aurelis.data.radio.groupMixes
import com.music.aurelis.data.sources.ModuleSource
import com.music.aurelis.ui.components.AmbientRedGlassBackdrop
import com.music.aurelis.ui.components.CompactArtworkBox
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactRowSkeletonList
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.components.EditorialChipRow
import com.music.aurelis.ui.components.longPressMenuClickable
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberArtworkRequest
import com.music.aurelis.ui.components.thumbnailBorder
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.rememberArtworkPalette
import java.util.Locale
import kotlin.math.abs

private val StationFallbackSwatches = listOf(
    Color(0xFF2F4858),
    Color(0xFF4A3B5C),
    Color(0xFF2E5A4C),
    Color(0xFF6B4423),
    Color(0xFF364968),
    Color(0xFF5D3A45),
)

/**
 * Radio discovery surface combining personalized mixes, a featured seed or live hero card,
 * live internet stations from Radio Browser, normalized genre chips, and mood shelves.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CompactRadioScreen(
    radioUi: RadioUi,
    signedIn: Boolean,
    featuredSeedSong: Song?,
    currentSong: Song?,
    isPlaying: Boolean,
    listState: LazyListState,
    onPlayFeaturedSeed: (Song) -> Unit,
    onPlayStation: (Song) -> Unit,
    onStationLongPress: (Song) -> Unit,
    onMixClick: (ShelfItem) -> Unit,
    onMixLongPress: (ShelfItem) -> Unit,
    onSelectGenre: (RadioGenre?) -> Unit,
    onOpenSources: () -> Unit,
    onSignIn: () -> Unit,
    onRetryMixes: () -> Unit,
    onRetryLive: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    isStartingFeatured: Boolean = false,
    likedFallbackArtworks: List<String> = emptyList(),
    replayFallbackArtworks: List<String> = emptyList(),
) {
    val mixSections = remember(radioUi.mixes) {
        (radioUi.mixes as? UiState.Success)?.data?.let(::groupMixes)
    }
    val englishKeyByMixId = remember(radioUi.mixes) {
        (radioUi.mixes as? UiState.Success)?.data
            ?.associate { (it.item.browseId ?: it.item.title) to it.englishTitle.trim().lowercase(Locale.ROOT) }
            .orEmpty()
    }
    val likedPool = remember(likedFallbackArtworks, radioUi.likedMixArtworks) {
        (likedFallbackArtworks + radioUi.likedMixArtworks)
            .filter { it.isNotBlank() }
            .distinct()
    }
    val replayPool = remember(replayFallbackArtworks, radioUi.recentMixArtworks) {
        (replayFallbackArtworks + radioUi.recentMixArtworks)
            .filter { it.isNotBlank() }
            .distinct()
    }
    val cachedPool = remember(radioUi.cachedMixArtworks, replayPool, likedPool) {
        (radioUi.cachedMixArtworks + replayPool + likedPool)
            .filter { it.isNotBlank() }
            .distinct()
    }
    val featuredLiveFallback = radioUi.liveFeatured.firstOrNull()
    val heroSong = featuredSeedSong ?: featuredLiveFallback
    val heroIsLive = featuredSeedSong == null && featuredLiveFallback != null

    Box(
        modifier = modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = refreshing,
                state = pullState,
                onRefresh = onRefresh,
            ),
    ) {
        AmbientRedGlassBackdrop(
            listState = listState,
            intensity = 0.70f,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(CompactSpacing.Section),
            modifier = Modifier
                .fillMaxSize()
                .testTag("radio_screen"),
        ) {
            item(key = "radio:header") {
                CompactPageHeader(title = stringResource(R.string.radio))
            }

            if (radioUi.offline) {
                item(key = "radio:offline") {
                    CompactOfflineBanner(message = stringResource(R.string.compact_offline_banner))
                }
            }

            if (heroSong != null) {
                item(key = "radio:featured") {
                    RadioFeaturedCard(
                        song = heroSong,
                        isLiveFallback = heroIsLive,
                        isStarting = isStartingFeatured && !heroIsLive,
                        onPlay = {
                            if (heroIsLive) onPlayStation(heroSong) else onPlayFeaturedSeed(heroSong)
                        },
                    )
                }
            }

            if (!signedIn) {
                item(key = "radio:sign_in") {
                    CompactEmptyCard(
                        title = stringResource(R.string.sign_in_youtube_music),
                        subtitle = stringResource(R.string.radio_sign_in_subtitle),
                        actionLabel = stringResource(R.string.sign_in),
                        onAction = onSignIn,
                        icon = Icons.Rounded.Radio,
                    )
                }
            } else {
                when (val mixState = radioUi.mixes) {
                    is UiState.Loading -> {
                        item(key = "radio:mixes_loading") {
                            Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                CompactSectionHeader(title = stringResource(R.string.radio_mixes_for_you))
                                CompactSkeletonRow(cardWidth = 112.dp, count = 3)
                            }
                        }
                    }

                    is UiState.Error -> {
                        item(key = "radio:mixes_error") {
                            CompactEmptyCard(
                                title = mixState.message,
                                actionLabel = stringResource(R.string.try_again),
                                onAction = onRetryMixes,
                                icon = Icons.Rounded.Radio,
                            )
                        }
                    }

                    is UiState.Success -> {
                        val stations = mixSections?.stations.orEmpty()
                        val yours = mixSections?.yours.orEmpty()
                        if (stations.isNotEmpty()) {
                            item(key = "radio:mix_stations") {
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    CompactSectionHeader(title = stringResource(R.string.radio_mixes_for_you))
                                    RadioMixTileGrid(
                                        items = stations,
                                        fallbackArtworksFor = { item ->
                                            val englishKey = englishKeyByMixId[item.browseId ?: item.title].orEmpty()
                                            resolveMixFallbackArtworks(
                                                item = item,
                                                englishKey = englishKey,
                                                likedPool = likedPool,
                                                replayPool = replayPool,
                                                cachedPool = cachedPool,
                                            )
                                        },
                                        onItemClick = onMixClick,
                                        onItemLongPress = onMixLongPress,
                                    )
                                }
                            }
                        }
                        if (yours.isNotEmpty()) {
                            item(key = "radio:mix_yours") {
                                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                                    CompactSectionHeader(title = stringResource(R.string.radio_your_mixes))
                                    val yoursRowState = rememberLazyListState()
                                    LazyRow(
                                        state = yoursRowState,
                                        flingBehavior = rememberSnapFlingBehavior(lazyListState = yoursRowState),
                                        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        items(
                                            items = yours,
                                            key = { "radio:your:${it.browseId ?: it.title}" },
                                        ) { item ->
                                            RadioMixFeatureCard(
                                                item = item,
                                                onClick = { onMixClick(item) },
                                                onLongPress = { onMixLongPress(item) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live internet radio section backed by Radio Browser
            item(key = "radio:live_section") {
                Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                    CompactSectionHeader(title = stringResource(R.string.radio_live_title))
                    when {
                        !radioUi.isRadioBrowserEnabled -> {
                            CompactEmptyCard(
                                title = stringResource(R.string.radio_browser_disabled_title),
                                subtitle = stringResource(R.string.radio_browser_disabled_subtitle),
                                actionLabel = stringResource(R.string.enable),
                                onAction = onOpenSources,
                                icon = Icons.Rounded.Radio,
                            )
                        }

                        radioUi.offline && radioUi.liveFeatured.isEmpty() -> {
                            CompactEmptyCard(
                                title = stringResource(R.string.radio_offline_empty),
                                actionLabel = stringResource(R.string.try_again),
                                onAction = onRetryLive,
                                icon = Icons.Rounded.Radio,
                            )
                        }

                        radioUi.liveLoading && radioUi.liveFeatured.isEmpty() -> {
                            CompactSkeletonRow(cardWidth = 156.dp, count = 3)
                            CompactRowSkeletonList(count = 3)
                        }

                        radioUi.error != null && radioUi.liveFeatured.isEmpty() -> {
                            CompactEmptyCard(
                                title = radioUi.error,
                                actionLabel = stringResource(R.string.try_again),
                                onAction = onRetryLive,
                                icon = Icons.Rounded.Radio,
                            )
                        }

                        radioUi.liveFeatured.isEmpty() -> {
                            CompactEmptyCard(
                                title = stringResource(R.string.radio_stations_empty),
                                actionLabel = stringResource(R.string.try_again),
                                onAction = onRetryLive,
                                icon = Icons.Rounded.Radio,
                            )
                        }

                        else -> {
                            CompactSectionHeader(
                                title = stringResource(R.string.radio_popular_stations),
                                large = false,
                            )
                            val popularState = rememberLazyListState()
                            LazyRow(
                                state = popularState,
                                flingBehavior = rememberSnapFlingBehavior(lazyListState = popularState),
                                contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            ) {
                                items(
                                    items = radioUi.liveFeatured,
                                    key = { "radio:popular:${it.videoId}" },
                                ) { station ->
                                    RadioStationCard(
                                        station = station,
                                        isCurrent = currentSong?.videoId == station.videoId,
                                        isPlaying = isPlaying && currentSong?.videoId == station.videoId,
                                        onClick = { onPlayStation(station) },
                                        onLongPress = { onStationLongPress(station) },
                                    )
                                }
                            }

                            EditorialChipRow(
                                items = RadioGenre.entries,
                                selected = radioUi.selectedGenre,
                                onSelect = onSelectGenre,
                                labelOf = { it.label },
                                keyOf = { it.name },
                            )

                            val selectedGenre = radioUi.selectedGenre
                            if (selectedGenre != null) {
                                val genreStations = radioUi.liveByGenre[selectedGenre].orEmpty()
                                when {
                                    radioUi.genreLoading && genreStations.isEmpty() -> {
                                        CompactSkeletonRow(cardWidth = 156.dp, count = 3)
                                    }
                                    genreStations.isEmpty() -> {
                                        CompactEmptyCard(
                                            title = if (radioUi.offline) {
                                                stringResource(R.string.radio_offline_empty)
                                            } else {
                                                stringResource(R.string.radio_stations_empty)
                                            },
                                            actionLabel = stringResource(R.string.try_again),
                                            onAction = onRetryLive,
                                            icon = Icons.Rounded.Radio,
                                        )
                                    }
                                    else -> {
                                        val genreState = rememberLazyListState()
                                        LazyRow(
                                            state = genreState,
                                            flingBehavior = rememberSnapFlingBehavior(lazyListState = genreState),
                                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                        ) {
                                            items(
                                                items = genreStations,
                                                key = { "radio:genre:${selectedGenre.name}:${it.videoId}" },
                                            ) { station ->
                                                RadioStationCard(
                                                    station = station,
                                                    isCurrent = currentSong?.videoId == station.videoId,
                                                    isPlaying = isPlaying && currentSong?.videoId == station.videoId,
                                                    onClick = { onPlayStation(station) },
                                                    onLongPress = { onStationLongPress(station) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // One shelf per grouped mood mix when signed in
            if (signedIn) {
                val moodGroups = mixSections?.moods.orEmpty()
                items(
                    items = moodGroups,
                    key = { "radio:mood:${it.key}" },
                ) { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        CompactSectionHeader(title = group.name)
                        val moodState = rememberLazyListState()
                        LazyRow(
                            state = moodState,
                            flingBehavior = rememberSnapFlingBehavior(lazyListState = moodState),
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                        ) {
                            items(
                                items = group.items,
                                key = { "radio:mood:${group.key}:${it.browseId ?: it.title}" },
                            ) { item ->
                                CompactSquareCard(
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    artworkUrl = item.thumbnailUrl,
                                    onClick = { onMixClick(item) },
                                    onLongPress = { onMixLongPress(item) },
                                    modifier = Modifier.width(156.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioFeaturedCard(
    song: Song,
    isLiveFallback: Boolean,
    onPlay: () -> Unit,
    isStarting: Boolean = false,
) {
    val palette = rememberArtworkPalette(imageUrl = song.thumbnailUrl, artPx = HEADER_ART_PX)
    val shape = CompactShapes.ExtraLarge
    val eyebrow = stringResource(
        if (isLiveFallback) R.string.radio_featured_live else R.string.radio_featured_for_you,
    )
    val playDescription = stringResource(R.string.start_radio)
    val isLossless = song.sourceQuality == ModuleSource.LOSSLESS
    val surfaceTop = lerp(palette.wash, Color.Black, 0.22f)
    val surfaceBottom = lerp(palette.wash, Color.Black, 0.54f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(shape)
            .background(Brush.linearGradient(listOf(surfaceTop, surfaceBottom)))
            .thumbnailBorder(shape)
            .pressScale(pressedScale = 0.99f)
            .clickable(enabled = !isStarting, onClick = onPlay)
            .semantics {
                role = Role.Button
                contentDescription = "$eyebrow: ${song.title}"
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CompactArtworkBox(
                artworkUrl = song.thumbnailUrl,
                contentDescription = null,
                fallbackIcon = Icons.Rounded.Radio,
                shape = CompactShapes.Medium,
                artPx = HEADER_ART_PX,
                modifier = Modifier.size(92.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = eyebrow.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isLiveFallback) {
                        RadioBadgePill(text = stringResource(R.string.radio_badge_live))
                    }
                    if (isLiveFallback && isLossless) {
                        RadioBadgePill(text = stringResource(R.string.radio_badge_flac))
                    }
                }
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song.artist.isNotBlank()) {
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .alpha(if (isStarting) 0.85f else 1f)
                        .clip(CompactShapes.Pill)
                        .background(AccentRed)
                        .clickable(enabled = !isStarting, onClick = onPlay)
                        .padding(horizontal = 18.dp)
                        .semantics {
                            role = Role.Button
                            contentDescription = playDescription
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isStarting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.play),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioMixTileGrid(
    items: List<ShelfItem>,
    fallbackArtworksFor: (ShelfItem) -> List<String>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin),
    ) {
        val columns = if (maxWidth >= 600.dp) 6 else 3
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { item ->
                        val fallbackArtworks = remember(item, fallbackArtworksFor) {
                            fallbackArtworksFor(item)
                        }
                        RadioMixStationTile(
                            item = item,
                            fallbackArtworks = fallbackArtworks,
                            onClick = { onItemClick(item) },
                            onLongPress = { onItemLongPress(item) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun resolveMixFallbackArtworks(
    item: ShelfItem,
    englishKey: String,
    likedPool: List<String>,
    replayPool: List<String>,
    cachedPool: List<String>,
): List<String> {
    val normalizedKey = englishKey.trim().lowercase(Locale.ROOT)
    val directPool = when (normalizedKey) {
        "liked music" -> likedPool
        "replay mix" -> replayPool
        else -> emptyList()
    }
    if (directPool.isNotEmpty()) return directPool.take(4)
    if (cachedPool.isEmpty()) return emptyList()
    if (cachedPool.size <= 4) return cachedPool

    val seed = normalizedKey.ifEmpty { item.browseId ?: item.title }
    val start = (seed.hashCode() and 0x7fffffff) % cachedPool.size
    return List(4) { idx -> cachedPool[(start + idx) % cachedPool.size] }.distinct()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioMixStationTile(
    item: ShelfItem,
    fallbackArtworks: List<String>,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val artRequest = rememberArtworkRequest(artworkUrl = item.thumbnailUrl, artPx = CARD_ART_PX)
    var primaryFailed by remember(item.thumbnailUrl) { mutableStateOf(false) }
    var fallbackSingleFailed by remember(fallbackArtworks) { mutableStateOf(false) }
    var collageFailedCount by remember(fallbackArtworks) { mutableIntStateOf(0) }

    val usePrimary = artRequest != null && !primaryFailed
    val useCollage = !usePrimary && fallbackArtworks.size >= 4 && collageFailedCount < 4
    val singleFallbackUrl = if (!usePrimary && fallbackArtworks.size in 1..3 && !fallbackSingleFailed) {
        fallbackArtworks.first()
    } else {
        null
    }
    val singleFallbackRequest = rememberArtworkRequest(artworkUrl = singleFallbackUrl, artPx = CARD_ART_PX)
    val useSingleFallback = singleFallbackRequest != null && !fallbackSingleFailed
    val showFallbackGlyph = !usePrimary && !useCollage && !useSingleFallback

    val fallbackBg = remember(item.title) {
        StationFallbackSwatches[abs(item.title.hashCode()) % StationFallbackSwatches.size]
    }
    val fallbackBrush = remember(fallbackBg) {
        Brush.verticalGradient(
            listOf(
                lerp(fallbackBg, Color.White, 0.08f),
                lerp(fallbackBg, Color.Black, 0.42f),
            ),
        )
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(fallbackBrush)
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), shape)
            .pressScale()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .semantics {
                role = Role.Button
                contentDescription = item.title
            },
    ) {
        when {
            usePrimary -> {
                AsyncImage(
                    model = artRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            primaryFailed = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            useCollage -> {
                MixFallbackCollage(
                    artworks = fallbackArtworks.take(4),
                    onTileError = { collageFailedCount += 1 },
                )
            }

            useSingleFallback -> {
                AsyncImage(
                    model = singleFallbackRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onState = { state ->
                        if (state is AsyncImagePainter.State.Error) {
                            fallbackSingleFailed = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        if (showFallbackGlyph) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_logo),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(width = 36.dp, height = 24.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.42f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.72f),
                    ),
                ),
        )

        Text(
            text = item.title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .padding(bottom = 9.dp),
        )
    }
}

@Composable
private fun MixFallbackCollage(
    artworks: List<String>,
    onTileError: () -> Unit,
) {
    val cellArtPx = (CARD_ART_PX / 2).coerceAtLeast(160)
    Column(modifier = Modifier.fillMaxSize()) {
        for (row in 0..1) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                for (col in 0..1) {
                    val url = artworks.getOrNull(row * 2 + col)
                    val request = rememberArtworkRequest(artworkUrl = url, artPx = cellArtPx)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (request != null) {
                            AsyncImage(
                                model = request,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                onState = { state ->
                                    if (state is AsyncImagePainter.State.Error) {
                                        onTileError()
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioMixFeatureCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val palette = rememberArtworkPalette(imageUrl = item.thumbnailUrl, artPx = HEADER_ART_PX)
    val shape = RoundedCornerShape(14.dp)
    val request = rememberArtworkRequest(artworkUrl = item.thumbnailUrl, artPx = HEADER_ART_PX)
    Column(
        modifier = Modifier
            .width(232.dp)
            .clip(shape)
            .background(palette.wash)
            .thumbnailBorder(shape)
            .pressScale()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .semantics {
                role = Role.Button
                contentDescription = item.title
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.onBackgroundVariant,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioStationCard(
    station: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val shape = CompactShapes.Large
    val artRequest = rememberArtworkRequest(artworkUrl = station.thumbnailUrl, artPx = CARD_ART_PX)
    val monogramColor = remember(station.videoId, station.title) {
        StationFallbackSwatches[abs((station.videoId + station.title).hashCode()) % StationFallbackSwatches.size]
    }
    val initial = remember(station.title) {
        station.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "R"
    }
    val isLossless = station.sourceQuality == ModuleSource.LOSSLESS
    val liveText = stringResource(R.string.radio_badge_live)
    val flacText = stringResource(R.string.radio_badge_flac)

    Column(
        modifier = Modifier
            .width(156.dp)
            .heightIn(min = 48.dp)
            .clip(shape)
            .pressScale()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .testTag("radio_station_${station.videoId}")
            .semantics {
                role = Role.Button
                contentDescription = "${station.title}, ${station.artist}, $liveText"
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(monogramColor)
                .then(
                    if (isCurrent) {
                        Modifier.border(1.5.dp, AccentRed, shape)
                    } else {
                        Modifier.thumbnailBorder(shape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (artRequest != null) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioBadgePill(text = liveText)
                if (isLossless) {
                    RadioBadgePill(text = flacText)
                }
            }
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(AccentRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Radio else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = station.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isCurrent) AccentRed else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = station.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RadioBadgePill(text: String) {
    Box(
        modifier = Modifier
            .clip(CompactShapes.Pill)
            .background(Color.Black.copy(alpha = 0.62f))
            .border(0.5.dp, Color.White.copy(alpha = 0.16f), CompactShapes.Pill)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
        )
    }
}
