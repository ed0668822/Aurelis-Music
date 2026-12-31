// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: TeamBitChord (BitChord commit 7709344e, v1.12)
// SPDX-License-Identifier: GPL-3.0-only
// Adapted from TeamBitChord/BitChord (commit 7709344e, v1.12), licensed under GPL-3.0-only.

package com.music.aurelis.ui.replay.v2.story.scenes

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.motion.Burst
import com.music.aurelis.ui.replay.v2.motion.CountUp
import com.music.aurelis.ui.replay.v2.motion.KineticText
import com.music.aurelis.ui.replay.v2.motion.LocalSlideClock
import com.music.aurelis.ui.replay.v2.motion.ReplayHeadlineRun
import com.music.aurelis.ui.replay.v2.motion.easeOutBack
import com.music.aurelis.ui.replay.v2.motion.easeOutCubic
import com.music.aurelis.ui.replay.v2.motion.enter
import com.music.aurelis.ui.replay.v2.motion.shake
import com.music.aurelis.ui.replay.v2.motion.slam
import com.music.aurelis.ui.replay.v2.motion.window
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun TimeScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.TIME.revealAtMs
    val countDuration = ReplayTimeline.COUNT_MS
    val landed = reveal + countDuration
    val totalMs = (snapshot.totalMs.value ?: 0L).coerceAtLeast(0L)
    val totalMinutes = totalMs / 60_000L
    val useMinutes = totalMs >= 60_000L
    val targetValue = if (useMinutes) totalMinutes else totalMs / 1_000L
    val finalText = if (useMinutes) {
        resources.getString(R.string.replay_v2_duration_minutes, totalMinutes.toInt())
    } else {
        resources.getString(R.string.replay_v2_duration_seconds, targetValue.toInt())
    }
    val confetti = remember(palette) { replayConfettiColors(palette) }

    clock.beat(landed, Haptic.Slam)

    KineticText(
        runs = listOf(ReplayHeadlineRun(stringResource(R.string.replay_v2_scene_time_kicker), bold = true)),
        start = 80L,
        style = TextStyle(
            fontFamily = ReplayTypographyTokens.DisplayFamily,
            fontSize = 26.sp,
            lineHeight = 30.sp,
        ),
        color = palette.accent,
        center = true,
    )
    Spacer(Modifier.height(12.dp))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 300.dp),
        contentAlignment = Alignment.Center,
    ) {
        ReplayDial(palette, reveal, countDuration, Modifier.matchParentSize())
        Spacer(Modifier.matchParentSize().drawBehind {
            val t = if (clock.reduceMotion) 0f else clock.elapsed() - landed
            if (t <= 0f) return@drawBehind
            repeat(3) { i ->
                val wave = window(t, i * 180L, 1_200L)
                if (wave > 0f && wave < 1f) {
                    drawCircle(
                        palette.accent.copy(alpha = 0.5f * (1f - wave)),
                        size.minDimension * (0.24f + 0.36f * wave),
                        style = Stroke(3.dp.toPx()),
                    )
                }
            }
        })
        Burst(at = landed, colors = confetti, modifier = Modifier.matchParentSize(), seed = 5)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.shake(clock, landed),
        ) {
            CountUp(
                target = targetValue,
                start = reveal,
                duration = countDuration,
                style = TextStyle(
                    fontFamily = ReplayHeavyDisplayFamily,
                    fontWeight = FontWeight.W900,
                    fontSize = ReplayTypographyTokens.heroFigureSize(finalText.length, fontScale),
                    letterSpacing = (-2).sp,
                    textAlign = TextAlign.Center,
                ),
                color = palette.primaryInk,
                format = { value ->
                    if (useMinutes) {
                        resources.getString(R.string.replay_v2_duration_minutes, value.toInt())
                    } else {
                        resources.getString(R.string.replay_v2_duration_seconds, value.toInt())
                    }
                },
                modifier = Modifier
                    .enter(clock, start = reveal, duration = 300L, fromY = 0.dp, fromScale = 0.65f)
                    .graphicsLayer {
                        if (clock.reduceMotion) return@graphicsLayer
                        val p = window(clock.elapsed(), landed, 340L)
                        val s = 1f + 0.12f * sin(p * PI.toFloat())
                        scaleX = s
                        scaleY = s
                    }
                    .clearAndSetSemantics {
                        heading()
                        contentDescription = finalText
                    },
            )
            if (totalMinutes >= 60L) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = ReplayFormatters.formatDuration(context, totalMs),
                    color = palette.accent,
                    fontFamily = ReplayTypographyTokens.DisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    modifier = Modifier.enter(clock, start = reveal + 250L),
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    val qualifiedMs = snapshot.qualifiedMs.value ?: 0L
    val plays = snapshot.plays.value ?: 0L
    Text(
        text = if (plays > 0L) {
            resources.getQuantityString(
                R.plurals.replay_v2_plays_count,
                plays.toInt().coerceAtLeast(1),
                ReplayFormatters.formatCount(plays),
            )
        } else {
            stringResource(R.string.replay_v2_recorded_only_note)
        },
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        textAlign = TextAlign.Center,
        modifier = Modifier.enter(clock, start = landed + 160L),
    )
    if (qualifiedMs in 1L until totalMs) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                R.string.replay_v2_qualified_time_note,
                ReplayFormatters.formatDuration(context, qualifiedMs),
            ),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = ReplayTypographyTokens.labelSize(),
            textAlign = TextAlign.Center,
            modifier = Modifier.enter(clock, start = landed + 280L),
        )
    }
    if (snapshot.totalMs.coverage == Coverage.PARTIAL) {
        Spacer(Modifier.height(12.dp))
        CoverageBadge(snapshot.totalMs.coverage, palette)
    }
}

