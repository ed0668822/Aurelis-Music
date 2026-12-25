// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.content.Context
import com.music.aurelis.R
import com.music.aurelis.data.stats.RankedSong
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.unified.UnifiedExecutionPath
import kotlin.math.roundToInt

/**
 * Snapshot of on-device Aurelis Intelligence insights used across the
 * 10-chapter Aurelis Replay story, poster export, and Replay overview.
 *
 * Read-only against [IntelligenceMemory] and [AurelisUnifiedIntelligence]:
 * opening Replay never mutates weights or triggers network calls.
 */
internal data class ReplayIntelligenceInsights(
    val archetypeTitle: String,
    val archetypeNarrative: String,
    val aiStatusLine: String,
    val meanBpm: Int?,
    val acousticTracks: Int,
    val preferredArtists: List<String>,
    val keyDiscovery: RankedSong?,
    val keyDiscoveryRank: Int?,
    val preferredTrackId: String?,
    val topGenresWithShare: List<Pair<String, Int>>,
    val trackBpms: Map<String, Double> = emptyMap(),
    val rhythmScore: Float = 0.65f,
    val explorationScore: Float = 0.60f,
    val intensityScore: Float = 0.70f,
    val explorationPercent: Int = 60,
    val peakHourLabel: String? = null,
)

internal object ReplayIntelligenceBridge {

    /**
     * Never claim a genre-to-peak-hour relationship unless per-hour genre
     * listening evidence actually exists.
     */
    internal fun shouldLinkGenresToPeakHour(hasPerHourGenreData: Boolean = false): Boolean =
        hasPerHourGenreData

