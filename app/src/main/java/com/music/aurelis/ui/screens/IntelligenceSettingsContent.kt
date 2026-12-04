// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.music.aurelis.R
import com.music.aurelis.data.model.QueueTier
import com.music.aurelis.data.model.Song
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.playback.rememberPlayerState
import com.music.aurelis.ui.components.BottomTab
import com.music.aurelis.ui.components.FloatingBottomBar
import com.music.aurelis.ui.components.GlassNavBar
import com.music.aurelis.ui.components.LocalLiquidGlassEnabled
import com.music.aurelis.ui.components.floatingtabbar.FloatingTabBarInlineBehavior
import com.music.aurelis.ui.components.floatingtabbar.rememberFloatingTabBarScrollConnection
import com.music.aurelis.ui.components.isGlassSupported
import dev.chrisbanes.haze.HazeState

internal enum class IntelligenceSettingsPage(val title: Int) {
    ACTIVITY(R.string.activity),
    TASTES(R.string.studio_panel_tastes),
    PREFERENCES(R.string.settings),
    UPCOMING(R.string.studio_panel_upcoming),
    MIXES(R.string.studio_panel_mixes),
    TECHNICAL(R.string.studio_model_technical),
    PLAYBACK_AUTOMIX(R.string.smart_mix_title),
}

@Composable
internal fun IntelligenceHubNavigation(
    selectedPage: IntelligenceSettingsPage?,
    onSelect: (IntelligenceSettingsPage?) -> Unit,
) {
    val destinations = remember {
        listOf(null, IntelligenceSettingsPage.ACTIVITY, IntelligenceSettingsPage.TASTES, IntelligenceSettingsPage.PREFERENCES)
    }
    val overview = stringResource(R.string.studio_refine_overview)
    val activity = stringResource(R.string.activity)
    val tastes = stringResource(R.string.studio_panel_tastes)
    val settings = stringResource(R.string.settings)
    val tabs = remember(overview, activity, tastes, settings) {
        listOf(
            BottomTab(overview, Icons.Rounded.Home),
            BottomTab(activity, Icons.Rounded.GraphicEq),
            BottomTab(tastes, Icons.Rounded.Person),
            BottomTab(settings, Icons.Rounded.Settings),
        )
    }
    val selectedIndex = when (selectedPage) {
        IntelligenceSettingsPage.UPCOMING, IntelligenceSettingsPage.MIXES -> 1
        IntelligenceSettingsPage.PLAYBACK_AUTOMIX -> 3
        else -> destinations.indexOf(selectedPage).coerceAtLeast(0)
    }
    val selectTab: (Int) -> Unit = { index -> onSelect(destinations[index]) }

    if (LocalLiquidGlassEnabled.current && isGlassSupported()) {
        GlassNavBar(
            tabs = tabs,
            selectedIndex = selectedIndex,
            onTabSelected = selectTab,
            scrollConnection = rememberFloatingTabBarScrollConnection(
                inlineBehavior = FloatingTabBarInlineBehavior.Never,
            ),
            song = null,
            isPlaying = false,
            isLoading = false,
            onPlayPause = {},
            onNext = {},
            onPrevious = {},
            onExpand = {},
        )
    } else {
        val haze = remember { HazeState() }
        FloatingBottomBar(tabs = tabs, selectedIndex = selectedIndex, onTabSelected = selectTab, hazeState = haze)
    }
}

@Composable
internal fun studioUpcomingSongs(): List<Song> {
    val player = rememberPlayerState(rememberMediaController())
    val queue = player.queue
    val index = player.queueIndex
    return remember(queue, index) {
        queue.asSequence().drop((index + 1).coerceAtLeast(0))
            .filter { it.queueTier == QueueTier.AUTOPLAY }.toList()
    }
}
