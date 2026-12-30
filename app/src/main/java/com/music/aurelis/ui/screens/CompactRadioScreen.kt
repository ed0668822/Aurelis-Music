// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.music.aurelis.ui.components.EditorialChipRow
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.components.longPressMenuClickable
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberArtworkRequest
import com.music.aurelis.ui.components.thumbnailBorder
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.theme.rememberArtworkPalette
import java.util.Locale
import kotlin.math.abs

private enum class RadioFilter { PERSONAL, LIVE, GENRES }

private const val ON_AIR_COUNT = 6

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
    onPlayStation: (List<Song>, Int) -> Unit,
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
    artistSeeds: List<Song> = emptyList(),
    recentSeeds: List<Song> = emptyList(),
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
    var filter by rememberSaveable { mutableStateOf<RadioFilter?>(null) }
    val labels = mapOf(
        RadioFilter.PERSONAL to stringResource(R.string.shelf_for_you),
        RadioFilter.LIVE to stringResource(R.string.radio_on_air),
        RadioFilter.GENRES to stringResource(R.string.radio_genres),
    )
    val personal = filter == null || filter == RadioFilter.PERSONAL
    val live = filter == null || filter == RadioFilter.LIVE ||
        (filter == RadioFilter.PERSONAL && featuredSeedSong == null)
    val genres = filter == null || filter == RadioFilter.GENRES
    val liveStations = radioUi.liveFeatured
    val onAirStations = if (radioUi.isRadioBrowserEnabled) liveStations.take(ON_AIR_COUNT) else emptyList()

    fun tune(stations: List<Song>, station: Song) {
        val index = stations.indexOfFirst { it.videoId == station.videoId }
        if (index >= 0) onPlayStation(stations, index)
    }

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
            intensity = 0.32f,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        com.music.aurelis.ui.components.CrimsonList(
            artwork = featuredSeedSong?.thumbnailUrl,
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(CompactSpacing.Section),
            modifier = Modifier
                .fillMaxSize()
                .testTag("radio_screen"),
            header = {
                CompactPageHeader(title = stringResource(R.string.radio))
            },
        ) {

            if (radioUi.offline) {
                item(key = "radio:offline") {
                    CompactOfflineBanner(message = stringResource(R.string.compact_offline_banner))
                }
            }

            item(key = "radio:filters") {
                EditorialChipRow(
                    items = RadioFilter.entries,
                    selected = filter,
                    onSelect = {
                        filter = it
                        if (it != RadioFilter.GENRES) onSelectGenre(null)
                    },
                    labelOf = labels::getValue,
                )
            }

            if (personal) {
                if (featuredSeedSong != null) {
                    item(key = "radio:featured") {
                        RadioFeaturedCard(
                            song = featuredSeedSong,
                            playing = isPlaying && currentSong?.videoId == featuredSeedSong.videoId,
                            isStarting = isStartingFeatured,
                            onPlay = { onPlayFeaturedSeed(featuredSeedSong) },
                        )
                    }
                }

                if (artistSeeds.isNotEmpty()) {
                    item(key = "radio:ranked") {
                        RadioSeedShelf(stringResource(R.string.radio_for_you), artistSeeds.take(8),
                            false, isStartingFeatured, onPlayFeaturedSeed)
                    }
                    item(key = "radio:artist_seeds") {
                        RadioSeedShelf(stringResource(R.string.radio_your_artists), artistSeeds,
                            true, isStartingFeatured, onPlayFeaturedSeed)
                    }
                }
                if (recentSeeds.isNotEmpty()) {
                    item(key = "radio:history") {
                        RadioSeedShelf(stringResource(R.string.compact_recently_played), recentSeeds,
                            false, isStartingFeatured, onPlayFeaturedSeed)
                    }
                }
                if (!signedIn) {
                    item(key = "radio:sign_in") {
                        CompactEmptyCard(
                            title = stringResource(R.string.sign_in_youtube_music),
                            subtitle = stringResource(R.string.radio_mixes_for_you),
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

            if (live && onAirStations.isNotEmpty()) {
                item(key = "radio:on_air") {
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        CompactSectionHeader(title = stringResource(R.string.radio_on_air))
                        val onAirState = rememberLazyListState()
                        LazyRow(
                            state = onAirState,
                            flingBehavior = rememberSnapFlingBehavior(lazyListState = onAirState),
                            contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                        ) {
                            itemsIndexed(
                                items = onAirStations,
                                key = { _, station -> "radio:on_air:${station.videoId}" },
                            ) { _, station ->
                                RadioOnAirCard(
                                    station = station,
                                    isCurrent = currentSong?.videoId == station.videoId,
                                    isPlaying = isPlaying && currentSong?.videoId == station.videoId,
                                    onClick = { tune(liveStations, station) },
                                    onLongPress = { onStationLongPress(station) },
                                    modifier = Modifier.widthIn(max = 420.dp).fillParentMaxWidth(0.84f),
                                )
                            }
                        }
                    }
                }
            }

            if (live || (genres && !radioUi.isRadioBrowserEnabled)) {
                item(key = "radio:live_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        when {
                            !radioUi.isRadioBrowserEnabled -> CompactEmptyCard(
                                title = stringResource(R.string.radio_browser_disabled_title),
                                subtitle = stringResource(R.string.radio_browser_disabled_subtitle),
                                actionLabel = stringResource(R.string.enable),
                                onAction = onOpenSources,
                                icon = Icons.Rounded.Radio,
                            )
                            else -> {
                                val popular = liveStations.drop(ON_AIR_COUNT)
                                if (popular.isNotEmpty()) {
                                    CompactSectionHeader(title = stringResource(R.string.radio_popular_stations))
                                    RadioStationList(
                                        stations = popular,
                                        currentSong = currentSong,
                                        isPlaying = isPlaying,
                                        onPlay = { tune(liveStations, it) },
                                        onLongPress = onStationLongPress,
                                    )
                                }
                                if (liveStations.isEmpty() || radioUi.error != null) {
                                    StationAvailability(radioUi.offline, radioUi.liveLoading, radioUi.error, onRetryLive)
                                }
                            }
                        }
                    }
                }
            }
            if (genres && radioUi.isRadioBrowserEnabled) {
                item(key = "radio:genres") {
                    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
                        val selected = radioUi.selectedGenre
                        if (selected == null) {
                            CompactSectionHeader(title = stringResource(R.string.radio_browse_genres))
                            RadioGenreGrid(onSelect = onSelectGenre)
                        } else {
                            CompactSectionHeader(
                                title = selected.label,
                                actionLabel = stringResource(R.string.show_all),
                                onActionClick = { onSelectGenre(null) },
                            )
                            val stations = radioUi.liveByGenre[selected].orEmpty()
                            if (stations.isNotEmpty()) {
                                RadioStationList(
                                    stations = stations,
                                    currentSong = currentSong,
                                    isPlaying = isPlaying,
                                    onPlay = { tune(stations, it) },
                                    onLongPress = onStationLongPress,
                                )
                            }
                            if (stations.isEmpty() || radioUi.genreError != null) {
                                StationAvailability(radioUi.offline, radioUi.genreLoading, radioUi.genreError, onRetryLive)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationAvailability(offline: Boolean, loading: Boolean, error: String?, retry: () -> Unit) {
    if (loading && !offline) {
        CompactRowSkeletonList(count = 3)
    } else {
        CompactEmptyCard(
            title = when {
                offline -> stringResource(R.string.radio_offline_empty)
                error != null -> error
                else -> stringResource(R.string.radio_stations_empty)
            },
            actionLabel = stringResource(R.string.try_again),
            onAction = retry,
            icon = Icons.Rounded.Radio,
        )
    }
}

@Composable
private fun RadioFeaturedCard(
    song: Song,
    onPlay: () -> Unit,
    playing: Boolean,
    isStarting: Boolean = false,
) {
    val palette = rememberArtworkPalette(imageUrl = song.thumbnailUrl, artPx = HEADER_ART_PX)
    val shape = CompactShapes.ExtraLarge
    val eyebrow = stringResource(R.string.radio_personal_station)
    val playDescription = stringResource(R.string.start_radio)
    val surfaceTop = lerp(lerp(palette.wash, AccentRed, 0.15f), Color.Black, 0.42f)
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
                modifier = Modifier.size(96.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (playing) StationPulse()
                    Text(
                        text = eyebrow.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
        val columns = when { maxWidth >= 660.dp -> 5; maxWidth >= 490.dp -> 4; maxWidth >= 310.dp -> 3; else -> 2 }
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

    Column(
        modifier = modifier
            .pressScale()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .semantics { role = Role.Button },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(fallbackBrush)
                .border(0.75.dp, Color.White.copy(alpha = 0.14f), shape),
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
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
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
            .width(174.dp)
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
                minLines = 1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioOnAirCard(
    station: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = CompactShapes.ExtraLarge
    val liveText = stringResource(R.string.radio_badge_live)

    Column(
        modifier = modifier
            .pressScale(pressedScale = 0.98f)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .testTag("radio_station_${station.videoId}")
            .semantics {
                role = Role.Button
                contentDescription = "${station.title}, ${station.artist}, $liveText"
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column {
            Text(
                text = liveText.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = AccentRed,
            )
            Text(
                text = station.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = station.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .clip(shape)
                .background(stationColor(station))
                .thumbnailBorder(shape),
        ) {
            StationArtwork(station, artPx = HEADER_ART_PX, modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (isCurrent) AccentRed else Color.Black.copy(alpha = 0.60f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Radio else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioStationList(
    stations: List<Song>,
    currentSong: Song?,
    isPlaying: Boolean,
    onPlay: (Song) -> Unit,
    onLongPress: (Song) -> Unit,
) {
    val liveText = stringResource(R.string.radio_badge_live)
    Column(modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin)) {
        stations.forEachIndexed { index, station ->
            val isCurrent = currentSong?.videoId == station.videoId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .longPressMenuClickable(
                        onClick = { onPlay(station) },
                        onLongClick = { onLongPress(station) },
                    )
                    .testTag("radio_station_row_${station.videoId}")
                    .semantics {
                        role = Role.Button
                        contentDescription = "${station.title}, ${station.artist}, $liveText"
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CompactShapes.Medium)
                        .background(stationColor(station)),
                ) {
                    StationArtwork(station, artPx = CARD_ART_PX, modifier = Modifier.fillMaxSize())
                }
                Column(modifier = Modifier.weight(1f)) {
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
                Icon(
                    imageVector = if (isCurrent && isPlaying) Icons.Rounded.Radio else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (isCurrent) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (index < stations.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 68.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }
    }
}

@Composable
private fun RadioGenreGrid(
    onSelect: (RadioGenre) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioGenre.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { genre ->
                    val base = StationFallbackSwatches[genre.ordinal % StationFallbackSwatches.size]
                    val shape = CompactShapes.Large
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 88.dp)
                            .clip(shape)
                            .background(
                                Brush.linearGradient(
                                    listOf(lerp(base, Color.White, 0.18f), lerp(base, Color.Black, 0.30f)),
                                ),
                            )
                            .pressScale()
                            .clickable { onSelect(genre) }
                            .semantics { role = Role.Button }
                            .padding(12.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        Text(
                            text = genre.label,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                    }
                }
                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun stationColor(station: Song): Color =
    StationFallbackSwatches[abs((station.videoId + station.title).hashCode()) % StationFallbackSwatches.size]

/** Station favicon over its initial, which stays visible when the favicon is missing. */
@Composable
private fun StationArtwork(station: Song, artPx: Int, modifier: Modifier = Modifier) {
    val request = rememberArtworkRequest(artworkUrl = station.thumbnailUrl, artPx = artPx)
    var failed by remember(station.thumbnailUrl) { mutableStateOf(false) }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (request != null && !failed) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = { state -> if (state is AsyncImagePainter.State.Error) failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = station.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "R",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )
        }
    }
}

@Composable
private fun StationPulse() {
    val reduced = com.music.aurelis.ui.components.rememberReducedMotion()
    if (reduced) {
        Icon(Icons.Rounded.Radio, null, Modifier.size(18.dp), tint = Color.White)
        return
    }
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "station")
    val beat = transition.animateFloat(
        initialValue = 0.2f, targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(520),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "levels",
    )
    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
        repeat(4) { index ->
            val level = if (index % 2 == 0) beat.value else 1.2f - beat.value
            val h = size.height * level * (if (index == 1 || index == 2) .98f else .68f)
            val x = size.width * (index + .5f) / 4f
            drawLine(Color.White, center.copy(x = x, y = center.y - h/2),
                center.copy(x = x, y = center.y + h/2), 2.dp.toPx())
        }
    }
}

@Composable
private fun RadioSeedShelf(
    title: String,
    songs: List<Song>,
    artists: Boolean,
    busy: Boolean,
    start: (Song) -> Unit,
) {
    val choices = remember(songs, artists) {
        if (artists) songs.asSequence().filter { it.artist.isNotBlank() }
            .distinctBy { it.artist.trim().lowercase() }.take(10).toList() else songs
    }
    if (choices.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CompactSectionHeader(title = title, subtitle = stringResource(R.string.start_radio))
        LazyRow(contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(choices) { seed ->
                CompactSquareCard(
                    title = if (artists) seed.artist else seed.title,
                    subtitle = if (artists) seed.title else seed.artist,
                    artworkUrl = seed.thumbnailUrl,
                    isCircular = artists,
                    modifier = Modifier.width(if (artists) 112.dp else 132.dp),
                    onClick = { if (!busy) start(seed) },
                )
            }
        }
    }
}
