// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord)
// SPDX-License-Identifier: GPL-3.0-only
// Card design adapted from TeamBitChord/BitChord ReplayCard.kt.
package com.music.aurelis.ui.replay.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.player.MeshGradientBackground
import com.music.aurelis.ui.player.rememberArtworkColors
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters
import com.music.aurelis.ui.screens.ReplayMark
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ReplaySection { SUMMARY, TRACKS, ARTISTS, ALBUMS }

private data class Highlight(
    val section: ReplaySection,
    val value: String,
    val detail: String,
    val artwork: String? = null,
)

/** Both entry points consume already loaded statistics. No extra history queries. */
@Composable
@Suppress("UNUSED_PARAMETER") // Retain the existing caller contract; the cards are still.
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
    val duration = snapshot?.totalMs?.value ?: summary?.let { maxOf(it.recordedMs, it.totalMs) }
    val empty = stringResource(R.string.compact_replay_start_listening)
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
    val durationLabel = if (duration == null || duration <= 0L) stringResource(R.string.replay)
        else if (duration >= 60_000L) stringResource(R.string.replay_v2_duration_minutes, duration / 60_000L)
        else ReplayFormatters.formatDuration(context, duration)
    val cards = buildList<Highlight> {
        add(Highlight(ReplaySection.SUMMARY,
            durationLabel,
            if (duration != null && duration > 0) listOfNotNull(playDetail, ReplayFormatters.formatPeriodLabel(context, period)).joinToString(" · ") else empty,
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
    val labels = listOf(stringResource(R.string.minutes_listened), stringResource(R.string.replay_v2_scene_track_kicker),
        stringResource(R.string.replay_v2_scene_artist_kicker), stringResource(R.string.replay_v2_scene_album_kicker))
    val holder = owner?.takeIf { it.isNotBlank() && '@' !in it } ?: stringResource(R.string.default_replay_holder)
    val periodLabel = ReplayFormatters.formatPeriodLabel(context, period)
    val months by produceState(snapshot?.availableMonths.orEmpty(), snapshot, summary) {
        if (snapshot == null) value = withContext(Dispatchers.IO) { ListeningStats.months() }
        else value = snapshot.availableMonths
    }
    val memberSince = months.minOrNull()?.format(DateTimeFormatter.ofPattern("MM/yy"))

    key(period, cards.map { it.section }) {
        val rowState = rememberLazyListState(cards.indexOfFirst { it.section == initial }.coerceAtLeast(0))
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val width = (maxWidth * if (cards.size > 1) 0.87f else 1f).coerceAtMost(if (compact) 320.dp else 420.dp)
            val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
            val compactEmpty = compact && (duration == null || duration <= 0L)
            val height = if (compactEmpty) 132.dp * fontScale else width / CARD_RATIO * fontScale
            LazyRow(
                state = rowState,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                flingBehavior = rememberSnapFlingBehavior(rowState),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(cards, key = { _, card -> card.section.name }) { index, card ->
                    val page = stringResource(R.string.premium_replay_page, index + 1, cards.size)
                    ReplayCreditCard(
                        label = labels[card.section.ordinal],
                        value = card.value,
                        detail = card.detail,
                        artworkUrl = card.artwork,
                        holder = holder,
                        memberSince = memberSince,
                        compactEmpty = compactEmpty,
                        onClick = { onSelect(card.section) },
                        modifier = Modifier.width(width).height(height).semantics { stateDescription = page },
                    )
                }
            }
        }
    }
}

/**
 * Wallet-style card adapted from BitChord's `ReplayCreditCard`: still mesh lit by the
 * artwork, mark at the top right, and embossed holder and date at the foot.
 */
@Composable
private fun ReplayCreditCard(
    label: String,
    value: String,
    detail: String,
    artworkUrl: String?,
    holder: String,
    memberSince: String?,
    compactEmpty: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(modifier.shadow(16.dp, shape, clip = false).clip(shape).clickable(onClick = onClick)) {
        if (artworkUrl.isNullOrBlank()) {
            Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0xFF7A6522), Color(0xFF3D3010)))))
        } else {
            MeshGradientBackground(
                palette = rememberArtworkColors(artworkUrl),
                trackKey = artworkUrl,
                blurRadius = 34.dp,
                animated = false,
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.18f),
                    0.55f to Color.Black.copy(alpha = 0.30f),
                    1f to Color.Black.copy(alpha = 0.55f),
                ),
            ),
        )
        Column(Modifier.matchParentSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    stringResource(R.string.your_listening_experience).uppercase(),
                    Modifier.weight(1f), color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, lineHeight = 13.sp,
                )
                ReplayMark(Modifier.size(width = 34.dp, height = 22.dp))
            }
            Spacer(Modifier.weight(1f))
            if (compactEmpty) {
                Text(detail, color = Color.White.copy(alpha = 0.86f), fontSize = 13.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                return@Column
            }
            Text(
                value,
                style = TextStyle(brush = PolishedInk, shadow = EmbossShadow, fontSize = 27.sp,
                    lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                label.uppercase(), color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(0.85f))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Embossed(holder.uppercase(), 13.sp)
                    Text(detail, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (memberSince != null) {
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            stringResource(R.string.member_since).uppercase(),
                            color = Color.White.copy(alpha = 0.55f), fontSize = 7.sp, lineHeight = 8.sp,
                            letterSpacing = 0.8.sp, textAlign = TextAlign.End,
                        )
                        Embossed(memberSince, 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Embossed(text: String, size: TextUnit) {
    Text(
        text,
        style = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
            fontSize = size, letterSpacing = 1.6.sp, brush = PolishedInk, shadow = EmbossShadow),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

private val PolishedInk = Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF3F4F8), Color(0xFFC9CCD6)))
private val EmbossShadow = Shadow(Color(0x99000000), Offset(0f, 2.5f), 4f)
private const val CARD_RATIO = 1.586f
