// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: GPL-3.0-only

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.replay.formatListening
import com.music.aurelis.ui.replay.formatMinutes
import com.music.aurelis.ui.replay.replayCount
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.enter
import com.music.aurelis.ui.replay.v2.motion.slam
import java.util.Locale

private val PosterRed = ReplayBrand.Rose
private val PosterInk = Color.White
private val PosterMuted = Color.White.copy(alpha = 0.76f)

/** Width, in share-poster pixels, of the area between the poster's side margins. */
private const val POSTER_CONTENT_W = 936f

/**
 * The last story screen: the share poster, rebuilt in Compose so each block can animate in.
 * Every measure is the poster's own pixel value scaled to the available width.
 * [globalRank] is only non-null when a verified ranking exists.
 */
@Composable
internal fun ReplayPosterFinale(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    holder: String,
    memberSince: String?,
    globalRank: Int?,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val clock = LocalSlideClock.current

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val unit = maxWidth.value / POSTER_CONTENT_W
        fun d(px: Float): Dp = (px * unit).dp
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        // Text follows the user's font size up to a point; past it the two columns stop fitting.
        fun s(px: Float) = (px * unit * (fontScale.coerceAtMost(1.15f) / fontScale)).sp

        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().enter(clock, start = 80L), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.replay) + " · " + ReplayFormatters.formatPeriodLabel(context, snapshot.period),
                    Modifier.weight(1f).semantics { heading() },
                    color = PosterInk, fontFamily = ReplayTypographyTokens.DisplayFamily,
                    fontWeight = FontWeight.Black, fontSize = s(46f), lineHeight = s(54f),
                )
                Image(
                    painterResource(R.drawable.ic_logo), contentDescription = null,
                    colorFilter = ColorFilter.tint(PosterInk), modifier = Modifier.size(d(48f)),
                )
                Spacer(Modifier.width(d(24f)))
                Text("Aurelis", color = PosterInk, fontFamily = ReplayTypographyTokens.DisplayFamily,
                    fontWeight = FontWeight.Black, fontSize = s(46f), lineHeight = s(54f))
            }
            Text(
                listOfNotNull(
                    holder.ifBlank { stringResource(R.string.default_replay_holder) },
                    memberSince?.let { stringResource(R.string.member_since_value, it) },
                ).joinToString(" · ").uppercase(Locale.ROOT),
                color = PosterMuted, fontWeight = FontWeight.SemiBold,
                fontSize = s(28f), lineHeight = s(36f), letterSpacing = s(2.4f),
            )

            Spacer(Modifier.height(d(72f)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    snapshot.totalMs.value?.let { ms ->
                        val minutes = if (ms < 60_000L) formatListening(context, ms) else formatMinutes(ms)
                        val width = if (globalRank == null) 936f else 552f
                        val size = minOf(148f, width / (minutes.length.coerceAtLeast(1) * 0.8f))
                        Text(minutes, Modifier.slam(clock, start = 240L, from = 1.2f), color = PosterInk,
                            fontFamily = ReplayTypographyTokens.DisplayFamily, fontWeight = FontWeight.Black,
                            fontSize = s(size), lineHeight = s(size * 1.05f), maxLines = 1)
                        Text(stringResource(if (ms < 60_000L) R.string.replay_v2_scene_time_kicker else R.string.minutes_listened).uppercase(locale), color = PosterMuted,
                            fontWeight = FontWeight.Bold, fontSize = s(30f), lineHeight = s(40f),
                            letterSpacing = s(4f))
                    }
                }
                if (globalRank != null) {
                    PosterRankBadge(
                        rank = globalRank,
                        modifier = Modifier.width(d(360f)).slam(clock, start = 620L, from = 1.5f),
                        px = ::s,
                        radius = d(40f),
                        padding = d(20f),
                    )
                }
            }
            Text(
                listOfNotNull(
                    snapshot.plays.value?.let { context.replayCount(it.toInt(), R.plurals.replay_play_count) },
                    context.replayCount(snapshot.distinctSongs, R.plurals.replay_song_count),
                    context.replayCount(snapshot.distinctArtists, R.plurals.replay_artist_count),
                ).joinToString(" · "),
                Modifier.padding(top = d(12f)).enter(clock, start = 420L),
                color = PosterMuted, fontSize = s(31f), lineHeight = s(40f),
            )

            Spacer(Modifier.height(d(56f)))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d(36f))) {
                PosterColumn(stringResource(R.string.top_songs).uppercase(locale), snapshot.tracks.take(5),
                    artists = false, start = 560L, palette = palette, d = ::d, s = ::s, Modifier.weight(1f))
                PosterColumn(stringResource(R.string.top_artists).uppercase(locale), snapshot.artists.take(5),
                    artists = true, start = 700L, palette = palette, d = ::d, s = ::s, Modifier.weight(1f))
            }

            if (snapshot.albums.isNotEmpty()) {
                Spacer(Modifier.height(d(40f)))
                PosterLabel(stringResource(R.string.top_albums).uppercase(locale), s(28f), s(4f))
                Spacer(Modifier.height(d(28f)))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    snapshot.albums.take(3).forEachIndexed { index, album ->
                        Column(Modifier.width(d(220f)).enter(clock, start = 1_100L + 110L * index, fromY = 24.dp)) {
                            ReplayCoverArt(album.artworkUrl, null, d(220f), RoundedCornerShape(d(20f)), palette)
                            Spacer(Modifier.height(d(14f)))
                            Text(album.title, color = PosterInk, fontWeight = FontWeight.Bold,
                                fontSize = s(28f), lineHeight = s(36f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(album.subtitle ?: formatListening(context, album.ms), color = PosterMuted,
                                fontSize = s(24f), lineHeight = s(32f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Spacer(Modifier.height(d(56f)))
            Text(stringResource(R.string.counted_on_device_with_aurelis), color = PosterMuted,
                fontWeight = FontWeight.SemiBold, fontSize = s(26f), lineHeight = s(34f))
        }
    }
}

@Composable
private fun PosterRankBadge(
    rank: Int,
    modifier: Modifier,
    px: (Float) -> androidx.compose.ui.unit.TextUnit,
    radius: Dp,
    padding: Dp,
) {
    Column(
        modifier.border(3.dp, PosterRed, RoundedCornerShape(radius)).padding(padding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.replay_rank_badge_kicker), color = PosterInk, textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold, fontSize = px(26f), lineHeight = px(32f))
        Text(stringResource(R.string.replay_rank_value, rank), color = PosterRed,
            fontFamily = ReplayTypographyTokens.DisplayFamily, fontWeight = FontWeight.Black,
            fontSize = px(68f), lineHeight = px(76f), maxLines = 1)
        Text(stringResource(R.string.replay_rank_badge_caption), color = PosterMuted, textAlign = TextAlign.Center,
            fontSize = px(24f), lineHeight = px(30f))
    }
}

@Composable
private fun PosterLabel(text: String, size: androidx.compose.ui.unit.TextUnit, tracking: androidx.compose.ui.unit.TextUnit) {
    Text(text, color = PosterMuted, fontWeight = FontWeight.Bold, fontSize = size, letterSpacing = tracking)
}

@Composable
private fun PosterColumn(
    title: String,
    rows: List<ReplayRow>,
    artists: Boolean,
    start: Long,
    palette: ReplayPalette,
    d: (Float) -> Dp,
    s: (Float) -> androidx.compose.ui.unit.TextUnit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    Column(modifier) {
        if (rows.isEmpty()) return@Column
        PosterLabel(title, s(28f), s(4f))
        Spacer(Modifier.height(d(36f)))
        rows.forEachIndexed { index, row ->
            Row(
                Modifier.padding(bottom = d(32f))
                    .enter(clock, start = start + index * 90L, fromX = if (artists) 24.dp else (-24).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text((index + 1).toString(), Modifier.width(d(40f)),
                    color = if (index == 0) PosterRed else PosterMuted,
                    fontWeight = FontWeight.Black, fontSize = s(34f), lineHeight = s(40f))
                ReplayCoverArt(row.artworkUrl, null, d(84f),
                    if (artists) CircleShape else RoundedCornerShape(d(10f)), palette)
                Spacer(Modifier.width(d(18f)))
                Column(Modifier.weight(1f)) {
                    Text(row.title, color = PosterInk, fontWeight = FontWeight.Bold, fontSize = s(30f),
                        lineHeight = s(38f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(row.subtitle?.takeIf { !artists && it.isNotBlank() },
                            formatListening(context, row.ms)).joinToString(" · "),
                        color = PosterMuted, fontSize = s(25f), lineHeight = s(32f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
