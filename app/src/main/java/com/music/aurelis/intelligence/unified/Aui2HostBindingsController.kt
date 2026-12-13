// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import androidx.media3.common.Player
import com.music.aurelis.data.model.SearchFilter
import com.music.aurelis.playback.EqCurve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Modular host connector for AUI 2.0 (Phase 2).
 *
 * Keeps all PlaybackService, MainViewModel, and DSP binding glue outside the large host files
 * so host surfaces only invoke concise lifecycle registration/teardown hooks.
 */
internal object Aui2HostBindingsController {

    fun registerPlaybackBindings(
        scope: CoroutineScope,
        playerProvider: () -> Player?,
        isShuffleEnabled: () -> Boolean,
        onToggleShuffle: () -> Unit,
        onCycleRepeat: () -> Unit,
        onApplyEqCurve: (EqPresetId, EqCurve) -> Unit,
        onRefreshAutoPlay: () -> Unit,
    ) {
        Aui2ToolExecutor.updateBindings { current ->
            current.copy(
                onPlaybackControl = { call ->
                    if (playerProvider() == null) {
                        false
                    } else {
                        scope.launch {
                            val active = playerProvider() ?: return@launch
                            dispatchPlaybackAction(
                                player = active,
                                action = call.action,
                                isShuffleEnabled = isShuffleEnabled,
                                onToggleShuffle = onToggleShuffle,
                                onCycleRepeat = onCycleRepeat,
                            )
                        }
                        true
                    }
                },
                onApplyEqCurve = { preset, curve ->
                    scope.launch { onApplyEqCurve(preset, curve) }
                    true
                },
                onAutoPlayRefresh = { _ ->
                    if (playerProvider() == null) {
                        false
                    } else {
                        scope.launch { onRefreshAutoPlay() }
                        true
                    }
                },
            )
        }
    }

    fun clearPlaybackBindings() {
        Aui2ToolExecutor.updateBindings { current ->
            current.copy(
                onPlaybackControl = null,
                onApplyEqCurve = null,
                onAutoPlayRefresh = null,
            )
        }
    }

    fun mapScopeToFilter(scope: SearchScope): SearchFilter = when (scope) {
        SearchScope.ALL, SearchScope.LOCAL -> SearchFilter.ALL
        SearchScope.SONGS -> SearchFilter.SONGS
        SearchScope.ALBUMS -> SearchFilter.ALBUMS
        SearchScope.ARTISTS -> SearchFilter.ARTISTS
        SearchScope.PLAYLISTS -> SearchFilter.PLAYLISTS
    }

    fun registerSearchBinding(
        scope: CoroutineScope,
        onSearch: (query: String, localOnly: Boolean) -> Unit,
    ) {
        registerSearchBindingWithFilters(scope) { query, localOnly, _, _ ->
            onSearch(query, localOnly)
        }
    }

    fun registerSearchBindingWithFilters(
        scope: CoroutineScope,
        onSearch: (query: String, localOnly: Boolean, filter: SearchFilter, filters: Map<String, String>) -> Unit,
    ) {
        Aui2ToolExecutor.updateBindings { current ->
            current.copy(
                onSearchQuery = { call ->
                    val localOnly = call.scope == SearchScope.LOCAL
                    val filter = mapScopeToFilter(call.scope)
                    scope.launch { onSearch(call.query, localOnly, filter, call.filters) }
                    true
                },
            )
        }
    }

    fun clearSearchBinding() {
        Aui2ToolExecutor.updateBindings { current ->
            current.copy(onSearchQuery = null)
        }
    }

    internal fun dispatchPlaybackAction(
        player: Player,
        action: PlaybackAction,
        isShuffleEnabled: () -> Boolean,
        onToggleShuffle: () -> Unit,
        onCycleRepeat: () -> Unit,
    ) {
        when (action) {
            PlaybackAction.PLAY, PlaybackAction.RESUME -> player.play()
            PlaybackAction.PAUSE -> player.pause()
            PlaybackAction.NEXT -> {
                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                else player.seekToNext()
            }
            PlaybackAction.PREVIOUS -> {
                if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
                else player.seekToPrevious()
            }
            PlaybackAction.SEEK_START -> player.seekTo(0L)
            PlaybackAction.SHUFFLE_ON -> if (!isShuffleEnabled()) onToggleShuffle()
            PlaybackAction.SHUFFLE_OFF -> if (isShuffleEnabled()) onToggleShuffle()
            PlaybackAction.REPEAT_CYCLE -> onCycleRepeat()
        }
    }
}
