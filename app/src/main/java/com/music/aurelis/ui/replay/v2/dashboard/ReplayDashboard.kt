// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.model.Song
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.ReplayPeriodSpec
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.navigation.ReplayIntent
import com.music.aurelis.ui.replay.v2.navigation.ReplayUiState
import com.music.aurelis.ui.replay.v2.story.PeriodPill
import com.music.aurelis.ui.replay.v2.story.ReplayEmptyState
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters

/**
 * Scrollable editorial dashboard consuming the exact same [ReplaySnapshot] as [ReplayStoryScreen].
 * Switches cleanly between 1 column on phones and 2 balanced columns on wide/tablet viewports.
 */
@Composable
fun ReplayDashboard(
    state: ReplayUiState,
    palette: ReplayPalette,
    insight: ReplayEditorialInsight?,
    onIntent: (ReplayIntent) -> Unit,
    onPlaySong: (Song) -> Unit,
    onOpenArtist: (id: String?, name: String) -> Unit,
    onOpenAlbum: (id: String?, title: String, artist: String?, art: String?) -> Unit,
    onSearchGenre: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val snapshot = state.snapshot
    val listState = rememberLazyListState()

    if (snapshot == null || state.empty || insight == null) {
        ReplayEmptyState(
            selectedPeriod = state.selectedPeriod,
            palette = palette,
            onSelectPeriod = { onIntent(ReplayIntent.SelectPeriod(it)) },
            onBack = { onIntent(ReplayIntent.CloseDashboard) },
        )
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val isWide = maxWidth >= ReplayLayoutTokens.WideBreakpoint
        val margin = if (isWide) ReplayLayoutTokens.WideMargin else ReplayLayoutTokens.PhoneMargin

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = { onIntent(ReplayIntent.CloseDashboard) },
                        modifier = Modifier.size(ReplayLayoutTokens.MinTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.replay_v2_action_back_to_story),
                            tint = palette.primaryInk,
                        )
                    }
                    Text(
                        text = stringResource(R.string.replay_v2_dashboard_title),
                        color = palette.primaryInk,
                        fontFamily = ReplayTypographyTokens.DisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                    )
                    IconButton(
                        onClick = { onIntent(ReplayIntent.Export) },
                        modifier = Modifier.size(ReplayLayoutTokens.MinTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = stringResource(R.string.replay_v2_action_export),
                            tint = palette.primaryInk,
                        )
                    }
                }
            }

            item(key = "periods") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReplayPeriodSpec.ALL_PERIODS.forEach { period ->
                        PeriodPill(
                            label = ReplayFormatters.formatPeriodLabel(context, period),
                            selected = period == state.selectedPeriod,
                            palette = palette,
                            onClick = { onIntent(ReplayIntent.SelectPeriod(period)) },
                        )
                    }
                }
            }

            item(key = "hero_summary") {
                DashboardModuleCard(
                    title = ReplayFormatters.formatPeriodLabel(context, snapshot.period),
                    palette = palette,
                    coverageBadge = snapshot.totalMs.coverage,
                ) {
                    Text(
                        text = ReplayFormatters.formatDuration(context, snapshot.totalMs.value ?: 0L),
                        color = palette.primaryInk,
                        fontFamily = ReplayTypographyTokens.DisplayFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 44.sp,
                    )
                    val plays = snapshot.plays.value ?: 0L
                    Text(
                        text = if (plays > 0L) {
                            "${context.resources.getQuantityString(R.plurals.replay_v2_plays_count, plays.toInt(), ReplayFormatters.formatCount(plays))} · ${context.resources.getQuantityString(R.plurals.replay_v2_songs_count, snapshot.distinctSongs.coerceAtLeast(1), ReplayFormatters.formatCount(snapshot.distinctSongs.toLong()))}"
                        } else {
                            stringResource(R.string.replay_v2_recorded_only_note)
                        },
                        color = palette.secondaryInk,
                        fontFamily = ReplayTypographyTokens.BodyFamily,
                        fontSize = 14.sp,
                    )
                    if (snapshot.playableTracks.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Button(
                                onClick = { onIntent(ReplayIntent.PlayTop) },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
                                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                                modifier = Modifier.weight(1f).heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.replay_v2_action_play_top), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onIntent(ReplayIntent.SavePlaylist) },
                                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                                modifier = Modifier.weight(1f).heightIn(min = ReplayLayoutTokens.MinTouchTarget),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = palette.primaryInk)
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.replay_v2_save_playlist), color = palette.primaryInk, maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (isWide) {
                item(key = "wide_row_primary") {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (snapshot.tracks.isNotEmpty()) {
                                DashboardModuleCard(stringResource(R.string.replay_v2_section_top_tracks), palette) {
                                    snapshot.tracks.take(15).forEachIndexed { idx, row ->
                                        RankedTrackRow(idx + 1, row, palette, onPlaySong)
                                    }
                                }
                            }
                            if (snapshot.hours.coverage != Coverage.UNAVAILABLE && snapshot.hours.value?.any { it > 0L } == true) {
                                DashboardHoursModule(snapshot, palette)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (snapshot.artists.isNotEmpty()) {
                                DashboardModuleCard(stringResource(R.string.replay_v2_section_top_artists), palette) {
                                    snapshot.artists.take(10).forEachIndexed { idx, row ->
                                        RankedEntityRow(idx + 1, row, true, palette) {
                                            onOpenArtist(row.browseId, row.title)
                                        }
                                    }
                                }
                            }
                            if (snapshot.albums.isNotEmpty()) {
                                DashboardModuleCard(stringResource(R.string.replay_v2_section_top_albums), palette) {
                                    snapshot.albums.take(8).forEachIndexed { idx, row ->
                                        RankedEntityRow(idx + 1, row, false, palette) {
                                            onOpenAlbum(row.browseId, row.title, row.subtitle, row.artworkUrl)
                                        }
                                    }
                                }
                            }
                            if (snapshot.genres.coverage != Coverage.UNAVAILABLE) {
                                DashboardGenresModule(snapshot, palette, onSearchGenre)
                            }
                            DashboardProfileModule(snapshot, insight, palette)
                        }
                    }
                }
            } else {
                if (snapshot.tracks.isNotEmpty()) {
                    item(key = "tracks") {
                        DashboardModuleCard(stringResource(R.string.replay_v2_section_top_tracks), palette) {
                            snapshot.tracks.take(15).forEachIndexed { idx, row ->
                                RankedTrackRow(idx + 1, row, palette, onPlaySong)
                            }
                        }
                    }
                }
                if (snapshot.artists.isNotEmpty()) {
                    item(key = "artists") {
                        DashboardModuleCard(stringResource(R.string.replay_v2_section_top_artists), palette) {
                            snapshot.artists.take(10).forEachIndexed { idx, row ->
                                RankedEntityRow(idx + 1, row, true, palette) {
                                    onOpenArtist(row.browseId, row.title)
                                }
                            }
                        }
                    }
                }
                if (snapshot.albums.isNotEmpty()) {
                    item(key = "albums") {
                        DashboardModuleCard(stringResource(R.string.replay_v2_section_top_albums), palette) {
                            snapshot.albums.take(8).forEachIndexed { idx, row ->
                                RankedEntityRow(idx + 1, row, false, palette) {
                                    onOpenAlbum(row.browseId, row.title, row.subtitle, row.artworkUrl)
                                }
                            }
                        }
                    }
                }
                if (snapshot.genres.coverage != Coverage.UNAVAILABLE) {
                    item(key = "genres") {
                        DashboardGenresModule(snapshot, palette, onSearchGenre)
                    }
                }
                if (snapshot.hours.coverage != Coverage.UNAVAILABLE && snapshot.hours.value?.any { it > 0L } == true) {
                    item(key = "hours") {
                        DashboardHoursModule(snapshot, palette)
                    }
                }
                item(key = "profile") {
                    DashboardProfileModule(snapshot, insight, palette)
                }
            }

            // Conditional highlights (Streak, Comeback, Discovery, Sources).
            val hasHighlights = snapshot.streak.coverage != Coverage.UNAVAILABLE ||
                snapshot.comeback.coverage != Coverage.UNAVAILABLE ||
                snapshot.discovery.coverage != Coverage.UNAVAILABLE ||
                snapshot.source.coverage != Coverage.UNAVAILABLE
            if (hasHighlights) {
                item(key = "highlights") {
                    DashboardModuleCard(stringResource(R.string.replay_v2_lenses_heading), palette) {
                        snapshot.streak.value?.takeIf { snapshot.streak.coverage != Coverage.UNAVAILABLE }?.let { streak ->
                            Text(
                                text = "${stringResource(R.string.replay_v2_moment_best_streak)}: ${context.resources.getQuantityString(R.plurals.replay_v2_days_count, streak.days, streak.days)}",
                                color = palette.primaryInk,
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                                fontSize = 14.sp,
                            )
                        }
                        snapshot.discovery.value?.takeIf { snapshot.discovery.coverage != Coverage.UNAVAILABLE && it.newArtistCount > 0 }?.let { disc ->
                            Text(
                                text = "${stringResource(R.string.replay_v2_lens_discovery)}: ${context.resources.getQuantityString(R.plurals.replay_v2_artists_count, disc.newArtistCount, ReplayFormatters.formatCount(disc.newArtistCount.toLong()))}",
                                color = palette.primaryInk,
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                                fontSize = 14.sp,
                            )
                        }
                        snapshot.comeback.value?.takeIf { snapshot.comeback.coverage != Coverage.UNAVAILABLE }?.let { cb ->
                            Text(
                                text = "${stringResource(R.string.replay_v2_lens_comeback)}: ${cb.title} (${stringResource(R.string.replay_v2_comeback_days, ReplayFormatters.formatCount(cb.gapDays.toLong()))})",
                                color = palette.primaryInk,
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                                fontSize = 14.sp,
                            )
                        }
                        snapshot.source.value?.takeIf { snapshot.source.coverage != Coverage.UNAVAILABLE && it.totalMs > 0L }?.let { src ->
                            val localTxt = ReplayFormatters.formatDuration(context, src.localMs)
                            val streamTxt = ReplayFormatters.formatDuration(context, src.streamingMs)
                            Text(
                                text = "${stringResource(R.string.replay_v2_receipt_source_local)}: $localTxt · ${stringResource(R.string.replay_v2_receipt_source_streaming)}: $streamTxt",
                                color = palette.secondaryInk,
                                fontFamily = ReplayTypographyTokens.BodyFamily,
                                fontSize = 13.sp,
                            )
                            if (src.hasHybridClassification) {
                                Text(
                                    text = stringResource(R.string.replay_v2_source_hybrid_note),
                                    color = palette.secondaryInk,
                                    fontFamily = ReplayTypographyTokens.BodyFamily,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "bottom_spacer") {
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
