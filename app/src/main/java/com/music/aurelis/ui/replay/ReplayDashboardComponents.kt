// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.data.spotify.LocalPlaylistStore
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import kotlin.math.roundToLong

internal enum class ReplayChartTab { SONGS, ARTISTS, ALBUMS }

/**
 * Availability state for the Replay Hub:
 * - [EMPTY]: zero tracked songs or zero listening time in this period.
 * - [LOW_DATA]: 1..9 distinct songs — shows partial preview + unlock progress.
 * - [READY]: full Replay experience (>= [REPLAY_MIN_SONGS] distinct songs).
 */
internal enum class ReplayHubAvailability { EMPTY, LOW_DATA, READY }

internal fun resolveReplayHubAvailability(summary: ReplaySummary?): ReplayHubAvailability = when {
    summary == null || summary.distinctSongs <= 0 || summary.totalMs <= 0L -> ReplayHubAvailability.EMPTY
    !summary.hasEnoughSongsForReplay() -> ReplayHubAvailability.LOW_DATA
    else -> ReplayHubAvailability.READY
}

/**
 * Computes the normalized `[0f, 1f]` collapse fraction for the living Replay header
 * based on the host `LazyColumn` scroll position.
 */
internal fun computeReplayHeaderCollapseProgress(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    collapseRangePx: Float = 220f,
): Float {
    val safeRange = collapseRangePx.coerceAtLeast(1f)
    return when {
        firstVisibleItemIndex <= 0 -> (firstVisibleItemScrollOffset.coerceAtLeast(0) / safeRange).coerceIn(0f, 1f)
        else -> 1f
    }
}

private const val HERO_MOSAIC_SLOTS = 4
private const val CAROUSEL_MAX_ITEMS = 20

/**
 * Section 1 of the redesigned Replay Hub: living header tinted by cover artwork colors
 * with giant tabular listening minutes that smoothly shrinks on scroll.
 */
@Composable
internal fun ReplayLivingHeroCard(
    summary: ReplaySummary,
    durationEquivalent: String?,
    ambientAccent: Color,
    collapseProgress: Float,
    tokens: ReplayColorTokens,
    motionEnabled: Boolean,
    alreadySeen: Boolean,
    onRevealFinished: () -> Unit,
    onOpenReceipt: () -> Unit,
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

    val clampedCollapse = collapseProgress.coerceIn(0f, 1f)
    val verticalPad = lerp(20.dp, 12.dp, clampedCollapse)
    val midSpacer = lerp(16.dp, 4.dp, clampedCollapse)
    val minutesFontSp = (64f - 22f * clampedCollapse).sp
    val minutesLineSp = (68f - 24f * clampedCollapse).sp
    val outerShape = RoundedCornerShape(ReplayHubTokens.RADIUS_HERO)
    val innerTileShape = RoundedCornerShape(ReplayHubTokens.RADIUS_LG)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp)
            .clip(outerShape)
            .background(tokens.heroFallbackSurface)
            .border(1.dp, tokens.outlineVariant, outerShape),
    ) {
        // Concentric 2x2 cover mosaic behind living gradient
        Column(
            modifier = Modifier
                .matchParentSize()
                .padding(10.dp),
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

        // Artwork-derived color wash + calibrated WCAG scrim
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        0.0f to ambientAccent.copy(alpha = 0.48f),
                        0.55f to Color(ReplayBrandPalette.DEEP_BURGUNDY_ARGB).copy(alpha = 0.42f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(tokens.heroScrimBrush()),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = verticalPad),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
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
                }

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

            Spacer(Modifier.height(midSpacer))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = grouped(animatedMinutes.value.roundToLong().coerceAtLeast(0L)),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = minutesFontSp,
                        lineHeight = minutesLineSp,
                        fontWeight = FontWeight.W800,
                        letterSpacing = (-1.4).sp,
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
                        color = tokens.onHeroSecondary.copy(alpha = 0.92f),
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
        }
    }
}

/**
 * Section 2 of the redesigned Replay Hub: dedicated primary "Play your Replay" button
 * paired with a clean Share action button.
 */
@Composable
internal fun ReplayPlayStoryActionRow(
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
    onOpenStory: () -> Unit,
    onShare: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .clip(CircleShape)
                .background(tokens.ctaContainer)
                .clickable {
                    haptics.play(Haptic.Select)
                    onOpenStory()
                }
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = tokens.onCta,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = summary.heroStoryCta(context),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.W700,
                ),
                color = tokens.onCta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .size(52.dp)
                .replaySolidCard(CircleShape, tokens)
                .clickable {
                    haptics.play(Haptic.Select)
                    onShare()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.share_my_replay),
                tint = tokens.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Section 4 of the redesigned Replay Hub: large spotlight card for the #1 Artist
 * with compact #2 and #3 runner-ups underneath when available.
 */
