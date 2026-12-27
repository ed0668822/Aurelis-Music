// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.navigation

import com.music.aurelis.data.model.Song
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.ReplayMemoryTrimLevel
import com.music.aurelis.ui.replay.v2.data.ReplayQuery
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import java.time.YearMonth

enum class ReplaySurface {
    STORIES,
    DASHBOARD,
}

enum class ReplayModal {
    NONE,
    EXPORT_PREVIEW,
}

enum class ReplayActionErrorReason {
    NO_PLAYABLE_TRACKS,
    EMPTY_SNAPSHOT,
}

sealed interface ReplayError {
    val recoverable: Boolean

    data class DataLoadFailed(
        val message: String,
        override val recoverable: Boolean = true,
    ) : ReplayError

    data class ActionUnavailable(
        val reason: ReplayActionErrorReason,
        override val recoverable: Boolean = true,
    ) : ReplayError
}

/** Single semantic state emitted to Replay v2 UI; never updated per animation frame. */
data class ReplayUiState(
    val snapshot: ReplaySnapshot? = null,
    val scenes: List<SceneSpec> = emptyList(),
    val sceneId: String? = null,
    val surface: ReplaySurface = ReplaySurface.STORIES,
    val paused: Boolean = false,
    val loading: Boolean = true,
    val error: ReplayError? = null,
    val selectedPeriod: ReplayPeriod = ReplayPeriod.THIS_YEAR,
    val query: ReplayQuery? = null,
    val modal: ReplayModal = ReplayModal.NONE,
    val modalOriginSurface: ReplaySurface = ReplaySurface.STORIES,
    val empty: Boolean = false,
    val restoredElapsedMs: Long = 0L,
    val sceneTransitionNonce: Long = 0L,
) {
    val activeSceneIndex: Int
        get() {
            val id = sceneId ?: return -1
            return scenes.indexOfFirst { it.id == id }
        }

    val activeScene: SceneSpec?
        get() = activeSceneIndex.takeIf { it >= 0 }?.let { scenes[it] }

    val canPlayTop: Boolean
        get() = snapshot?.playableTracks?.isNotEmpty() == true

    val canSavePlaylist: Boolean
        get() = snapshot?.playableTracks?.isNotEmpty() == true
}

sealed interface ReplayIntent {
    data object Enter : ReplayIntent

    data class SelectPeriod(
        val period: ReplayPeriod,
        val targetMonth: YearMonth? = null,
        val targetYear: Int? = null,
    ) : ReplayIntent

    data object Next : ReplayIntent
    data object Previous : ReplayIntent
    data object Pause : ReplayIntent
    data object Resume : ReplayIntent
    data object OpenDashboard : ReplayIntent
    data object CloseDashboard : ReplayIntent
    data object StartStory : ReplayIntent
    data object Export : ReplayIntent
    data object CloseExport : ReplayIntent
    data object SavePlaylist : ReplayIntent
    data object PlayTop : ReplayIntent
    data object Retry : ReplayIntent
    data object BackPressed : ReplayIntent
    data object Close : ReplayIntent
    data object OnAppBackgrounded : ReplayIntent
    data class OnMemoryTrim(val level: ReplayMemoryTrimLevel) : ReplayIntent
}

sealed interface ReplayEffect {
    data object NavigateBack : ReplayEffect
    data class PlayTracks(val songs: List<Song>, val sourcePeriod: ReplayPeriod) : ReplayEffect
    data class SavePlaylistRequested(val songs: List<Song>, val periodKey: String) : ReplayEffect
    data class OpenExportRequested(val snapshotKey: String, val snapshotSignature: String) : ReplayEffect
    data class ActionRejected(val reason: ReplayActionErrorReason) : ReplayEffect
}
