// SPDX-FileCopyrightText: 2026 Aurelis

package com.music.aurelis.ui.player

internal fun playerViewportTravelDp(previousLandscape: Boolean, landscape: Boolean, reduced: Boolean): Float =
    when {
        reduced || previousLandscape == landscape -> 0f
        landscape -> 24f
        else -> -24f
    }
