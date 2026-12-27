// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.rememberReplayPalette
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import com.music.aurelis.ui.screens.ReplayMark

enum class ReplaySection { SUMMARY, TRACKS, ARTISTS, ALBUMS }

private data class Highlight(
    val section: ReplaySection,
    val value: String,
    val detail: String,
    val artwork: String? = null,
)

/** Both entry points consume already loaded statistics. No extra history queries. */
@Composable
@Suppress("UNUSED_PARAMETER") // Retain the existing caller contract; the new cards have no decorative motion.
internal fun ReplayPremiumCards(
    owner: String?,
    reduceMotion: Boolean,
    onSelect: (ReplaySection) -> Unit,
    modifier: Modifier = Modifier,
    summary: ReplaySummary? = null,
    snapshot: ReplaySnapshot? = null,
    initial: ReplaySection = ReplaySection.SUMMARY,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val period = snapshot?.period ?: summary?.period ?: ReplayPeriod.THIS_YEAR
    val year = snapshot?.range?.start?.year ?: summary?.targetYear ?: java.time.LocalDate.now().year
    val heading = if (period == ReplayPeriod.THIS_YEAR) {
        stringResource(R.string.compact_replay_strip_title, year)
    } else {
        stringResource(R.string.replay) + " · " + ReplayFormatters.formatPeriodLabel(context, period)
    }
    val duration = snapshot?.totalMs?.value ?: summary?.let { maxOf(it.recordedMs, it.totalMs) }
    val count = snapshot?.distinctArtists ?: summary?.distinctArtists ?: 0
    val artists = LocalResources.current.getQuantityString(R.plurals.replay_v2_artists_count, count, ReplayFormatters.formatCount(count.toLong()))
    val empty = stringResource(R.string.compact_replay_start_listening)
    val unavailable = stringResource(R.string.replay_v2_coverage_unavailable)
    val topArt = snapshot?.tracks?.firstOrNull()?.artworkUrl
        ?: summary?.songs?.firstOrNull()?.song?.thumbnailUrl
        ?: snapshot?.hero?.artworkUrl
        ?: summary?.artists?.firstOrNull()?.artworkUrl
    val plays = snapshot?.plays?.value ?: summary?.totalPlays?.toLong()
    val resources = LocalResources.current
    val playDetail = plays?.let {
        resources.getQuantityString(
            R.plurals.replay_v2_plays_count, it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            ReplayFormatters.formatCount(it),
        )
    }
    val durationLabel = if (duration == null || duration <= 0L) heading
        else if (duration >= 60_000L) stringResource(R.string.replay_v2_duration_minutes, duration / 60_000L)
        else ReplayFormatters.formatDuration(context, duration)
    val cards = buildList<Highlight> {
        add(Highlight(ReplaySection.SUMMARY,
            durationLabel,
            if (duration != null && duration > 0) listOfNotNull(playDetail, artists.takeIf { count > 0 }).joinToString(" · ") else empty,
            topArt))
        if (snapshot != null) {
            snapshot.tracks.firstOrNull()?.let { add(Highlight(ReplaySection.TRACKS, it.title, it.subtitle.orEmpty(), it.artworkUrl)) }
            snapshot.artists.firstOrNull()?.let { add(Highlight(ReplaySection.ARTISTS, it.title, ReplayFormatters.formatDuration(context, it.ms), it.artworkUrl)) }
            snapshot.albums.firstOrNull()?.let { add(Highlight(ReplaySection.ALBUMS, it.title, it.subtitle.orEmpty(), it.artworkUrl)) }
        } else if (summary != null) {
            summary.songs.firstOrNull()?.song?.let { add(Highlight(ReplaySection.TRACKS, it.title, it.artist, it.thumbnailUrl)) }
            summary.artists.firstOrNull()?.let { add(Highlight(ReplaySection.ARTISTS, it.title, ReplayFormatters.formatDuration(context, it.ms), it.artworkUrl)) }
            summary.albums.firstOrNull()?.let { add(Highlight(ReplaySection.ALBUMS, it.title, it.subtitle.orEmpty(), it.artworkUrl)) }
        }
    }
    val labels = listOf(heading, stringResource(R.string.replay_v2_scene_track_kicker),
        stringResource(R.string.replay_v2_scene_artist_kicker), stringResource(R.string.replay_v2_scene_album_kicker))
    val holder = owner?.takeIf { it.isNotBlank() && '@' !in it } ?: heading
    val periodLabel = ReplayFormatters.formatPeriodLabel(context, period)

    key(period, cards.map { it.section }) {
        val pager = rememberPagerState(initialPage = cards.indexOfFirst { it.section == initial }.coerceAtLeast(0)) { cards.size }
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val width = (maxWidth * if (cards.size > 1) 0.87f else 1f)
                .coerceAtMost(if (compact) 320.dp else 420.dp)
            val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
            val compactEmpty = compact && (duration == null || duration <= 0L)
            val minHeight = (if (compactEmpty) 114.dp else width / 1.60f) * fontScale
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(width),
                pageSpacing = 12.dp,
                modifier = Modifier.fillMaxWidth(),
                key = { cards[it].section.name },
            ) { index ->
                val card = cards[index]
                val palette = rememberReplayPalette(card.artwork)
                val accent = if (palette.derivedFromArtwork) palette.accent else Color(0xFFC9A456)
                val page = stringResource(R.string.premium_replay_page, index + 1, cards.size)
                val shape = RoundedCornerShape(22.dp)
                val base = lerp(Color.Black, accent, 0.34f)
                val sheen = lerp(Color.Black, accent, 0.48f)
                val ink = lerp(Color.White, accent, 0.12f)
                val mutedInk = ink.copy(alpha = 0.86f)
                val sculpted = TextStyle(
                    shadow = Shadow(Color.Black.copy(alpha = 0.50f), Offset(0f, 1.5f), 2f),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(base, lerp(Color.Black, accent, 0.19f))))
                        .background(Brush.radialGradient(listOf(sheen, Color.Transparent)))
                        .semantics { stateDescription = page }
                        .clickable { onSelect(card.section) }
                        .heightIn(min = minHeight)
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(heading, Modifier.weight(1f), color = mutedInk,
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.9.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        ReplayMark(0f, Modifier.size(31.dp))
                    }
                    if (compactEmpty && card.section == ReplaySection.SUMMARY) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(card.detail, Modifier.weight(1f), color = mutedInk, fontSize = 12.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            ProvisionalRankBadge(unavailable, ink, base)
                        }
                    } else {
                        Column(Modifier.padding(vertical = 10.dp)) {
                            Text(card.value, color = ink, style = sculpted,
                                fontSize = if (card.section == ReplaySection.SUMMARY && fontScale <= 1.25f) 32.sp else 24.sp,
                                fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (card.section == ReplaySection.SUMMARY) periodLabel else labels[card.section.ordinal],
                                color = mutedInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(holder, color = ink, style = sculpted, fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.8.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(card.detail, color = mutedInk, fontSize = 12.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (card.section == ReplaySection.SUMMARY) {
                                ProvisionalRankBadge(unavailable, ink, base)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Visual placeholder only; no global ranking request or fabricated leaderboard result. */
@Composable
private fun ProvisionalRankBadge(unavailable: String, ink: Color, surface: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(lerp(surface, Color.Black, 0.18f))
            .semantics { stateDescription = unavailable }
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
        Text(stringResource(R.string.replay_rank_placeholder), color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
