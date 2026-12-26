// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.render

import androidx.compose.ui.graphics.toArgb
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import kotlinx.serialization.Serializable

enum class ReplayExportFormat {
    PNG,
    MP4,
}

enum class ReplayExportAspect(
    val width: Int,
    val height: Int,
    val fallbackWidth: Int,
    val fallbackHeight: Int,
    val labelKey: String,
) {
    PORTRAIT_9_16(1080, 1920, 720, 1280, "9:16"),
    SQUARE_1_1(1080, 1080, 720, 720, "1:1"),
}

/** Pure deterministic 30fps presentation-time helpers shared by preview and Media3 export. */
object ReplayExportTimeline {
    const val FPS: Int = 30
    const val MIN_REEL_MS: Long = 15_000L
    const val MAX_REEL_MS: Long = 45_000L
    const val MIN_SCENES_FOR_REEL: Int = 3
    const val MAX_SCENES_FOR_REEL: Int = 6
    const val BITRATE_1080P: Int = 8_000_000
    const val BITRATE_720P: Int = 4_000_000
    const val SAFE_HORIZONTAL_FRACTION: Float = 0.05f
    const val SAFE_VERTICAL_FRACTION: Float = 0.08f
    const val TIMELINE_VERSION: Int = 1

    fun framePresentationTimeUs(frameIndex: Int, fps: Int = FPS): Long {
        require(frameIndex >= 0) { "frameIndex must be non-negative" }
        require(fps > 0) { "fps must be positive" }
        return (frameIndex.toLong() * 1_000_000L) / fps.toLong()
    }

    fun totalFrameCount(durationMs: Long, fps: Int = FPS): Int {
        if (durationMs <= 0L) return 0
        require(fps > 0) { "fps must be positive" }
        return ((durationMs * fps.toLong()) / 1_000L).toInt().coerceAtLeast(1)
    }

    fun bitrateFor(width: Int, height: Int): Int =
        if (maxOf(width, height) >= 1080) BITRATE_1080P else BITRATE_720P
}

/** Frozen serializable palette snapshot embedded inside a [ReplayRenderPlan]. */
@Serializable
data class FrozenRenderPalette(
    val backgroundArgb: Int,
    val surfaceArgb: Int,
    val primaryInkArgb: Int,
    val secondaryInkArgb: Int,
    val accentArgb: Int,
    val accentInkArgb: Int,
    val chartAccentArgb: Int,
    val orbPrimaryArgb: Int,
    val orbSecondaryArgb: Int,
) {
    companion object {
        fun from(palette: ReplayPalette): FrozenRenderPalette = FrozenRenderPalette(
            backgroundArgb = palette.background.toArgb(),
            surfaceArgb = palette.surface.toArgb(),
            primaryInkArgb = palette.primaryInk.toArgb(),
            secondaryInkArgb = palette.secondaryInk.toArgb(),
            accentArgb = palette.accent.toArgb(),
            accentInkArgb = palette.accentInk.toArgb(),
            chartAccentArgb = palette.chartAccent.toArgb(),
            orbPrimaryArgb = palette.orbPrimary.toArgb(),
            orbSecondaryArgb = palette.orbSecondary.toArgb(),
        )
    }
}

@Serializable
data class RenderBarItem(
    val label: String,
    val valueText: String,
    val fraction: Float,
)

/** One frozen, immutable scene frame specification shared by PNG and MP4 rendering. */
@Serializable
data class ReplayRenderScene(
    val sceneId: String,
    val kindName: String,
    val kicker: String,
    val headline: String,
    val subtitle: String,
    val detail: String? = null,
    val artworkUrl: String? = null,
    val stagedArtworkPath: String? = null,
    val circularArtwork: Boolean = false,
    val durationMs: Long,
    val startOffsetMs: Long,
    val bars: List<RenderBarItem> = emptyList(),
)

