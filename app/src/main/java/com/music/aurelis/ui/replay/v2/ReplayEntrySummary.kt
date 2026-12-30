// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.CancellationException

/**
 * Lightweight, read-only entry summary for Home and Library cards.
 *
 * Refreshes only while [active] is true, avoids resolving missing artist facts on the entry
 * path, and falls back from [ReplayPeriod.THIS_YEAR] to [ReplayPeriod.ALL_TIME] only when
 * this year has no recorded listening while older history exists.
 */
@Composable
fun rememberReplayEntrySummary(active: Boolean): ReplaySummary? {
    var summary by remember { mutableStateOf<ReplaySummary?>(null) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        summary = try {
            defaultReplaySummary(resolveArtistFacts = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            summary
        }
    }
    return summary
}

/** Only implicit entry may fall back. An explicit empty year stays empty. */
internal suspend fun defaultReplaySummary(resolveArtistFacts: Boolean): ReplaySummary {
    val year = ListeningStats.summary(ReplayPeriod.THIS_YEAR, resolveMissingArtistFacts = resolveArtistFacts)
    if (year.hasRecordedListening || ListeningStats.months().isEmpty()) return year
    return ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = resolveArtistFacts)
}
