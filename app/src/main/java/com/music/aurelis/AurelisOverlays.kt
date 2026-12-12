// SPDX-FileCopyrightText: © 2026 Aurelis

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis

import androidx.compose.runtime.Composable

/**
 * Keeps playlist picker sheets in a dedicated composition scope while preserving
 * their position between the track and browse menu hosts.
 */
@Composable
internal fun AurelisPlaylistSheets(content: @Composable () -> Unit) {
    Isolated { content() }
}

/**
 * Global overlays are split into two independently compiled composable slots.
 * Their invocation order is intentional: leading surfaces remain above browse
 * menus, and trailing alerts remain above the rest of the overlay stack.
 */
@Composable
internal fun AurelisGlobalOverlays(
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Isolated {
        leading()
        trailing()
    }
}
