// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.TopPicks
import com.music.aurelis.data.listentogether.ListenTogether
import com.music.aurelis.playback.isPartyDeviceFile
import com.music.aurelis.playback.toPartyTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun ListenTogether.State.roomMoodIssue(): Int? = when {
    !inParty -> R.string.listen_together_mood_room_ended
    controlsLocked -> R.string.listen_together_host_only_notice
    connection != ListenTogether.Connection.LIVE -> R.string.listen_together_reconnecting
    queue.seq != playback.queueSeq -> R.string.listen_together_mood_queue_sync
    availableQueueSlots == 0 -> R.string.listen_together_mood_queue_full
    else -> null
}

@Composable
internal fun RoomMoodScreen(roomCode: String, memberId: String, contentPadding: PaddingValues) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val room by ListenTogether.state.collectAsStateWithLifecycle()
    var loadingMood by remember(roomCode, memberId) { mutableStateOf<String?>(null) }
    var feedback by remember(roomCode, memberId) { mutableStateOf<String?>(null) }
    var failed by remember(roomCode, memberId) { mutableStateOf(false) }

    fun ListenTogether.State.matchesRoom() = code == roomCode && you?.memberId == memberId

    fun ListenTogether.State.selectionIssue(): Int? =
        if (matchesRoom()) roomMoodIssue() else R.string.listen_together_mood_room_ended

    fun showError(resource: Int) {
        feedback = resources.getString(resource)
        failed = true
    }

    val issue = room.selectionIssue()
    MoodGridPage(
        gridState = rememberLazyGridState(),
        contentPadding = contentPadding,
        enabled = issue == null && loadingMood == null,
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.listen_together_mood_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
                when {
                    loadingMood != null -> {
                        Text(
                            stringResource(R.string.listen_together_mood_loading, loadingMood.orEmpty()),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    issue != null -> Text(
                        stringResource(issue),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    else -> feedback?.let {
                        Text(
                            it,
                            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        onClick = selectMood@{ mood, label ->
            if (loadingMood != null || ListenTogether.state.value.selectionIssue() != null) return@selectMood
            loadingMood = label
            feedback = null
            scope.launch {
                try {
                    val songs = withTimeoutOrNull(20_000L) {
                        TopPicks.queue(TopPicks.moodStation(mood)).getOrNull()
                    }.orEmpty()
                    val current = ListenTogether.state.value
                    current.selectionIssue()?.let {
                        showError(it)
                        return@launch
                    }
                    if (songs.isEmpty()) {
                        showError(R.string.couldnt_load_tracks)
                        return@launch
                    }
                    val queuedIds = current.queue.items.mapTo(mutableSetOf()) { it.videoId }
                    current.playback.track?.let { queuedIds.add(it.videoId) }
                    val tracks = songs.asSequence()
                        .filterNot { it.videoId.isBlank() || it.videoId.isPartyDeviceFile() || it.videoId in queuedIds }
                        .distinctBy { it.videoId }
                        .take(current.availableQueueSlots)
                        .map { it.toPartyTrack(0L) }
                        .toList()
                    if (tracks.isEmpty()) {
                        showError(R.string.listen_together_mood_no_new_tracks)
                        return@launch
                    }
                    ListenTogether.queueAdd(tracks, playNext = true)
                    val firstAddedId = tracks.first().videoId
                    val observed = withTimeoutOrNull(8_000L) {
                        ListenTogether.state.first { updated ->
                            !updated.matchesRoom() || (
                                updated.queue.seq > current.queue.seq &&
                                    updated.queue.items.any { it.videoId == firstAddedId }
                            )
                        }
                    }
                    when {
                        observed == null -> showError(R.string.listen_together_mood_unconfirmed)
                        !observed.matchesRoom() -> showError(R.string.listen_together_mood_room_ended)
                        else -> {
                            failed = false
                            feedback = resources.getString(R.string.listen_together_mood_added, label)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    showError(R.string.couldnt_load_tracks)
                } finally {
                    loadingMood = null
                }
            }
        },
    )
}