@Composable
internal fun ReplayTopArtistSpotlightCard(
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
    onTapArtist: (Int) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val topArtist = summary.artists.firstOrNull() ?: return
    val runnerUps = remember(summary.artists) { summary.artists.drop(1).take(2) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.top_artist),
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
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_HERO), tokens)
                .clickable {
                    haptics.play(Haptic.Select)
                    onTapArtist(0)
                }
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(tokens.surfaceContainerHigh)
                        .border(2.dp, tokens.accent.copy(alpha = 0.72f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!topArtist.artworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = topArtist.artworkUrl.artworkAt(480),
                            contentDescription = topArtist.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = "#1",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.W800),
                            color = tokens.accent,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "#1",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            fontWeight = FontWeight.W800,
                            letterSpacing = 0.7.sp,
                        ),
                        color = tokens.onCta,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.ctaContainer)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                    Text(
                        text = topArtist.title,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 22.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.W800,
                        ),
                        color = tokens.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = listOf(
                        formatListening(context, topArtist.ms),
                        context.replayCount(topArtist.plays, R.plurals.replay_v2_plays_count),
                    ).joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.W600,
                            fontFeatureSettings = "tnum",
                        ),
                        color = tokens.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = tokens.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            if (runnerUps.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    runnerUps.forEachIndexed { offset, artist ->
                        val rank = offset + 2
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_MD))
                                .background(tokens.surfaceContainerHigh)
                                .border(1.dp, tokens.outlineVariant, RoundedCornerShape(ReplayHubTokens.RADIUS_MD))
                                .clickable {
                                    haptics.play(Haptic.Select)
                                    onTapArtist(offset + 1)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "#$rank",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.W800,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = tokens.accent,
                            )
                            Text(
                                text = artist.title,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.W600,
                                ),
                                color = tokens.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Section 5a of the redesigned Replay Hub: horizontal snap-scrolling Songs carousel
 * with inline "Save as playlist" action.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReplaySongsCarouselSection(
    period: ReplayPeriod,
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
    onTapSong: (Int) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val rows = remember(summary) { summary.songRows(CAROUSEL_MAX_ITEMS) }
    if (rows.isEmpty()) return

    var playlistSaved by rememberSaveable(period, summary.label) { mutableStateOf(false) }
    val rowState = rememberLazyListState()
    val playlistSongs = remember(summary) { summary.toPlaylistSongs(CAROUSEL_MAX_ITEMS) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PAGE_GUTTER + 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.songs),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.W700,
                ),
                color = tokens.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            if (playlistSongs.isNotEmpty()) {
                val playlistTitle = remember(summary, context) { summary.playlistTitle(context) }
                val playlistSavedMessage = stringResource(R.string.replay_v2_playlist_saved, playlistTitle)
                Row(
                    modifier = Modifier
                        .widthIn(max = 200.dp)
                        .replaySolidCard(CircleShape, tokens, elevated = playlistSaved)
                        .clickable {
                            haptics.play(Haptic.Select)
                            LocalPlaylistStore.savePlaylist(playlistTitle, playlistSongs)
                            playlistSaved = true
                            Toast.makeText(context, playlistSavedMessage, Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (playlistSaved) Icons.Rounded.Check else Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = if (playlistSaved) tokens.accent else tokens.onSurface,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.replay_v2_save_playlist),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = if (playlistSaved) tokens.accent else tokens.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
        ) {
            itemsIndexed(rows, key = { idx, row -> "song_${row.rank}_$idx" }) { index, row ->
                ReplayMediaCarouselCard(
                    rank = row.rank,
                    title = row.title,
                    subtitle = row.subtitle,
                    durationLabel = hubFormatRowDuration(context, row.ms),
                    artworkUrl = row.artworkUrl,
                    showPlayBadge = true,
                    tokens = tokens,
                    onClick = {
                        haptics.play(Haptic.Select)
                        onTapSong(index)
                    },
                )
            }
        }
    }
}

