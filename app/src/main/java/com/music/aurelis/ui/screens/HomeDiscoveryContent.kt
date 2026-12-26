// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.model.isUnresolvedSpotify
import com.music.aurelis.intelligence.IntelligenceFeedRanker
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.thumbnailBorder
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Keep the original Song for local/playable entries instead of reparsing a shelf. */
internal data class HomeQuickTile(val item: ShelfItem, val song: Song? = null)

internal fun homeSongKey(song: Song): String =
    song.localUri?.takeIf { it.isNotBlank() } ?: song.videoId

internal fun homeShelfItemKey(item: ShelfItem): String =
    item.videoId?.takeIf { it.isNotBlank() }
        ?: item.browseId?.takeIf { it.isNotBlank() }
        ?: item.title + "|" + item.subtitle

internal fun homePlayableSongs(songs: List<Song>, online: Boolean, hideVideos: Boolean): List<Song> {
    val ids = hashSetOf<String>()
    val names = hashSetOf<String>()
    return songs.filter { song ->
        val key = homeSongKey(song)
        val semantic = IntelligenceFeedRanker.normalizedTrackKey(song.title, song.artist)
        key.isNotBlank() && !song.isUnresolvedSpotify && (!hideVideos || !song.isVideo) &&
            (online || !song.localUri.isNullOrBlank()) &&
            key !in ids && (semantic.isBlank() || semantic !in names) &&
            ids.add(key) && (semantic.isBlank() || names.add(semantic))
    }
}

internal fun homeQuickTiles(
    recents: List<ShelfItem>,
    songCandidates: List<Song>,
    collections: List<ShelfItem>,
): List<HomeQuickTile> {
    val ids = hashSetOf<String>()
    val names = hashSetOf<String>()
    val result = ArrayList<HomeQuickTile>(9)
    fun add(tile: HomeQuickTile) {
        val key = tile.song?.let(::homeSongKey) ?: homeShelfItemKey(tile.item)
        val semantic = IntelligenceFeedRanker.normalizedTrackKey(
            tile.item.title, tile.song?.artist ?: tile.item.artist ?: tile.item.subtitle,
        )
        if (result.size < 9 && key.isNotBlank() && key !in ids &&
            (semantic.isBlank() || semantic !in names)
        ) {
            ids.add(key)
            if (semantic.isNotBlank()) names.add(semantic)
            result.add(tile)
        }
    }
    recents.forEach { add(HomeQuickTile(it)) }
    songCandidates.forEach { song ->
        add(HomeQuickTile(
            ShelfItem(song.title, song.artist, song.thumbnailUrl, song.videoId, null, song.isVideo),
            song,
        ))
    }
    collections.forEach { add(HomeQuickTile(it)) }
    return result
}

/** Stable local calendar day; no network request, and recompute after resume/midnight. */
@Composable
internal fun rememberHomeDiscoveryDay(): Long {
    val day by produceState(LocalDate.now().toEpochDay()) {
        while (true) {
            value = LocalDate.now().toEpochDay()
            delay(60_000L)
        }
    }
    return day
}

/** Mix from the already-ranked feed. Prefer unheard tracks, rotate within the
 * bounded candidate set by date, and avoid one artist dominating the mix. */
internal fun buildHomeDailyMix(
    day: Long,
    candidates: List<Song>,
    known: Set<String>,
    online: Boolean,
    hideVideos: Boolean,
): List<Song> {
    val pool = homePlayableSongs(candidates, online, hideVideos).take(90)
    val fresh = pool.filter { homeSongKey(it) !in known }
    val preferred = if (fresh.size >= 4) fresh else pool
    // Sort the bounded candidate set so transient provider order cannot reshuffle
    // the entire daily mix every time the same items are fetched.
    val rotated = preferred.take(60).sortedBy(::homeSongKey).shuffled(Random(day))
    val counts = mutableMapOf<String, Int>()
    val diverse = rotated.filter { song ->
        val artist = song.artist.trim().lowercase()
        val n = counts.getOrDefault(artist, 0)
        if (n >= 2) false else { counts[artist] = n + 1; true }
    }
    return (diverse + rotated).distinctBy(::homeSongKey).take(24)
}

/** One spacious original editorial banner, with a theme-aware fallback and
 * guaranteed contrast over any cover. Uses the existing artwork pipeline. */
@Composable
internal fun HomeEditorialFeatureCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    play: Boolean = false,
) {
    val shape = CompactShapes.ExtraLarge
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val hasArtwork = !artworkUrl.isNullOrBlank()
    val minCardHeight = (152f * LocalDensity.current.fontScale.coerceIn(1f, 2f)).dp
    val fg = if (hasArtwork) Color.White else MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier.fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .heightIn(min = minCardHeight)
            .aspectRatio(1.82f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(surface, accent.copy(alpha = 0.25f), surface)))
            .thumbnailBorder(shape)
            .pressScale()
            .clickable(onClick = onClick),
    ) {
        if (hasArtwork) {
            AsyncImage(
                model = artworkUrl.artworkAt(CARD_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.14f), Color.Black.copy(alpha = 0.86f))),
            ))
        }
        Row(
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = fg, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = fg.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (play) {
                Box(
                    Modifier.size(46.dp).clip(CompactShapes.ExtraLarge)
                        .background(if (hasArtwork) Color.White else accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null,
                        tint = if (hasArtwork) Color.Black else MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}