/** Complete frozen render specification guaranteed never to read live mutable app state. */
@Serializable
data class ReplayRenderPlan(
    val planId: String,
    val snapshotKey: String,
    val snapshotSignature: String,
    val format: ReplayExportFormat,
    val aspect: ReplayExportAspect,
    val timelineVersion: Int = ReplayExportTimeline.TIMELINE_VERSION,
    val brandMark: String = "AURELIS",
    val periodLabel: String,
    val totalDurationMs: Long,
    val fps: Int = ReplayExportTimeline.FPS,
    val safeHorizontalFraction: Float = ReplayExportTimeline.SAFE_HORIZONTAL_FRACTION,
    val safeVerticalFraction: Float = ReplayExportTimeline.SAFE_VERTICAL_FRACTION,
    val palette: FrozenRenderPalette,
    val scenes: List<ReplayRenderScene>,
    val hideTotals: Boolean = false,
    val hideTopTracks: Boolean = false,
) {
    val totalFrames: Int get() = ReplayExportTimeline.totalFrameCount(totalDurationMs, fps)

    fun sceneAt(presentationTimeUs: Long): ReplayRenderScene {
        val atMs = (presentationTimeUs.coerceAtLeast(0L) / 1_000L)
        return scenes.firstOrNull { atMs >= it.startOffsetMs && atMs < it.startOffsetMs + it.durationMs }
            ?: scenes.last()
    }
}

data class ReplayRenderCopy(
    val periodLabel: String,
    val kickersByKind: Map<ReplaySceneKind, String>,
    val totalDurationText: String,
    val playsText: String,
    val activeDaysText: String,
    val finalHeadline: String,
    val hiddenLabel: String,
    val sourceLocalText: String? = null,
    val sourceStreamingText: String? = null,
    val streakText: String? = null,
    val comebackText: String? = null,
    val discoveryText: String? = null,
    val archetypeText: String? = null,
)

/** Pure builder freezing a [ReplaySnapshot] + selected [SceneSpec]s into a [ReplayRenderPlan]. */
object ReplayRenderPlanBuilder {

    fun build(
        planId: String,
        snapshot: ReplaySnapshot,
        availableScenes: List<SceneSpec>,
        selectedSceneIds: List<String>,
        format: ReplayExportFormat,
        aspect: ReplayExportAspect,
        palette: ReplayPalette,
        copy: ReplayRenderCopy,
        hideTotals: Boolean = false,
        hideTopTracks: Boolean = false,
    ): ReplayRenderPlan {
        val byId = availableScenes.associateBy { it.id }
        val chosen = selectedSceneIds.mapNotNull { byId[it] }
            .ifEmpty {
                if (format == ReplayExportFormat.PNG) listOfNotNull(availableScenes.firstOrNull())
                else availableScenes.take(ReplayExportTimeline.MAX_SCENES_FOR_REEL)
            }
        val capped = if (format == ReplayExportFormat.PNG) {
            chosen.take(1)
        } else {
            chosen.take(ReplayExportTimeline.MAX_SCENES_FOR_REEL)
        }

        val rawDurations = capped.map { spec ->
            if (format == ReplayExportFormat.PNG) spec.durationMs
            else spec.durationMs.coerceIn(3_000L, 12_000L)
        }
        val normalizedDurations = if (format == ReplayExportFormat.MP4 && rawDurations.isNotEmpty()) {
            val rawTotal = rawDurations.sum()
            val targetTotal = rawTotal.coerceIn(
                ReplayExportTimeline.MIN_REEL_MS,
                ReplayExportTimeline.MAX_REEL_MS,
            )
            val scale = targetTotal.toDouble() / rawTotal.coerceAtLeast(1L).toDouble()
            rawDurations.map { (it * scale).toLong().coerceAtLeast(2_500L) }
        } else {
            rawDurations
        }

        var cursorMs = 0L
        val frozenScenes = capped.mapIndexed { idx, spec ->
            val dur = normalizedDurations.getOrElse(idx) { 5_000L }
            val built = buildScene(
                spec = spec,
                snapshot = snapshot,
                copy = copy,
                durationMs = dur,
                startOffsetMs = cursorMs,
                hideTotals = hideTotals,
                hideTopTracks = hideTopTracks,
            )
            cursorMs += dur
            built
        }

        return ReplayRenderPlan(
            planId = planId,
            snapshotKey = snapshot.key,
            snapshotSignature = snapshot.signature,
            format = format,
            aspect = aspect,
            periodLabel = copy.periodLabel,
            totalDurationMs = cursorMs.coerceAtLeast(1_000L),
            palette = FrozenRenderPalette.from(palette),
            scenes = frozenScenes,
            hideTotals = hideTotals,
            hideTopTracks = hideTopTracks,
        )
    }

