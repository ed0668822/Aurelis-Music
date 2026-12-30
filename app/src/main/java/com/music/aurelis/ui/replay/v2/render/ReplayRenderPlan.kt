// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.render

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import androidx.compose.ui.graphics.toArgb
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot
import com.music.aurelis.ui.replay.v2.design.ReplayPalette
import com.music.aurelis.ui.replay.v2.story.ReplaySceneKind
import com.music.aurelis.ui.replay.v2.story.SceneSpec
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit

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
    const val MIN_REEL_MS: Long = SceneSpec.MIN_DURATION_MS
    const val MAX_REEL_MS: Long = SceneSpec.MAX_SCENES * SceneSpec.MAX_DURATION_MS
    const val MIN_SCENES_FOR_REEL: Int = 1
    const val MAX_SCENES_FOR_REEL: Int = SceneSpec.MAX_SCENES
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
        if (minOf(width, height) >= 1080) BITRATE_1080P else BITRATE_720P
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
    val surfaceElevatedArgb: Int = surfaceArgb,
    val dividerArgb: Int = 0x28FFFFFF,
    val statusScrimArgb: Int = 0x85000000.toInt(),
    val reduceDynamicBlur: Boolean = false,
    val isAmoled: Boolean = false,
) {
    companion object {
        fun from(
            palette: ReplayPalette,
            reduceDynamicBlur: Boolean = false,
        ): FrozenRenderPalette = FrozenRenderPalette(
            backgroundArgb = palette.background.toArgb(),
            surfaceArgb = palette.surface.toArgb(),
            primaryInkArgb = palette.primaryInk.toArgb(),
            secondaryInkArgb = palette.secondaryInk.toArgb(),
            accentArgb = palette.accent.toArgb(),
            accentInkArgb = palette.accentInk.toArgb(),
            chartAccentArgb = palette.chartAccent.toArgb(),
            orbPrimaryArgb = palette.orbPrimary.toArgb(),
            orbSecondaryArgb = palette.orbSecondary.toArgb(),
            surfaceElevatedArgb = palette.surfaceElevated.toArgb(),
            dividerArgb = palette.divider.toArgb(),
            statusScrimArgb = palette.statusScrim.toArgb(),
            reduceDynamicBlur = reduceDynamicBlur,
            isAmoled = palette.isAmoled,
        )
    }
}

@Serializable
data class RenderBarItem(
    val label: String,
    val valueText: String,
    val fraction: Float,
)

@Serializable
data class RenderDayCell(
    val intensity: Float,
    val highlighted: Boolean = false,
)

@Serializable
data class RenderSummaryColumn(
    val title: String,
    val items: List<String>,
)

