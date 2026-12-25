// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.stats.AnnualListeningMonth
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.haptics.Haptic
import com.music.aurelis.ui.haptics.rememberHaptics
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal fun hubFormatRowDuration(context: Context, ms: Long): String =
    if (ms < 60_000L) {
        context.getString(R.string.replay_hub_less_than_min)
    } else {
        context.getString(R.string.minutes_short, ms / 60_000L)
    }

@Immutable
internal data class HubActivityPoint(
    val key: String,
    val axisLabel: String,
    val detailLabel: String,
    val ms: Long,
) {
    val minutes: Long get() = (ms.coerceAtLeast(0L)) / 60_000L
}

/**
 * Pure JVM-testable chart series builder for the interactive hub activity chart.
 * - Monthly: daily bars from [dailyMs] across the target month (preserving real daily distribution).
 * - Yearly: 12 monthly bars from [annualMonths] (falling back to [dailyMs] grouped by month).
 * - All-Time: yearly bars when multiple years exist, or monthly bars when within a single year.
 */
internal fun buildHubInteractiveChartPoints(
    period: ReplayPeriod,
    dailyMs: Map<String, Long>,
    annualMonths: List&lt;AnnualListeningMonth&gt;,
    targetMonth: YearMonth? = null,
    targetYear: Int? = null,
    locale: Locale = Locale.getDefault(),
): List&lt;HubActivityPoint&gt; {
    val effectivePeriod = period.normalizeForReplay()
    return when (effectivePeriod) {
        ReplayPeriod.THIS_MONTH -> buildMonthlyDailyPoints(dailyMs, targetMonth, locale)
        ReplayPeriod.THIS_YEAR -> buildYearlyMonthlyPoints(annualMonths, dailyMs, targetYear, locale)
        else -> buildAllTimePoints(annualMonths, dailyMs, locale)
    }
}

private fun buildMonthlyDailyPoints(
    dailyMs: Map<String, Long>,
    targetMonth: YearMonth?,
    locale: Locale,
): List&lt;HubActivityPoint&gt; {
    if (dailyMs.isEmpty()) return emptyList()
    val parsed = dailyMs.entries
        .mapNotNull { (dayStr, ms) ->
            val date = runCatching { LocalDate.parse(dayStr) }.getOrNull() ?: return@mapNotNull null
            if (ms <= 0L) return@mapNotNull null
            date to ms
        }
        .sortedBy { it.first }
    if (parsed.isEmpty()) return emptyList()

    val anchorMonth = targetMonth ?: YearMonth.from(parsed.last().first)
    val inMonth = parsed.filter { YearMonth.from(it.first) == anchorMonth }
    val activeMap = (if (inMonth.isNotEmpty()) inMonth else parsed).toMap()
    val firstDay = activeMap.keys.minOf { it.dayOfMonth }
    val lastDay = activeMap.keys.maxOf { it.dayOfMonth }
    val spanMonth = if (inMonth.isNotEmpty()) anchorMonth else YearMonth.from(activeMap.keys.first())
    val detailFmt = DateTimeFormatter.ofPattern("d MMM", locale)

    val startDay = if (lastDay - firstDay + 1 < 7) 1 else firstDay
    val endDay = maxOf(lastDay, minOf(spanMonth.lengthOfMonth(), startDay + 6))

    return (startDay..endDay).map { day ->
        val date = spanMonth.atDay(day)
        val ms = activeMap[date] ?: 0L
        HubActivityPoint(
            key = date.toString(),
            axisLabel = day.toString(),
            detailLabel = detailFmt.format(date).replaceFirstChar { it.titlecase(locale) },
            ms = ms,
        )
    }
}

private fun buildYearlyMonthlyPoints(
    annualMonths: List&lt;AnnualListeningMonth&gt;,
    dailyMs: Map<String, Long>,
    targetYear: Int?,
    locale: Locale,
): List&lt;HubActivityPoint&gt; {
    val byMonth = LongArray(12)
    if (annualMonths.isNotEmpty()) {
        annualMonths.forEach { entry ->
            if (targetYear == null || entry.month.year == targetYear) {
                val idx = entry.month.monthValue - 1
                if (idx in 0..11) byMonth[idx] += entry.milliseconds.coerceAtLeast(0L)
            }
        }
    }
    if (byMonth.all { it <= 0L } && dailyMs.isNotEmpty()) {
        dailyMs.forEach { (dayStr, ms) ->
            val date = runCatching { LocalDate.parse(dayStr) }.getOrNull() ?: return@forEach
            if (ms > 0L && (targetYear == null || date.year == targetYear)) {
                byMonth[date.monthValue - 1] += ms
            }
        }
    }
    if (byMonth.all { it <= 0L }) return emptyList()

    return (0 until 12).map { idx ->
        val month = Month.of(idx + 1)
        HubActivityPoint(
            key = "M${idx + 1}",
            axisLabel = month.getDisplayName(TextStyle.NARROW, locale).uppercase(locale),
            detailLabel = month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                .replaceFirstChar { it.titlecase(locale) },
            ms = byMonth[idx],
        )
    }
}