@Composable
internal fun ActivityScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.ACTIVITY.revealAtMs
    val dayMap = snapshot.days.value.orEmpty()
    val activeDays = dayMap.values.count { it > 0L }
    val numberText = ReplayFormatters.formatCount(activeDays.toLong())

    KickerLabel(
        text = stringResource(R.string.replay_v2_scene_activity_kicker),
        palette = palette,
        modifier = Modifier.enter(clock, start = 60L),
    )
    Spacer(Modifier.height(12.dp))
    CountUp(
        target = activeDays.toLong(),
        start = 240L,
        duration = 800L,
        style = TextStyle(
            fontFamily = ReplayHeavyDisplayFamily,
            fontWeight = FontWeight.W900,
            fontSize = ReplayTypographyTokens.heroFigureSize(numberText.length, fontScale),
        ),
        color = palette.primaryInk,
        format = { ReplayFormatters.formatCount(it) },
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(4.dp))
    Text(
        text = resources.getQuantityString(
            R.plurals.replay_v2_days_count,
            activeDays.coerceAtLeast(1),
            activeDays,
        ),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        modifier = Modifier.enter(clock, start = 480L),
    )

    if (dayMap.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        ReplayDayGrid(
            dayMs = dayMap,
            highlightedDates = setOfNotNull(snapshot.busiestDay),
            highlightColor = palette.primaryInk,
            baseColor = palette.accent,
            reveal = reveal,
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp),
        )
    }

    snapshot.busiestDay?.let { busiest ->
        Spacer(Modifier.height(16.dp))
        SurfaceNoteCard(
            title = stringResource(R.string.replay_v2_moment_top_day),
            value = "${ReplayFormatters.formatShortDate(busiest)} · ${ReplayFormatters.formatDuration(context, snapshot.busiestDayMs)}",
            palette = palette,
            modifier = Modifier.enter(clock, start = reveal + 300L),
        )
    }
    if (snapshot.days.coverage == Coverage.PARTIAL) {
        Spacer(Modifier.height(12.dp))
        CoverageBadge(snapshot.days.coverage, palette)
    }
}

