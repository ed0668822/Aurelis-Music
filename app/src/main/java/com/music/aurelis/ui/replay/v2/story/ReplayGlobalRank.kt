package com.music.aurelis.ui.replay.v2.story

internal data class RankScope(
    val viewerKey: String,
    val periodUtc: String,
    val cutoffEpochMs: Long,
)

internal data class ConsolidatedRankV31(
    val scope: RankScope,
    val position: Int,
    val eligibleListeners: Int,
    val consolidated: Boolean,
    val covered: Boolean,
    val tieValidated: Boolean,
)

// Supply only after authenticated synchronization and consent for the active account.
internal data class ReplayRankBinding(
    val signature: String,
    val scope: RankScope,
    val result: ConsolidatedRankV31,
)

internal val LocalReplayRank = androidx.compose.runtime.staticCompositionLocalOf<ReplayRankBinding?> { null }

internal fun replayGlobalRank(scope: RankScope?, result: ConsolidatedRankV31?): Int? {
    if (scope == null || result == null || scope != result.scope) return null
    if (scope.viewerKey.isBlank() || scope.periodUtc.isBlank() || scope.cutoffEpochMs <= 0) return null
    if (!result.consolidated || !result.covered || !result.tieValidated) return null
    return result.position.takeIf { it in 1..50 && result.eligibleListeners >= it }
}
