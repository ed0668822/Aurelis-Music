// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.dashboard

import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.model.Song
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.ReplayRow
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayLayoutTokens
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens
import com.music.aurelis.ui.replay.v2.intelligence.ReplayEditorialInsight
import com.music.aurelis.ui.replay.v2.story.scenes.CoverageBadge
import com.music.aurelis.ui.replay.v2.story.scenes.ReplayFormatters

@Composable
internal fun DashboardModuleCard(
    title: String,
    palette: ReplayPalette,
    coverageBadge: Coverage? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ReplayLayoutTokens.CardRadius))
            .background(palette.surface)
            .border(1.dp, palette.divider, RoundedCornerShape(ReplayLayoutTokens.CardRadius))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = palette.primaryInk,
                fontFamily = ReplayTypographyTokens.DisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (coverageBadge != null && coverageBadge != Coverage.COMPLETE) {
                CoverageBadge(coverageBadge, palette)
            }
        }
        content()
    }
}

private val ChartLeaderRed = Color(0xFFFA2D48)

/** Flat chart block: a large title over its rows, with no surrounding card. */
@Composable
internal fun ReplayChartSection(title: String, palette: ReplayPalette, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = palette.primaryInk, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.semantics { heading() })
        content()
    }
}

@Composable
internal fun RankedTrackRow(
    rank: Int,
    row: ReplayRow,
    palette: ReplayPalette,
    onPlaySong: (Song) -> Unit,
) {
    val context = LocalContext.current
    val enabled = row.playable && row.song != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ReplayLayoutTokens.MinTouchTarget)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled) { row.song?.let(onPlaySong) }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "$rank",
            color = if (rank == 1) ChartLeaderRed else palette.secondaryInk,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (rank == 1) 22.sp else 17.sp,
            modifier = Modifier.width(28.dp),
        )
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (!row.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = row.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp),
                )
            } else {
                Icon(Icons.Rounded.Album, contentDescription = null, tint = palette.secondaryInk, modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                color = if (enabled) palette.primaryInk else palette.secondaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val unavailableLabel = stringResource(R.string.replay_v2_local_unavailable)
            val sub = buildString {
                if (!row.subtitle.isNullOrBlank()) append(row.subtitle).append(" · ")
                append(ReplayFormatters.formatDuration(context, row.ms))
                if (!enabled && row.isLocal) {
                    append(" · ")
                    append(unavailableLabel)
                }
            }
            Text(
                text = sub,
                color = palette.secondaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(ReplayFormatters.formatCount(row.plays.toLong()), color = palette.secondaryInk,
            fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
internal fun RankedEntityRow(
    rank: Int,
    row: ReplayRow,
    circular: Boolean,
    palette: ReplayPalette,
    onClick: (() -> Unit)?,
) {
    val context = LocalContext.current
    val shape = if (circular) CircleShape else RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ReplayLayoutTokens.MinTouchTarget)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "$rank",
            color = if (rank == 1) ChartLeaderRed else palette.secondaryInk,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (rank == 1) 22.sp else 17.sp,
            modifier = Modifier.width(28.dp),
        )
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(shape)
                .background(palette.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (!row.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = row.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp),
                )
            } else {
                Icon(Icons.Rounded.Album, contentDescription = null, tint = palette.secondaryInk, modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                color = palette.primaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${context.resources.getQuantityString(R.plurals.replay_v2_plays_count, row.plays.coerceAtLeast(1), ReplayFormatters.formatCount(row.plays.toLong()))} · ${ReplayFormatters.formatDuration(context, row.ms)}",
                color = palette.secondaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DashboardHoursModule(snapshot: ReplaySnapshot, palette: ReplayPalette) {
    val bins = snapshot.hours.value ?: return
    val maxVal = bins.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val peak = snapshot.peakHour
    DashboardModuleCard(
        title = stringResource(R.string.replay_v2_scene_hours_kicker),
        palette = palette,
        coverageBadge = snapshot.hours.coverage,
    ) {
        if (peak != null) {
            Text(
                text = "${stringResource(R.string.replay_v2_moment_peak_hour)}: ${ReplayFormatters.formatHourOfDay(peak)}",
                color = palette.secondaryInk,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontSize = 14.sp,
            )
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(92.dp)) {
            val barW = (size.width / 24f) * 0.68f
            val gap = (size.width / 24f) * 0.32f
            bins.forEachIndexed { idx, value ->
                val h = ((value.toFloat() / maxVal.toFloat()) * size.height).coerceAtLeast(if (value > 0L) 4.dp.toPx() else 2.dp.toPx())
                drawRoundRect(
                    color = if (idx == peak) palette.accent else palette.chartAccent.copy(alpha = 0.7f),
                    topLeft = Offset(idx * (barW + gap), size.height - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(0, 6, 12, 18, 23).forEach { hr ->
                Text(ReplayFormatters.formatHourOfDay(hr), color = palette.secondaryInk, fontSize = 11.sp)
            }
        }
    }
}

@Composable
internal fun DashboardProfileModule(
    snapshot: ReplaySnapshot,
    insight: ReplayEditorialInsight,
    palette: ReplayPalette,
) {
    val context = LocalContext.current
    DashboardModuleCard(
        title = stringResource(R.string.replay_v2_scene_profile_kicker),
        palette = palette,
    ) {
        Text(
            text = ReplayFormatters.formatArchetype(context, insight.archetypeKey),
            color = palette.primaryInk,
            fontFamily = ReplayTypographyTokens.DisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
        )
        Text(
            text = stringResource(
                if (insight.isLocalRuleFallback) R.string.replay_v2_profile_local_rules else R.string.replay_v2_profile_local_aui,
            ),
            color = palette.secondaryInk,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontSize = 14.sp,
        )
        Text(
            text = stringResource(R.string.replay_v2_profile_signals_count, snapshot.personalitySignals.size),
            color = palette.accent,
            fontFamily = ReplayTypographyTokens.BodyFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
        )
    }
}

@Composable
internal fun DashboardGenresModule(
    snapshot: ReplaySnapshot,
    palette: ReplayPalette,
    onSearchGenre: (String) -> Unit,
) {
    val genres = snapshot.genres.value.orEmpty()
    if (genres.isEmpty()) return
    val maxMs = genres.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    DashboardModuleCard(
        title = stringResource(R.string.replay_v2_scene_genres_kicker),
        palette = palette,
        coverageBadge = snapshot.genres.coverage,
    ) {
        genres.take(8).forEachIndexed { idx, genre ->
            val share = (genre.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSearchGenre(genre.title) }
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = genre.title,
                        color = palette.primaryInk,
                        fontFamily = ReplayTypographyTokens.BodyFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                    )
                    val pct = snapshot.genreCoverage.sharePercentOf(genre.ms)
                    if (pct != null) {
                        Text("${pct.toInt()}%", color = palette.secondaryInk, fontSize = 12.sp)
                    }
                }
                Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
                    drawRoundRect(color = palette.surfaceElevated, cornerRadius = CornerRadius(size.height / 2f), size = size)
                    drawRoundRect(
                        color = if (idx == 0) palette.accent else palette.chartAccent,
                        cornerRadius = CornerRadius(size.height / 2f),
                        size = Size(size.width * share, size.height),
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
