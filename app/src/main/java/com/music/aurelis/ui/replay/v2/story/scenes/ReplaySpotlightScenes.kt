// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import com.music.aurelis.ui.replay.v2.ReplayTimeline
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.motion.Burst
import com.music.aurelis.ui.replay.v2.motion.KineticText
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.ReplayHeadlineRun
import com.music.aurelis.ui.replay.v2.motion.breathe
import com.music.aurelis.ui.replay.v2.motion.easeOutCubic
import com.music.aurelis.ui.replay.v2.motion.enter
import com.music.aurelis.ui.replay.v2.motion.shake
import com.music.aurelis.ui.replay.v2.motion.slam
import com.music.aurelis.ui.replay.v2.motion.window
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun ArtistSpotlightScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.ARTIST.revealAtMs
    val top = snapshot.artists.firstOrNull() ?: return
    val confetti = remember(palette) { replayConfettiColors(palette) }
    val runners = remember(snapshot.artists) { snapshot.artists.drop(1).take(4).reversed() }

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_artist_kicker), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 30.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(10.dp))

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(302.dp)
            .shake(clock, reveal),
        contentAlignment = Alignment.Center,
    ) {
        val diameter = minOf(maxWidth, maxHeight)
        ReplayDial(palette, start = 160L, duration = reveal - 160L, modifier = Modifier.size(diameter))
        if (!clock.reduceMotion && runners.isNotEmpty()) {
            val step = ((reveal - 360L) / runners.size).coerceIn(180L, 380L)
            runners.forEachIndexed { index, artist ->
                val rank = runners.size - index + 1
                val from = 300L + index * step
                clock.beat(from + step / 2L, Haptic.Tap)
                Text(
                    text = "#$rank  ${artist.title}",
                    color = palette.primaryInk.copy(alpha = 0.9f),
                    fontFamily = ReplayHeavyDisplayFamily,
                    fontWeight = FontWeight.W900,
                    fontSize = 28.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics { }.graphicsLayer {
                        val p = window(clock.elapsed(), from, step)
                        alpha = if (p <= 0f || p >= 1f) 0f else sin(p * PI.toFloat())
                        val s = 0.72f + 0.45f * p
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }

        Burst(at = reveal + 260L, colors = confetti, modifier = Modifier.size(300.dp), seed = 9)
        ReplayCoverArt(
            url = top.artworkUrl,
            contentDescription = null,
            size = diameter * 0.81f,
            shape = CircleShape,
            palette = palette,
            modifier = Modifier
                .breathe(clock, start = reveal + 700L)
                .slam(clock, start = reveal, from = 1.35f),
        )
    }

    Spacer(Modifier.height(16.dp))
    SpotlightTitle(top.title, palette, reveal, fontScale)
    Spacer(Modifier.height(8.dp))
    val playsText = context.resources.getQuantityString(
        R.plurals.replay_v2_plays_count,
        top.plays.coerceAtLeast(1),
        ReplayFormatters.formatCount(top.plays.toLong()),
    )
    Text(
        text = "$playsText · ${ReplayFormatters.formatDuration(context, top.ms)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = ReplayTypographyTokens.bodySize(),
        textAlign = TextAlign.Center,
        modifier = Modifier.enter(clock, start = reveal + 560L),
    )
}

@Composable
internal fun TrackSpotlightScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.TRACK.revealAtMs
    val top = snapshot.tracks.firstOrNull() ?: return
    val confetti = remember(palette) { replayConfettiColors(palette) }

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_track_kicker), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 30.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(12.dp))

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(302.dp)
            .shake(clock, reveal),
        contentAlignment = Alignment.Center,
    ) {
        val sleeve = minOf(232.dp, maxWidth * 0.72f)
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
        ReplayDial(palette, start = 100L, duration = reveal, modifier = Modifier.matchParentSize())
        // Mystery sleeve breathes until the reveal flips the real artwork in.
        Box(
            modifier = Modifier
                .size(sleeve * 0.91f)
                .clearAndSetSemantics { }
                .graphicsLayer {
                    val t = clock.elapsed()
                    alpha = if (clock.reduceMotion) 0f else 1f - window(t, reveal - 120L, 160L)
                    if (!clock.reduceMotion) {
                        val s = 0.92f + 0.05f * sin(t / 180f)
                        scaleX = s
                        scaleY = s
                        rotationZ = sin(t / 260f) * 3f
                    }
                }
                .background(palette.primaryInk.copy(alpha = 0.14f), RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "?",
                fontFamily = ReplayHeavyDisplayFamily,
                fontWeight = FontWeight.W900,
                fontSize = 96.sp,
                color = palette.primaryInk.copy(alpha = 0.72f),
            )
        }

        Burst(at = reveal + 240L, colors = confetti, modifier = Modifier.size(310.dp), seed = 11)
        // Grooves and sleeve run on the same pausable scene clock as the hook.
        Canvas(Modifier.size(sleeve * 0.94f).graphicsLayer {
            val p = if (clock.reduceMotion) 1f else easeOutCubic(window(clock.elapsed(), reveal + 120L, 680L))
            alpha = p
            translationX = direction * size.width * 0.34f * p
            if (!clock.reduceMotion) rotationZ = (clock.elapsed() - reveal).coerceAtLeast(0f) * 0.075f
        }) {
            val radius = size.minDimension / 2f
            drawCircle(Color(0xFF101014), radius)
            repeat(25) { groove ->
                drawCircle(Color.White.copy(alpha = 0.14f), radius * (0.36f + groove * 0.026f), style = Stroke(0.55.dp.toPx()))
            }
            drawArc(Color.White.copy(alpha = 0.16f), 35f, 22f, true)
            drawArc(Color.White.copy(alpha = 0.11f), 215f, 22f, true)
            drawCircle(palette.accent, radius * 0.31f)
            drawCircle(Color.Black, radius * 0.04f)
        }
        ReplayCoverArt(
            url = top.artworkUrl,
            contentDescription = null,
            size = sleeve,
            shape = RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius),
            palette = palette,
            modifier = Modifier
                .breathe(clock, start = reveal + 700L)
                .graphicsLayer {
                    val slide = if (clock.reduceMotion) 1f else easeOutCubic(window(clock.elapsed(), reveal + 120L, 680L))
                    translationX = -direction * size.width * 0.17f * slide
                    if (clock.reduceMotion) return@graphicsLayer
                    rotationZ = -direction * 4f * slide
                    rotationY = 90f * (1f - easeOutCubic(window(clock.elapsed(), reveal, 400L)))
                    cameraDistance = 14f * density
                }
                .slam(clock, start = reveal, from = 1.75f),
        )
    }

    Spacer(Modifier.height(14.dp))
    SpotlightTitle(top.title, palette, reveal, fontScale)
    top.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
        Spacer(Modifier.height(6.dp))
        Text(
            text = sub,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(large = true),
            textAlign = TextAlign.Center,
            modifier = Modifier.enter(clock, start = reveal + 420L),
        )
    }
    Spacer(Modifier.height(8.dp))
    val playsText = context.resources.getQuantityString(
        R.plurals.replay_v2_plays_count,
        top.plays.coerceAtLeast(1),
        ReplayFormatters.formatCount(top.plays.toLong()),
    )
    Text(
        text = "$playsText · ${ReplayFormatters.formatDuration(context, top.ms)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = ReplayTypographyTokens.bodySize(),
        textAlign = TextAlign.Center,
        modifier = Modifier.enter(clock, start = reveal + 620L),
    )
}

