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

// Production deliberately has no provider until the signed-off contract is available.
internal fun replayGlobalRank(scope: RankScope?, result: ConsolidatedRankV31?): Int? {
    if (scope == null || result == null || scope != result.scope) return null
    if (scope.viewerKey.isBlank() || scope.periodUtc.isBlank() || scope.cutoffEpochMs <= 0) return null
    if (!result.consolidated || !result.covered || !result.tieValidated) return null
    val minimum = when (result.position) {
        in 1..20 -> 50
        in 21..30 -> 60
        in 31..40 -> 80
        in 41..50 -> 100
        else -> return null
    }
    return result.position.takeIf { result.eligibleListeners >= minimum }
}
