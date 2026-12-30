// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LibraryViewType

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.appleGlassCard
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.theme.AccentRed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.components.MessageState
import com.music.aurelis.ui.components.ROW_DIVIDER_INSET
import com.music.aurelis.ui.components.SearchField
import com.music.aurelis.ui.components.SongRow
import com.music.aurelis.ui.components.songListSkeleton

/**
 * What the account has been listening to, most recent first.
 *
 * A plain list rather than a page with a header: no single cover stands for a
 * history, and borrowing one — the newest track's, say — would claim the page
 * belonged to it.
 *
 * Tapping a row plays it with the rest of the history behind it, so the list
 * doubles as a queue that has already been approved once. That is the useful
 * reading of a history: not a receipt, but everything worth playing again.
 */
@Composable
fun HistoryScreen(
    state: UiState<List<Song>>,
    listState: LazyListState,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onSongSwipe: (Song) -> Unit,
    onRetry: () -> Unit,
    signedIn: Boolean,
    onSignIn: () -> Unit,
    contentPadding: PaddingValues,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // The list is the default; the grid of square covers is one tap away.
    val asGrid = libraryView("history", LibraryViewType.LIST) == LibraryViewType.GRID
    val trimmedQuery = query.trim()
    val allSongs = (state as? UiState.Success)?.data
    val visibleSongs = remember(allSongs, trimmedQuery) {
        when {
            allSongs == null -> emptyList()
            trimmedQuery.isEmpty() -> allSongs
            else -> allSongs.filter { song ->
                song.title.contains(trimmedQuery, ignoreCase = true) ||
                    song.artist.contains(trimmedQuery, ignoreCase = true) ||
                    (song.albumName?.contains(trimmedQuery, ignoreCase = true) == true)
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        when (state) {
            is UiState.Loading -> songListSkeleton(count = 10, keyPrefix = "skeleton:history")

            is UiState.Error -> item(key = "history:message") {
                MessageState(
                    message = state.message,
                    actionLabel = stringResource(if (signedIn) R.string.try_again else R.string.sign_in),
                    onAction = if (signedIn) onRetry else onSignIn,
                )
            }

            is UiState.Success -> {
                val songs = state.data
                if (songs.isEmpty()) {
                    item(key = "history:empty") {
                        MessageState(
                            message = stringResource(R.string.history_empty),
                            actionLabel = stringResource(R.string.try_again),
                            onAction = onRetry,
                        )
                    }
                } else {
                    item(key = "history:search") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SearchField(
                                query = query,
                                onQueryChange = { query = it },
                                onSubmit = {},
                                placeholder = stringResource(R.string.search_hint),
                                modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .pressScale()
                                    .clip(CircleShape)
                                    .appleGlassCard(CircleShape)
                                    .clickable {
                                        AppSettings.setLibraryView("history",
                                            if (asGrid) LibraryViewType.LIST else LibraryViewType.GRID)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (asGrid) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                                    contentDescription = stringResource(
                                        if (asGrid) R.string.history_show_list else R.string.history_show_grid,
                                    ),
                                    tint = if (asGrid) AccentRed else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    if (visibleSongs.isEmpty()) {
                        item(key = "history:no_results") {
                            MessageState(message = stringResource(R.string.no_results))
                        }
                    } else {
                        if (asGrid) {
                            val rows = visibleSongs.withIndex().chunked(HISTORY_COLUMNS)
                            items(
                                count = rows.size,
                                key = { row -> "history:row:${rows[row].first().index}" },
                            ) { rowIndex ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = CompactSpacing.PageMargin, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                ) {
                                    rows[rowIndex].forEach { (index, song) ->
                                        CompactSquareCard(
                                            title = song.title,
                                            subtitle = song.artist,
                                            artworkUrl = song.thumbnailUrl,
                                            onClick = { onSongClick(visibleSongs, index) },
                                            onLongPress = { onSongLongPress(song) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(HISTORY_COLUMNS - rows[rowIndex].size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        } else {
                        val isCurrentRow = playingRowMatcher(visibleSongs, currentSong)
                        // The videoId alone is not a key here: the feed is deduplicated
                        // on it, but a list keyed on something that could repeat is one
                        // bad response away from a crash. The index makes it total.
                        itemsIndexed(visibleSongs) { index, song ->
                            SongRow(
                                song = song,
                                onClick = { onSongClick(visibleSongs, index) },
                                onLongPress = { onSongLongPress(song) },
                                onSwipeToQueue = { onSongSwipe(song) },
                                isCurrent = isCurrentRow(song),
                                isPlaying = isCurrentRow(song) && isPlaying,
                                searchPlayingStyle = true,
                            )
                            if (index < visibleSongs.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = ROW_DIVIDER_INSET),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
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

/** Keyed on both, for the reason given at the call site. */
private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexed(
    songs: List<Song>,
    row: @Composable (Int, Song) -> Unit,
) = items(
    count = songs.size,
    key = { "${songs[it].videoId}:$it" },
) { index -> row(index, songs[index]) }

private const val HISTORY_COLUMNS = 2
