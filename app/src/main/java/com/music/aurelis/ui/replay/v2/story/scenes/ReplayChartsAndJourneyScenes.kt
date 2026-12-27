// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story.scenes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.motion.CountUp
import com.music.aurelis.ui.replay.v2.motion.KineticText
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.OrbitRings
import com.music.aurelis.ui.replay.v2.motion.ReplayHeadlineRun
import com.music.aurelis.ui.replay.v2.motion.breathe
import com.music.aurelis.ui.replay.v2.motion.easeOutCubic
import com.music.aurelis.ui.replay.v2.motion.enter
import com.music.aurelis.ui.replay.v2.motion.slam
import com.music.aurelis.ui.replay.v2.motion.window
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind

@Composable
internal fun GenresScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
) {
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.GENRES.revealAtMs
    val genres = snapshot.genres.value.orEmpty().take(5)
    val maxMs = genres.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_genres_kicker), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 32.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(20.dp))

    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        genres.forEachIndexed { idx, genre ->
            val share = (genre.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
            val barStart = reveal + idx * 140L
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .enter(
                        clock = clock,
                        start = barStart,
                        duration = 520L,
                        fromX = if (idx % 2 == 0) (-120).dp else 120.dp,
                        fromY = 0.dp,
                        haptic = Haptic.Tap,
                    )
                    .then(if (idx == 0) Modifier.breathe(clock, start = barStart + 650L, amount = 0.015f) else Modifier),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${idx + 1}. ${genre.title}",
                        color = if (idx == 0) palette.accent else palette.primaryInk,
                        fontFamily = ReplayTypographyTokens.BodyFamily,
                        fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = ReplayTypographyTokens.bodySize(large = idx == 0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val pct = snapshot.genreCoverage.sharePercentOf(genre.ms)
                    if (pct != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${pct.toInt()}%",
                            color = palette.secondaryInk,
                            fontFamily = ReplayTypographyTokens.BodyFamily,
                            fontSize = ReplayTypographyTokens.labelSize(),
                        )
                    }
                }
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .drawBehind {
                            val p = if (clock.reduceMotion) {
                                1f
                            } else {
                                easeOutCubic(window(clock.elapsed(), barStart + 120L, 620L))
                            }
                            drawRoundRect(
                                color = palette.surfaceElevated,
                                cornerRadius = CornerRadius(size.height * 0.5f),
                                size = size,
                            )
                            drawRoundRect(
                                color = if (idx == 0) palette.accent else palette.chartAccent,
                                cornerRadius = CornerRadius(size.height * 0.5f),
                                size = Size(size.width * share * p, size.height),
                            )
                        },
                )
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    CoverageBadge(snapshot.genres.coverage, palette)
}

@Composable
internal fun EvolutionScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.EVOLUTION.revealAtMs
    val points = remember(snapshot.evolution) {
        snapshot.evolution.value.orEmpty().dropWhile { it.ms <= 0L }.dropLastWhile { it.ms <= 0L }
    }
    if (points.isEmpty()) return
    val maxMs = points.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    val peakPoint = remember(points) { points.maxByOrNull { it.ms } }

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_evolution_kicker), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 32.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(18.dp))

    if (points.size > 1) {
    val a11yDesc = stringResource(R.string.replay_v2_evolution_chart_desc)
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .semantics { contentDescription = a11yDesc }
            .drawBehind {
                val p = if (clock.reduceMotion) 1f else easeOutCubic(window(clock.elapsed(), reveal, 1_100L))
                val step = size.width / points.size
                points.forEachIndexed { idx, point ->
                    val growth = (p * 1.6f - 0.6f * idx / points.size).coerceIn(0f, 1f)
                    val h = size.height * (point.ms.toFloat() / maxMs) * growth
                    drawRect(if (point.ms == maxMs) palette.accent else palette.chartAccent.copy(alpha = 0.64f),
                        Offset(step * (idx + 0.1f), size.height - h), Size(step * 0.8f, h))
                }
            },
    )

    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .enter(clock, start = reveal + 200L),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = ReplayFormatters.formatShortDate(points.first().startDate),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
        )
        Text(
            text = ReplayFormatters.formatShortDate(points.last().endDate),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
        )
    }

    }
    if (peakPoint != null) {
        Spacer(Modifier.height(18.dp))
        SurfaceNoteCard(
            title = ReplayFormatters.formatShortDate(peakPoint.startDate) + " – " + ReplayFormatters.formatShortDate(peakPoint.endDate),
            value = ReplayFormatters.formatDuration(context, peakPoint.ms),
            palette = palette,
            modifier = Modifier.enter(clock, start = reveal + 480L),
        )
    }
}