private fun buildAllTimePoints(
    annualMonths: List&lt;AnnualListeningMonth&gt;,
    dailyMs: Map<String, Long>,
    locale: Locale,
): List&lt;HubActivityPoint&gt; {
    val monthEntries = annualMonths
        .filter { it.milliseconds > 0L }
        .sortedBy { it.month }
    if (monthEntries.isNotEmpty()) {
        val years = monthEntries.map { it.month.year }.distinct()
        if (years.size >= 2) {
            val byYear = monthEntries.groupBy { it.month.year }
            return years.map { yr ->
                val ms = byYear[yr].orEmpty().sumOf { it.milliseconds.coerceAtLeast(0L) }
                HubActivityPoint(
                    key = yr.toString(),
                    axisLabel = "'%02d".format(Locale.ROOT, yr % 100),
                    detailLabel = yr.toString(),
                    ms = ms,
                )
            }
        }
        val shortFmt = DateTimeFormatter.ofPattern("MMM", locale)
        val fullFmt = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
        return monthEntries.map { entry ->
            HubActivityPoint(
                key = entry.month.toString(),
                axisLabel = shortFmt.format(entry.month).replaceFirstChar { it.titlecase(locale) },
                detailLabel = fullFmt.format(entry.month).replaceFirstChar { it.titlecase(locale) },
                ms = entry.milliseconds.coerceAtLeast(0L),
            )
        }
    }
    return buildMonthlyDailyPoints(dailyMs, targetMonth = null, locale = locale)
}

/**
 * Section 3 of the redesigned Replay Hub: interactive activity bar chart where tapping
 * any day, month, or year highlights the bar and reveals its exact listening minutes.
 */