    private fun buildScene(
        spec: SceneSpec,
        snapshot: ReplaySnapshot,
        copy: ReplayRenderCopy,
        durationMs: Long,
        startOffsetMs: Long,
        hideTotals: Boolean,
        hideTopTracks: Boolean,
    ): ReplayRenderScene {
        val kicker = copy.kickersByKind[spec.kind].orEmpty()
        return when (spec.kind) {
            ReplaySceneKind.INTRO -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = "AURELIS REPLAY",
                headline = copy.periodLabel,
                subtitle = if (hideTotals) copy.hiddenLabel else copy.totalDurationText,
                artworkUrl = snapshot.hero?.artworkUrl,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.TIME -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = if (hideTotals) copy.hiddenLabel else copy.totalDurationText,
                subtitle = if (hideTotals) "" else copy.playsText,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.ACTIVITY -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.activeDaysText,
                subtitle = copy.periodLabel,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.TRACK -> {
                val top = snapshot.tracks.firstOrNull()
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = if (hideTopTracks || top == null) copy.hiddenLabel else top.title,
                    subtitle = if (hideTopTracks) "" else top?.subtitle.orEmpty(),
                    artworkUrl = if (hideTopTracks) null else top?.artworkUrl,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                )
            }
            ReplaySceneKind.ARTIST -> {
                val top = snapshot.artists.firstOrNull()
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = top?.title ?: copy.periodLabel,
                    subtitle = copy.playsText.takeUnless { hideTotals }.orEmpty(),
                    artworkUrl = top?.artworkUrl,
                    circularArtwork = true,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                )
            }
            ReplaySceneKind.ALBUM -> {
                val top = snapshot.albums.firstOrNull()
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = top?.title ?: copy.periodLabel,
                    subtitle = top?.subtitle.orEmpty(),
                    artworkUrl = top?.artworkUrl,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                )
            }
            ReplaySceneKind.GENRES -> {
                val genres = snapshot.genres.value.orEmpty().take(4)
                val maxMs = genres.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = genres.firstOrNull()?.title ?: copy.periodLabel,
                    subtitle = "",
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    bars = genres.map { row ->
                        RenderBarItem(
                            label = row.title,
                            valueText = snapshot.genreCoverage.sharePercentOf(row.ms)?.let { "${it.toInt()}%" }.orEmpty(),
                            fraction = (row.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f),
                        )
                    },
                )
            }
            ReplaySceneKind.HOURS -> {
                val bins = snapshot.hours.value.orEmpty()
                val maxBin = bins.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = snapshot.peakHour?.let { "${it.toString().padStart(2, '0')}:00" } ?: copy.periodLabel,
                    subtitle = copy.periodLabel,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    bars = bins.mapIndexed { h, v ->
                        RenderBarItem(label = h.toString(), valueText = "", fraction = (v.toFloat() / maxBin.toFloat()).coerceIn(0f, 1f))
                    },
                )
            }
            ReplaySceneKind.EVOLUTION -> {
                val pts = snapshot.evolution.value.orEmpty()
                val maxMs = pts.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = copy.periodLabel,
                    subtitle = pts.firstOrNull()?.key.orEmpty() + " → " + pts.lastOrNull()?.key.orEmpty(),
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    bars = pts.map { RenderBarItem(it.key, "", (it.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)) },
                )
            }
            ReplaySceneKind.DISCOVERY -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.discoveryText ?: copy.periodLabel,
                subtitle = snapshot.discovery.value?.newArtists?.take(2)?.joinToString(" · ") { it.title }.orEmpty(),
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.COMEBACK -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = snapshot.comeback.value?.title ?: copy.periodLabel,
                subtitle = copy.comebackText.orEmpty(),
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.STREAK -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.streakText ?: copy.periodLabel,
                subtitle = copy.periodLabel,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.SOURCE -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.sourceLocalText.orEmpty(),
                subtitle = copy.sourceStreamingText.orEmpty(),
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.PERSONALITY -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.archetypeText ?: copy.periodLabel,
                subtitle = copy.periodLabel,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
            ReplaySceneKind.FINAL -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = copy.periodLabel,
                headline = copy.finalHeadline,
                subtitle = if (hideTotals) copy.hiddenLabel else copy.totalDurationText,
                detail = if (hideTotals) null else copy.playsText,
                artworkUrl = snapshot.hero?.artworkUrl,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
            )
        }
    }
}
