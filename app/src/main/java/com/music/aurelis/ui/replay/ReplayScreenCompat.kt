// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ReplayPeriod

/**
 * Compatibility overload for callers (such as [com.music.aurelis.MainActivity]) that pass
 * `onSearchGenre` to [ReplayScreen]. Delegates directly to the Liquid Glass [ReplayScreen].
 */
@Composable
fun ReplayScreen(
    state: ReplayState,
    holder: String,
    onPeriodChange: (ReplayPeriod) -> Unit,
    onOpenStory: (ReplayStoryPage) -> Unit,
    onPlaySong: (Song) -> Unit,
    onOpenArtist: (String?, String) -> Unit,
    onOpenAlbum: (String?, String, String?, String?) -> Unit,
    onShare: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onSearchGenre: (String) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    landingPage: ReplayStoryPage = ReplayStoryPage.INTRO,
    onBackToHome: () -> Unit = {},
) = ReplayScreen(
    state = state,
    holder = holder,
    onPeriodChange = onPeriodChange,
    onOpenStory = onOpenStory,
    onPlaySong = onPlaySong,
    onOpenArtist = onOpenArtist,
    onOpenAlbum = onOpenAlbum,
    onShare = onShare,
    contentPadding = contentPadding,
    modifier = modifier,
    listState = listState,
    landingPage = landingPage,
    onBackToHome = onBackToHome,
)
