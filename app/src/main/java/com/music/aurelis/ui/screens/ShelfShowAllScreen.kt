// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.ui.components.CompactSquareCard

/**
 * Every card of a Home or Explore shelf, as a grid of squares. This is where a
 * section's chevron leads: the shelf shows a handful in a row, this shows all.
 */
@Composable
fun ShelfShowAllPage(
    shelf: HomeShelf,
    gridState: LazyGridState,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 140.dp),
        state = gridState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(
            count = shelf.items.size,
            key = { index -> "shelf:${shelf.title}:$index" },
        ) { index ->
            val item = shelf.items[index]
            CompactSquareCard(
                title = item.title,
                subtitle = item.subtitle,
                artworkUrl = item.thumbnailUrl,
                onClick = { onItemClick(item) },
                onLongPress = { onItemLongPress(item) },
            )
        }
    }
}