@Composable
internal fun StreakScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    fontScale: Float,
) {
    val resources = LocalResources.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.STREAK.revealAtMs
    val streak = snapshot.streak.value ?: return
    val num = ReplayFormatters.formatCount(streak.days.toLong())
    val streakDates = remember(streak.startDate, streak.endDate) {
        buildSet {
            var cur = streak.startDate
            var count = 0
            while (!cur.isAfter(streak.endDate) && count < 400) {
                add(cur)
                cur = cur.plusDays(1)
                count++
            }
        }
    }

    KickerLabel(
        text = stringResource(R.string.replay_v2_moment_best_streak),
        palette = palette,
        modifier = Modifier.enter(clock, start = 60L),
    )
    Spacer(Modifier.height(16.dp))
    CountUp(
        target = streak.days.toLong(),
        start = 240L,
        duration = 800L,
        style = TextStyle(
            fontFamily = ReplayHeavyDisplayFamily,
            fontWeight = FontWeight.W900,
            fontSize = ReplayTypographyTokens.heroFigureSize(num.length, fontScale),
        ),
        color = palette.primaryInk,
        format = { ReplayFormatters.formatCount(it) },
        modifier = Modifier
            .slam(clock, start = reveal, from = 1.6f)
            .semantics { heading() },
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = resources.getQuantityString(R.plurals.replay_v2_days_count, streak.days, streak.days),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.bodySize(large = true),
        modifier = Modifier.enter(clock, start = reveal + 240L),
    )

    val dayMap = snapshot.days.value.orEmpty()
    if (dayMap.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        ReplayDayGrid(
            dayMs = dayMap,
            highlightedDates = streakDates,
            highlightColor = palette.accent,
            baseColor = palette.chartAccent,
            reveal = reveal,
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp),
        )
    }

    Spacer(Modifier.height(14.dp))
    Text(
        text = "${ReplayFormatters.formatShortDate(streak.startDate)} – ${ReplayFormatters.formatShortDate(streak.endDate)}",
        color = palette.accent,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.labelSize(),
        modifier = Modifier.enter(clock, start = reveal + 420L),
    )
}

