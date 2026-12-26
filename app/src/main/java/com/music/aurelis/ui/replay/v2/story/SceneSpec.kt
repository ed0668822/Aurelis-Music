// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story

/**
 * Stable scene identifiers and baseline reading durations (milliseconds) matching the Replay v2
 * editorial storyboard contract.
 */
enum class ReplaySceneKind(
    val stableId: String,
    val baseDurationMs: Long,
) {
    INTRO("INTRO", 3_000L),
    TIME("TIME", 5_000L),
    ACTIVITY("ACTIVITY", 6_000L),
    ARTIST("ARTIST", 6_500L),
    TRACK("TRACK", 6_500L),
    ALBUM("ALBUM", 6_000L),
    GENRES("GENRES", 6_500L),
    HOURS("HOURS", 6_000L),
    EVOLUTION("EVOLUTION", 6_500L),
    DISCOVERY("DISCOVERY", 6_000L),
    COMEBACK("COMEBACK", 6_000L),
    STREAK("STREAK", 5_000L),
    SOURCE("SOURCE", 5_000L),
    PERSONALITY("PERSONALITY", 6_500L),
    FINAL("FINAL", 8_000L),
    ;

    /** Offset in ms into the scene when its primary reveal (and audio hook) lands. */
    val revealAtMs: Long
        get() = when (this) {
            INTRO -> 650L
            TIME -> 550L
            ACTIVITY -> 850L
            ARTIST -> 1_450L
            TRACK -> 1_250L
            ALBUM -> 800L
            GENRES -> 650L
            HOURS -> 850L
            EVOLUTION -> 700L
            DISCOVERY -> 700L
            COMEBACK -> 700L
            STREAK -> 700L
            SOURCE -> 600L
            PERSONALITY -> 650L
            FINAL -> 450L
        }

    companion object {
        private val byId = entries.associateBy { it.stableId }

        fun fromStableId(id: String): ReplaySceneKind? = byId[id]
    }
}

/** Validated immutable specification for one Replay story scene. */
data class SceneSpec(
    val id: String,
    val factIds: List<String>,
    val durationMs: Long,
    val kind: ReplaySceneKind = ReplaySceneKind.fromStableId(id) ?: ReplaySceneKind.INTRO,
    val autoAdvance: Boolean = true,
    val requiresManualAdvance: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Scene id must not be blank" }
        require(factIds.isNotEmpty()) { "Scene '$id' must reference at least one factId" }
        require(factIds.all { it.isNotBlank() }) { "Scene '$id' contains a blank factId" }
        require(factIds.distinct().size == factIds.size) { "Scene '$id' contains duplicate factIds" }
        require(durationMs in MIN_DURATION_MS..MAX_DURATION_MS) {
            "Scene '$id' durationMs=$durationMs must be within $MIN_DURATION_MS..$MAX_DURATION_MS"
        }
    }

    companion object {
        const val MIN_DURATION_MS: Long = 3_000L
        const val MAX_DURATION_MS: Long = 12_000L
        const val MAX_SCENES: Int = 14
        const val BASE_WORD_THRESHOLD: Int = 12
        const val MS_PER_EXTRA_WORD: Long = 250L
    }
}

/** Optional reading-time and cap settings for [ReplayStoryEngine]. */
data class ReplayStoryConfig(
    val maxScenes: Int = SceneSpec.MAX_SCENES,
    val accessibilityExtraMs: Long = 0L,
    val estimatedWordCountByKind: Map<ReplaySceneKind, Int> = emptyMap(),
)
