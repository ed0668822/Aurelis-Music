// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.screens.ReplayMark
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.music.aurelis.ui.components.lightweightLiquidGlass
import com.music.aurelis.ui.replay.formatMinutes
import com.music.aurelis.ui.replay.replayCount
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.motion.Burst
import com.music.aurelis.ui.replay.v2.motion.KineticText
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.ReplayHeadlineRun
import com.music.aurelis.ui.replay.v2.motion.breathe
import com.music.aurelis.ui.replay.v2.motion.enter
import com.music.aurelis.ui.replay.v2.motion.shake
import com.music.aurelis.ui.replay.v2.motion.slam
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind

@Composable
internal fun IntroScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.INTRO.revealAtMs
    val periodLabel = ReplayFormatters.formatPeriodLabel(context, snapshot.period)
    val confetti = remember(palette) { replayConfettiColors(palette) }
    val mosaicArtworks = remember(snapshot.revisionKey, snapshot.tracks, snapshot.albums, snapshot.hero) {
        buildList {
            snapshot.hero?.artworkUrl?.let(::add)
            snapshot.tracks.mapNotNullTo(this) { it.artworkUrl }
            snapshot.albums.mapNotNullTo(this) { it.artworkUrl }
        }.distinct()
    }

    KickerLabel(
        text = stringResource(R.string.replay_v2_editorial_brand),
        palette = palette,
        modifier = Modifier.enter(clock, start = 40L, fromY = 16.dp),
    )
    Spacer(Modifier.height(16.dp))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(344.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (mosaicArtworks.isNotEmpty()) {
            ReplayCoverMosaic(
                artworks = mosaicArtworks,
                palette = palette,
                start = 60L,
                modifier = Modifier.matchParentSize(),
            )
            // Legibility scrim over the mosaic (no blur layer).
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.radialGradient(
                            0f to Color.Black.copy(alpha = 0.72f),
                            0.65f to Color.Black.copy(alpha = 0.34f),
                            1f to Color.Transparent,
                        ),
                    ),
            )
        }
        Burst(at = reveal, colors = confetti, modifier = Modifier.matchParentSize(), seed = 3)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .shake(clock, reveal)
                .padding(horizontal = 12.dp),
        ) {
            ReplayMark(Modifier.size(width = 112.dp, height = 72.dp).enter(clock, start = 120L))
            Spacer(Modifier.height(8.dp))
            KineticText(
                runs = listOf(ReplayHeadlineRun(periodLabel, bold = true)),
                start = 180L,
                style = TextStyle(
                    fontFamily = ReplayHeavyDisplayFamily,
                    fontWeight = FontWeight.W900,
                    fontSize = ReplayTypographyTokens.heroFigureSize(periodLabel.length, fontScale),
                    lineHeight = 56.sp,
                    shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 6f), blurRadius = 24f),
                ),
                color = palette.primaryInk,
                center = true,
                modifier = Modifier
                    .slam(clock, start = 240L, from = 1.65f)
                    .breathe(clock, start = reveal + 600L, amount = 0.018f)
                    .semantics { heading() },
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    Text(
        text = stringResource(R.string.replay_v2_scene_intro_subtitle),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        textAlign = TextAlign.Center,
        modifier = Modifier.enter(clock, start = reveal + 250L, fromY = 20.dp),
    )
}