@Composable
internal fun HoursScene(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
) {
    val context = LocalContext.current
    val clock = LocalSlideClock.current
    val reveal = ReplaySceneKind.HOURS.revealAtMs
    val bins = snapshot.hours.value ?: return
    val peak = snapshot.peakHour
    val normalized = remember(bins) {
        val maxBin = bins.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        FloatArray(24) { bins.getOrElse(it) { 0L }.toFloat() / maxBin.toFloat() }
    }

    for (h in 0 until 24) {
        clock.beat(CLOCK_START + h * CLOCK_STAGGER + CLOCK_GROW * 45L / 100L, Haptic.Tick)
    }

    KickerLabel(
        text = stringResource(R.string.replay_v2_scene_hours_kicker),
        palette = palette,
        modifier = Modifier.enter(clock, start = 60L),
    )
    Spacer(Modifier.height(14.dp))

    val a11yDesc = stringResource(R.string.replay_v2_hours_chart_desc)
    Box(
        modifier = Modifier
            .fillMaxWidth(0.86f)
            .aspectRatio(1.05f)
            .semantics { contentDescription = a11yDesc },
        contentAlignment = Alignment.Center,
    ) {
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    val t = clock.elapsed()
                    val outer = size.minDimension * 0.48f
                    val inner = outer * 0.42f
                    for (h in 0 until 24) {
                        val grow = if (clock.reduceMotion) {
                            1f
                        } else {
                            easeOutBack(window(t, CLOCK_START + h * CLOCK_STAGGER, CLOCK_GROW))
                        }
                        if (grow <= 0f) continue
                        val angle = (h / 24f) * 2f * PI.toFloat() - PI.toFloat() / 2f
                        val length = (outer - inner) * (0.12f + 0.88f * normalized[h]) * grow
                        val isPeak = h == peak
                        val pulse = if (isPeak && !clock.reduceMotion && t > reveal) {
                            1f + 0.08f * sin((t - reveal) / 160f)
                        } else {
                            1f
                        }
                        val start = Offset(center.x + cos(angle) * inner, center.y + sin(angle) * inner)
                        val end = Offset(
                            center.x + cos(angle) * (inner + length * pulse),
                            center.y + sin(angle) * (inner + length * pulse),
                        )
                        drawLine(
                            color = if (isPeak && t > reveal) palette.accent else palette.primaryInk.copy(alpha = 0.48f),
                            start = start,
                            end = end,
                            strokeWidth = (if (isPeak) 9.dp else 5.dp).toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                },
        )
        if (peak != null) {
            Text(
                text = ReplayFormatters.formatHourOfDay(peak),
                color = palette.primaryInk,
                fontFamily = ReplayHeavyDisplayFamily,
                fontWeight = FontWeight.W900,
                fontSize = 34.sp,
                modifier = Modifier
                    .slam(clock, start = reveal, from = 1.9f)
                    .semantics { heading() },
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    if (peak != null) {
        Text(
            text = stringResource(R.string.replay_v2_moment_peak_hour),
            color = palette.accent,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = ReplayTypographyTokens.bodySize(large = true),
            modifier = Modifier.enter(clock, start = reveal + 300L),
        )
    }
    Spacer(Modifier.height(8.dp))

    Text(
        text = ReplayFormatters.formatDuration(context, peak?.let { bins.getOrNull(it) } ?: 0L),
        color = palette.secondaryInk,
        fontFamily = ReplayTypographyTokens.BodyFamily,
        fontSize = ReplayTypographyTokens.labelSize(),
        modifier = Modifier.enter(clock, start = reveal + 450L),
    )
}

/**
 * Day-intensity grid drawn strictly from observed [dayMs] entries with zero fabricated days.
 */
@Composable
private fun ReplayDayGrid(
    dayMs: Map<LocalDate, Long>,
    highlightedDates: Set<LocalDate>,
    highlightColor: Color,
    baseColor: Color,
    reveal: Long,
    modifier: Modifier = Modifier,
) {
    val clock = LocalSlideClock.current
    val grid = remember(dayMs) {
        val sortedDates = dayMs.keys.sorted()
        val first = maxOf(sortedDates.first(), sortedDates.last().minusDays(365))
        val last = sortedDates.last()
        val totalSpan = ChronoUnit.DAYS.between(first, last).toInt().coerceIn(0, 365)
        val dates = List(totalSpan + 1) { offset -> first.plusDays(offset.toLong()) }
        val maxVal = dayMs.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val cols = when {
            dates.size <= 7 -> dates.size.coerceAtLeast(1)
            dates.size <= 31 -> 7
            else -> 31
        }
        val rows = ((dates.size + cols - 1) / cols).coerceAtLeast(1)
        DayGridData(dates, dayMs, maxVal, cols, rows)
    }

    Spacer(
        modifier = modifier.drawBehind {
            val t = clock.elapsed()
            val cellW = size.width / grid.cols.toFloat()
            val cellH = size.height / grid.rows.toFloat()
            val cell = minOf(cellW, cellH, 38.dp.toPx())
            val gap = cell * 0.18f
            val box = (cell - gap).coerceAtLeast(2f)
            val offsetX = (size.width - grid.cols * cell) * 0.5f
            val offsetY = (size.height - grid.rows * cell) * 0.5f

            grid.dates.forEachIndexed { idx, date ->
                val r = idx / grid.cols
                val c = idx % grid.cols
                val rowIn = if (clock.reduceMotion) 1f else easeOutCubic(window(t, 200L + r * 65L, 380L))
                if (rowIn <= 0f) return@forEachIndexed
                val value = grid.dayMs[date] ?: 0L
                val isHighlighted = date in highlightedDates
                val intensity = if (value > 0L) 0.25f + 0.75f * (value.toFloat() / grid.maxVal.toFloat()) else 0.08f
                val x = offsetX + c * cell
                val y = offsetY + r * cell
                val fillColor = when {
                    isHighlighted && t >= reveal -> highlightColor
                    value > 0L -> baseColor.copy(alpha = intensity * rowIn)
                    else -> Color.White.copy(alpha = 0.08f * rowIn)
                }
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(x, y),
                    size = Size(box, box),
                    cornerRadius = CornerRadius(box * 0.28f),
                )
                if (isHighlighted && !clock.reduceMotion && t >= reveal) {
                    val p = easeOutCubic(window(t, reveal, 850L))
                    if (p in 0.01f..0.99f) {
                        drawCircle(
                            color = highlightColor.copy(alpha = 1f - p),
                            radius = box * (0.9f + p * 2.8f),
                            center = Offset(x + box * 0.5f, y + box * 0.5f),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }
            }
        },
    )
}

private data class DayGridData(
    val dates: List<LocalDate>,
    val dayMs: Map<LocalDate, Long>,
    val maxVal: Long,
    val cols: Int,
    val rows: Int,
)

private const val CLOCK_START = 140L
private const val CLOCK_STAGGER = 42L
private const val CLOCK_GROW = 480L
