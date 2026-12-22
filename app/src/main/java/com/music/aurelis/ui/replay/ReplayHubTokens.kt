// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared geometry tokens for the Aurelis Replay Compose hub.
 * Theme-adaptive colors live in [ReplayColorTokens].
 */
internal object ReplayHubTokens {
    val RADIUS_SM: Dp = 8.dp
    val RADIUS_MD: Dp = 12.dp
    val RADIUS_LG: Dp = 16.dp
    val RADIUS_XL: Dp = 20.dp
    val RADIUS_HERO: Dp = 28.dp
    val RADIUS_SUMMARY: Dp = 32.dp

    val MIN_TEXT_SIZE: TextUnit = 11.sp
}