/**
 * Section 5b of the redesigned Replay Hub: horizontal snap-scrolling Albums carousel.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReplayAlbumsCarouselSection(
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
    onTapAlbum: (Int) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val rows = remember(summary) { summary.albumRows(CAROUSEL_MAX_ITEMS) }
    if (rows.isEmpty()) return

    val rowState = rememberLazyListState()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.albums),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
            modifier = Modifier
                .padding(horizontal = PAGE_GUTTER + 4.dp)
                .semantics { heading() },
        )

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = rowState),
        ) {
            itemsIndexed(rows, key = { idx, row -> "album_${row.rank}_$idx" }) { index, row ->
                ReplayMediaCarouselCard(
                    rank = row.rank,
                    title = row.title,
                    subtitle = row.subtitle,
                    durationLabel = hubFormatRowDuration(context, row.ms),
                    artworkUrl = row.artworkUrl,
                    showPlayBadge = false,
                    tokens = tokens,
                    onClick = {
                        haptics.play(Haptic.Select)
                        onTapAlbum(index)
                    },
                )
            }
        }
    }
}

@Composable
private fun ReplayMediaCarouselCard(
    rank: Int,
    title: String,
    subtitle: String?,
    durationLabel: String,
    artworkUrl: String?,
    showPlayBadge: Boolean,
    tokens: ReplayColorTokens,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(156.dp)
            .semantics(mergeDescendants = true) {}
            .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_MD))
                .background(tokens.surfaceContainerHigh),
        ) {
            if (!artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = artworkUrl.artworkAt(ROW_ART_PX * 2),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                text = "#$rank",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    fontWeight = FontWeight.W800,
                    fontFeatureSettings = "tnum",
                ),
                color = if (rank == 1) tokens.onCta else tokens.onHeroPrimary,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (rank == 1) tokens.ctaContainer else tokens.heroPillScrim)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            if (showPlayBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(tokens.heroPillScrim),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = tokens.onHeroPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.W700,
                ),
                color = tokens.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = durationLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    fontWeight = FontWeight.W700,
                    fontFeatureSettings = "tnum",
                ),
                color = tokens.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class HighlightMetricItem(
    val label: String,
    val value: String,
    val detail: String?,
)

/**
 * Section 6 of the redesigned Replay Hub: unified highlights for Streak, Best Day, and Peak Hour.
 */
@Composable
internal fun ReplayHighlightsTrioSection(
    period: ReplayPeriod,
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
) {
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    val effectivePeriod = period.normalizeForReplay()

    val items = remember(effectivePeriod, summary, context) {
        buildList {
            val streakDays = summary.annual?.longestStreak ?: 0
            if (streakDays > 0) {
                val streakLabel = if (effectivePeriod == ReplayPeriod.ALL_TIME) {
                    context.getString(R.string.replay_v2_moment_record_streak)
                } else {
                    context.getString(R.string.replay_v2_moment_best_streak)
                }
                add(
                    HighlightMetricItem(
                        label = streakLabel,
                        value = context.replayCount(streakDays, R.plurals.replay_v2_days_count),
                        detail = null,
                    ),
                )
            }

            val busiestDay = summary.busiestDay?.takeIf { it.isNotBlank() && summary.busiestDayMs > 0L }
            if (busiestDay != null) {
                val busiestLabel = if (effectivePeriod == ReplayPeriod.ALL_TIME) {
                    context.getString(R.string.replay_v2_moment_busiest_day_all_time)
                } else {
                    context.getString(R.string.replay_v2_moment_top_day)
                }
                add(
                    HighlightMetricItem(
                        label = busiestLabel,
                        value = formatDay(context, busiestDay),
                        detail = formatListening(context, summary.busiestDayMs),
                    ),
                )
            }

            summary.peakHour?.let { hour ->
                add(
                    HighlightMetricItem(
                        label = context.getString(R.string.replay_v2_moment_peak_hour),
                        value = formatHour(context, hour),
                        detail = null,
                    ),
                )
            }
        }
    }
    if (items.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = effectivePeriod.highlightsHeading(context),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        val stackVertically = shouldStackMilestones(fontScale)
        if (stackVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items.forEach { metric ->
                    MilestoneCard(
                        label = metric.label,
                        value = metric.value,
                        detail = metric.detail,
                        tokens = tokens,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else if (items.size <= 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items.forEach { metric ->
                    MilestoneCard(
                        label = metric.label,
                        value = metric.value,
                        detail = metric.detail,
                        tokens = tokens,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            // 3 metrics: balanced 2-up top row (Streak + Peak Hour) and full-width Best Day card
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MilestoneCard(
                        label = items[0].label,
                        value = items[0].value,
                        detail = items[0].detail,
                        tokens = tokens,
                        modifier = Modifier.weight(1f),
                    )
                    MilestoneCard(
                        label = items[2].label,
                        value = items[2].value,
                        detail = items[2].detail,
                        tokens = tokens,
                        modifier = Modifier.weight(1f),
                    )
                }
                MilestoneCard(
                    label = items[1].label,
                    value = items[1].value,
                    detail = items[1].detail,
                    tokens = tokens,
                    modifier = Modifier.fillMaxWidth(),
                )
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
            maxLines = 2,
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
                color = tokens.accent,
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
            .padding(horizontal = PAGE_GUTTER + 4.dp),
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
                    text = stringResource(R.string.replay2_summary),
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
                .padding(horizontal = PAGE_GUTTER + 4.dp)
                .semantics { heading() },
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER + 4.dp),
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
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // 1. Living hero placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(216.dp)
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_HERO))
                .background(blockColor),
        )
        // 2. Play CTA row placeholder
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(CircleShape)
                    .background(blockColor),
            )
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(blockColor),
            )
        }
        // 3. Interactive activity chart placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_XL))
                .background(blockColor),
        )
        // 4. Artist #1 spotlight placeholder
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_HERO))
                .background(blockColor),
        )
        // 5. Horizontal carousel placeholder
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(2) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(206.dp)
                        .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_XL))
                        .background(blockColor),
                )
            }
        }
    }
}