@Serializable
data class ReplaySceneAudioClip(
    val videoId: String,
    val localUri: String? = null,
    val startMs: Long = 0L,
    val trackDurationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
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
    val secondaryHeadline: String? = null,
    val noteCardTitle: String? = null,
    val noteCardValue: String? = null,
    val secondaryNoteTitle: String? = null,
    val secondaryNoteValue: String? = null,
    val extraArtworkUrls: List<String> = emptyList(),
    val stagedExtraArtworkPaths: List<String> = emptyList(),
    val dayGridCells: List<RenderDayCell> = emptyList(),
    val dayGridCols: Int = 0,
    val peakHourIndex: Int? = null,
    val summaryColumns: List<RenderSummaryColumn> = emptyList(),
    val countdownTitles: List<String> = emptyList(),
    val audioClip: ReplaySceneAudioClip? = null,
    val rankAudio: List<ReplaySceneAudioClip?> = emptyList(),
) {
    val hasCountdown: Boolean get() = countdownTitles.size in 2..5 &&
        (kindName == ReplaySceneKind.TRACK.name || kindName == ReplaySceneKind.ARTIST.name)

    // A missing rank still ends the previous song. Pass explicit silent spans to
    // the existing mixer, keeping the picture and the original scene intact.
    internal fun soundtrackSpans(): List<ReplayRenderScene> {
        if (!hasCountdown || rankAudio.isEmpty()) return listOf(this)
        return buildList {
            var from = 0L
            var clip = audioClip
            fun appendUntil(end: Long) {
                if (end > from) add(this@ReplayRenderScene.copy(
                    startOffsetMs = startOffsetMs + from,
                    durationMs = end - from,
                    audioClip = clip,
                    rankAudio = emptyList(),
                ))
                from = end
            }
            for (index in countdownTitles.indices) {
                val cue = ReplayTimeline.cue(index)
                if (cue >= durationMs) break
                appendUntil(cue)
                clip = rankAudio.getOrNull(index)
            }
            appendUntil(durationMs)
        }
    }
}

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
    val reduceMotion: Boolean = false,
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
    val introSubtitle: String? = null,
    val timeHeroText: String? = null,
    val timeQualifiedNote: String? = null,
    val activeDaysHeroText: String? = null,
    val busiestDayTitle: String? = null,
    val busiestDayValue: String? = null,
    val topArtistDetail: String? = null,
    val topTrackDetail: String? = null,
    val topAlbumDurationText: String? = null,
    val peakHourSubtitle: String? = null,
    val hoursTotalDurationText: String? = null,
    val evolutionPeakTitle: String? = null,
    val evolutionPeakValue: String? = null,
    val discoveryHeroText: String? = null,
    val comebackDateRange: String? = null,
    val streakHeroText: String? = null,
    val streakDateRange: String? = null,
    val sourceLocalLabel: String? = null,
    val sourceLocalValue: String? = null,
    val sourceStreamingLabel: String? = null,
    val sourceStreamingValue: String? = null,
    val sourceHybridNote: String? = null,
    val personalitySubtitle: String? = null,
    val personalityEvidenceLabel: String? = null,
    val personalityEvidenceValue: String? = null,
    val finalTopArtistsHeading: String? = null,
    val finalTopTracksHeading: String? = null,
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
        sceneAudioClips: Map<ReplaySceneKind, ReplaySceneAudioClip> = emptyMap(),
        reduceMotion: Boolean = false,
        reduceDynamicBlur: Boolean = false,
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

        // Preserve exact on-screen order and per-scene durationMs without truncating or rescaling.
        var cursorMs = 0L
        val frozenScenes = capped.map { spec ->
            val dur = spec.durationMs
            val built = buildScene(
                spec = spec,
                snapshot = snapshot,
                copy = copy,
                durationMs = dur,
                startOffsetMs = cursorMs,
                hideTotals = hideTotals,
                hideTopTracks = hideTopTracks,
                audioClip = if (format == ReplayExportFormat.MP4) sceneAudioClips[spec.kind]?.copy(playbackSpeed = 1f) else null,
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
            palette = FrozenRenderPalette.from(palette, reduceDynamicBlur = reduceDynamicBlur),
            scenes = frozenScenes,
            hideTotals = hideTotals,
            hideTopTracks = hideTopTracks,
            reduceMotion = reduceMotion,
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
        audioClip: ReplaySceneAudioClip?,
    ): ReplayRenderScene {
        val kicker = copy.kickersByKind[spec.kind].orEmpty()
        return when (spec.kind) {
            ReplaySceneKind.INTRO -> {
                val mosaic = if (hideTopTracks) {
                    emptyList()
                } else {
                    buildList {
                        snapshot.hero?.artworkUrl?.let(::add)
                        snapshot.tracks.mapNotNullTo(this) { it.artworkUrl }
                        snapshot.albums.mapNotNullTo(this) { it.artworkUrl }
                    }.filter { it.isNotBlank() }.distinct().take(9)
                }
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker.takeIf { it.isNotBlank() } ?: "AURELIS REPLAY",
                    headline = copy.periodLabel,
                    subtitle = copy.introSubtitle ?: if (hideTotals) copy.hiddenLabel else copy.totalDurationText,
                    artworkUrl = if (hideTopTracks) null else snapshot.hero?.artworkUrl,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    extraArtworkUrls = mosaic,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.TIME -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = if (hideTotals) copy.hiddenLabel else (copy.timeHeroText ?: copy.totalDurationText),
                secondaryHeadline = if (
                    hideTotals || copy.timeHeroText == null || copy.timeHeroText == copy.totalDurationText
                ) {
                    null
                } else {
                    copy.totalDurationText
                },
                subtitle = if (hideTotals) "" else copy.playsText,
                detail = if (hideTotals) null else copy.timeQualifiedNote,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
                audioClip = audioClip,
            )
            ReplaySceneKind.ACTIVITY -> {
                val dayMap = snapshot.days.value.orEmpty()
                val (cells, cols) = buildDayGrid(dayMap, setOfNotNull(snapshot.busiestDay))
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = copy.activeDaysHeroText ?: copy.activeDaysText,
                    subtitle = if (copy.activeDaysHeroText != null) copy.activeDaysText else copy.periodLabel,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    noteCardTitle = copy.busiestDayTitle,
                    noteCardValue = if (hideTotals) null else copy.busiestDayValue,
                    dayGridCells = cells,
                    dayGridCols = cols,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.TRACK -> {
                val top = snapshot.tracks.firstOrNull()
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = if (hideTopTracks || top == null) copy.hiddenLabel else top.title,
                    countdownTitles = if (hideTopTracks) emptyList() else snapshot.tracks.take(5).map { it.title },
                    subtitle = if (hideTopTracks) "" else top?.subtitle.orEmpty(),
                    detail = if (hideTopTracks || hideTotals) null else copy.topTrackDetail,
                    artworkUrl = if (hideTopTracks) null else top?.artworkUrl,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.ARTIST -> {
                val top = snapshot.artists.firstOrNull()
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = top?.title ?: copy.periodLabel,
                    countdownTitles = snapshot.artists.take(5).map { it.title },
                    subtitle = if (hideTotals) "" else (copy.topArtistDetail ?: copy.playsText),
                    artworkUrl = top?.artworkUrl,
                    circularArtwork = true,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.ALBUM -> {
                val top = snapshot.albums.firstOrNull()
                val extra = snapshot.albums.drop(1).take(3).mapNotNull { it.artworkUrl?.takeIf(String::isNotBlank) }
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = top?.title ?: copy.periodLabel,
                    subtitle = if (hideTotals) top?.subtitle.orEmpty() else (copy.topAlbumDurationText ?: top?.subtitle.orEmpty()),
                    artworkUrl = top?.artworkUrl,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    extraArtworkUrls = extra,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.GENRES -> {
                val genres = snapshot.genres.value.orEmpty().take(5)
                val maxMs = genres.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = if (genres.isEmpty()) copy.periodLabel else "",
                    subtitle = "",
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    bars = genres.mapIndexed { idx, row ->
                        RenderBarItem(
                            label = "${idx + 1}. ${row.title}",
                            valueText = snapshot.genreCoverage.sharePercentOf(row.ms)?.let { "${it.toInt()}%" }.orEmpty(),
                            fraction = (row.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f),
                        )
                    },
                    audioClip = audioClip,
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
                    subtitle = copy.peakHourSubtitle ?: copy.periodLabel,
                    detail = if (hideTotals) null else copy.hoursTotalDurationText,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    bars = bins.mapIndexed { h, v ->
                        RenderBarItem(
                            label = h.toString(),
                            valueText = "",
                            fraction = (v.toFloat() / maxBin.toFloat()).coerceIn(0f, 1f),
                        )
                    },
                    peakHourIndex = snapshot.peakHour,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.EVOLUTION -> {
                val pts = snapshot.evolution.value.orEmpty()
                val maxMs = pts.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = "",
                    subtitle = if (pts.isEmpty()) "" else pts.first().key + " → " + pts.last().key,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    bars = pts.map { RenderBarItem(it.key, "", (it.ms.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)) },
                    noteCardTitle = copy.evolutionPeakTitle,
                    noteCardValue = if (hideTotals) null else copy.evolutionPeakValue,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.DISCOVERY -> {
                val shown = snapshot.discovery.value?.newArtists?.take(4).orEmpty()
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = copy.discoveryHeroText ?: copy.discoveryText ?: copy.periodLabel,
                    subtitle = if (copy.discoveryHeroText != null) copy.discoveryText.orEmpty() else "",
                    detail = shown.takeIf { it.isNotEmpty() }?.joinToString(" · ") { it.title },
                    circularArtwork = true,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    extraArtworkUrls = shown.mapNotNull { it.artworkUrl?.takeIf(String::isNotBlank) },
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.COMEBACK -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.comebackText ?: copy.periodLabel,
                secondaryHeadline = if (hideTopTracks) null else snapshot.comeback.value?.title,
                subtitle = if (hideTopTracks) "" else snapshot.comeback.value?.artist.orEmpty(),
                detail = copy.comebackDateRange,
                artworkUrl = if (hideTopTracks) null else snapshot.comeback.value?.artworkUrl,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
                audioClip = audioClip,
            )
            ReplaySceneKind.STREAK -> {
                val streak = snapshot.streak.value
                val streakDates = if (streak != null) {
                    buildSet {
                        var cur = streak.startDate
                        var count = 0
                        while (!cur.isAfter(streak.endDate) && count < 400) {
                            add(cur)
                            cur = cur.plusDays(1)
                            count++
                        }
                    }
                } else {
                    emptySet()
                }
                val (cells, cols) = buildDayGrid(snapshot.days.value.orEmpty(), streakDates)
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = kicker,
                    headline = copy.streakHeroText ?: copy.streakText ?: copy.periodLabel,
                    subtitle = if (copy.streakHeroText != null) copy.streakText.orEmpty() else copy.periodLabel,
                    detail = copy.streakDateRange,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    dayGridCells = cells,
                    dayGridCols = cols,
                    audioClip = audioClip,
                )
            }
            ReplaySceneKind.SOURCE -> {
                if (copy.sourceLocalLabel != null && copy.sourceStreamingLabel != null) {
                    ReplayRenderScene(
                        sceneId = spec.id,
                        kindName = spec.kind.name,
                        kicker = kicker,
                        headline = "",
                        subtitle = "",
                        detail = copy.sourceHybridNote,
                        durationMs = durationMs,
                        startOffsetMs = startOffsetMs,
                        noteCardTitle = copy.sourceLocalLabel,
                        noteCardValue = if (hideTotals) copy.hiddenLabel else copy.sourceLocalValue,
                        secondaryNoteTitle = copy.sourceStreamingLabel,
                        secondaryNoteValue = if (hideTotals) copy.hiddenLabel else copy.sourceStreamingValue,
                        audioClip = audioClip,
                    )
                } else {
                    ReplayRenderScene(
                        sceneId = spec.id,
                        kindName = spec.kind.name,
                        kicker = kicker,
                        headline = if (hideTotals) copy.hiddenLabel else copy.sourceLocalText.orEmpty(),
                        subtitle = if (hideTotals) "" else copy.sourceStreamingText.orEmpty(),
                        durationMs = durationMs,
                        startOffsetMs = startOffsetMs,
                        audioClip = audioClip,
                    )
                }
            }
            ReplaySceneKind.PERSONALITY -> ReplayRenderScene(
                sceneId = spec.id,
                kindName = spec.kind.name,
                kicker = kicker,
                headline = copy.archetypeText ?: copy.periodLabel,
                subtitle = copy.personalitySubtitle ?: copy.periodLabel,
                durationMs = durationMs,
                startOffsetMs = startOffsetMs,
                noteCardTitle = copy.personalityEvidenceLabel,
                noteCardValue = copy.personalityEvidenceValue,
                audioClip = audioClip,
            )
            ReplaySceneKind.FINAL -> {
                val leadArtist = snapshot.artists.firstOrNull()
                val leadArt = if (hideTopTracks) {
                    leadArtist?.artworkUrl
                } else {
                    leadArtist?.artworkUrl ?: snapshot.tracks.firstOrNull()?.artworkUrl ?: snapshot.hero?.artworkUrl
                }
                val topArtists = snapshot.artists.take(5).map { it.title }
                val topTracks = if (hideTopTracks) emptyList() else snapshot.tracks.take(5).map { it.title }
                val columns = buildList {
                    if (topTracks.isNotEmpty()) {
                        add(RenderSummaryColumn(title = copy.finalTopTracksHeading.orEmpty(), items = topTracks))
                    }
                    if (topArtists.isNotEmpty()) {
                        add(RenderSummaryColumn(title = copy.finalTopArtistsHeading.orEmpty(), items = topArtists))
                    }
                }
                ReplayRenderScene(
                    sceneId = spec.id,
                    kindName = spec.kind.name,
                    kicker = copy.periodLabel,
                    headline = copy.finalHeadline,
                    subtitle = if (hideTotals) copy.hiddenLabel else copy.timeHeroText ?: copy.totalDurationText,
                    detail = if (hideTotals) null else copy.playsText,
                    artworkUrl = leadArt,
                    circularArtwork = leadArtist != null,
                    durationMs = durationMs,
                    startOffsetMs = startOffsetMs,
                    summaryColumns = columns,
                    audioClip = audioClip,
                )
            }
        }
    }

    private fun buildDayGrid(
        dayMs: Map<LocalDate, Long>,
        highlightedDates: Set<LocalDate>,
    ): Pair<List<RenderDayCell>, Int> {
        if (dayMs.isEmpty()) return emptyList<RenderDayCell>() to 0
        val sortedDates = dayMs.keys.sorted()
        val first = sortedDates.first()
        val last = sortedDates.last()
        val totalSpan = ChronoUnit.DAYS.between(first, last).toInt().coerceIn(0, 365)
        val dates = List(totalSpan + 1) { offset -> first.plusDays(offset.toLong()) }
        val maxVal = dayMs.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val cols = when {
            dates.size <= 7 -> dates.size.coerceAtLeast(1)
            dates.size <= 31 -> 7
            else -> 31
        }
        val cells = dates.map { date ->
            val value = dayMs[date] ?: 0L
            val intensity = if (value > 0L) 0.25f + 0.75f * (value.toFloat() / maxVal.toFloat()) else 0f
            RenderDayCell(
                intensity = intensity.coerceIn(0f, 1f),
                highlighted = date in highlightedDates,
            )
        }
        return cells to cols
    }
}
