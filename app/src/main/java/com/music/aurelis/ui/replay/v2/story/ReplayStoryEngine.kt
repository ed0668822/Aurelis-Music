// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story

import com.music.aurelis.ui.replay.v2.ReplayTimeline
import com.music.aurelis.data.stats.COMEBACK_MIN_GAP_DAYS
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.data.ReplayHeroKind
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot

/** Deterministic, offline storyboard planner mapping a [ReplaySnapshot] to validated [SceneSpec]s. */
interface ReplayStoryEngine {
    fun build(
        snapshot: ReplaySnapshot,
        config: ReplayStoryConfig = ReplayStoryConfig(),
    ): List<SceneSpec>
}

class DefaultReplayStoryEngine : ReplayStoryEngine {

    override fun build(
        snapshot: ReplaySnapshot,
        config: ReplayStoryConfig,
    ): List<SceneSpec> {
        if (snapshot.isEmpty) return emptyList()

        val catalog = snapshot.factCatalog
        val heroSceneKind = when (snapshot.hero?.kind) {
            ReplayHeroKind.TRACK -> ReplaySceneKind.TRACK
            ReplayHeroKind.ARTIST -> ReplaySceneKind.ARTIST
            ReplayHeroKind.TIME -> ReplaySceneKind.TIME
            null -> null
        }

        val intro = buildSceneIfValid(
            kind = ReplaySceneKind.INTRO,
            rawFactIds = listOfNotNull("intro:period", snapshot.hero?.factId),
            catalog = catalog,
            config = config,
        )
        val finalScene = buildSceneIfValid(
            kind = ReplaySceneKind.FINAL,
            rawFactIds = listOfNotNull("final:summary", snapshot.hero?.factId),
            catalog = catalog,
            config = config,
        )

        val eligibleMiddle = LinkedHashMap<ReplaySceneKind, SceneSpec>()
        for (kind in MIDDLE_EDITORIAL_ORDER) {
            val rawFacts = eligibleFactIdsFor(kind, snapshot) ?: continue
            val scene = buildSceneIfValid(kind, rawFacts, catalog, config) ?: continue
            val ranks = when (kind) {
                ReplaySceneKind.ARTIST -> snapshot.artists.size
                ReplaySceneKind.TRACK -> snapshot.tracks.size
                else -> 0
            }
            eligibleMiddle[kind] = if (ranks > 1) scene.copy(
                durationMs = maxOf(scene.durationMs, ReplayTimeline.duration(ranks))
            ) else scene
        }

        val orderedMiddle = ArrayList<SceneSpec>(eligibleMiddle.size)
        val seenFactSets = HashSet<Set<String>>()

        // Preserve hero priority among eligible scenes after the opening pair.
        if (heroSceneKind != null) {
            eligibleMiddle.remove(heroSceneKind)?.let { heroScene ->
                orderedMiddle += heroScene
                seenFactSets += heroScene.factIds.toSet()
            }
        }
        for (candidate in eligibleMiddle.values) {
            val factSet = candidate.factIds.toSet()
            if (factSet in seenFactSets) continue
            seenFactSets += factSet
            orderedMiddle += candidate
        }

        // Keep the verified hero, but lead rich stories with the listening total and artist.
        if (orderedMiddle.any { it.kind == ReplaySceneKind.TIME } &&
            orderedMiddle.any { it.kind == ReplaySceneKind.ARTIST }) {
            orderedMiddle.sortBy { when (it.kind) {
                ReplaySceneKind.TIME -> 0
                ReplaySceneKind.ARTIST -> 1
                else -> 2
            } }
        }
        val maxTotal = config.maxScenes.coerceIn(2, SceneSpec.MAX_SCENES)
        val reservedEnds = (if (intro != null) 1 else 0) + (if (finalScene != null) 1 else 0)
        val middleCap = (maxTotal - reservedEnds).coerceAtLeast(0)
        val boundedMiddle = if (snapshot.period == ReplayPeriod.TODAY) {
            orderedMiddle.take(minOf(middleCap, 5))
        } else if (orderedMiddle.size > middleCap && middleCap > 1 &&
            orderedMiddle.last().kind == ReplaySceneKind.PERSONALITY) {
            orderedMiddle.take(middleCap - 1) + orderedMiddle.last()
        } else orderedMiddle.take(middleCap)

        return buildList(reservedEnds + boundedMiddle.size) {
            if (intro != null) add(intro)
            addAll(boundedMiddle)
            if (finalScene != null) add(finalScene)
        }
    }

