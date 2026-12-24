// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.spotify.LocalPlaylistStore
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.CompactHairlineDivider
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import kotlin.math.roundToLong

internal enum class ReplayChartTab { SONGS, ARTISTS, ALBUMS }

private const val HERO_MOSAIC_SLOTS = 4
private const val TOP_COLLAPSED_COUNT = 5
private const val TOP_EXPANDED_COUNT = 20

/** Apple Music red wash over the cover mosaic; opaque enough for white text on any artwork. */
private val ReplayHeroBrush = Brush.linearGradient(
    listOf(Color(0xD6D91438), Color(0xE08E0722), Color(0xF0310009)),
)
private val ReplayHeroCtaInk = Color(0xFFB80F2C)

@Composable
internal fun ReplayUnifiedHeroCard(
    summary: ReplaySummary,
    durationEquivalent: String?,
    tokens: ReplayColorTokens,
    motionEnabled: Boolean,
    alreadySeen: Boolean,
    onRevealFinished: () -> Unit,
    onOpenStory: () -> Unit,
    onOpenReceipt: () -> Unit,
    onShare: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val covers = remember(summary) {
        buildList {
            summary.songs.mapNotNull { it.song.thumbnailUrl }.forEach { if (it !in this) add(it) }
            summary.albums.mapNotNull { it.artworkUrl }.forEach { if (it !in this) add(it) }
            summary.artists.mapNotNull { it.artworkUrl }.forEach { if (it !in this) add(it) }
        }.take(HERO_MOSAIC_SLOTS)
    }

    val shouldAnimate = shouldAnimateReplayReveal(motionEnabled, alreadySeen)
    val animatedMinutes = remember(summary.period, summary.label, summary.minutes) {
        Animatable(if (shouldAnimate) 0f else summary.minutes.toFloat())
    }
    LaunchedEffect(summary.period, summary.label, summary.minutes, shouldAnimate) {
        if (shouldAnimate) {
            animatedMinutes.snapTo(0f)
            animatedMinutes.animateTo(
                targetValue = summary.minutes.toFloat(),
                animationSpec = tween(durationMillis = 720, easing = FastOutSlowInEasing),
            )
            onRevealFinished()
        } else {
            animatedMinutes.snapTo(summary.minutes.toFloat())
        }
    }

    val statsLine = remember(summary, context) {
        listOf(
            context.replayCount(summary.totalPlays, R.plurals.replay_v2_plays_count),
            context.replayCount(summary.distinctSongs, R.plurals.replay_v2_songs_count),
            context.replayCount(summary.distinctArtists, R.plurals.replay_v2_artists_count),
        ).joinToString(" · ")
    }

    val outerShape = RoundedCornerShape(ReplayHubTokens.RADIUS_HERO)
    val innerTileShape = RoundedCornerShape(ReplayHubTokens.RADIUS_LG)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER)
            .clip(outerShape)
            .background(tokens.heroFallbackSurface)
            .border(1.dp, tokens.outlineVariant, outerShape),
    ) {
        val mosaicZoom = if (motionEnabled) {
            rememberInfiniteTransition(label = "heroMosaic").animateFloat(
                initialValue = 1f,
                targetValue = 1.12f,
                animationSpec = infiniteRepeatable(tween(9_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "heroMosaicZoom",
            )
        } else {
            null
        }

        // Concentric 2x2 cover mosaic (28 dp outer -> 16 dp inner tile radius)
        Column(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val zoom = mosaicZoom?.value ?: 1f
                    scaleX = zoom
                    scaleY = zoom
                }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(2) { rowIdx ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(2) { colIdx ->
                        val coverUrl = covers.getOrNull(rowIdx * 2 + colIdx)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clip(innerTileShape)
                                .background(tokens.surfaceContainerHigh.copy(alpha = 0.25f)),
                        ) {
                            if (coverUrl != null) {
                                AsyncImage(
                                    model = coverUrl.artworkAt(480),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Phase 2 calibrated scrim over the mosaic
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(ReplayHeroBrush),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = summary.shortPeriodTag(context).uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                        fontWeight = FontWeight.W700,
                        letterSpacing = 0.7.sp,
                    ),
                    color = tokens.onHeroPrimary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.heroPillScrim)
                        .border(1.dp, tokens.heroSecondaryButtonBorder, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = stringResource(R.string.replay_v2_receipt_button),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.W700,
                    ),
                    color = tokens.onHeroPrimary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.heroSecondaryButtonBg)
                        .border(1.dp, tokens.heroSecondaryButtonBorder, CircleShape)
                        .clickable {
                            haptics.play(Haptic.Select)
                            onOpenReceipt()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    maxLines = 1,
                )
            }

            Spacer(Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = grouped(animatedMinutes.value.roundToLong().coerceAtLeast(0L)),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 72.sp,
                        lineHeight = 74.sp,
                        fontWeight = FontWeight.W900,
                        letterSpacing = (-2.4).sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tokens.onHeroPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.minutes_listened),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = tokens.onHeroSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!durationEquivalent.isNullOrBlank()) {
                    Text(
                        text = durationEquivalent,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.W500,
                            fontFeatureSettings = "tnum",
                        ),
                        color = tokens.onHeroSecondary.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = statsLine,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W600,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tokens.onHeroSecondary.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable {
                            haptics.play(Haptic.Select)
                            onOpenStory()
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = ReplayHeroCtaInk,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = summary.heroStoryCta(context),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = ReplayHeroCtaInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(tokens.heroSecondaryButtonBg)
                        .border(1.dp, tokens.heroSecondaryButtonBorder, CircleShape)
                        .clickable {
                            haptics.play(Haptic.Select)
                            onShare()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.IosShare,
                        contentDescription = stringResource(R.string.share_my_replay),
                        tint = tokens.onHeroPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ReplayMilestonesRow(
    period: ReplayPeriod,
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    val effectivePeriod = period.normalizeForReplay()

    val streakDays = summary.annual?.longestStreak ?: 0
    val streakLabel = if (effectivePeriod == ReplayPeriod.ALL_TIME) {
        stringResource(R.string.replay_v2_moment_record_streak)
    } else {
        stringResource(R.string.replay_v2_moment_best_streak)
    }
    val streakValue = if (streakDays > 0) {
        context.replayCount(streakDays, R.plurals.replay_v2_days_count)
    } else {
        null
    }

    val busiestLabel = if (effectivePeriod == ReplayPeriod.ALL_TIME) {
        stringResource(R.string.replay_v2_moment_busiest_day_all_time)
    } else {
        stringResource(R.string.replay_v2_moment_top_day)
    }
    val busiestDay = summary.busiestDay?.takeIf { it.isNotBlank() && summary.busiestDayMs > 0L }
    val busiestValue = busiestDay?.let { formatDay(context, it) }
    val busiestDetail = busiestDay?.let { formatListening(context, summary.busiestDayMs) }

    if (streakValue == null && busiestValue == null) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = effectivePeriod.highlightsHeading(context),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
        )

        val stackVertically = shouldStackMilestones(fontScale)
        if (stackVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (streakValue != null) {
                    MilestoneCard(
                        label = streakLabel,
                        value = streakValue,
                        detail = null,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (busiestValue != null) {
                    MilestoneCard(
                        label = busiestLabel,
                        value = busiestValue,
                        detail = busiestDetail,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (streakValue != null) {
                    MilestoneCard(
                        label = streakLabel,
                        value = streakValue,
                        detail = null,
                        tokens = tokens,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (busiestValue != null) {
                    MilestoneCard(
                        label = busiestLabel,
                        value = busiestValue,
                        detail = busiestDetail,
                        tokens = tokens,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MilestoneCard(
    label: String,
    value: String,
    detail: String?,
    tokens: ReplayColorTokens,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                fontWeight = FontWeight.W600,
            ),
            color = tokens.labelMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.W700,
                fontFeatureSettings = "tnum",
            ),
            color = tokens.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = tokens.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ReplayMusicalPulseCard(
    summary: ReplaySummary,
    durationEquivalent: String?,
    tokens: ReplayColorTokens,
    onOpenSummary: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val insights = remember(summary) {
        ReplayIntelligenceBridge.buildInsights(context, summary)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.replay_v2_musical_pulse),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = insights.archetypeTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.W700,
                    ),
                    color = tokens.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                // BPM badge shown ONLY when real measured acoustic BPM exists
                insights.meanBpm?.let { realBpm ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.replay_v2_bpm_badge, realBpm),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.W700,
                            fontFeatureSettings = "tnum",
                        ),
                        color = tokens.accent,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.surfaceContainerHigh)
                            .border(1.dp, tokens.outlineVariant, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        maxLines = 1,
                    )
                }
            }

            val meta = listOfNotNull(
                summary.peakHour?.let { formatHour(context, it) },
                durationEquivalent ?: formatListening(context, summary.totalMs),
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.replay_open_summary),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W700,
                    ),
                    color = tokens.onCta,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.ctaContainer)
                        .clickable {
                            haptics.play(Haptic.Select)
                            onOpenSummary()
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun ReplayTopChartSection(
    period: ReplayPeriod,
    summary: ReplaySummary,
    selectedTab: ReplayChartTab,
    tokens: ReplayColorTokens,
    onSelectTab: (ReplayChartTab) -> Unit,
    onTapSong: (Int) -> Unit,
    onTapArtist: (Int) -> Unit,
    onTapAlbum: (Int) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var expanded by rememberSaveable(period, selectedTab) { mutableStateOf(false) }
    var playlistSaved by rememberSaveable(period, summary.label) { mutableStateOf(false) }

    val effectivePeriod = period.normalizeForReplay()
    val heading = when (effectivePeriod) {
        ReplayPeriod.THIS_MONTH -> stringResource(R.string.replay_v2_top_month)
        ReplayPeriod.THIS_YEAR -> stringResource(
            R.string.replay_v2_top_year,
            summary.targetYear ?: java.time.LocalDate.now().year,
        )
        else -> stringResource(R.string.replay_v2_top_all_time)
    }

    val allRows = remember(summary, selectedTab) {
        when (selectedTab) {
            ReplayChartTab.SONGS -> summary.songRows(TOP_EXPANDED_COUNT)
            ReplayChartTab.ARTISTS -> summary.artistRows(TOP_EXPANDED_COUNT)
            ReplayChartTab.ALBUMS -> summary.albumRows(TOP_EXPANDED_COUNT)
        }
    }
    if (allRows.isEmpty()) return

    val visibleRows = if (expanded) allRows else allRows.take(TOP_COLLAPSED_COUNT)
    val maxMs = allRows.firstOrNull()?.ms?.coerceAtLeast(1L) ?: 1L
    val isArtistTab = selectedTab == ReplayChartTab.ARTISTS

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(tokens.surfaceContainer)
                .border(1.dp, tokens.outlineVariant, CircleShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val tabs = listOf(
                ReplayChartTab.SONGS to stringResource(R.string.songs),
                ReplayChartTab.ARTISTS to stringResource(R.string.artists),
                ReplayChartTab.ALBUMS to stringResource(R.string.albums),
            )
            tabs.forEach { (tab, label) ->
                val active = tab == selectedTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .clip(CircleShape)
                        .background(if (active) tokens.surfaceContainerHigh else Color.Transparent)
                        .clickable {
                            if (!active) {
                                haptics.play(Haptic.Select)
                                onSelectTab(tab)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.W700 else FontWeight.W500,
                        ),
                        color = if (active) tokens.onSurface else tokens.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                .padding(vertical = 6.dp),
        ) {
            visibleRows.forEachIndexed { index, row ->
                val isFirst = index == 0
                val artworkSize = if (isFirst) 64.dp else 48.dp
                val artShape = if (isArtistTab) CircleShape else RoundedCornerShape(ReplayHubTokens.RADIUS_SM)
                val fraction = (row.ms.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {}
                        .clickable {
                            haptics.play(Haptic.Select)
                            when (selectedTab) {
                                ReplayChartTab.SONGS -> onTapSong(index)
                                ReplayChartTab.ARTISTS -> onTapArtist(index)
                                ReplayChartTab.ALBUMS -> onTapAlbum(index)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "${row.rank}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = if (isFirst) 18.sp else 15.sp,
                            fontWeight = FontWeight.W800,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (isFirst) tokens.accent else tokens.labelMuted,
                        modifier = Modifier.width(24.dp),
                    )

                    Box(
                        modifier = Modifier
                            .size(artworkSize)
                            .clip(artShape)
                            .background(tokens.surfaceContainerHigh),
                    ) {
                        if (!row.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = row.artworkUrl.artworkAt(ROW_ART_PX),
                                contentDescription = row.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = row.title,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = if (isFirst) 16.sp else 15.sp,
                                fontWeight = FontWeight.W700,
                            ),
                            color = tokens.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = listOfNotNull(
                            row.subtitle?.takeIf { it.isNotBlank() },
                            hubFormatRowDuration(context, row.ms),
                        ).joinToString(" · ")
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = tokens.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isFirst) {
                            Spacer(Modifier.height(2.dp))
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .clearAndSetSemantics {},
                                color = tokens.accent,
                                trackColor = tokens.surfaceContainerHigh,
                            )
                        }
                    }
                }

                if (index < visibleRows.lastIndex) {
                    CompactHairlineDivider(modifier = Modifier.padding(horizontal = 14.dp))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (allRows.size > TOP_COLLAPSED_COUNT) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .replaySolidCard(CircleShape, tokens)
                        .clickable {
                            haptics.play(Haptic.Select)
                            expanded = !expanded
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (expanded) R.string.replay_v2_show_less else R.string.replay_v2_view_top_20,
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = tokens.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (selectedTab == ReplayChartTab.SONGS && summary.songs.isNotEmpty()) {
                val playlistSongs = remember(summary) { summary.toPlaylistSongs(TOP_EXPANDED_COUNT) }
                if (playlistSongs.isNotEmpty()) {
                    val playlistTitle = remember(summary, context) { summary.playlistTitle(context) }
                    val playlistSavedMessage = stringResource(R.string.replay_v2_playlist_saved, playlistTitle)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .replaySolidCard(CircleShape, tokens, elevated = playlistSaved)
                            .clickable {
                                haptics.play(Haptic.Select)
                                LocalPlaylistStore.savePlaylist(playlistTitle, playlistSongs)
                                playlistSaved = true
                                Toast.makeText(
                                    context,
                                    playlistSavedMessage,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (playlistSaved) Icons.Rounded.Check else Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = if (playlistSaved) tokens.accent else tokens.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.replay_v2_save_playlist),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.W700,
                            ),
                            color = if (playlistSaved) tokens.accent else tokens.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReplayLensesRow(
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
) {
    val context = LocalContext.current
    val lenses = remember(summary, context) { summary.buildLenses(context) }
    if (lenses.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.replay_v2_lenses_heading),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
            modifier = Modifier
                .padding(horizontal = PAGE_GUTTER)
                .semantics { heading() },
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(lenses, key = { it.kind.name }) { lens ->
                Column(
                    modifier = Modifier
                        .width(204.dp)
                        .semantics(mergeDescendants = true) {}
                        .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = lens.badge.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            fontWeight = FontWeight.W700,
                            letterSpacing = 0.6.sp,
                        ),
                        color = tokens.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = lens.headline,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = tokens.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = lens.detail,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = tokens.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ReplayHubSkeleton(tokens: ReplayColorTokens) {
    val blockColor = tokens.surfaceContainerHigh.copy(alpha = 0.72f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Hero placeholder (28 dp radius)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.15f)
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_HERO))
                .background(blockColor),
        )
        // Milestones placeholder (20 dp radius)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            repeat(2) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(84.dp)
                        .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_XL))
                        .background(blockColor),
                )
            }
        }
        // Pulse card placeholder (20 dp radius)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_XL))
                .background(blockColor),
        )
        // Chart rows placeholder (8 dp radius)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(4) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_SM))
                            .background(blockColor),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.65f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_SM))
                                .background(blockColor),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.4f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_SM))
                                .background(blockColor.copy(alpha = 0.65f)),
                        )
                    }
                }
            }
        }
    }
}
