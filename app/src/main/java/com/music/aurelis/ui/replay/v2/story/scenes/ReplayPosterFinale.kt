// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: GPL-3.0-only

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalDensity
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

private val PosterRed = ReplayBrand.Rose
private val PosterInk = Color.White
private val PosterMuted = Color.White.copy(alpha = 0.76f)

// The viewer can reflow independently of the fixed-size exported poster.
@Composable
internal fun ReplayPosterFinale(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    holder: String,
    memberSince: String?,
    globalRank: Int?,
    shareAction: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val clock = LocalSlideClock.current

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = LocalDensity.current.fontScale
        val stacked = maxWidth < 340.dp || fontScale > 1.15f
        val reveal = ReplaySceneKind.FINAL.revealAtMs
        val total = snapshot.totalMs.value?.takeIf { it > 0L }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(
                Modifier.fillMaxWidth()
                    .background(ReplayBrand.Ink.copy(alpha = 0.76f), RoundedCornerShape(24.dp))
                    .border(1.dp, PosterRed.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().enter(clock, start = 80L),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painterResource(R.drawable.ic_logo), contentDescription = null,
                        colorFilter = ColorFilter.tint(PosterRed), modifier = Modifier.size(32.dp),
                    )
                    Text(
                        stringResource(R.string.replay) + " · " + ReplayFormatters.formatPeriodLabel(context, snapshot.period),
                        Modifier.weight(1f).semantics { heading() },
                        color = PosterInk, fontFamily = ReplayTypographyTokens.DisplayFamily,
                        fontWeight = FontWeight.Black, fontSize = 20.sp,
                    )
                }
                Text(
                    listOfNotNull(
                        holder.ifBlank { stringResource(R.string.default_replay_holder) },
                        memberSince?.let { stringResource(R.string.member_since_value, it) },
                    ).joinToString(" · ").uppercase(locale),
                    color = PosterMuted, fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp, letterSpacing = 0.8.sp,
                )
                if (total != null) {
                    val minutes = if (total < 60_000L) formatListening(context, total) else formatMinutes(total)
                    Column(Modifier.slam(clock, start = reveal, from = 1.15f).semantics(mergeDescendants = true) { }) {
                        Text(
                            minutes, color = PosterInk, fontFamily = ReplayHeavyDisplayFamily,
                            fontWeight = FontWeight.Black, fontSize = if (stacked || minutes.length > 7) 38.sp else 56.sp,
                        )
                        Text(
                            stringResource(if (total < 60_000L) R.string.replay_v2_scene_time_kicker else R.string.minutes_listened)
                                .uppercase(locale),
                            color = PosterRed, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        )
                    }
                }
                Text(
                    listOfNotNull(
                        snapshot.plays.value?.let { context.replayCount(it.toInt(), R.plurals.replay_play_count) },
                        context.replayCount(snapshot.distinctSongs, R.plurals.replay_song_count),
                        context.replayCount(snapshot.distinctArtists, R.plurals.replay_artist_count),
                    ).joinToString(" · "),
                    Modifier.enter(clock, start = if (total == null) reveal else 620L),
                    color = PosterMuted, fontSize = 15.sp,
                )
                if (globalRank != null) {
                    Column(
                        Modifier.fillMaxWidth().enter(clock, start = 700L)
                            .border(2.dp, PosterRed, RoundedCornerShape(16.dp)).padding(12.dp)
                            .semantics(mergeDescendants = true) { },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.replay_rank_badge_kicker), color = PosterInk, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.replay_rank_value, globalRank), color = PosterRed,
                            fontFamily = ReplayTypographyTokens.DisplayFamily, fontWeight = FontWeight.Black,
                            fontSize = 28.sp, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.replay_rank_badge_caption), color = PosterMuted, textAlign = TextAlign.Center)
                    }
                }
                Spacer(Modifier.height(2.dp))
                shareAction()
            }

            val songs = stringResource(R.string.top_songs).uppercase(locale)
            val artists = stringResource(R.string.top_artists).uppercase(locale)
            if (stacked || snapshot.tracks.isEmpty() || snapshot.artists.isEmpty()) {
                if (snapshot.tracks.isNotEmpty()) {
                    PosterColumn(songs, snapshot.tracks.take(5), false, 980L, palette, Modifier.fillMaxWidth())
                }
                if (snapshot.artists.isNotEmpty()) {
                    PosterColumn(artists, snapshot.artists.take(5), true, 1_100L, palette, Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PosterColumn(songs, snapshot.tracks.take(5), false, 980L, palette, Modifier.weight(1f))
                    PosterColumn(artists, snapshot.artists.take(5), true, 1_100L, palette, Modifier.weight(1f))
                }
            }
            if (snapshot.albums.isNotEmpty()) {
                PosterColumn(
                    stringResource(R.string.top_albums).uppercase(locale), snapshot.albums.take(3),
                    false, 1_220L, palette, Modifier.fillMaxWidth(),
                )
            }
            Text(stringResource(R.string.counted_on_device_with_aurelis), color = PosterMuted,
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun PosterColumn(
    title: String,
    rows: List<ReplayRow>,
    artists: Boolean,
    start: Long,
    palette: ReplayPalette,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.enter(clock, start).semantics { heading() }, color = PosterRed,
            fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 1.sp)
        rows.forEachIndexed { index, row ->
            Row(
                Modifier.fillMaxWidth()
                    .enter(clock, start = start + 90L * (index + 1), fromY = 16.dp)
                    .semantics(mergeDescendants = true) { },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text((index + 1).toString(), color = if (index == 0) PosterRed else PosterMuted,
                    fontWeight = FontWeight.Black, fontSize = 16.sp)
                ReplayCoverArt(row.artworkUrl, null, 36.dp,
                    if (artists) CircleShape else RoundedCornerShape(6.dp), palette)
                Column(Modifier.weight(1f)) {
                    Text(row.title, color = PosterInk, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        listOfNotNull(row.subtitle?.takeIf { !artists && it.isNotBlank() },
                            formatListening(context, row.ms)).joinToString(" · "),
                        color = PosterMuted, fontSize = 13.sp,
                    )
                }
            }
        }
    }
}
