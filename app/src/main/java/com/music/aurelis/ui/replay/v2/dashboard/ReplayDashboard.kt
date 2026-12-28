// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.dashboard

import com.music.aurelis.ui.player.rememberArtworkColors
import com.music.aurelis.ui.player.MeshGradientBackground
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import com.music.aurelis.ui.replay.v2.ReplayPremiumCards
import com.music.aurelis.ui.replay.v2.ReplaySection
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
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
import com.music.aurelis.data.stats.ReplayPeriod
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import com.music.aurelis.ui.replay.v2.data.Coverage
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
    landing: ReplaySection = ReplaySection.SUMMARY,
    onLandingHandled: () -> Unit = {},
    owner: String? = null,
    reducedMotion: Boolean = false,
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
    val reveal = androidx.compose.runtime.remember(snapshot?.signature) {
        androidx.compose.animation.core.Animatable(if (reducedMotion) 1f else 0f)
    }
    LaunchedEffect(reveal, reducedMotion) {
        if (reducedMotion) reveal.snapTo(1f)
        else reveal.animateTo(1f, androidx.compose.animation.core.tween(720))
    }

    if (snapshot == null || state.empty || insight == null) {
        ReplayEmptyState(
            selectedPeriod = state.selectedPeriod,
            palette = palette,
            onSelectPeriod = { onIntent(ReplayIntent.SelectPeriod(it)) },
            onBack = { onIntent(ReplayIntent.Close) },
        )
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        val leadArtwork = snapshot.tracks.firstOrNull()?.artworkUrl
        if (!leadArtwork.isNullOrBlank()) {
            MeshGradientBackground(rememberArtworkColors(leadArtwork), trackKey = leadArtwork, animated = false)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                Color(0x96220A12), Color(0xD6130B12), Color(0xFF100F13),
            ))))
        }
        Box(Modifier.matchParentSize().background(Brush.radialGradient(
            listOf(Color(0x55F32649), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(0f, 0f),
            radius = with(androidx.compose.ui.platform.LocalDensity.current) { 440.dp.toPx() },
        )))
        val isWide = maxWidth >= ReplayLayoutTokens.WideBreakpoint
        val margin = if (isWide) ReplayLayoutTokens.WideMargin else ReplayLayoutTokens.PhoneMargin

        val scope = rememberCoroutineScope()
        // Header, periods, story, summary and carousel precede ranked modules.
        val ranked = listOfNotNull(
            ReplaySection.TRACKS.takeIf { snapshot.tracks.isNotEmpty() },
            ReplaySection.ARTISTS.takeIf { snapshot.artists.isNotEmpty() },
            ReplaySection.ALBUMS.takeIf { snapshot.albums.isNotEmpty() },
        )
        fun indexOfSection(section: ReplaySection): Int {
            val index = ranked.indexOf(section)
            return if (index < 0) 0 else if (isWide) 5 else 5 + index
        }
        LaunchedEffect(landing, snapshot.signature, isWide) {
            if (landing != ReplaySection.SUMMARY) {
                listState.scrollToItem(indexOfSection(landing))
                onLandingHandled()
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = { onIntent(ReplayIntent.Close) },
                        modifier = Modifier.size(ReplayLayoutTokens.MinTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.premium_replay_back),
                            tint = palette.primaryInk,
                        )
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            text = stringResource(R.string.replay),
                            color = palette.primaryInk,
                            fontFamily = ReplayTypographyTokens.DisplayFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 30.sp,
                        )
                        Text(
                            ReplayFormatters.formatPeriodLabel(context, state.selectedPeriod),
                            color = palette.secondaryInk,
                            fontSize = 13.sp,
                        )
                    }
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplayPeriodTabs(state.selectedPeriod, palette) { onIntent(ReplayIntent.SelectPeriod(it)) }
                    val query = state.query
                    if (query != null && state.selectedPeriod == ReplayPeriod.THIS_MONTH) {
                        val months = (snapshot.availableMonths + YearMonth.from(query.anchor))
                            .distinct().sortedDescending()
                        if (months.size > 1) Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            months.forEach { month ->
                                PeriodPill(
                                    label = month.format(DateTimeFormatter.ofPattern("LLL yyyy")),
                                    selected = month == query.targetMonth,
                                    palette = palette,
                                    onClick = { onIntent(ReplayIntent.SelectPeriod(ReplayPeriod.THIS_MONTH, targetMonth = month)) },
                                )
                            }
                        }
                    } else if (query != null && state.selectedPeriod == ReplayPeriod.THIS_YEAR) {
                        val years = (snapshot.availableMonths.map { it.year } + query.anchor.year)
                            .distinct().sortedDescending()
                        if (years.size > 1) Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            years.forEach { year ->
                                PeriodPill(
                                    label = year.toString(),
                                    selected = year == query.targetYear,
                                    palette = palette,
                                    onClick = { onIntent(ReplayIntent.SelectPeriod(ReplayPeriod.THIS_YEAR, targetYear = year)) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "watch_story") {
                val enabled = state.scenes.isNotEmpty() && !state.loading
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFFBF0D37), Color(0xFF9F1239))))
                        .clickable(enabled = enabled) { onIntent(ReplayIntent.StartStory) }
                        .heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(R.string.premium_replay_watch), Modifier.weight(1f),
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Color.White)
                }
            }
            item(key = "hero_summary") {
                DashboardModuleCard(
                    title = ReplayFormatters.formatPeriodLabel(context, snapshot.period),
                    palette = palette,
                    coverageBadge = snapshot.totalMs.coverage,
                ) {
                    Text(
                        text = ReplayFormatters.formatDuration(context,
                            ((snapshot.totalMs.value ?: 0L) * reveal.value.toDouble()).toLong()),
                        color = palette.primaryInk,
                        fontFamily = ReplayTypographyTokens.DisplayFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 42.sp,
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
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC5133B), contentColor = Color.White),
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

            item(key = "premium_cards") {
                ReplayPremiumCards(
                    owner = owner, reduceMotion = reducedMotion, snapshot = snapshot, initial = landing,
                    onSelect = { section ->
                        scope.launch {
                            val target = indexOfSection(section)
                            if (reducedMotion) listState.scrollToItem(target) else listState.animateScrollToItem(target)
                        }
                    },
                )
            }
            if (isWide) {
                item(key = "wide_row_primary") {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (snapshot.tracks.isNotEmpty()) {
                                ReplayChartSection(stringResource(R.string.top_songs), palette) {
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
                                ReplayChartSection(stringResource(R.string.replay_v2_section_top_artists), palette) {
                                    snapshot.artists.take(10).forEachIndexed { idx, row ->
                                        RankedEntityRow(idx + 1, row, true, palette) {
                                            onOpenArtist(row.browseId, row.title)
                                        }
                                    }
                                }
                            }
                            if (snapshot.albums.isNotEmpty()) {
                                ReplayChartSection(stringResource(R.string.replay_v2_section_top_albums), palette) {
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
                        ReplayChartSection(stringResource(R.string.top_songs), palette) {
                            snapshot.tracks.take(15).forEachIndexed { idx, row ->
                                RankedTrackRow(idx + 1, row, palette, onPlaySong)
                            }
                        }
                    }
                }
                if (snapshot.artists.isNotEmpty()) {
                    item(key = "artists") {
                        ReplayChartSection(stringResource(R.string.replay_v2_section_top_artists), palette) {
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
                        ReplayChartSection(stringResource(R.string.replay_v2_section_top_albums), palette) {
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
            val history = snapshot.evolution.value.orEmpty().filter { it.coverage != Coverage.UNAVAILABLE }
            if (history.size > 1 && history.any { it.ms > 0L }) {
                item(key = "evolution") {
                    DashboardModuleCard(stringResource(R.string.premium_replay_evolution), palette) {
                        val maximum = history.maxOf { it.ms }.toFloat()
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            history.forEach { point ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(ReplayFormatters.formatDuration(context, point.ms), color = palette.primaryInk, fontSize = 12.sp)
                                    Box(Modifier.width(16.dp).height((76f * reveal.value * point.ms / maximum).dp)
                                        .background(Color(0xFFFF375F), RoundedCornerShape(6.dp)))
                                    Text(ReplayFormatters.formatShortDate(point.startDate), color = palette.secondaryInk, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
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

/** Weekly, monthly, yearly and all-time tabs in equal shares of the width. */
@Composable
private fun ReplayPeriodTabs(selected: ReplayPeriod, palette: ReplayPalette, onSelect: (ReplayPeriod) -> Unit) {
    val tabs = listOf(
        ReplayPeriod.THIS_WEEK to R.string.replay_period_weekly,
        ReplayPeriod.THIS_MONTH to R.string.replay_period_monthly,
        ReplayPeriod.THIS_YEAR to R.string.replay_period_yearly,
        ReplayPeriod.ALL_TIME to R.string.replay_period_lifetime,
    )
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(palette.primaryInk.copy(alpha = 0.10f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tabs.forEach { (period, label) ->
            val active = period == selected
            Text(
                stringResource(label),
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (active) Color(0xFFC5133B) else Color.Transparent)
                    .selectable(selected = active, role = Role.Tab) { onSelect(period) }
                    .heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 4.dp),
                color = if (active) Color.White else palette.primaryInk.copy(alpha = 0.75f),
                fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