@Composable
internal fun DiscoveryScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.DISCOVERY.revealAtMs
    val discovery = snapshot.discovery.value ?: return
    val num = ReplayFormatters.formatCount(discovery.newArtistCount.toLong())

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_lens_discovery), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 32.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(14.dp))

    Box(
        modifier = Modifier.size(168.dp),
        contentAlignment = Alignment.Center,
    ) {
        OrbitRings(start = reveal, color = palette.accent, modifier = Modifier.size(168.dp))
        CountUp(
            target = discovery.newArtistCount.toLong(),
            start = 260L,
            duration = 900L,
            style = TextStyle(
                fontFamily = ReplayHeavyDisplayFamily,
                fontWeight = FontWeight.W900,
                fontSize = ReplayTypographyTokens.heroFigureSize(num.length, fontScale),
            ),
            color = palette.primaryInk,
            format = { ReplayFormatters.formatCount(it) },
            modifier = Modifier.semantics { heading() },
        )
    }

    Spacer(Modifier.height(6.dp))
    Text(
        text = context.resources.getQuantityString(
            R.plurals.replay_v2_artists_count,
            discovery.newArtistCount.coerceAtLeast(1),
            num,
        ),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        modifier = Modifier.enter(clock, start = reveal + 240L),
    )

    if (discovery.newArtists.isNotEmpty()) {
        val shown = discovery.newArtists.take(4)
        Spacer(Modifier.height(18.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            modifier = Modifier.fillMaxWidth(),
        ) {
            shown.forEachIndexed { idx, artist ->
                ReplayCoverArt(
                    url = artist.artworkUrl,
                    contentDescription = artist.title,
                    size = 58.dp,
                    shape = CircleShape,
                    palette = palette,
                    modifier = Modifier.enter(
                        clock = clock,
                        start = reveal + 300L + idx * 100L,
                        fromY = 24.dp,
                        haptic = Haptic.Tick,
                    ),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = shown.joinToString(" · ") { it.title },
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.Medium,
            fontSize = ReplayTypographyTokens.bodySize(),
            textAlign = TextAlign.Center,
            modifier = Modifier.enter(clock, start = reveal + 520L),
        )
    }
}

@Composable
internal fun ComebackScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.COMEBACK.revealAtMs
    val comeback = snapshot.comeback.value ?: return
    val gapText = ReplayFormatters.formatCount(comeback.gapDays.toLong())

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_lens_comeback), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 32.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(14.dp))

    Box(
        modifier = Modifier.size(184.dp),
        contentAlignment = Alignment.Center,
    ) {
        OrbitRings(start = reveal, color = palette.accent, modifier = Modifier.size(184.dp))
        ReplayCoverArt(
            url = comeback.artworkUrl,
            contentDescription = comeback.title,
            size = 136.dp,
            shape = RoundedCornerShape(22.dp),
            palette = palette,
            modifier = Modifier
                .breathe(clock, start = reveal + 600L)
                .slam(clock, start = reveal, from = 1.9f),
        )
    }

    Spacer(Modifier.height(14.dp))
    Text(
        text = stringResource(R.string.replay_v2_comeback_days, gapText),
        color = palette.primaryInk,
        fontFamily = ReplayHeavyDisplayFamily,
        fontWeight = FontWeight.W900,
        fontSize = ReplayTypographyTokens.heroFigureSize(gapText.length + 2, fontScale),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .enter(clock, start = reveal + 240L)
            .semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = comeback.title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = ReplayTypographyTokens.titleSize(compact = true),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.enter(clock, start = reveal + 380L),
    )
    comeback.artist?.takeIf { it.isNotBlank() }?.let { artist ->
        Spacer(Modifier.height(4.dp))
        Text(
            text = artist,
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.bodySize(),
            modifier = Modifier.enter(clock, start = reveal + 460L),
        )
    }
    Spacer(Modifier.height(10.dp))
    Text(
        text = "${ReplayFormatters.formatShortDate(comeback.previousDate)} → ${ReplayFormatters.formatShortDate(comeback.returnDate)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.labelSize(),
        modifier = Modifier.enter(clock, start = reveal + 560L),
    )
}

