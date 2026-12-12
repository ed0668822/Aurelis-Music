// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.aurelis.R
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.LearnedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat

private data class TastesPalette(
    val like: Color,
    val likeContainer: Color,
    val onLikeContainer: Color,
    val dislike: Color,
    val dislikeContainer: Color,
    val onDislikeContainer: Color,
    val skip: Color,
    val skipContainer: Color,
    val onSkipContainer: Color,
)

@Composable
private fun rememberTastesPalette(): TastesPalette {
    val exec = rememberExecutivePalette()
    return TastesPalette(
        like = exec.ok,
        likeContainer = exec.okContainer,
        onLikeContainer = exec.onOkContainer,
        dislike = exec.fail,
        dislikeContainer = exec.failContainer,
        onDislikeContainer = exec.onFailContainer,
        skip = exec.review,
        skipContainer = exec.reviewContainer,
        onSkipContainer = exec.onReviewContainer,
    )
}

private fun trackMonogram(title: String?, artist: String): String {
    val source = title?.takeIf { it.isNotBlank() } ?: artist
    return source.trim()
        .split(Regex("\\s+"))
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercase() }
        .joinToString("")
        .ifBlank { "♪" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioMemoryExplorer(snapshot: IntelligenceSnapshot) {
    var open by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<IntelligenceMemory.MemoryUndo?>(null) }
    var pending by remember { mutableStateOf<Pair<Set<String>, Long>?>(null) }
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val numberFmt = remember(locale) { NumberFormat.getIntegerInstance(locale) }

    SettingsRow(
        title = stringResource(R.string.studio_panel_review_tastes),
        value = if (snapshot.tracks.isNotEmpty()) numberFmt.format(snapshot.tracks.size) else null,
        onClick = { open = true },
    )
    if (!open) return

    val colors = MaterialTheme.colorScheme
    val palette = rememberTastesPalette()
    val selected = selectedId?.let(snapshot.tracks::get)
    val filterCounts = remember(snapshot.tracks) {
        val values = snapshot.tracks.values
        listOf(
            values.size,
            values.count { it.rating == 1 },
            values.count { it.rating == -1 },
            values.count { it.skips > 0 },
            values.count { it.plays > 0 },
        )
    }
    val rows = remember(snapshot.tracks, query, filter) {
        val search = query.trim()
        val matching = snapshot.tracks.entries.filter { (_, track) ->
            (search.isEmpty() || track.title?.contains(search, ignoreCase = true) == true ||
                track.artist.contains(search, ignoreCase = true) ||
                track.album?.contains(search, ignoreCase = true) == true) &&
                when (filter) {
                    1 -> track.rating == 1
                    2 -> track.rating == -1
                    3 -> track.skips > 0
                    4 -> track.plays > 0
                    else -> true
                }
        }
        if (filter == 4) matching.sortedByDescending { it.value.plays }
        else matching.sortedByDescending { it.value.last }
    }
    fun edit(keys: Set<String>, rating: Int?, expectedRevision: Long = snapshot.revision) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            undo = withContext(Dispatchers.IO) { IntelligenceMemory.editSelection(keys, rating, expectedRevision) }
            failed = undo == null
            busy = false
            selectedId = null
            pending = null
        }
    }
    fun close() {
        if (!busy) {
            if (selectedId != null) selectedId = null else {
                open = false
                undo = null
                pending = null
                failed = false
            }
        }
    }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceContainer)
                            .border(1.dp, colors.outlineVariant.copy(alpha = 0.7f), CircleShape)
                            .clickable(enabled = !busy, role = Role.Button, onClick = { close() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (selected != null) Icons.Rounded.ChevronLeft else Icons.Rounded.Close,
                            contentDescription = stringResource(if (selected != null) R.string.back else R.string.close),
                            tint = colors.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.secondaryContainer)
                            .border(1.dp, colors.secondary.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = colors.secondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            stringResource(R.string.studio_panel_review_tastes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stringResource(R.string.studio_refine_preferences_detail),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (selected == null && snapshot.tracks.isNotEmpty()) {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(colors.secondaryContainer)
                                .border(1.dp, colors.secondary.copy(alpha = 0.25f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                numberFmt.format(rows.size),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = colors.secondary,
                            )
                        }
                    }
                }

                if (selected == null && snapshot.tracks.isNotEmpty()) {
                    val exec = rememberExecutivePalette()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(exec.cardInner)
                            .border(1.dp, exec.cardBorder, RoundedCornerShape(18.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.ai_exec_taste_balance),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                            )
                            Text(
                                stringResource(R.string.ai_exec_taste_total_tracks, numberFmt.format(snapshot.tracks.size)),
                                style = MaterialTheme.typography.labelSmall,
                                color = exec.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        ExecutiveTasteBalanceBar(
                            likedCount = filterCounts[1],
                            playedCount = filterCounts[4],
                            skippedCount = filterCounts[3],
                            likedLabel = stringResource(R.string.ai_exec_taste_liked),
                            playedLabel = stringResource(R.string.ai_exec_taste_played),
                            skippedLabel = stringResource(R.string.ai_exec_taste_skipped),
                            reduceMotion = false,
                        )
                    }
                }

                if (failed) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.errorContainer.copy(alpha = 0.7f))
                            .border(1.dp, colors.error.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Error, null, tint = colors.error, modifier = Modifier.size(18.dp))
                        Text(
                            stringResource(R.string.studio_edit_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onErrorContainer,
                        )
                    }
                }

                undo?.let { token ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.secondaryContainer.copy(alpha = 0.65f))
                            .border(1.dp, colors.secondary.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Undo, null, tint = colors.secondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    failed = !withContext(Dispatchers.IO) { IntelligenceMemory.undoSelection(token) }
                                    undo = null
                                    busy = false
                                }
                            },
                        ) {
                            Text(
                                stringResource(R.string.queue_undo_action),
                                color = colors.secondary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                if (selected == null) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.search), color = colors.onSurfaceVariant) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.clear),
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceContainerLow,
                            unfocusedContainerColor = colors.surfaceContainerLow,
                            focusedBorderColor = colors.secondary,
                            unfocusedBorderColor = colors.outlineVariant.copy(alpha = 0.65f),
                        ),
                    )

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val chipSpecs = listOf(
                            Triple(R.string.show_all, null, colors.secondary to colors.secondaryContainer),
                            Triple(R.string.like, Icons.Rounded.ThumbUp, palette.like to palette.likeContainer),
                            Triple(R.string.dislike, Icons.Rounded.ThumbDown, palette.dislike to palette.dislikeContainer),
                            Triple(R.string.studio_memory_skipped, Icons.Rounded.SkipNext, palette.skip to palette.skipContainer),
                            Triple(R.string.studio_memory_most_played, Icons.Rounded.TrendingUp, colors.secondary to colors.secondaryContainer),
                        )
                        chipSpecs.forEachIndexed { i, (labelRes, icon, tintPair) ->
                            val isSelected = filter == i
                            val count = filterCounts[i]
                            val (accent, container) = tintPair
                            val chipShape = RoundedCornerShape(12.dp)
                            Row(
                                Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(chipShape)
                                    .background(if (isSelected) container else colors.surfaceContainerLow)
                                    .border(
                                        1.dp,
                                        if (isSelected) accent.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.6f),
                                        chipShape,
                                    )
                                    .selectable(selected = isSelected, role = Role.Tab, onClick = { filter = i })
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (icon != null) {
                                    Icon(
                                        icon,
                                        contentDescription = null,
                                        tint = if (isSelected) accent else colors.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    stringResource(labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) accent else colors.onSurface,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                                if (count > 0) {
                                    Text(
                                        numberFmt.format(count),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = if (isSelected) accent.copy(alpha = 0.9f) else colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (rows.isEmpty()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.surfaceContainer)
                                .border(1.dp, colors.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(colors.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (snapshot.tracks.isEmpty()) Icons.Rounded.FavoriteBorder else Icons.Rounded.SearchOff,
                                    contentDescription = null,
                                    tint = colors.secondary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Text(
                                stringResource(
                                    if (snapshot.tracks.isEmpty()) R.string.studio_panel_empty_tastes else R.string.no_results,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            items(rows, key = { it.key }) { (id, track) ->
                                TasteTrackCard(
                                    track = track,
                                    palette = palette,
                                    numberFmt = numberFmt,
                                    enabled = !busy,
                                    onClick = { selectedId = id },
                                )
                            }
                        }
                    }
                } else {
                    val id = selectedId
                    val acousticTag = selected.acoustic?.tagLabels?.firstOrNull()?.takeIf { it.isNotBlank() }
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val heroShape = RoundedCornerShape(20.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(heroShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(colors.secondaryContainer.copy(alpha = 0.6f), colors.surfaceContainer),
                                    ),
                                )
                                .border(1.dp, colors.secondary.copy(alpha = 0.25f), heroShape)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                TasteMonogramBadge(track = selected, palette = palette, size = 54)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        selected.title ?: selected.artist,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = listOfNotNull(
                                        selected.artist.takeIf { it.isNotBlank() && it != selected.title },
                                        selected.album?.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (meta.isNotEmpty()) {
                                        Text(
                                            meta,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (selected.rating == 1) {
                                    TastePillBadge(
                                        label = stringResource(R.string.like),
                                        icon = Icons.Rounded.ThumbUp,
                                        container = palette.likeContainer,
                                        content = palette.onLikeContainer,
                                        iconTint = palette.like,
                                    )
                                } else if (selected.rating == -1) {
                                    TastePillBadge(
                                        label = stringResource(R.string.dislike),
                                        icon = Icons.Rounded.ThumbDown,
                                        container = palette.dislikeContainer,
                                        content = palette.onDislikeContainer,
                                        iconTint = palette.dislike,
                                    )
                                }
                                if (selected.plays > 0) {
                                    TastePillBadge(
                                        label = stringResource(R.string.studio_v3_play_count, numberFmt.format(selected.plays)),
                                        icon = null,
                                        container = colors.surfaceContainerLow,
                                        content = colors.onSurfaceVariant,
                                        iconTint = colors.onSurfaceVariant,
                                    )
                                }
                                if (selected.skips > 0) {
                                    TastePillBadge(
                                        label = "${stringResource(R.string.studio_memory_skipped)} · ${numberFmt.format(selected.skips)}",
                                        icon = Icons.Rounded.SkipNext,
                                        container = palette.skipContainer.copy(alpha = 0.7f),
                                        content = palette.onSkipContainer,
                                        iconTint = palette.skip,
                                    )
                                }
                                if (acousticTag != null) {
                                    TastePillBadge(
                                        label = acousticTag,
                                        icon = Icons.Rounded.GraphicEq,
                                        container = colors.surfaceContainerLow,
                                        content = colors.secondary,
                                        iconTint = colors.secondary,
                                    )
                                }
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TasteActionTile(
                                label = stringResource(R.string.like),
                                icon = Icons.Rounded.ThumbUp,
                                active = selected.rating == 1,
                                enabled = !busy && selected.rating != 1,
                                accent = palette.like,
                                activeContainer = palette.likeContainer,
                                modifier = Modifier.weight(1f),
                                onClick = { id?.let { edit(setOf(it), 1) } },
                            )
                            TasteActionTile(
                                label = stringResource(R.string.dislike),
                                icon = Icons.Rounded.ThumbDown,
                                active = selected.rating == -1,
                                enabled = !busy && selected.rating != -1,
                                accent = palette.dislike,
                                activeContainer = palette.dislikeContainer,
                                modifier = Modifier.weight(1f),
                                onClick = { id?.let { edit(setOf(it), -1) } },
                            )
                            TasteActionTile(
                                label = stringResource(R.string.clear),
                                icon = Icons.Rounded.RestartAlt,
                                active = false,
                                enabled = !busy && selected.rating != 0,
                                accent = colors.secondary,
                                activeContainer = colors.secondaryContainer,
                                modifier = Modifier.weight(1f),
                                onClick = { id?.let { edit(setOf(it), 0) } },
                            )
                        }

                        val cardShape = RoundedCornerShape(20.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .background(colors.surfaceContainer)
                                .border(1.dp, colors.outlineVariant.copy(alpha = 0.65f), cardShape),
                        ) {
                            TasteForgetRow(
                                icon = Icons.Rounded.DeleteOutline,
                                title = stringResource(R.string.studio_forget),
                                subtitle = null,
                                enabled = !busy,
                                onClick = { id?.let { pending = setOf(it) to snapshot.revision } },
                            )
                            if (selected.artist.isNotBlank()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = colors.outlineVariant.copy(alpha = 0.5f),
                                )
                                TasteForgetRow(
                                    icon = Icons.Rounded.DeleteSweep,
                                    title = stringResource(R.string.studio_forget_artist),
                                    subtitle = selected.artist,
                                    enabled = !busy,
                                    onClick = {
                                        pending = snapshot.tracks.filterValues {
                                            it.artist.equals(selected.artist, true)
                                        }.keys.toSet() to snapshot.revision
                                    },
                                )
                            }
                            if (!selected.album.isNullOrBlank()) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = colors.outlineVariant.copy(alpha = 0.5f),
                                )
                                TasteForgetRow(
                                    icon = Icons.Rounded.Album,
                                    title = stringResource(R.string.studio_forget_album),
                                    subtitle = selected.album,
                                    enabled = !busy,
                                    onClick = {
                                        pending = snapshot.tracks.filterValues {
                                            it.artist.equals(selected.artist, true) && it.album.equals(selected.album, true)
                                        }.keys.toSet() to snapshot.revision
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    pending?.let { (keys, revision) ->
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            title = { Text(stringResource(R.string.studio_forget)) },
            text = { Text(stringResource(R.string.studio_forget_confirm, keys.size)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { edit(keys, null, revision) }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pending = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun TasteMonogramBadge(track: LearnedTrack, palette: TastesPalette, size: Int) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val bg = when (track.rating) {
        1 -> palette.likeContainer
        -1 -> palette.dislikeContainer
        else -> colors.secondaryContainer
    }
    val fg = when (track.rating) {
        1 -> palette.like
        -1 -> palette.dislike
        else -> colors.secondary
    }
    Box(
        Modifier
            .size(size.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.25f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            trackMonogram(track.title, track.artist),
            style = if (size >= 50) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun TastePillBadge(
    label: String,
    icon: ImageVector?,
    container: Color,
    content: Color,
    iconTint: Color,
) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(13.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TasteTrackCard(
    track: LearnedTrack,
    palette: TastesPalette,
    numberFmt: NumberFormat,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val borderColor = when (track.rating) {
        1 -> palette.like.copy(alpha = 0.28f)
        -1 -> palette.dislike.copy(alpha = 0.28f)
        else -> colors.outlineVariant.copy(alpha = 0.55f)
    }
    val subtitle = listOfNotNull(
        track.artist.takeIf { track.title != null && it.isNotBlank() },
        track.album?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val tag = track.acoustic?.tagLabels?.firstOrNull()?.takeIf { it.isNotBlank() }
    val statsLine = listOfNotNull(
        if (track.plays > 0) stringResource(R.string.studio_v3_play_count, numberFmt.format(track.plays)) else null,
        if (track.skips > 0) "${stringResource(R.string.studio_memory_skipped)}: ${numberFmt.format(track.skips)}" else null,
        tag,
    ).joinToString(" · ")

    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainer)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TasteMonogramBadge(track = track, palette = palette, size = 42)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                track.title ?: track.artist,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (statsLine.isNotEmpty()) {
                Text(
                    statsLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (track.rating == 1) {
            TastePillBadge(
                label = stringResource(R.string.like),
                icon = Icons.Rounded.ThumbUp,
                container = palette.likeContainer,
                content = palette.onLikeContainer,
                iconTint = palette.like,
            )
        } else if (track.rating == -1) {
            TastePillBadge(
                label = stringResource(R.string.dislike),
                icon = Icons.Rounded.ThumbDown,
                container = palette.dislikeContainer,
                content = palette.onDislikeContainer,
                iconTint = palette.dislike,
            )
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun TasteActionTile(
    label: String,
    icon: ImageVector,
    active: Boolean,
    enabled: Boolean,
    accent: Color,
    activeContainer: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val bg = if (active) activeContainer else colors.surfaceContainer
    val borderColor = if (active) accent.copy(alpha = 0.45f) else colors.outlineVariant.copy(alpha = 0.6f)
    val contentColor = when {
        active -> accent
        enabled -> colors.onSurface
        else -> colors.onSurfaceVariant.copy(alpha = 0.45f)
    }
    Column(
        modifier
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TasteForgetRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.errorContainer.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.error, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp),
        )
    }
}
