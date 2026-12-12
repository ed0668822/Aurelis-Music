// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import androidx.media3.common.Player
import com.music.aurelis.playback.EqCurve
import com.music.aurelis.ui.Aui2CommandFeedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    fun registerSearchBinding(
        scope: CoroutineScope,
        onSearch: (query: String, localOnly: Boolean) -> Unit,
    ) {
        Aui2ToolExecutor.updateBindings { current ->
            current.copy(
                onSearchQuery = { call ->
                    val localOnly = call.scope == SearchScope.LOCAL
                    scope.launch { onSearch(call.query, localOnly) }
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

/**
 * Presentation-safe state holder for dispatching natural-language commands from [Aui2CommandSheet].
 */
internal class Aui2CommandController(
    private val scope: CoroutineScope,
) {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _feedback = MutableStateFlow<Aui2CommandFeedback?>(null)
    val feedback: StateFlow<Aui2CommandFeedback?> = _feedback.asStateFlow()

    fun dispatch(
        context: Context,
        prompt: String,
        contextTrackId: String? = null,
        nextTrackId: String? = null,
        pcm16kProvider: (suspend (String) -> FloatArray)? = null,
    ) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty() || _busy.value) return
        scope.launch {
            _busy.value = true
            try {
                val app = context.applicationContext
                val cachedTags = contextTrackId
                    ?.let(AurelisUnifiedIntelligence::metadataForTrack)
                    ?.musicnnTags
                    .orEmpty()
                val needsLyricsPcm = trimmed.contains("letra", ignoreCase = true) ||
                    trimmed.contains("lyrics", ignoreCase = true) ||
                    trimmed.contains("transcrib", ignoreCase = true)
                val pcm16k = if (needsLyricsPcm && contextTrackId != null && pcm16kProvider != null) {
                    runCatching { pcm16kProvider(contextTrackId) }.getOrDefault(FloatArray(0))
                } else {
                    FloatArray(0)
                }
                val result = AurelisUnifiedIntelligence.dispatchCommand(
                    context = app,
                    prompt = trimmed,
                    execContext = Aui2ExecutionContext(
                        context = app,
                        musicnnTags = cachedTags,
                        pcm16kForLyrics = pcm16k,
                    ),
                    contextTrackId = contextTrackId,
                    nextTrackId = nextTrackId,
                )
                _feedback.value = Aui2CommandFeedback(
                    executed = result.executed,
                    detail = result.detail,
                    toolName = result.decision.call.tool.wireName,
                    backend = result.decision.backend,
                    latencyMs = result.decision.latencyMs,
                )
            } finally {
                _busy.value = false
            }
        }
    }

    fun clearFeedback() {
        _feedback.value = null
    }
}