@Composable
internal fun FinalScene(
    insight: com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight,
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    onPlayTop: () -> Unit,
    onSavePlaylist: () -> Unit,
    onOpenDashboard: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    Column(
        Modifier.fillMaxWidth()
            .lightweightLiquidGlass(RoundedCornerShape(24.dp), palette.surface.copy(alpha = 0.78f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth().enter(clock, start = 120L)) {
            Text("Replay · " + ReplayFormatters.formatPeriodLabel(context, snapshot.period),
                Modifier.weight(1f).semantics { heading() }, color = palette.primaryInk,
                fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("Aurelis", color = palette.primaryInk, fontWeight = FontWeight.Bold)
        }
        snapshot.totalMs.value?.let { ms ->
            Text(formatMinutes(ms), Modifier.slam(clock, start = 280L, from = 1.15f),
                color = palette.primaryInk, fontFamily = ReplayTypographyTokens.DisplayFamily,
                fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Black)
            KickerLabel(stringResource(R.string.minutes_listened), palette)
        }
        Text(listOfNotNull(
            snapshot.plays.value?.let { context.replayCount(it.toInt(), R.plurals.replay_play_count) },
            context.replayCount(snapshot.distinctSongs, R.plurals.replay_song_count),
            context.replayCount(snapshot.distinctArtists, R.plurals.replay_artist_count),
        ).joinToString(" · "), Modifier.enter(clock, start = 400L),
            color = palette.secondaryInk, fontSize = 13.sp, lineHeight = 16.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (snapshot.tracks.isNotEmpty()) {
                SummaryRankColumn(stringResource(R.string.top_songs), snapshot.tracks.take(5),
                    false, 520L, palette, Modifier.weight(1f))
            }
            if (snapshot.artists.isNotEmpty()) {
                SummaryRankColumn(stringResource(R.string.top_artists), snapshot.artists.take(5),
                    true, 680L, palette, Modifier.weight(1f))
            }
        }
        if (snapshot.albums.isNotEmpty()) {
            KickerLabel(stringResource(R.string.top_albums), palette)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                snapshot.albums.take(3).forEachIndexed { index, album ->
                    Column(Modifier.weight(1f).enter(clock, start = 900L + 90L * index)) {
                        ReplayCoverArt(album.artworkUrl, null, 74.dp, RoundedCornerShape(9.dp), palette)
                        Text(album.title, color = palette.primaryInk, fontSize = 13.sp,
                            lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                        album.subtitle?.let {
                            Text(it, color = palette.secondaryInk, fontSize = 12.sp, lineHeight = 15.sp)
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.counted_on_device_with_aurelis),
            color = palette.secondaryInk, fontSize = 11.sp, lineHeight = 14.sp)
    }

    Spacer(Modifier.height(22.dp))
    val hasPlayable = snapshot.playableTracks.isNotEmpty()
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .enter(clock, start = 880L, fromY = 20.dp),
    ) {
        if (hasPlayable) {
            Button(
                onClick = onPlayTop,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(R.string.replay_v2_action_play_top),
                    fontFamily = ReplayTypographyTokens.BodyFamily,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            OutlinedButton(
                onClick = onSavePlaylist,
                shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
                modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = palette.primaryInk)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.replay_v2_save_playlist), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
            }
        }
        OutlinedButton(
            onClick = onOpenDashboard,
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.Rounded.Explore, contentDescription = null, tint = palette.primaryInk)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_explore), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
        }
        OutlinedButton(
            onClick = onExport,
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.Rounded.IosShare, contentDescription = null, tint = palette.primaryInk)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_export), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
        }
    }
}

@Composable
private fun SummaryRankColumn(
    title: String,
    rows: List<ReplayRow>,
    artist: Boolean,
    start: Long,
    palette: ReplayPalette,
    modifier: Modifier,
) {
    val clock = LocalSlideClock.current
    Column(modifier) {
        Text(title, Modifier.enter(clock, start = start), color = palette.secondaryInk,
            fontSize = 13.sp, fontWeight = FontWeight.Bold)
        rows.forEachIndexed { index, row ->
            Row(
                Modifier.padding(vertical = 4.dp)
                    .enter(clock, start = start + 80L + index * 90L, fromY = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text((index + 1).toString(), color = palette.accent,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                ReplayCoverArt(row.artworkUrl, null, 34.dp,
                    if (artist) CircleShape else RoundedCornerShape(6.dp), palette)
                Column(Modifier.weight(1f)) {
                    Text(row.title, color = palette.primaryInk, fontSize = 15.sp,
                        lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(listOfNotNull(row.subtitle?.takeIf { !artist && it.isNotBlank() },
                        formatMinutes(row.ms) + " min").joinToString(" · "),
                        color = palette.secondaryInk, fontSize = 12.sp, lineHeight = 15.sp)
                }
            }
        }
    }
}
