// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story.scenes

import androidx.compose.ui.draw.clip
import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import com.music.aurelis.ui.screens.ReplayMark
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.motion.Burst
import com.music.aurelis.ui.replay.v2.motion.OrbitRings
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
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
        }.filter { it.isNotBlank() }.distinct()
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
            .heightIn(min = 340.dp)
            .clip(RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius))
            .background(Brush.linearGradient(listOf(ReplayBrand.Ink, ReplayBrand.Crimson))),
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
                            0f to Color.Black.copy(alpha = 0.82f),
                            0.75f to Color.Black.copy(alpha = 0.66f),
                            1f to ReplayBrand.Ink.copy(alpha = 0.35f),
                        ),
                    ),
            )
        }
        ReplayDial(palette, start = 0L, duration = reveal, modifier = Modifier.matchParentSize())
        OrbitRings(start = 0L, color = ReplayBrand.Rose, modifier = Modifier.matchParentSize())
        Burst(at = reveal, colors = confetti, modifier = Modifier.matchParentSize(), seed = 3)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .shake(clock, reveal)
                .padding(horizontal = 12.dp, vertical = 48.dp),
        ) {
            ReplayMark(Modifier.size(width = 112.dp, height = 72.dp).enter(clock, start = 120L))
            Spacer(Modifier.height(8.dp))
            Text(
                text = periodLabel,
                style = TextStyle(
                    fontFamily = ReplayHeavyDisplayFamily,
                    fontWeight = FontWeight.W900,
                    fontSize = ReplayTypographyTokens.heroFigureSize(periodLabel.length, fontScale).value.coerceAtMost(52f).sp,
                    lineHeight = 56.sp,
                    shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 6f), blurRadius = 24f),
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .slam(clock, start = reveal, from = 1.25f)
                    .breathe(clock, start = reveal + 600L, amount = 0.018f)
                    .semantics { heading() },
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    Text(
        text = stringResource(R.string.replay_listening_highlights),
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
    holder: String = "",
    memberSince: String? = null,
    globalRank: Int? = null,
) {
    val clock = LocalSlideClock.current
    val actionsAt = 880L
    val actionsReady by remember(clock) {
        derivedStateOf { clock.reduceMotion || clock.elapsed() >= actionsAt }
    }
    ReplayPosterFinale(snapshot, palette, holder, memberSince, globalRank) {
        Button(
            onClick = onExport,
            enabled = actionsReady,
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            colors = ButtonDefaults.buttonColors(containerColor = ReplayBrand.Crimson, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget)
                .enter(clock, start = actionsAt, fromY = 20.dp),
        ) {
            Icon(Icons.Rounded.IosShare, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_export), fontFamily = ReplayTypographyTokens.BodyFamily)
        }
    }

    Spacer(Modifier.height(22.dp))
    val hasPlayable = snapshot.playableTracks.isNotEmpty()
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .enter(clock, start = actionsAt, fromY = 20.dp),
    ) {
        if (hasPlayable) {
            Button(
                onClick = onPlayTop,
                enabled = actionsReady,
                colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated, contentColor = palette.primaryInk),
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
                enabled = actionsReady,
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
            enabled = actionsReady,
            shape = RoundedCornerShape(ReplayLayoutTokens.PillRadius),
            modifier = Modifier.fillMaxWidth().heightIn(min = ReplayLayoutTokens.MinTouchTarget),
        ) {
            Icon(Icons.Rounded.Explore, contentDescription = null, tint = palette.primaryInk)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.replay_v2_action_explore), color = palette.primaryInk, fontFamily = ReplayTypographyTokens.BodyFamily)
        }
    }
}
