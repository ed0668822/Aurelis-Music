// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay.v2

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.rememberReplayPalette
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import com.music.aurelis.ui.screens.ReplayMark
import kotlin.math.abs

enum class ReplaySection { SUMMARY, TRACKS, ARTISTS, ALBUMS }

private data class Highlight(
    val section: ReplaySection,
    val value: String,
    val detail: String,
    val artwork: String? = null,
)

/** Both entry points consume already loaded statistics. No extra history queries. */
@Composable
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
    val year = summary?.targetYear ?: java.time.LocalDate.now().year
    val heading = if (period == ReplayPeriod.THIS_YEAR) {
        stringResource(R.string.compact_replay_strip_title, year)
    } else {
        stringResource(R.string.replay) + " · " + ReplayFormatters.formatPeriodLabel(context, period)
    }
    val duration = snapshot?.totalMs?.value ?: summary?.let { maxOf(it.recordedMs, it.totalMs) }
    val count = snapshot?.distinctArtists ?: summary?.distinctArtists ?: 0
    val artists = LocalResources.current.getQuantityString(R.plurals.replay_v2_artists_count, count, ReplayFormatters.formatCount(count.toLong()))
    val empty = stringResource(R.string.compact_replay_start_listening)
    val cards = buildList<Highlight> {
        add(Highlight(ReplaySection.SUMMARY,
            duration?.takeIf { it > 0 }?.let { ReplayFormatters.formatDuration(context, it) } ?: heading,
            if (count > 0) artists else if (duration != null && duration > 0) heading else empty))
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
    key(period, cards.map { it.section }) {
        val pager = rememberPagerState(initialPage = cards.indexOfFirst { it.section == initial }.coerceAtLeast(0)) { cards.size }
        BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val width = (maxWidth * (if (cards.size > 1) 0.89f else 1f)).coerceAtMost(420.dp)
            val large = LocalDensity.current.fontScale > 1.25f
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalPager(state = pager, pageSize = PageSize.Fixed(width), pageSpacing = 12.dp,
                    modifier = Modifier.fillMaxWidth(), key = { cards[it].section.name }) { index ->
                    val card = cards[index]
                    val tint = if (card.section == ReplaySection.SUMMARY) Color(0xFFE11B43)
                        else rememberReplayPalette(card.artwork).accent
                    val radius = RoundedCornerShape(22.dp)
                    val page = stringResource(R.string.premium_replay_page, index + 1, cards.size)
                    Box(Modifier.fillMaxWidth().heightIn(min = if (compact) 64.dp else width / 1.586f)
                        .graphicsLayer {
                            if (!reduceMotion) {
                                val offset = (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                rotationY = offset * 4f
                                alpha = 1f - abs(offset) * 0.22f
                                scaleX = 1f - abs(offset) * 0.025f
                                scaleY = 1f - abs(offset) * 0.045f
                            }
                        }.clip(radius).background(Brush.linearGradient(listOf(lerp(Color.Black, tint, 0.28f), tint)))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), radius)
                        .semantics { stateDescription = page }
                        .clickable { onSelect(card.section) }, contentAlignment = Alignment.CenterStart) {
                        if (card.artwork != null) AsyncImage(model = card.artwork, contentDescription = null,
                            contentScale = ContentScale.Crop, alignment = Alignment.Center,
                            modifier = Modifier.matchParentSize(), alpha = 0.65f)
                        Canvas(Modifier.matchParentSize()) {
                            val w = size.width
                            val h = size.height
                            drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.56f), Color.Transparent)))
                            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.24f), Color.Transparent, Color.Black.copy(alpha = 0.58f))))
                            val shift = if (reduceMotion) 0f else (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f) * 0.18f
                            repeat(18) { line ->
                                val bend = line / 85f
                                val wave = Path().apply {
                                    moveTo(0f, h * (0.74f + bend))
                                    cubicTo(w * 0.57f, h * (1.12f - bend), w * (0.68f + shift),
                                        h * (bend - 0.2f), w, h * (0.32f + bend))
                                }
                                drawPath(wave, Brush.linearGradient(listOf(Color.Transparent, tint, Color.White),
                                    Offset(w * 0.27f, h), Offset(w, 0f)), alpha = if (line == 4) 0.65f else 0.14f,
                                    style = Stroke(if (line == 4) 1.3.dp.toPx() else 0.5.dp.toPx()))
                            }
                        }
                        if (compact) {
                            // Leave room for the local shelf on short screens and before the first play.
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ReplayMark(0f, Modifier.size(34.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(labels[card.section.ordinal], color = Color.White, fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val subtitle = if (card.value == heading) card.detail
                                        else listOf(card.value, card.detail).filter { it.isNotBlank() }.joinToString(" · ")
                                    Text(subtitle, color = Color.White, fontSize = 13.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text("›", color = Color.White, fontSize = 22.sp)
                            }
                        } else Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(labels[card.section.ordinal], Modifier.weight(1f), color = Color.White,
                                    fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                ReplayMark(0f, Modifier.size(29.dp))
                            }
                            Text(card.value, color = Color.White, fontSize = if (index == 0 && !large && card.value.length < 9) 38.sp else 24.sp,
                                fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(card.detail, color = Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(owner?.takeIf { it.isNotBlank() && '@' !in it } ?: heading, Modifier.weight(1f),
                                    color = Color.White, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp,
                                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("›", color = Color.White, fontSize = 24.sp)
                            }
                        }
                    }
                }
                if (cards.size > 1) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(cards.size) { i ->
                        Box(Modifier.size(6.dp).background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else 0.34f), CircleShape))
                    }
                }
            }
        }
    }
}
