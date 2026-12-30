// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Default-argument overload for [CompactSkeletonRow] matching the standard three-card
 * placeholder layout used across compact search and discovery loading states.
 */
@Composable
fun CompactSkeletonRow(
    modifier: Modifier = Modifier,
) {
    CompactSkeletonRow(
        cardWidth = CompactSpacing.ShelfCardWidth,
        count = 3,
        modifier = modifier,
    )
}
