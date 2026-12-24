// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.music.aurelis.R

/**
 * Native scrollable Reading Mode sheet backed by the exact same [ReplayChapterNarrative]
 * model used by the Story Canvas semantics, designed to remain legible at 200% font scale.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReplayReadingModeSheet(
    periodLabel: String,
    narratives: List<ReplayChapterNarrative>,
    currentChapterIndex: Int,
    onSelectChapter: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = rememberReplayColorTokens()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.surfaceContainer,
        contentColor = tokens.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.your_replay),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.W700,
                        color = tokens.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (periodLabel.isNotBlank()) {
                        Text(
                            text = periodLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.onSurfaceVariant,
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.done),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.W700,
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(narratives, key = { "${it.chapterIndex}_${it.chapterId.name}" }) { item ->
                    val isCurrent = (item.chapterIndex - 1) == currentChapterIndex
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .replaySolidCard(RoundedCornerShape(ReplayHubTokens.RADIUS_XL), tokens)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${item.chapterIndex}/${item.totalChapters} · ${item.title}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.W700,
                            color = if (isCurrent) tokens.accent else tokens.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (item.headline.isNotBlank()) {
                            Text(
                                text = item.headline,
                                style = MaterialTheme.typography.bodyLarge,
                                color = tokens.onSurface,
                            )
                        }
                        item.details.forEach { detail ->
                            Text(
                                text = "• $detail",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant,
                            )
                        }
                        if (!isCurrent) {
                            TextButton(
                                onClick = {
                                    onSelectChapter((item.chapterIndex - 1).coerceAtLeast(0))
                                    onDismiss()
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = "${item.chapterIndex}/${item.totalChapters}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tokens.accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
