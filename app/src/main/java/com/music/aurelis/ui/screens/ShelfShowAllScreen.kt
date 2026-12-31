// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.music.aurelis.R
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.ui.components.CompactTrackRow
import com.music.aurelis.ui.components.CompactCatalog
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactSquareCard

/**
 * Shared by ArtistShelf and ShelfShowAll. Each visit owns its grid position.
 */
@Composable
fun ShelfShowAllPage(
    shelf: HomeShelf,
    gridState: LazyGridState,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    rankedTracks: List<Song> = emptyList(),
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    onRankClick: (Int) -> Unit = {},
) {
    val current = playingRowMatcher(rankedTracks, currentSong)
    val podcasts = shelf.title == stringResource(R.string.library_podcasts)
    LazyVerticalGrid(
        columns = if (podcasts && LocalDensity.current.fontScale <= 1.3f) GridCells.Fixed(2) else GridCells.Adaptive(140.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)),
        state = gridState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = CompactSpacing.PageMargin,
            end = CompactSpacing.PageMargin,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (podcasts) 12.dp else if (rankedTracks.isEmpty()) 20.dp else 4.dp),
    ) {
        item(key = "heading", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = shelf.title,
                style = if (podcasts) MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                ) else CompactCatalog.pageTitle,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (shelf.items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                CompactEmptyCard(title = stringResource(R.string.compact_library_empty_category))
            }
        }
        if (rankedTracks.isNotEmpty()) {
            items(
                count = rankedTracks.size,
                key = { "rank:$it" },
                span = { GridItemSpan(maxLineSpan) },
            ) { index ->
                val song = rankedTracks[index]
                CompactTrackRow(
                    song = song,
                    rankNumber = index + 1,
                    isCurrent = current(song),
                    isPlaying = isPlaying && current(song),
                    showDuration = false,
                    onClick = { onRankClick(index) },
                    onMoreClick = { onItemLongPress?.invoke(shelf.items[index]) },
                )
            }
        } else items(count = shelf.items.size, key = { index -> "shelf:$index" }) { index ->
            val item = shelf.items[index]
            CatalogShelfCard(
                item = item,
                onClick = { onItemClick(item) },
                onLongPress = onItemLongPress?.let { hold -> { hold(item) } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun CatalogShelfCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier,
) {
    if (item.isVideo) {
        VideoShelfCard(item = item, onClick = onClick, onLongPress = onLongPress, modifier = modifier)
    } else {
        val artist = item.browseId?.startsWith("UC") == true
        CompactSquareCard(
            title = item.title,
            subtitle = item.subtitle,
            artworkUrl = item.thumbnailUrl,
            isCircular = artist,
            fallbackIcon = if (artist) Icons.Rounded.Person else Icons.Rounded.MusicNote,
            onClick = onClick,
            onLongPress = onLongPress,
            modifier = modifier,
        )
    }
}