@Composable
internal fun AlbumSpotlightScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.ALBUM.revealAtMs
    val albums = snapshot.albums.take(4)
    val lead = albums.firstOrNull() ?: return
    val confetti = remember(palette) { replayConfettiColors(palette) }

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_album_kicker), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 30.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(16.dp))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .shake(clock, reveal),
        contentAlignment = Alignment.Center,
    ) {

        Burst(at = reveal + 240L, colors = confetti, modifier = Modifier.size(260.dp), seed = 13)
        ReplayCoverArt(
            url = lead.artworkUrl,
            contentDescription = lead.title,
            size = 176.dp,
            shape = RoundedCornerShape(22.dp),
            palette = palette,
            modifier = Modifier
                .breathe(clock, start = reveal + 700L)
                .slam(clock, start = reveal, from = 1.9f),
        )
    }

    if (albums.size > 1) {
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            albums.drop(1).forEachIndexed { idx, album ->
                ReplayCoverArt(
                    url = album.artworkUrl,
                    contentDescription = album.title,
                    size = 64.dp,
                    shape = RoundedCornerShape(12.dp),
                    palette = palette,
                    modifier = Modifier.enter(
                        clock = clock,
                        start = reveal + 260L + idx * 120L,
                        fromX = if (idx % 2 == 0) (-80).dp else 80.dp,
                        fromY = 0.dp,
                        fromRotation = if (idx % 2 == 0) -6f else 6f,
                        haptic = Haptic.Tap,
                    ),
                )
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    Text(
        text = lead.title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = ReplayTypographyTokens.titleSize(compact = fontScale > 1.3f),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .enter(clock, start = reveal + 300L)
            .semantics { heading() },
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = ReplayFormatters.formatDuration(context, lead.ms),
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = ReplayTypographyTokens.bodySize(),
        modifier = Modifier.enter(clock, start = reveal + 480L),
    )
}

@Composable
private fun SpotlightTitle(title: String, palette: ReplayPalette, reveal: Long, fontScale: Float) {
    // One text layout preserves graphemes, bidirectional runs and screen reader focus.
    Text(
        text = title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.titleSize(compact = fontScale > 1.3f || title.length > 32),
        textAlign = TextAlign.Center,
        modifier = Modifier.enter(LocalSlideClock.current, reveal, fromY = 18.dp, fromScale = 0.92f)
            .semantics { heading() },
    )
}

@Composable
internal fun ReplayFive(snapshot: ReplaySnapshot, artists: Boolean, palette: ReplayPalette) {
    val clock = LocalSlideClock.current
    val rows = (if (artists) snapshot.artists else snapshot.tracks).take(5)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(if (artists) R.string.top_artists else R.string.top_songs), bold = true)),
        start = ReplayTimeline.LIST_MS, style = TextStyle(fontFamily = ReplayHeavyDisplayFamily, fontSize = 30.sp),
        color = palette.primaryInk, center = true,
    )
    rows.forEachIndexed { i, row ->
        val winner = i == 0
        val cue = ReplayTimeline.cue(rows.lastIndex - i)
        val entrance = if (winner) {
            // Keep the winning title visible during the countdown. Its number lands last.
            Modifier
        } else {
            Modifier.enter(clock, start = cue, fromX = if (artists != rtl) (-40).dp else 40.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth()
                .then(entrance)
                .background(
                    if (winner) ReplayBrand.Crimson else palette.surfaceElevated.copy(alpha = 0.84f),
                    RoundedCornerShape(if (winner) 24.dp else 16.dp),
                )
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) { },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = (i + 1).toString(),
                modifier = if (winner) Modifier.slam(clock, start = cue, from = 1.45f) else Modifier,
                fontFamily = ReplayHeavyDisplayFamily,
                fontSize = if (winner) 32.sp else 24.sp,
                color = if (winner) Color.White else palette.accent,
            )
            ReplayCoverArt(
                row.artworkUrl, null, if (winner) 64.dp else 46.dp,
                if (artists) CircleShape else RoundedCornerShape(10.dp), palette,
                modifier = if (!winner || clock.reduceMotion) Modifier else Modifier.graphicsLayer {
                    val remaining = 1f - ReplayTimeline.handoff(clock.elapsed())
                    scaleX = 1f + 0.35f * remaining
                    scaleY = scaleX
                    rotationZ = (if (rtl) 1f else -1f) * 9f * remaining
                },
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = row.title,
                    color = if (winner) Color.White else palette.primaryInk,
                    fontFamily = ReplayTypographyTokens.DisplayFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = if (winner) 22.sp else 17.sp,
                )
                if (winner && clock.reduceMotion) {
                    // Static mode goes straight to the list. Retain the spotlight details.
                    val context = LocalContext.current
                    val plays = context.resources.getQuantityString(
                        R.plurals.replay_v2_plays_count, row.plays.coerceAtLeast(1),
                        ReplayFormatters.formatCount(row.plays.toLong()),
                    )
                    Text(
                        text = listOfNotNull(
                            row.subtitle?.takeIf { !artists && it.isNotBlank() },
                            plays, ReplayFormatters.formatDuration(context, row.ms),
                        ).joinToString(" · "),
                        color = Color.White, fontSize = 14.sp,
                    )
                }
            }
        }
    }
}
