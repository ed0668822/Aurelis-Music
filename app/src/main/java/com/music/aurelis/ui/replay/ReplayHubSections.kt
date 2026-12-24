// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.PAGE_GUTTER
import java.time.Month
import java.time.format.TextStyle

internal fun hubFormatRowDuration(context: Context, ms: Long): String =
    if (ms < 60_000L) {
        context.getString(R.string.replay_hub_less_than_min)
    } else {
        context.getString(R.string.minutes_short, ms / 60_000L)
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
    val tokens = rememberReplayColorTokens()
    val hours = summary.hourOfDay
    if (hours.size < 24) return
    val maxMs = hours.take(24).maxOrNull() ?: 0L
    if (maxMs <= 0L) return
    val peakHour = summary.peakHour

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
            peakHour?.let { hour ->
                Text(
                    text = formatHour(context, hour),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.W600,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tokens.accent,
                )
            }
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
                    .height(88.dp)
                    .clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (h in 0 until 24) {
                    val value = hours[h]
                    val rawFrac = (value.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                    val frac = if (value > 0L) rawFrac.coerceAtLeast(0.08f) else 0.04f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(frac)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(
                                if (h == peakHour) {
                                    tokens.accent
                                } else {
                                    tokens.onSurface.copy(alpha = 0.24f)
                                },
                            ),
                    )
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
    val annual = summary.annual ?: return
    val tokens = rememberReplayColorTokens()
    val locale = LocalConfiguration.current.locales[0]
    val byMonth = remember(annual) {
        LongArray(12).also { arr ->
            annual.months.forEach { entry ->
                val idx = entry.month.monthValue - 1
                if (idx in 0..11) {
                    arr[idx] += entry.milliseconds.coerceAtLeast(0L)
                }
            }
        }
    }
    val maxMs = byMonth.maxOrNull() ?: 0L
    if (maxMs <= 0L) return
    val peakIdx = byMonth.indices.maxByOrNull { byMonth[it] } ?: -1

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER + 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.rewind_monthly_activity),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.W700,
            ),
            color = tokens.onSurface,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (monthIdx in 0 until 12) {
                val value = byMonth[monthIdx]
                val rawFrac = (value.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                val frac = if (value > 0L) rawFrac.coerceAtLeast(0.08f) else 0.04f
                val isPeak = monthIdx == peakIdx
                val monthLabel = Month.of(monthIdx + 1).getDisplayName(TextStyle.NARROW, locale)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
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
                                .fillMaxWidth()
                                .fillMaxHeight(frac)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(
                                    if (isPeak) {
                                        tokens.accent
                                    } else {
                                        tokens.onSurface.copy(alpha = 0.24f)
                                    },
                                ),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = monthLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = ReplayHubTokens.MIN_TEXT_SIZE,
                            fontWeight = if (isPeak) FontWeight.W700 else FontWeight.W500,
                        ),
                        color = if (isPeak) tokens.accent else tokens.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
