// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Default-argument overload for [CompactSkeletonRow] matching the standard 144.dp / 3-card
 * placeholder layout used across compact search and discovery loading states.
 */
@Composable
fun CompactSkeletonRow(
    modifier: Modifier = Modifier,
) {
    CompactSkeletonRow(
        cardWidth = 144.dp,
        count = 3,
        modifier = modifier,
    )
}