@Composable
internal fun SourceScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val src = snapshot.source.value ?: return
    val total = src.totalMs.coerceAtLeast(1L)
    val localPct = (100.0 * src.localMs / total + 0.5).toInt().coerceIn(0, 100)
    val unclassified = (snapshot.totalMs.value ?: total) - total

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_receipt_sources_heading), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 32.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(24.dp))
    Spacer(Modifier.fillMaxWidth().height(68.dp).drawBehind {
        val p = if (clock.reduceMotion) 1f else easeOutCubic(window(clock.elapsed(), 160L, 760L))
        val split = size.width * (src.localMs.toFloat() / total)
        drawRect(palette.accent, size = Size(split * p, size.height))
        drawRect(palette.chartAccent, Offset(size.width - (size.width - split) * p, 0f),
            Size((size.width - split) * p, size.height))
    })
    Spacer(Modifier.height(16.dp))
    SurfaceNoteCard(
        title = stringResource(R.string.replay_v2_receipt_source_local),
        value = "${ReplayFormatters.formatDuration(context, src.localMs)} · ${localPct}%",
        palette = palette,
        modifier = Modifier.enter(clock, start = 280L, fromX = (-80).dp, fromY = 0.dp, haptic = Haptic.Tap),
    )
    Spacer(Modifier.height(12.dp))
    SurfaceNoteCard(
        title = stringResource(R.string.replay_v2_receipt_source_streaming),
        value = "${ReplayFormatters.formatDuration(context, src.streamingMs)} · ${100 - localPct}%",
        palette = palette,
        modifier = Modifier.enter(clock, start = 440L, fromX = 80.dp, fromY = 0.dp, haptic = Haptic.Tap),
    )
    if (unclassified > 0L) {
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.replay_source_gap, ReplayFormatters.formatDuration(context, unclassified)),
            color = palette.secondaryInk, textAlign = TextAlign.Center)
    }
    if (src.hasHybridClassification) {
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.replay_v2_source_hybrid_note),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
            textAlign = TextAlign.Center,
            modifier = Modifier.enter(clock, start = 620L),
        )
    }
}

@Composable
internal fun PersonalityScene(
    snapshot: ReplaySnapshot,
    insight: ReplayEditorialInsight,
    palette: ReplayPalette,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.PERSONALITY.revealAtMs

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_profile_kicker), bold = true)),
        start = 80L,
        style = TextStyle(fontFamily = ReplayTypographyTokens.DisplayFamily, fontSize = 32.sp, fontWeight = FontWeight.Black),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(20.dp))
    val title = ReplayFormatters.formatArchetype(context, insight.archetypeKey)
    Text(
        text = title,
        color = palette.primaryInk,
        fontFamily = ReplayTypographyTokens.DisplayFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = ReplayTypographyTokens.titleSize(),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .slam(clock, start = reveal, from = 1.6f)
            .semantics { heading() },
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(
            if (insight.isLocalRuleFallback) R.string.replay_v2_profile_local_rules else R.string.replay_v2_profile_local_aui,
        ),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(),
        textAlign = TextAlign.Center,
        modifier = Modifier.enter(clock, start = reveal + 260L),
    )
    Spacer(Modifier.height(18.dp))
    SurfaceNoteCard(
        title = stringResource(R.string.replay_v2_profile_evidence_label),
        value = stringResource(R.string.replay_v2_profile_signals_count, snapshot.personalitySignals.size),
        palette = palette,
        modifier = Modifier.enter(clock, start = reveal + 420L),
    )
}
