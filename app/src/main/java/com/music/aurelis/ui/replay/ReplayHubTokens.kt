// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Apple Music-inspired design tokens for the Aurelis Replay Compose hub.
 */
internal object ReplayHubTokens {
    val BACKGROUND: Color = Color(0xFF000000)
    val SURFACE: Color = Color(0xFF1C1C1E)
    val SURFACE_2: Color = Color(0xFF2C2C2E)
    val SEPARATOR: Color = Color(0xFF38383A)
    val TEXT_PRIMARY: Color = Color.White
    val TEXT_SECONDARY: Color = Color(0xFFEBEBF5).copy(alpha = 0.6f)
    val ACCENT: Color = Color(0xFFFA2D48)

    val RADIUS_SM: Dp = 8.dp
    val RADIUS_MD: Dp = 12.dp
    val RADIUS_LG: Dp = 16.dp
    val RADIUS_XL: Dp = 20.dp

    val MIN_TEXT_SIZE: TextUnit = 11.sp
}
