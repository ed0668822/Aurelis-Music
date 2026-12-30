// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.data.radio

import com.music.aurelis.data.model.KeyedMix
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState

/** Combined UI state for the Radio surface (YouTube Music mixes and live Radio Browser stations). */
data class RadioUi(
    val mixes: UiState<List<KeyedMix>> = UiState.Loading,
    val liveFeatured: List<Song> = emptyList(),
    val liveByGenre: Map<RadioGenre, List<Song>> = emptyMap(),
    val selectedGenre: RadioGenre? = null,
    val browserId: String? = null,
    val genreError: String? = null,
    val liveLoading: Boolean = false,
    val genreLoading: Boolean = false,
    val error: String? = null,
    val offline: Boolean = false,
    val likedMixArtworks: List<String> = emptyList(),
    val recentMixArtworks: List<String> = emptyList(),
    val cachedMixArtworks: List<String> = emptyList(),
) {
    val isRadioBrowserEnabled: Boolean get() = browserId != null
}
