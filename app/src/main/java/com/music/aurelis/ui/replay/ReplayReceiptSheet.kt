// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.ui.components.CompactHairlineDivider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReplayReceiptSheet(
    summary: ReplaySummary,
    tokens: ReplayColorTokens,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val breakdown = summary.sourceBreakdown

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surfaceContainer,
        contentColor = tokens.onSurface,
        shape = RoundedCornerShape(topStart = ReplayHubTokens.RADIUS_HERO, topEnd = ReplayHubTokens.RADIUS_HERO),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.replay_v2_receipt_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = tokens.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = summary.localizedLabel(context),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.W600,
                        ),
                        color = tokens.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(tokens.surfaceContainerHigh)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.replay_v2_receipt_close),
                        tint = tokens.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Text(
                text = stringResource(R.string.replay_v2_receipt_subtitle),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = tokens.onSurfaceVariant,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens, elevated = true)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ReceiptMetricRow(
                    label = stringResource(R.string.minutes_listened_title),
                    value = formatListening(context, summary.totalMs),
                    tokens = tokens,
                )
                CompactHairlineDivider()
                ReceiptMetricRow(
                    label = stringResource(R.string.replay_v2_moment_songs),
                    value = context.replayCount(summary.distinctSongs, R.plurals.replay_v2_songs_count),
                    tokens = tokens,
                )
                CompactHairlineDivider()
                ReceiptMetricRow(
                    label = stringResource(R.string.replay_v2_moment_artists),
                    value = context.replayCount(summary.distinctArtists, R.plurals.replay_v2_artists_count),
                    tokens = tokens,
                )
                CompactHairlineDivider()
                ReceiptMetricRow(
                    label = stringResource(R.string.replay_v2_receipt_sources_heading),
                    value = context.replayCount(summary.totalPlays, R.plurals.replay_v2_plays_count),
                    tokens = tokens,
                )
            }

            if (breakdown.hasLocal || breakdown.hasStreaming) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens, elevated = true)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.replay_v2_receipt_sources_heading),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.W700,
                        ),
                        color = tokens.labelMuted,
                    )
                    if (breakdown.hasLocal) {
                        val localDetail = listOf(
                            formatListening(context, breakdown.localMs),
                            context.replayCount(breakdown.localPlays, R.plurals.replay_v2_plays_count),
                        ).joinToString(" · ")
                        ReceiptMetricRow(
                            label = stringResource(R.string.replay_v2_receipt_source_local),
                            value = localDetail,
                            tokens = tokens,
                        )
                    }
                    if (breakdown.hasLocal && breakdown.hasStreaming) {
                        CompactHairlineDivider()
                    }
                    if (breakdown.hasStreaming) {
                        val streamingDetail = listOf(
                            formatListening(context, breakdown.streamingMs),
                            context.replayCount(breakdown.streamingPlays, R.plurals.replay_v2_plays_count),
                        ).joinToString(" · ")
                        ReceiptMetricRow(
                            label = stringResource(R.string.replay_v2_receipt_source_streaming),
                            value = streamingDetail,
                            tokens = tokens,
                        )
                    }
                }
            }

            summary.since?.takeIf { it.isNotBlank() }?.let { since ->
                Text(
                    text = stringResource(R.string.replay_v2_receipt_since, since),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = tokens.labelMuted,
                )
            }

            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun ReceiptMetricRow(
    label: String,
    value: String,
    tokens: ReplayColorTokens,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = tokens.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.W700,
                fontFeatureSettings = "tnum",
            ),
            color = tokens.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