@Composable
internal fun HubInteractiveActivityChart(
    period: ReplayPeriod,
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
    motionEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val locale = LocalConfiguration.current.locales[0]
    val effectivePeriod = period.normalizeForReplay()

    val points = remember(effectivePeriod, summary.dailyMs, summary.annual, summary.targetMonth, summary.targetYear, locale) {
        buildHubInteractiveChartPoints(
            period = effectivePeriod,
            dailyMs = summary.dailyMs,
            annualMonths = summary.annual?.months.orEmpty(),
            targetMonth = summary.targetMonth,
            targetYear = summary.targetYear,
            locale = locale,
        )
    }
    if (points.isEmpty()) return

    val maxMs = remember(points) { points.maxOfOrNull { it.ms } ?: 0L }
    if (maxMs <= 0L) return
    val peakIndex = remember(points) { points.indices.maxByOrNull { points[it].ms } ?: 0 }
    var selectedIndex by remember(points) { mutableIntStateOf(peakIndex) }
    val safeSelectedIndex = selectedIndex.coerceIn(0, points.lastIndex)
    val selectedPoint = points[safeSelectedIndex]

    val headingText = when (effectivePeriod) {
        ReplayPeriod.THIS_YEAR -> stringResource(R.string.rewind_monthly_activity)
        else -> stringResource(R.string.replay_activity_kicker)
    }

    val selectedDuration = if (selectedPoint.ms <= 0L) {
        context.getString(R.string.minutes_short, 0L)
    } else {
        hubFormatRowDuration(context, selectedPoint.ms)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = headingText,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.W700,
                ),
                color = tokens.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(tokens.surfaceContainerHigh)
                    .border(1.dp, tokens.outlineVariant, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = selectedPoint.detailLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = tokens.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = selectedDuration,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.W800,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tokens.accent,
                    maxLines = 1,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                .padding(horizontal = 14.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (points.size > 14) {
                val chartRowState = rememberLazyListState()
                LaunchedEffect(points, peakIndex) {
                    val target = (peakIndex - 3).coerceAtLeast(0)
                    chartRowState.scrollToItem(target)
                }
                LazyRow(
                    state = chartRowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(142.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    itemsIndexed(points, key = { _, p -> p.key }) { idx, point ->
                        InteractiveActivityBar(
                            point = point,
                            maxMs = maxMs,
                            isSelected = idx == safeSelectedIndex,
                            isPeak = idx == peakIndex,
                            tokens = tokens,
                            motionEnabled = motionEnabled,
                            onClick = {
                                if (selectedIndex != idx) {
                                    haptics.play(Haptic.Select)
                                    selectedIndex = idx
                                }
                            },
                            modifier = Modifier
                                .width(26.dp)
                                .fillMaxHeight(),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(142.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    points.forEachIndexed { idx, point ->
                        InteractiveActivityBar(
                            point = point,
                            maxMs = maxMs,
                            isSelected = idx == safeSelectedIndex,
                            isPeak = idx == peakIndex,
                            tokens = tokens,
                            motionEnabled = motionEnabled,
                            onClick = {
                                if (selectedIndex != idx) {
                                    haptics.play(Haptic.Select)
                                    selectedIndex = idx
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveActivityBar(
    point: HubActivityPoint,
    maxMs: Long,
    isSelected: Boolean,
    isPeak: Boolean,
    tokens: ReplayColorTokens,
    motionEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val rawFrac = (point.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
    val targetFrac = if (point.ms > 0L) rawFrac.coerceAtLeast(0.10f) else 0.04f
    val animatedFrac by animateFloatAsState(
        targetValue = targetFrac,
        animationSpec = tween(if (motionEnabled) 280 else 0),
        label = "hubActivityBarHeight",
    )
    val targetColor = when {
        isSelected -> tokens.accent
        isPeak -> tokens.accent.copy(alpha = 0.45f)
        point.ms > 0L -> tokens.onSurface.copy(alpha = 0.24f)
        else -> tokens.onSurface.copy(alpha = 0.10f)
    }
    val barColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(if (motionEnabled) 180 else 0),
        label = "hubActivityBarColor",
    )
    val durationLabel = if (point.ms <= 0L) {
        context.getString(R.string.minutes_short, 0L)
    } else {
        hubFormatRowDuration(context, point.ms)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(ReplayHubTokens.RADIUS_SM))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "${point.detailLabel}: $durationLabel"
            }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (isSelected) 0.92f else 0.78f)
                    .fillMaxHeight(animatedFrac)
                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                    .background(barColor),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = point.axisLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                fontWeight = if (isSelected) FontWeight.W800 else FontWeight.W500,
                fontFeatureSettings = "tnum",
            ),
            color = if (isSelected) tokens.accent else tokens.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
internal fun HubGenresSection(
    summary: ReplaySummary,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tokens = rememberReplayColorTokens()
    val topGenres = remember(summary) { summary.genres.filter { it.ms > 0L }.take(5) }
    val maxMs = topGenres.maxOfOrNull { it.ms } ?: 0L
    if (topGenres.isEmpty() || maxMs <= 0L) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.top_genres),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            topGenres.forEachIndexed { index, genre ->
                val fraction = (genre.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = genre.title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.W600,
                            ),
                            color = tokens.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = hubFormatRowDuration(context, genre.ms),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = tokens.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(tokens.surfaceContainerHigh)
                            .clearAndSetSemantics {},
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(
                                    if (index == 0) {
                                        tokens.accent
                                    } else {
                                        tokens.onSurface.copy(alpha = 0.55f)
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun HubClockSection(
    summary: ReplaySummary,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val tokens = rememberReplayColorTokens()
    val hours = summary.hourOfDay
    if (hours.size < 24) return
    val maxMs = hours.take(24).maxOrNull() ?: 0L
    if (maxMs <= 0L) return
    val peakHour = summary.peakHour ?: 0
    var selectedHour by remember(hours, peakHour) { mutableIntStateOf(peakHour.coerceIn(0, 23)) }
    val selectedMs = hours.getOrElse(selectedHour) { 0L }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.replay_hub_clock_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.W700,
                ),
                color = tokens.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            val hourText = formatHour(context, selectedHour)
            val minsText = if (selectedMs <= 0L) {
                context.getString(R.string.minutes_short, 0L)
            } else {
                hubFormatRowDuration(context, selectedMs)
            }
            Text(
                text = "$hourText · $minsText",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.W700,
                    fontFeatureSettings = "tnum",
                ),
                color = tokens.accent,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (h in 0 until 24) {
                    val value = hours[h]
                    val rawFrac = (value.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                    val frac = if (value > 0L) rawFrac.coerceAtLeast(0.08f) else 0.04f
                    val isSelected = h == selectedHour
                    val isPeak = h == peakHour
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable {
                                if (selectedHour != h) {
                                    haptics.play(Haptic.Select)
                                    selectedHour = h
                                }
                            },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(frac)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(
                                    when {
                                        isSelected -> tokens.accent
                                        isPeak -> tokens.accent.copy(alpha = 0.45f)
                                        else -> tokens.onSurface.copy(alpha = 0.24f)
                                    },
                                ),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val labelStyle = MaterialTheme.typography.labelSmall.copy(
                    fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                    fontFeatureSettings = "tnum",
                )
                Text(
                    text = stringResource(R.string.replay_hub_hour_00),
                    style = labelStyle,
                    color = tokens.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.replay_hub_hour_06),
                    style = labelStyle,
                    color = tokens.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.replay_hub_hour_12),
                    style = labelStyle,
                    color = tokens.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.replay_hub_hour_18),
                    style = labelStyle,
                    color = tokens.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun HubMonthsSection(
    period: ReplayPeriod,
    summary: ReplaySummary,
    modifier: Modifier = Modifier,
) {
    if (period != ReplayPeriod.THIS_YEAR) return
    val tokens = rememberReplayColorTokens()
    val motionEnabled = remember { android.animation.ValueAnimator.areAnimatorsEnabled() }
    HubInteractiveActivityChart(
        period = period,
        summary = summary,
        tokens = tokens,
        motionEnabled = motionEnabled,
        modifier = modifier,
    )
}