    private fun eligibleFactIdsFor(
        kind: ReplaySceneKind,
        snapshot: ReplaySnapshot,
    ): List<String>? = when (kind) {
        ReplaySceneKind.INTRO, ReplaySceneKind.FINAL -> null
        ReplaySceneKind.TIME -> {
            if (snapshot.totalMs.coverage != Coverage.UNAVAILABLE && (snapshot.totalMs.value ?: 0L) > 0L) {
                listOf("metric:total_ms")
            } else null
        }
        ReplaySceneKind.ACTIVITY -> {
            if (snapshot.days.coverage == Coverage.UNAVAILABLE) {
                null
            } else {
                val activeDays = snapshot.days.value?.values?.count { it > 0L } ?: 0
                if (snapshot.period != ReplayPeriod.TODAY && activeDays >= 2) listOf("metric:active_days") else null
            }
        }
        // Attribute the full countdown to the same rows used for its visual and audio cues.
        ReplaySceneKind.ARTIST -> snapshot.artists.take(5).map { "artist:${it.id}" }.takeIf { it.isNotEmpty() }
        ReplaySceneKind.TRACK -> snapshot.tracks.take(5).map { "track:${it.id}" }.takeIf { it.isNotEmpty() }
        ReplaySceneKind.ALBUM -> {
            snapshot.albums.take(3).takeIf { it.isNotEmpty() }?.map { "album:${it.id}" }
        }
        ReplaySceneKind.GENRES -> {
            val genres = snapshot.genres.value
            if (snapshot.genres.coverage != Coverage.UNAVAILABLE &&
                genres != null &&
                genres.size >= 2 &&
                snapshot.genreCoverage.classifiedMs > 0L
            ) {
                genres.take(5).map { "genre:${it.id}" }
            } else {
                null
            }
        }
        ReplaySceneKind.HOURS -> {
            val bins = snapshot.hours.value
            if (snapshot.hours.coverage == Coverage.COMPLETE &&
                bins != null &&
                bins.any { it > 0L }
            ) {
                listOf("metric:hours")
            } else {
                null
            }
        }
        ReplaySceneKind.EVOLUTION -> {
            val points = snapshot.evolution.value
            if (snapshot.evolution.coverage != Coverage.UNAVAILABLE &&
                points != null &&
                points.size >= 2 &&
                points.any { it.ms > 0L }
            ) {
                listOf("metric:evolution")
            } else {
                null
            }
        }
        ReplaySceneKind.DISCOVERY -> {
            val discovery = snapshot.discovery.value
            if (snapshot.discovery.coverage != Coverage.UNAVAILABLE &&
                discovery != null &&
                discovery.earlierHistoryMonths > 0 &&
                discovery.newArtistCount > 0
            ) {
                listOf("metric:discovery")
            } else {
                null
            }
        }
        ReplaySceneKind.COMEBACK -> {
            val comeback = snapshot.comeback.value
            if (snapshot.comeback.coverage != Coverage.UNAVAILABLE &&
                comeback != null &&
                comeback.gapDays >= COMEBACK_MIN_GAP_DAYS
            ) {
                listOf("metric:comeback")
            } else {
                null
            }
        }
        ReplaySceneKind.STREAK -> {
            val streak = snapshot.streak.value
            if (snapshot.streak.coverage != Coverage.UNAVAILABLE &&
                streak != null &&
                streak.days >= 2
            ) {
                listOf("metric:streak")
            } else {
                null
            }
        }
        ReplaySceneKind.SOURCE -> {
            val source = snapshot.source.value
            if (snapshot.source.coverage != Coverage.UNAVAILABLE &&
                source != null &&
                source.totalMs > 0L
            ) {
                listOf("metric:source")
            } else {
                null
            }
        }
        ReplaySceneKind.PERSONALITY -> {
            val signals = snapshot.personalitySignals.distinctBy { it.id }
                .filter { "signal:${it.id}" in snapshot.factCatalog }
            if (signals.size >= 3) {
                signals.take(4).map { "signal:${it.id}" }
            } else {
                null
            }
        }
    }

    private fun buildSceneIfValid(
        kind: ReplaySceneKind,
        rawFactIds: List<String>,
        catalog: Map<String, *>,
        config: ReplayStoryConfig,
    ): SceneSpec? {
        val verifiedFacts = rawFactIds.distinct().filter { it in catalog }
        if (verifiedFacts.isEmpty()) return null

        val words = config.estimatedWordCountByKind[kind] ?: SceneSpec.BASE_WORD_THRESHOLD
        val extraWords = (words - SceneSpec.BASE_WORD_THRESHOLD).coerceAtLeast(0)
        val rawDuration = kind.baseDurationMs +
            extraWords.toLong() * SceneSpec.MS_PER_EXTRA_WORD +
            config.accessibilityExtraMs.coerceAtLeast(0L)
        val clampedDuration = rawDuration.coerceIn(SceneSpec.MIN_DURATION_MS, SceneSpec.MAX_DURATION_MS)
        val requiresManual = rawDuration > SceneSpec.MAX_DURATION_MS
        val autoAdvance = kind != ReplaySceneKind.FINAL && !requiresManual

        return SceneSpec(
            id = kind.stableId,
            factIds = verifiedFacts,
            durationMs = clampedDuration,
            kind = kind,
            autoAdvance = autoAdvance,
            requiresManualAdvance = requiresManual,
        )
    }

    companion object {
        private val MIDDLE_EDITORIAL_ORDER: List<ReplaySceneKind> = listOf(
            ReplaySceneKind.TIME,
            ReplaySceneKind.ACTIVITY,
            ReplaySceneKind.ARTIST,
            ReplaySceneKind.TRACK,
            ReplaySceneKind.ALBUM,
            ReplaySceneKind.GENRES,
            ReplaySceneKind.HOURS,
            ReplaySceneKind.EVOLUTION,
            ReplaySceneKind.DISCOVERY,
            ReplaySceneKind.COMEBACK,
            ReplaySceneKind.STREAK,
            ReplaySceneKind.SOURCE,
            ReplaySceneKind.PERSONALITY,
        )
    }
}