    fun buildInsights(context: Context, summary: ReplaySummary): ReplayIntelligenceInsights {
        val brain = runCatching { AurelisUnifiedIntelligence.snapshot() }.getOrNull()
        val memSnapshot = runCatching { IntelligenceMemory.snapshot.value }.getOrNull()
        val taste = runCatching {
            if (memSnapshot != null && memSnapshot.tracks.isNotEmpty()) {
                IntelligenceTasteSummary.from(memSnapshot.tracks.values, memSnapshot.model())
            } else null
        }.getOrNull()

        val decisionMode = when {
            brain == null -> DecisionMode.RULES
            brain.activePath == UnifiedExecutionPath.UNIFIED_NEURAL -> DecisionMode.NEURAL
            taste != null && (taste.acousticTracks > 0 || taste.preferred.isNotEmpty()) -> DecisionMode.LEARNING
            brain.activePath == UnifiedExecutionPath.APPROVED_FALLBACK -> DecisionMode.NEURAL
            else -> DecisionMode.RULES
        }
        runCatching {
            AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.DISCOVERY, decisionMode)
            AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.DISCOVERY)
        }

        val personality = annualListeningPersonality(summary.hourOfDay)
        val archetypeTitle = when (personality) {
            AnnualListeningPersonality.NIGHT_OWL -> context.getString(R.string.replay_personality_night)
            AnnualListeningPersonality.EARLY_BIRD -> context.getString(R.string.replay_personality_early)
            AnnualListeningPersonality.GOLDEN_HOUR -> context.getString(R.string.replay_personality_evening)
            AnnualListeningPersonality.DAYTIME -> context.getString(R.string.replay_personality_day)
            AnnualListeningPersonality.ALL_DAY -> context.getString(R.string.replay_personality_all)
            null -> context.getString(R.string.replay_ai_archetype_explorer)
        }

        val peakText = summary.peakHour?.let { formatHour(context, it) }
        val styleNames = buildList {
            summary.genres.take(2).forEach { add(it.title) }
            if (isEmpty()) {
                (taste?.preferred.orEmpty() + summary.artists.map { it.title })
                    .distinct()
                    .take(2)
                    .forEach { add(it) }
            }
        }
        val styleBlend = styleNames.joinToString(" & ").ifBlank {
            context.getString(R.string.replay_ai_default_sound)
        }
        val bpm: Int? = taste?.meanBpm
        // ListeningStats stores global hourly totals and global artist/genre totals
        // separately, so we never link genres to the peak hour without per-hour evidence.
        val narrative = if (shouldLinkGenresToPeakHour(hasPerHourGenreData = false) && peakText != null) {
            if (bpm != null) {
                context.getString(R.string.replay_ai_narrative_peak_bpm, peakText, styleBlend, bpm)
            } else {
                context.getString(R.string.replay_ai_narrative_peak, peakText, styleBlend)
            }
        } else {
            context.getString(R.string.replay_ai_narrative_general, styleBlend)
        }

        val acousticCount = taste?.acousticTracks ?: 0
        val aiStatusLine = when {
            bpm != null && acousticCount > 0 -> {
                val bpmInt: Int = bpm
                context.getString(
                    R.string.replay_ai_telemetry_bpm,
                    bpmInt,
                    acousticCount,
                )
            }
            acousticCount > 0 -> context.getString(R.string.replay_ai_telemetry_tracks, acousticCount)
            brain?.enabled == true -> context.getString(R.string.replay_ai_telemetry_active)
            else -> context.getString(R.string.replay_ai_telemetry_local)
        }

        val preferredSet = taste?.preferred.orEmpty().map { it.lowercase() }.toSet()
        val discoveryCandidate = summary.songs
            .mapIndexed { idx, entry -> (idx + 1) to entry }
            .drop(1)
            .firstOrNull { (_, entry) ->
                entry.song.artist.lowercase() in preferredSet
            }
            ?: summary.songs.mapIndexed { idx, entry -> (idx + 1) to entry }.drop(1).firstOrNull()
            ?: summary.songs.firstOrNull()?.let { 1 to it }

        val preferredTrackId = summary.songs.firstOrNull { entry ->
            entry.song.artist.lowercase() in preferredSet &&
                entry.song.videoId != summary.songs.firstOrNull()?.song?.videoId
        }?.song?.videoId ?: discoveryCandidate?.second?.song?.videoId

        val genrePool = summary.genres.take(4)
        val totalGenreMs = genrePool.sumOf { it.ms.coerceAtLeast(1L) }.coerceAtLeast(1L)
        val topGenresWithShare = if (genrePool.isNotEmpty()) {
            genrePool.map { entry ->
                val pct = ((entry.ms.coerceAtLeast(1L).toDouble() / totalGenreMs.toDouble()) * 100.0)
                    .roundToInt()
                    .coerceIn(1, 100)
                entry.title to pct
            }
        } else {
            emptyList()
        }

        val trackBpms: Map<String, Double> = buildMap {
            memSnapshot?.tracks?.forEach { (id, learned) ->
                val trackBpm = learned.acoustic?.bpm
                if (trackBpm != null && trackBpm.isFinite() && trackBpm in 45.0..230.0) {
                    put(id, trackBpm)
                }
            }
        }
        val rhythmScore = ((bpm ?: 118) - 65f).div(95f).coerceIn(0.28f, 0.96f)
        val rawExploration = if (summary.totalPlays > 0) {
            (summary.distinctSongs.toFloat() / summary.totalPlays.toFloat()) * 1.45f
        } else 0.55f
        val explorationScore = rawExploration.coerceIn(0.22f, 0.96f)
        val explorationPercent = (explorationScore * 100f).roundToInt().coerceIn(15, 98)
        val intensityScore = (summary.minutes.toFloat() / 6_000f).coerceIn(0.32f, 0.96f)

        return ReplayIntelligenceInsights(
            archetypeTitle = archetypeTitle,
            archetypeNarrative = narrative,
            aiStatusLine = aiStatusLine,
            meanBpm = bpm,
            acousticTracks = acousticCount,
            preferredArtists = taste?.preferred.orEmpty(),
            keyDiscovery = discoveryCandidate?.second,
            keyDiscoveryRank = discoveryCandidate?.first,
            preferredTrackId = preferredTrackId,
            topGenresWithShare = topGenresWithShare,
            trackBpms = trackBpms,
            rhythmScore = rhythmScore,
            explorationScore = explorationScore,
            intensityScore = intensityScore,
            explorationPercent = explorationPercent,
            peakHourLabel = peakText,
        )
    }
}
