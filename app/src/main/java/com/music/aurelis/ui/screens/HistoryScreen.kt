// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import com.music.aurelis.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.ui.components.MessageState
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.components.SearchField
import com.music.aurelis.ui.components.songListSkeleton

/**
 * What the account has been listening to, most recent first.
 *
 * A grid of square covers, three to a row, rather than a page with a header: no single cover stands for a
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
    contentPadding: PaddingValues,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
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
                    actionLabel = stringResource(R.string.try_again),
                    onAction = onRetry,
                )
            }

            is UiState.Success -> {
                val songs = state.data
                if (songs.isEmpty()) {
                    item(key = "history:empty") {
                        MessageState(message = stringResource(R.string.history_empty))
                    }
                } else {
                    item(key = "history:search") {
                        SearchField(
                            query = query,
                            onQueryChange = { query = it },
                            onSubmit = {},
                            placeholder = stringResource(R.string.search_hint),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                    if (visibleSongs.isEmpty()) {
                        item(key = "history:no_results") {
                            MessageState(message = stringResource(R.string.no_results))
                        }
                    } else {
                        // Rows of square covers, three to a row. The rows are what the lazy
                        // list keys on, so the list keeps its LazyListState and its scroll
                        // position when the user comes back from a song.
                        val rows = visibleSongs.withIndex().chunked(HISTORY_COLUMNS)
                        items(
                            count = rows.size,
                            key = { row -> "history:row:${rows[row].first().index}" },
                        ) { rowIndex ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                                // A short last row keeps its covers the same size as the rest.
                                repeat(HISTORY_COLUMNS - rows[rowIndex].size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val HISTORY_COLUMNS = 3
