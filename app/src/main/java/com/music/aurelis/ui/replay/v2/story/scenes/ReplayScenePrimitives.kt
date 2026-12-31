// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.replay.v2.design.ReplayContrast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import com.music.aurelis.ui.replay.v2.ReplayTimeline
import com.music.aurelis.ui.replay.v2.design.ReplayBrand
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.easeOutCubic
import com.music.aurelis.ui.replay.v2.motion.window

/** Heavy display font reserved for high-impact Replay figures. */
internal val ReplayHeavyDisplayFamily = FontFamily(
    Font(R.font.sf_pro_display_heavy, FontWeight.W900),
)

/**
 * A minute dial shared by the opener, counter and record sleeves. Cache the
 * geometry per size so the scene clock only invalidates drawing.
 */
@Composable
internal fun ReplayDial(
    palette: ReplayPalette,
    start: Long,
    duration: Long,
    modifier: Modifier = Modifier,
) {
    val clock = LocalSlideClock.current
    Spacer(modifier.drawWithCache {
        val radius = size.minDimension * 0.48f
        val origin = Offset(size.width / 2f, size.height / 2f)
        val marks = List(60) { i ->
            val angle = i * PI / 30.0
            val direction = Offset(sin(angle).toFloat(), -cos(angle).toFloat())
            val length = if (i % 5 == 0) 0.11f else 0.045f
            (origin + direction * (radius * (1f - length))) to (origin + direction * radius)
        }
        val stroke = 2.dp.toPx()
        onDrawBehind {
            val progress = if (clock.reduceMotion) 1f else ReplayTimeline.ease(clock.elapsed(), start, duration)
            marks.forEachIndexed { i, (inner, outer) ->
                val major = i % 5 == 0
                val ink = when {
                    i >= progress * marks.size -> palette.primaryInk.copy(alpha = 0.16f)
                    major -> ReplayBrand.Rose
                    else -> palette.accent.copy(alpha = 0.72f)
                }
                drawLine(ink, inner, outer, if (major) stroke * 2 else stroke, StrokeCap.Round)
            }
        }
    })
}

@Composable
internal fun KickerLabel(
    text: String,
    palette: ReplayPalette,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        color = ReplayContrast.ensureMinContrast(palette.accent, palette.background, ReplayContrast.MIN_NORMAL_TEXT),
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = ReplayTypographyTokens.labelSize(),
        letterSpacing = 1.2.sp,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}

@Composable
internal fun ReplayCoverArt(
    url: String?,
    contentDescription: String?,
    size: Dp,
    shape: Shape,
    palette: ReplayPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(palette.surfaceElevated)
            .border(1.dp, palette.divider, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = remember(url, size) {
                    if (size >= 180.dp && (url.startsWith("https://lh3.googleusercontent.com/") ||
                        url.startsWith("https://yt3.googleusercontent.com/"))) {
                        url.replace(Regex("=w[0-9]+-h[0-9]+"), "=w900-h900")
                    } else url
                },
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Album,
                contentDescription = null,
                tint = palette.secondaryInk,
                modifier = Modifier.size((size * 0.36f).coerceIn(24.dp, 64.dp)),
            )
        }
    }
}

/**
 * Tilted drifting mosaic of real artworks from the active snapshot.
 * All motion runs inside `graphicsLayer` with zero per-frame recomposition.
 */
@Composable
internal fun ReplayCoverMosaic(
    artworks: List<String>,
    palette: ReplayPalette,
    start: Long,
    modifier: Modifier = Modifier,
) {
    val clock = LocalSlideClock.current
    val rows = remember(artworks) {
        val unique = artworks.filter { it.isNotBlank() }.distinct().take(WALL_ROWS * 7)
        if (unique.isEmpty()) {
            emptyList()
        } else {
            List(WALL_ROWS) { r ->
                val own = unique.filterIndexed { i, _ -> i % WALL_ROWS == r }
                own.ifEmpty { unique.drop(r % unique.size) + unique.take(r % unique.size) }
            }
        }
    }
    if (rows.isEmpty()) return

    Box(
        modifier
            .layout { measurable, constraints ->
                val bleed = WALL_BLEED.roundToPx()
                val width = constraints.maxWidth + bleed * 2
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
            }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.2f to Color.Black,
                        0.8f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(WALL_GAP, Alignment.CenterVertically),
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    rotationZ = -9f
                    if (clock.reduceMotion) {
                        alpha = 0.55f
                        return@graphicsLayer
                    }
                    val p = easeOutCubic(window(clock.elapsed(), start, 1_400L))
                    val s = 1.16f - 0.16f * p
                    scaleX = s
                    scaleY = s
                    alpha = 0.58f * easeOutCubic((p * 1.8f).coerceAtMost(1f))
                },
        ) {
            rows.forEachIndexed { r, covers ->
                clock.beat(start + r * 120L + 360L, Haptic.Tick)
                val leftward = r % 2 == 0
                val shown = remember(covers) { List(covers.size + 10) { covers[it % covers.size] } }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(WALL_GAP),
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .graphicsLayer {
                            val step = (WALL_COVER + WALL_GAP).toPx()
                            val run = (covers.size * step).coerceAtLeast(1f)
                            val t = clock.elapsed()
                            val drift = if (clock.reduceMotion) {
                                0f
                            } else {
                                (t * WALL_SPEED_DP * density / 1_000f) % run
                            }
                            val sweep = if (clock.reduceMotion) {
                                0f
                            } else {
                                (1f - easeOutCubic(window(t, start + r * 120L, 1_000L))) * 300.dp.toPx()
                            }
                            translationX = if (leftward) sweep - drift - step else drift - run - sweep
                        },
                ) {
                    shown.forEach { url ->
                        ReplayCoverArt(
                            url = url,
                            contentDescription = null,
                            size = WALL_COVER,
                            shape = RoundedCornerShape(10.dp),
                            palette = palette,
                        )
                    }
                }
            }
        }
    }
}

internal fun replayConfettiColors(palette: ReplayPalette): List<Color> = listOf(
    palette.accent,
    palette.chartAccent,
    palette.orbPrimary.copy(alpha = 1f),
    palette.primaryInk,
)

@Composable
internal fun SurfaceNoteCard(
    title: String,
    value: String,
    palette: ReplayPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ReplayLayoutTokens.CardRadius))
            .background(palette.surface.copy(alpha = 0.92f))
            .border(1.dp, palette.divider, RoundedCornerShape(ReplayLayoutTokens.CardRadius))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = ReplayTypographyTokens.bodySize(),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun CoverageBadge(coverage: Coverage, palette: ReplayPalette) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(ReplayLayoutTokens.PillRadius))
            .background(palette.surfaceElevated)
            .border(1.dp, palette.divider, RoundedCornerShape(ReplayLayoutTokens.PillRadius))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = ReplayFormatters.formatCoverageBadge(context, coverage),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private val WALL_COVER = 88.dp
private val WALL_GAP = 10.dp
private val WALL_BLEED = 84.dp
private const val WALL_ROWS = 3
private const val WALL_SPEED_DP = 15f
