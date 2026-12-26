// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.data

import com.music.aurelis.data.stats.ReplayPeriod
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth

enum class ReplayMemoryTrimLevel {
    LIGHT,
    MODERATE,
    COMPLETE,
}

/** Builds, caches, and trims immutable [ReplaySnapshot] instances bounded by entry and byte caps. */
interface ReplayDataEngine {
    suspend fun load(query: ReplayQuery): ReplaySnapshot
    fun invalidate()
    fun trimMemory(level: ReplayMemoryTrimLevel)
}

data class ReplayCacheKey(
    val period: ReplayPeriod,
    val anchor: LocalDate,
    val zoneId: String,
    val targetMonth: YearMonth?,
    val targetYear: Int?,
    val storeGeneration: Long,
    val storeVersion: Long,
    val artistFactsRevision: Int,
    val algorithmVersion: Int = ALGORITHM_VERSION,
) {
    companion object {
        const val ALGORITHM_VERSION: Int = 1
    }
}

class DefaultReplayDataEngine(
    private val repository: ReplayFactsRepository,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) : ReplayDataEngine {

    private val cacheLock = Any()
    private val cache = LinkedHashMap<ReplayCacheKey, ReplaySnapshot>(
        maxEntries.coerceAtLeast(1) + 1,
        0.75f,
        true,
    )
    private var totalCachedBytes: Long = 0L

    init {
        require(maxEntries >= 1) { "maxEntries must be at least 1" }
        require(maxBytes > 0L) { "maxBytes must be positive" }
    }

    override suspend fun load(query: ReplayQuery): ReplaySnapshot {
        val stamp = repository.readRevision()
        val key = buildCacheKey(query, stamp)
        if (!stamp.hasUnpersisted) {
            synchronized(cacheLock) {
                cache[key]?.let { return it }
            }
        }

        val facts = repository.load(query)
        val snapshot = buildSnapshot(facts)
        val finalKey = buildCacheKey(query, facts.revision)
        if (!facts.revision.hasUnpersisted && snapshot.estimatedBytes <= maxBytes) {
            synchronized(cacheLock) {
                cache.remove(finalKey)?.let { previous ->
                    totalCachedBytes = (totalCachedBytes - previous.estimatedBytes).coerceAtLeast(0L)
                }
                cache[finalKey] = snapshot
                totalCachedBytes += snapshot.estimatedBytes
                evictLocked(targetMaxEntries = maxEntries, targetMaxBytes = maxBytes)
            }
        }
        return snapshot
    }

    override fun invalidate() {
        synchronized(cacheLock) {
            cache.clear()
            totalCachedBytes = 0L
        }
        repository.clearCache()
    }

    override fun trimMemory(level: ReplayMemoryTrimLevel) {
        when (level) {
            ReplayMemoryTrimLevel.LIGHT -> synchronized(cacheLock) {
                evictLocked(targetMaxEntries = 1, targetMaxBytes = maxBytes)
            }
            ReplayMemoryTrimLevel.MODERATE,
            ReplayMemoryTrimLevel.COMPLETE,
            -> {
                synchronized(cacheLock) {
                    cache.clear()
                    totalCachedBytes = 0L
                }
                repository.clearCache()
            }
        }
    }

    private fun evictLocked(targetMaxEntries: Int, targetMaxBytes: Long) {
        val iterator = cache.entries.iterator()
        while ((cache.size > targetMaxEntries || totalCachedBytes > targetMaxBytes) && iterator.hasNext()) {
            val eldest = iterator.next()
            totalCachedBytes = (totalCachedBytes - eldest.value.estimatedBytes).coerceAtLeast(0L)
            iterator.remove()
        }
    }

    private fun buildCacheKey(query: ReplayQuery, stamp: ReplayRevisionStamp): ReplayCacheKey =
        ReplayCacheKey(
            period = query.period,
            anchor = query.anchor,
            zoneId = query.zone.id,
            targetMonth = if (query.period == ReplayPeriod.THIS_MONTH) query.targetMonth else null,
            targetYear = if (query.period == ReplayPeriod.THIS_YEAR) query.targetYear else null,
            storeGeneration = stamp.storeGeneration,
            storeVersion = stamp.storeVersion,
            artistFactsRevision = stamp.artistFactsRevision,
        )

    private fun buildSnapshot(facts: ReplayFacts): ReplaySnapshot {
        val catalog = LinkedHashMap<String, ReplayFactRef>()

        fun register(ref: ReplayFactRef) {
            catalog[ref.id] = ref
        }

        val hasEvidence = (facts.totalMs.value ?: 0L) > 0L || (facts.plays.value ?: 0L) > 0L
        if (hasEvidence) {
            register(
                ReplayFactRef(
                    id = "intro:period",
                    category = ReplayFactCategory.SUMMARY,
                    label = facts.periodKey,
                    primaryValue = facts.totalMs.value,
                    secondaryValue = facts.plays.value,
                ),
            )
            register(
                ReplayFactRef(
                    id = "final:summary",
                    category = ReplayFactCategory.SUMMARY,
                    label = facts.periodKey,
                    primaryValue = facts.totalMs.value,
                    secondaryValue = facts.plays.value,
                ),
            )
        }

        facts.totalMs.value?.takeIf { it > 0L }?.let { ms ->
            register(
                ReplayFactRef(
                    id = "metric:total_ms",
                    category = ReplayFactCategory.SUMMARY,
                    label = "total_ms",
                    primaryValue = ms,
                    secondaryValue = facts.plays.value,
                ),
            )
        }
        facts.qualifiedMs.value?.takeIf { it > 0L }?.let { ms ->
            register(
                ReplayFactRef(
                    id = "metric:qualified_ms",
                    category = ReplayFactCategory.SUMMARY,
                    label = "qualified_ms",
                    primaryValue = ms,
                    secondaryValue = facts.plays.value,
                ),
            )
        }
        facts.plays.value?.takeIf { it > 0L }?.let { plays ->
            register(
                ReplayFactRef(
                    id = "metric:plays",
                    category = ReplayFactCategory.SUMMARY,
                    label = "plays",
                    primaryValue = plays,
                ),
            )
        }

        val activeDays = facts.days.value?.values?.count { it > 0L } ?: 0
        if (facts.days.coverage != Coverage.UNAVAILABLE && activeDays > 0) {
            register(
                ReplayFactRef(
                    id = "metric:active_days",
                    category = ReplayFactCategory.ACTIVITY,
                    label = "active_days",
                    primaryValue = activeDays.toLong(),
                    secondaryValue = facts.busiestDayMs.takeIf { it > 0L },
                ),
            )
        }

        facts.tracks.forEach { row ->
            register(
                ReplayFactRef(
                    id = "track:${row.id}",
                    category = ReplayFactCategory.TRACK,
                    label = row.title,
                    primaryValue = row.plays.toLong(),
                    secondaryValue = row.ms,
                ),
            )
        }
        facts.artists.forEach { row ->
            register(
                ReplayFactRef(
                    id = "artist:${row.id}",
                    category = ReplayFactCategory.ARTIST,
                    label = row.title,
                    primaryValue = row.plays.toLong(),
                    secondaryValue = row.ms,
                ),
            )
        }
        facts.albums.forEach { row ->
            register(
                ReplayFactRef(
                    id = "album:${row.id}",
                    category = ReplayFactCategory.ALBUM,
                    label = row.title,
                    primaryValue = row.plays.toLong(),
                    secondaryValue = row.ms,
                ),
            )
        }
        facts.genres.value?.forEach { row ->
            register(
                ReplayFactRef(
                    id = "genre:${row.id}",
                    category = ReplayFactCategory.GENRE,
                    label = row.title,
                    primaryValue = row.ms,
                    secondaryValue = row.plays.toLong(),
                ),
            )
        }

        val hourBins = facts.hours.value
        if (facts.hours.coverage == Coverage.COMPLETE && hourBins != null && hourBins.any { it > 0L }) {
            val peakIdx = hourBins.withIndex().maxByOrNull { it.value }?.index?.toLong()
            register(
                ReplayFactRef(
                    id = "metric:hours",
                    category = ReplayFactCategory.HOURS,
                    label = "hours",
                    primaryValue = peakIdx,
                    secondaryValue = hourBins.sumOf { it },
                ),
            )
        }

        val evolutionPoints = facts.evolution.value
        if (facts.evolution.coverage != Coverage.UNAVAILABLE &&
            evolutionPoints != null &&
            evolutionPoints.size >= 2 &&
            evolutionPoints.any { it.ms > 0L }
        ) {
            register(
                ReplayFactRef(
                    id = "metric:evolution",
                    category = ReplayFactCategory.EVOLUTION,
                    label = "evolution",
                    primaryValue = evolutionPoints.size.toLong(),
                ),
            )
        }

        facts.discovery.value?.takeIf { facts.discovery.coverage != Coverage.UNAVAILABLE && it.newArtistCount > 0 }?.let { d ->
            register(
                ReplayFactRef(
                    id = "metric:discovery",
                    category = ReplayFactCategory.DISCOVERY,
                    label = "discovery",
                    primaryValue = d.newArtistCount.toLong(),
                    secondaryValue = d.earlierHistoryMonths.toLong(),
                ),
            )
        }

        facts.comeback.value?.takeIf { facts.comeback.coverage != Coverage.UNAVAILABLE }?.let { c ->
            register(
                ReplayFactRef(
                    id = "metric:comeback",
                    category = ReplayFactCategory.COMEBACK,
                    label = c.title,
                    primaryValue = c.gapDays.toLong(),
                ),
            )
        }

        facts.streak.value?.takeIf { facts.streak.coverage != Coverage.UNAVAILABLE && it.days >= 2 }?.let { s ->
            register(
                ReplayFactRef(
                    id = "metric:streak",
                    category = ReplayFactCategory.STREAK,
                    label = "streak",
                    primaryValue = s.days.toLong(),
                ),
            )
        }

        facts.source.value?.takeIf { facts.source.coverage != Coverage.UNAVAILABLE && it.totalMs > 0L }?.let { src ->
            register(
                ReplayFactRef(
                    id = "metric:source",
                    category = ReplayFactCategory.SOURCE,
                    label = "source",
                    primaryValue = src.localMs,
                    secondaryValue = src.streamingMs,
                ),
            )
        }

        val signals = buildPersonalitySignals(facts, catalog)
        signals.forEach { signal ->
            register(
                ReplayFactRef(
                    id = "signal:${signal.id}",
                    category = ReplayFactCategory.PERSONALITY,
                    label = signal.kind.name,
                ),
            )
        }

        val hero = selectHero(facts)
        val signature = computeSignature(facts, hero, signals)
        val estimatedBytes = estimateSnapshotBytes(facts, catalog.size, signals.size)

        return ReplaySnapshot(
            key = facts.periodKey,
            range = facts.range,
            totalMs = facts.totalMs,
            plays = facts.plays,
            tracks = facts.tracks.toList(),
            artists = facts.artists.toList(),
            albums = facts.albums.toList(),
            genres = facts.genres.value?.let { Metric(it.toList(), facts.genres.coverage) } ?: Metric.unavailable(),
            days = facts.days.value?.let { Metric(it.toMap(), facts.days.coverage) } ?: Metric.unavailable(),
            hours = facts.hours.value?.let { Metric(it.toList(), facts.hours.coverage) } ?: Metric.unavailable(),
            period = facts.query.period,
            qualifiedMs = facts.qualifiedMs,
            genreCoverage = facts.genreCoverage,
            comparison = facts.comparison,
            evolution = facts.evolution.value?.let { Metric(it.toList(), facts.evolution.coverage) } ?: Metric.unavailable(),
            discovery = facts.discovery.value?.let {
                Metric(it.copy(newArtists = it.newArtists.toList()), facts.discovery.coverage)
            } ?: Metric.unavailable(),
            comeback = facts.comeback,
            streak = facts.streak,
            source = facts.source,
            personalitySignals = signals.toList(),
            hero = hero,
            busiestDay = facts.busiestDay,
            busiestDayMs = facts.busiestDayMs,
            distinctSongs = facts.distinctSongs,
            distinctArtists = facts.distinctArtists,
            distinctAlbums = facts.distinctAlbums,
            earliestMonth = facts.earliestMonth,
            availableMonths = facts.availableMonths.toList(),
            limits = facts.limits,
            factCatalog = catalog.toMap(),
            signature = signature,
            revisionKey = facts.revision.cacheKeyPart,
            estimatedBytes = estimatedBytes,
        )
    }

    private fun selectHero(facts: ReplayFacts): ReplayHero? {
        val topTrack = facts.tracks.firstOrNull()
        if (topTrack != null) {
            return ReplayHero(
                kind = ReplayHeroKind.TRACK,
                id = topTrack.id,
                title = topTrack.title,
                subtitle = topTrack.subtitle,
                artworkUrl = topTrack.artworkUrl,
                ms = topTrack.ms,
                plays = topTrack.plays,
                factId = "track:${topTrack.id}",
            )
        }
        val topArtist = facts.artists.firstOrNull()
        if (topArtist != null) {
            return ReplayHero(
                kind = ReplayHeroKind.ARTIST,
                id = topArtist.id,
                title = topArtist.title,
                subtitle = topArtist.subtitle,
                artworkUrl = topArtist.artworkUrl,
                ms = topArtist.ms,
                plays = topArtist.plays,
                factId = "artist:${topArtist.id}",
            )
        }
        val totalMs = facts.totalMs.value ?: 0L
        if (totalMs > 0L) {
            return ReplayHero(
                kind = ReplayHeroKind.TIME,
                id = "total_ms",
                title = facts.periodKey,
                subtitle = null,
                artworkUrl = null,
                ms = totalMs,
                plays = 0,
                factId = "metric:total_ms",
            )
        }
        return null
    }

    /** Rule-based descriptive signals requiring zero AI/LLM calls and verified fact IDs. */
    private fun buildPersonalitySignals(
        facts: ReplayFacts,
        catalog: Map<String, ReplayFactRef>,
    ): List<ReplayPersonalitySignal> {
        val signals = mutableListOf<ReplayPersonalitySignal>()

        fun emit(kind: PersonalityTraitKind, rawFactIds: List<String>, strength: Double) {
            val verified = rawFactIds.distinct().filter { it in catalog }
            if (verified.isEmpty()) return
            signals += ReplayPersonalitySignal(
                id = kind.name.lowercase(java.util.Locale.ROOT),
                kind = kind,
                factIds = verified,
                strength = strength.coerceIn(0.0, 1.0),
            )
        }

        val hours = facts.hours.value
        if (facts.hours.coverage == Coverage.COMPLETE && hours != null) {
            val totalHoursMs = hours.sumOf { it }.toDouble()
            if (totalHoursMs > 0.0) {
                val nightMs = (hours[22] + hours[23] + hours[0] + hours[1] + hours[2] + hours[3]).toDouble()
                val morningMs = (hours[5] + hours[6] + hours[7] + hours[8] + hours[9]).toDouble()
                val top3Ms = hours.sortedDescending().take(3).sumOf { it }.toDouble()
                if (nightMs / totalHoursMs >= 0.35) {
                    emit(PersonalityTraitKind.NIGHT_OWL, listOf("metric:hours"), nightMs / totalHoursMs)
                }
                if (morningMs / totalHoursMs >= 0.35) {
                    emit(PersonalityTraitKind.EARLY_LISTENER, listOf("metric:hours"), morningMs / totalHoursMs)
                }
                if (top3Ms / totalHoursMs >= 0.45) {
                    emit(PersonalityTraitKind.PEAK_CONCENTRATED, listOf("metric:hours"), top3Ms / totalHoursMs)
                }
            }
        }

        val qualifiedMs = facts.qualifiedMs.value ?: 0L
        val totalPlays = facts.plays.value ?: 0L
        val topTrack = facts.tracks.firstOrNull()
        if (topTrack != null && totalPlays > 0L) {
            val playShare = topTrack.plays.toDouble() / totalPlays.toDouble()
            val msShare = if (qualifiedMs > 0L) topTrack.ms.toDouble() / qualifiedMs.toDouble() else 0.0
            if ((topTrack.plays >= 5 && playShare >= 0.20) || (topTrack.plays >= 3 && msShare >= 0.25)) {
                emit(PersonalityTraitKind.DEEP_REPEATER, listOf("track:${topTrack.id}", "metric:plays"), maxOf(playShare, msShare))
            }
        }

        if (facts.distinctSongs >= 15 && facts.distinctArtists >= 8) {
            val ratio = (facts.distinctArtists.toDouble() / 25.0).coerceIn(0.0, 1.0)
            emit(PersonalityTraitKind.WIDE_EXPLORER, listOf("metric:plays"), ratio)
        }

        val topArtist = facts.artists.firstOrNull()
        if (topArtist != null && qualifiedMs > 0L && facts.distinctArtists >= 2) {
            val share = topArtist.ms.toDouble() / qualifiedMs.toDouble()
            if (share >= 0.35) {
                emit(PersonalityTraitKind.LOYAL_FOLLOWER, listOf("artist:${topArtist.id}"), share)
            }
        }

        facts.streak.value?.takeIf { facts.streak.coverage != Coverage.UNAVAILABLE && it.days >= 5 }?.let { streak ->
            emit(PersonalityTraitKind.CONSISTENT_STREAKER, listOf("metric:streak"), (streak.days / 14.0).coerceIn(0.0, 1.0))
        }

        facts.discovery.value?.takeIf { facts.discovery.coverage != Coverage.UNAVAILABLE && facts.distinctArtists > 0 }?.let { disc ->
            val share = disc.newArtistCount.toDouble() / facts.distinctArtists.toDouble()
            if (disc.newArtistCount >= 3 && share >= 0.25) {
                emit(PersonalityTraitKind.DISCOVERY_DRIVEN, listOf("metric:discovery"), share)
            }
        }

        facts.source.value?.takeIf { facts.source.coverage != Coverage.UNAVAILABLE && it.totalMs > 0L }?.let { src ->
            val localShare = src.localMs.toDouble() / src.totalMs.toDouble()
            val streamShare = src.streamingMs.toDouble() / src.totalMs.toDouble()
            when {
                localShare >= 0.70 -> emit(PersonalityTraitKind.LOCAL_CURATOR, listOf("metric:source"), localShare)
                streamShare >= 0.90 -> emit(PersonalityTraitKind.STREAMING_NATIVE, listOf("metric:source"), streamShare)
                localShare >= 0.20 && streamShare >= 0.20 -> emit(PersonalityTraitKind.HYBRID_COLLECTOR, listOf("metric:source"), minOf(localShare, streamShare) * 2.0)
            }
        }

        val topAlbum = facts.albums.firstOrNull()
        if (topAlbum != null && totalPlays > 0L) {
            val share = topAlbum.plays.toDouble() / totalPlays.toDouble()
            if (topAlbum.plays >= 5 && share >= 0.30) {
                emit(PersonalityTraitKind.ALBUM_LISTENER, listOf("album:${topAlbum.id}", "metric:plays"), share)
            }
        }

        return signals.sortedWith(compareByDescending<ReplayPersonalitySignal> { it.strength }.thenBy { it.id })
    }

    private fun computeSignature(
        facts: ReplayFacts,
        hero: ReplayHero?,
        signals: List<ReplayPersonalitySignal>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val payload = buildString {
            append(ReplayCacheKey.ALGORITHM_VERSION).append('|')
            append(facts.periodKey).append('|')
            append(facts.revision.cacheKeyPart).append('|')
            append(facts.totalMs.value ?: "null").append('|')
            append(facts.totalMs.coverage.name).append('|')
            append(facts.plays.value ?: "null").append('|')
            append(hero?.factId ?: "none").append('|')
            append(facts.tracks.take(10).joinToString(",") { "${it.id}:${it.plays}:${it.ms}" }).append('|')
            append(facts.artists.take(10).joinToString(",") { "${it.id}:${it.plays}:${it.ms}" }).append('|')
            append(facts.albums.take(10).joinToString(",") { "${it.id}:${it.plays}:${it.ms}" }).append('|')
            append(facts.genres.value.orEmpty().take(10).joinToString(",") { "${it.id}:${it.ms}" }).append('|')
            append(facts.hours.coverage.name).append('|')
            append(facts.streak.value?.days ?: 0).append('|')
            append(facts.comeback.value?.trackId ?: "none").append('|')
            append(signals.joinToString(",") { it.id })
        }
        val bytes = digest.digest(payload.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4])
            hex.append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    private fun estimateSnapshotBytes(
        facts: ReplayFacts,
        catalogSize: Int,
        signalCount: Int,
    ): Long {
        val rowBytes = (facts.tracks.size + facts.artists.size + facts.albums.size + (facts.genres.value?.size ?: 0)).toLong() * 320L
        val dayBytes = (facts.days.value?.size ?: 0).toLong() * 48L
        val evolutionBytes = (facts.evolution.value?.size ?: 0).toLong() * 80L
        val discoveryBytes = (facts.discovery.value?.newArtists?.size ?: 0).toLong() * 192L
        val catalogBytes = catalogSize.toLong() * 128L
        val signalBytes = signalCount.toLong() * 96L
        return 1024L + rowBytes + dayBytes + evolutionBytes + discoveryBytes + catalogBytes + signalBytes
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES: Int = 3
        const val DEFAULT_MAX_BYTES: Long = 2L * 1024L * 1024L
        private const val HEX_CHARS = "0123456789abcdef"
    }
}
