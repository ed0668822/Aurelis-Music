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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(302.dp)
            .shake(clock, reveal),
        contentAlignment = Alignment.Center,
    ) {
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
                    modifier = Modifier.graphicsLayer {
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
            contentDescription = top.title,
            size = 286.dp,
            shape = RoundedCornerShape(28.dp),
            palette = palette,
            modifier = Modifier
                .breathe(clock, start = reveal + 700L)
                .slam(clock, start = reveal, from = 2.2f),
        )
    }

    Spacer(Modifier.height(16.dp))
    KineticText(
        runs = listOf(ReplayHeadlineRun(top.title, bold = true)),
        start = reveal + 280L,
        style = TextStyle(
            fontFamily = ReplayTypographyTokens.DisplayFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = ReplayTypographyTokens.titleSize(compact = fontScale > 1.3f),
        ),
        color = palette.primaryInk,
        center = true,
        modifier = Modifier.semantics { heading() },
    )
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(302.dp)
            .shake(clock, reveal),
        contentAlignment = Alignment.Center,
    ) {
        // Mystery sleeve breathes until the reveal flips the real artwork in.
        Box(
            modifier = Modifier
                .size(214.dp)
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
        Canvas(Modifier.size(202.dp).graphicsLayer {
            val p = if (clock.reduceMotion) 1f else easeOutCubic(window(clock.elapsed(), reveal + 120L, 680L))
            alpha = p
            translationX = size.width * 0.23f * p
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
            contentDescription = top.title,
            size = 240.dp,
            shape = RoundedCornerShape(ReplayLayoutTokens.ArtworkRadius),
            palette = palette,
            modifier = Modifier
                .breathe(clock, start = reveal + 700L)
                .graphicsLayer {
                    val slide = if (clock.reduceMotion) 1f else easeOutCubic(window(clock.elapsed(), reveal + 120L, 680L))
                    translationX = -size.width * 0.13f * slide
                    if (clock.reduceMotion) return@graphicsLayer
                    rotationZ = -4f * slide
                    rotationY = 90f * (1f - easeOutCubic(window(clock.elapsed(), reveal, 400L)))
                    cameraDistance = 14f * density
                }
                .slam(clock, start = reveal, from = 1.75f),
        )
    }

    Spacer(Modifier.height(14.dp))
    if (!clock.reduceMotion) {
        for (i in 1..top.title.length.coerceAtMost(TYPED_FELT)) {
            clock.beat(reveal + TYPE_DELAY + i * TYPE_MS, Haptic.Tick)
        }
    }
    val typedCount by remember(top.title, clock) {
        derivedStateOf {
            if (clock.reduceMotion) {
                top.title.length
            } else {
                ((clock.elapsed() - reveal - TYPE_DELAY) / TYPE_MS).toInt().coerceIn(0, top.title.length)
            }
        }
    }
    Text(
        text = top.title.take(typedCount),
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = ReplayTypographyTokens.titleSize(compact = fontScale > 1.3f),
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { heading() },
    )
    top.subtitle?.takeIf { it.isNotBlank() }?.let { sub ->
        Spacer(Modifier.height(6.dp))
        Text(
            text = sub,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(large = true),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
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

private const val TYPE_DELAY = 200L
private const val TYPE_MS = 34L
private const val TYPED_FELT = 32

@Composable
internal fun ReplayFive(snapshot: ReplaySnapshot, artists: Boolean, palette: ReplayPalette) {
    val clock = LocalSlideClock.current
    val rows = (if (artists) snapshot.artists else snapshot.tracks).take(5)
    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(if (artists) R.string.top_artists else R.string.top_songs), bold = true)),
        start = ReplayTimeline.LIST_MS, style = TextStyle(fontFamily = ReplayHeavyDisplayFamily, fontSize = 30.sp),
        color = palette.primaryInk, center = true,
    )
    rows.forEachIndexed { i, row ->
        val cue = ReplayTimeline.cue(rows.lastIndex - i)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().then(
            if (i == 0) Modifier else Modifier.enter(clock, start = cue, fromX = if (artists) (-48).dp else 48.dp)
        ),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val label = if (i == 0) Modifier.enter(clock, start = cue) else Modifier
            Text((i + 1).toString(), modifier = label, fontFamily = ReplayHeavyDisplayFamily, fontSize = 32.sp,
                color = if (i == 0) ReplayBrand.Rose else palette.primaryInk)
            ReplayCoverArt(row.artworkUrl, null, if (i == 0) 76.dp else 56.dp,
                if (artists) CircleShape else RoundedCornerShape(10.dp), palette,
                modifier = if (i != 0 || clock.reduceMotion) Modifier else Modifier.graphicsLayer {
                    val remaining = 1f - ReplayTimeline.handoff(clock.elapsed())
                    scaleX = 1f + 1.65f * remaining
                    scaleY = scaleX
                    translationX = 76.dp.toPx() * remaining
                    translationY = (rows.size - 1) * 32.dp.toPx() * remaining
                })
            Text(row.title, modifier = Modifier.weight(1f).then(label), color = palette.primaryInk, fontWeight = FontWeight.Black,
                fontSize = if (i == 0) 23.sp else 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
