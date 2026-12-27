// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: GPL-3.0-only

package com.music.aurelis.ui.replay.v2.story

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.design.ReplayTypographyTokens

/**
 * The "Top N" of what the scene is showing, taken from the listener's own stats: 1 for a spotlight,
 * the list length for a ranked list, and 0 for scenes without a ranking. It is not a global
 * leaderboard position, which Aurelis has no data for.
 */
internal fun replaySceneTopRank(
    kind: ReplaySceneKind,
    snapshot: ReplaySnapshot?,
    rankedListShown: Boolean,
): Int {
    if (snapshot == null) return 0
    return when (kind) {
        ReplaySceneKind.TRACK -> snapshot.tracks.size.coerceAtMost(if (rankedListShown) LIST_SIZE else 1)
        ReplaySceneKind.ARTIST -> snapshot.artists.size.coerceAtMost(if (rankedListShown) LIST_SIZE else 1)
        ReplaySceneKind.ALBUM -> snapshot.albums.size.coerceAtMost(1)
        ReplaySceneKind.GENRES -> snapshot.genres.value.orEmpty().size.coerceAtMost(LIST_SIZE)
        ReplaySceneKind.FINAL -> snapshot.tracks.size.coerceAtMost(LIST_SIZE)
        else -> 0
    }
}

@Composable
internal fun ReplayTopBadge(
    rank: Int,
    palette: ReplayPalette,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, palette.accent.copy(alpha = 0.7f), shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Color(0xFFFFD391), modifier = Modifier.size(17.dp))
        AnimatedContent(
            targetState = rank,
            transitionSpec = {
                val enter = if (reducedMotion) fadeIn(tween(160)) else fadeIn(tween(320)) + scaleIn(tween(320), initialScale = 1.5f)
                enter togetherWith fadeOut(tween(120))
            },
            label = "replay-top-rank",
        ) { shown ->
            Text(
                text = stringResource(R.string.replay_rank_value, shown),
                color = Color.White,
                fontFamily = ReplayTypographyTokens.BodyFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
        }
    }
}

private const val LIST_SIZE = 5
