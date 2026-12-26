// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.lyrics.LyricLine
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.artworkAt
import com.music.aurelis.ui.player.LyricsShareLine
import com.music.aurelis.ui.player.LyricsShareRequest
import com.music.aurelis.ui.player.SHARE_CARD_CHAR_BUDGET
import com.music.aurelis.ui.player.fitsOnCard

@Composable
internal fun MenuCover(url: String, title: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(24.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).liquidDialog(shape).clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .clickable(onClickLabel = stringResource(R.string.close), onClick = onDismiss),
        ) {
            AsyncImage(
                model = url,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
internal fun MenuLyricSelection(
    song: Song,
    lines: List<LyricLine>,
    onDismiss: () -> Unit,
    onShare: (LyricsShareRequest) -> Unit,
) {
    var selected by remember(song.videoId, lines) { mutableStateOf(emptySet<Int>()) }
    val used = selected.sumOf { lines[it].text.length }
    val indices = remember(lines) { lines.indices.filter { lines[it].text.isNotBlank() } }
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.fillMaxWidth().liquidDialog(shape).clip(shape)
                .background(MaterialTheme.colorScheme.surface).padding(16.dp),
        ) {
            Text(stringResource(R.string.lyrics_share_title), style = MaterialTheme.typography.titleMedium)
            Text("$used / $SHARE_CARD_CHAR_BUDGET", style = MaterialTheme.typography.labelMedium)
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 400.dp)) {
                items(indices.size) { position ->
                    val index = indices[position]
                    val label = lines[index].text
                    val checked = index in selected
                    val allowed = checked || fitsOnCard(used, label)
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = allowed) {
                            selected = if (checked) selected - index else selected + index
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, enabled = allowed, onCheckedChange = null)
                        Text(
                            label,
                            modifier = Modifier.padding(start = 12.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (allowed) 1f else 0.45f),
                        )
                    }
                }
            }
            Row {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val picked = selected.sorted().map { index ->
                            val line = lines[index]
                            val end = lines.getOrNull(index + 1)?.timeMs?.takeIf { it > line.timeMs && line.timeMs >= 0L }
                            LyricsShareLine(
                                text = line.text,
                                subText = null,
                                startMs = if (end != null) line.timeMs else null,
                                endMs = end,
                                timing = if (end != null) line else null,
                            )
                        }
                        onShare(LyricsShareRequest(song, song.artworkAt(1200), picked))
                    },
                ) { Text(stringResource(R.string.share)) }
            }
        }
    }
}
