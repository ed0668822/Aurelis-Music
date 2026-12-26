// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import android.content.Context
import android.util.Log
import com.music.aurelis.data.model.Song
import com.music.aurelis.intelligence.TasteEvidence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * What this device has listened to, kept on this device.
 *
 * ## Aggregates, not an event log
 *
 * The obvious shape for listening history is a row per play, summed up when
 * something asks. It is also the shape that grows without bound on a phone
 * nobody is going to garbage-collect: a year of ordinary listening is tens of
 * thousands of rows, and every one of them is carried around so that a page
 * almost nobody opens can add them up once.
 *
 * So the addition happens on the way in. A track's total is a counter that goes
 * up while it plays, and reading the Replay is a merge of a handful of already
 * finished sums rather than a pass over history. The cost of that is what any
 * aggregate costs: the raw plays are gone, so a question nobody thought of in
 * advance cannot be answered later. Every question Replay asks is here.
 *
 * ## One file per month
 *
 * Buckets are calendar months in the device's own time zone, one JSON file
 * each. That is what makes "this year" and "all time" the same operation on
 * different numbers of files, and it means the only bucket held in memory is
 * the one being written to — the rest are read, merged and released.
 *
 * A month is also the granularity below which nothing on the Replay page asks a
 * question. Days are still counted, as a total per day inside the bucket, which
 * is enough for "your biggest day" without a file per day to get there.
 *
 * ## Detailed history stays on the device
 *
 * Track, artist, album, and day-level records remain local. Separately, when
 * the existing usage-sharing setting is enabled, [ListeningRecorder] forwards
 * only aggregated real listening time to the private global-rank service;
 * no track metadata or listening history is included in that request.
 * [Backup] can still export this complete local history as JSON on request.
 */
object ListeningStats {

    private lateinit var directory: File

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * The month being written to, held open between samples.
     *
     * Guarded by its own lock rather than made thread-safe piecewise: a sample
     * touches four maps and two arrays and has to leave them agreeing with each
     * other, and the writer is one coroutine ticking every few seconds, so
     * there is nothing here for finer locking to win.
     */
    private var open: OpenBucket? = null

    /**
     * Global lock hierarchy (strictly non-reversing to prevent deadlocks):
     *   1. [writeLock] (suspend Mutex, never acquired inside [lock] or [cacheLock])
     *   2. [lock] (short JVM monitor guarding open bucket and write queues)
     *   3. [cacheLock] (leaf JVM monitor guarding summary cache only)
     *
     * Metadata lookups, summary merges, and annual calculations always run outside all locks.
     */
    private val lock = Any()

    /** Set when [open] has changes not yet captured into a committed write. */
    private var dirty = false
    private val generation = AtomicLong(0L)
    private var writeSeq = 0L

    private data class PendingWrite(
        val key: String,
        val snapshot: StoredBucket,
        val epoch: Long,
        val seq: Long,
        val targetDir: File,
    )

    /**
     * Where every write to this folder happens.
     *
     * Its own scope rather than the caller's, because the caller is the
     * playback service and its scope is the main thread. [writeLock] serialises
     * writes and consistent reads so a flush, rollover, or restore cannot interleave
     * into the same file at once.
     */
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    /** Every in-flight persistence job (flush, flushAndAwait, and rollover). Guarded by [lock]. */
    private val pendingWriteJobs = LinkedHashSet<Job>()

    /**
     * Latest unconfirmed snapshot per month key (in-flight or failed). Guarded by [lock].
     * Prevents rollover/reopen and consistent reads from loading stale disk data.
     */
    private val unpersistedByKey = LinkedHashMap<String, PendingWrite>()

    private data class PendingDelete(
        val key: String,
        val epoch: Long,
        val seq: Long,
        val targetDir: File,
    )

    /** Failed writes waiting to be retried on the next flush/await. Guarded by [lock]. */
    private val retryQueueByKey = LinkedHashMap<String, PendingWrite>()

    /** Months scheduled for deletion by [prune] and not yet removed on disk. Guarded by [lock]. */
    private val pendingDeletesByKey = LinkedHashMap<String, PendingDelete>()

    /** Failed deletes waiting to be retried on the next flush/await. Guarded by [lock]. */
    private val retryDeletesByKey = LinkedHashMap<String, PendingDelete>()

    /** Monotonic per-month commit/delete watermark. Guarded exclusively by [writeLock]. */
    private var lastWrittenEpoch = -1L
    private val lastWrittenSeqByKey = HashMap<String, Long>()

    internal var clockMillis: () -> Long = { System.currentTimeMillis() }
    internal var zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }

    internal var beforeWriteLockForTest: (suspend (key: String, seq: Long, epoch: Long) -> Unit)? = null
    internal var beforePruneDeleteForTest: (suspend (key: String, seq: Long, epoch: Long) -> Unit)? = null
    internal var afterPruneDeleteForTest: ((key: String, seq: Long, epoch: Long, deleted: Boolean) -> Unit)? = null
    internal var persistBucketForTest: ((dir: File, key: String, snapshot: StoredBucket, seq: Long) -> Boolean)? = null
    internal var afterWriteAttemptForTest: ((key: String, seq: Long, epoch: Long, committed: Boolean) -> Unit)? = null
    internal var beforeSummaryCacheStoreForTest: (suspend () -> Unit)? = null

    internal fun currentVersionForTest(): Long = version.get()
    internal fun currentGenerationForTest(): Long = generation.get()

    private fun currentZonedDateTime(nowMillis: Long = clockMillis()) =
        Instant.ofEpochMilli(nowMillis).atZone(zoneIdProvider())

    /**
     * Bumped atomically by every committed write, restore, and reset so [summary]
     * can tell whether a cached result matches the current durable state.
     */
    private val version = AtomicLong(0L)

    /** Bounded multi-entry summary cache keyed by period and explicit month/year selection. */
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<CacheKey, Cached>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Cached>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    private data class CacheKey(
        val period: ReplayPeriod,
        val month: YearMonth?,
        val year: Int?,
        val resolveMissingArtistFacts: Boolean,
        val zoneId: String,
    )

    private class Cached(
        val generation: Long,
        val version: Long,
        val facts: Int,
        val day: LocalDate,
        val summary: ReplaySummary,
    )

    fun init(context: Context) {
        synchronized(lock) { directory = File(context.filesDir, DIRECTORY) }
        // Opening a month means reading and parsing it, and the first thing to
        // ask for one is the playback sampler — on the main thread, a few
        // seconds into the first track. Done here instead, it has happened long
        // before anything is playing.
        writer.launch {
            val jobsToStart = mutableListOf<Job>()
            synchronized(lock) {
                bucketFor(
                    month = YearMonth.from(currentZonedDateTime()),
                    jobsToStart = jobsToStart,
                    pruneOverflow = false,
                )
            }
            jobsToStart.forEach { it.start() }
        }
    }

    internal fun initForTest(
        dir: File,
        clock: () -> Long = { System.currentTimeMillis() },
        zone: () -> ZoneId = { ZoneId.systemDefault() },
    ) {
        synchronized(lock) {
            directory = dir
            clockMillis = clock
            zoneIdProvider = zone
            open = null
            dirty = false
            pendingWriteJobs.clear()
            unpersistedByKey.clear()
            retryQueueByKey.clear()
            pendingDeletesByKey.clear()
            retryDeletesByKey.clear()
            beforeWriteLockForTest = null
            beforePruneDeleteForTest = null
            afterPruneDeleteForTest = null
            persistBucketForTest = null
            afterWriteAttemptForTest = null
            beforeSummaryCacheStoreForTest = null
            generation.incrementAndGet()
            version.incrementAndGet()
            synchronized(cacheLock) { cache.clear() }
        }
    }

    internal suspend fun flushAndAwaitForTest() {
        flushAndAwait()
    }

    internal fun resetForTest() {
        synchronized(lock) {
            open = null
            dirty = false
            pendingWriteJobs.clear()
            unpersistedByKey.clear()
            retryQueueByKey.clear()
            pendingDeletesByKey.clear()
            retryDeletesByKey.clear()
            beforeWriteLockForTest = null
            beforePruneDeleteForTest = null
            afterPruneDeleteForTest = null
            persistBucketForTest = null
            afterWriteAttemptForTest = null
            beforeSummaryCacheStoreForTest = null
            clockMillis = { System.currentTimeMillis() }
            zoneIdProvider = { ZoneId.systemDefault() }
            generation.incrementAndGet()
            version.incrementAndGet()
            synchronized(cacheLock) { cache.clear() }
        }
    }

    private val ready: Boolean get() = this::directory.isInitialized

    /**
     * B08: read only the in-memory counters for the current month.
     * Unlike [summary], this does not enrich artists, resolve artwork,
     * trigger metadata lookups, flush to disk, or perform any network request.
     */
    fun currentMonthTrackPlays(limit: Int = 200): Map<String, Int> = synchronized(lock) {
        val bucket = open?.takeIf { it.key == YearMonth.from(currentZonedDateTime()).toString() }
            ?: return@synchronized emptyMap()
        bucket.tracks.values.asSequence()
            .filter { it.plays > 0 }
            .sortedByDescending { it.plays }
            .take(limit.coerceIn(0, 500))
            .associate { it.id to it.plays }
    }

    /** Bounded immutable training snapshot; no metadata lookups or I/O. */
    internal fun currentMonthTasteEvidence(limit: Int = 500): List<TasteEvidence> = synchronized(lock) {
        val bucket = open?.takeIf { it.key == YearMonth.from(currentZonedDateTime()).toString() }
            ?: return@synchronized emptyList()
        bucket.tracks.values.asSequence()
            .filter { it.plays > 0 }
            .sortedWith(compareByDescending<TrackEntry> { it.plays }.thenBy { it.id })
            .take(limit.coerceIn(0, 500))
            .map { TasteEvidence(it.artist, it.album, it.plays) }
            .toList()
    }

    /**
     * Persists genre hints when a user plays a recommended track so Replay and
     * Aurelis Intelligence share a durable genre memory across sessions.
     */
    fun rememberRecommendationGenres(song: Song, genres: Collection<String>) {
        if (!ready) return
        val cleanGenres = buildList {
            genres.map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
            primaryArtist(song.artist)?.let { artist ->
                ArtistFacts.noticed(artist)
                ArtistFacts.genresFor(artist).forEach { add(it) }
            }
        }.distinctBy { it.lowercase(Locale.ROOT) }
        if (cleanGenres.isEmpty()) return
        val jobsToStart = mutableListOf<Job>()
        synchronized(lock) {
            val bucket = bucketFor(YearMonth.from(currentZonedDateTime()), jobsToStart)
            cleanGenres.forEach { genre ->
                bucket.genreHints[genre] = (bucket.genreHints[genre] ?: 0) + 1
            }
            dirty = true
        }
        jobsToStart.forEach { it.start() }
        flush()
    }

    /** Returns top learned genres from the open bucket's real plays and saved genre hints. */
    fun learnedGenres(limit: Int = 12): List<String> = synchronized(lock) {
        val bucket = open ?: return@synchronized emptyList()
        val scores = LinkedHashMap<String, Long>()
        bucket.genreHints.forEach { (genre, hits) ->
            if (genre.isNotBlank() && hits > 0) {
                scores[genre] = (scores[genre] ?: 0L) + hits.toLong() * 60_000L
            }
        }
        bucket.artists.values.asSequence()
            .filter { it.plays > 0 }
            .forEach { artist ->
                ArtistFacts.genresFor(artist.name).forEach { genre ->
                    scores[genre] = (scores[genre] ?: 0L) + artist.ms.coerceAtLeast(30_000L)
                }
            }
        scores.entries
            .sortedByDescending { it.value }
            .take(limit.coerceIn(1, 32))
            .map { it.key }
    }

    // ── Writing ─────────────────────────────────────────────────────────────

    /**
     * Adds [playedMs] of [song] to the current month.
     *
     * [countsAsPlay] separates the two things a listener means by "played". The
     * minutes are what actually came out of the speaker and are added on every
     * sample; a *play* is a whole listen and is counted once, by whoever is
     * watching the track rather than here — see [ListeningRecorder], which holds
     * the same threshold the scrobbler uses.
     */
    fun record(
        song: Song,
        playedMs: Long,
        countsAsPlay: Boolean,
        atMillis: Long = clockMillis(),
    ) {
        if (!ready) return
        if (playedMs <= 0 && !countsAsPlay) return
        if (song.videoId.isBlank()) return
        val zone = zoneIdProvider()
        val endMs = atMillis
        val startMs = if (playedMs > 0L) (endMs - playedMs).coerceAtLeast(0L) else endMs
        val jobsToStart = mutableListOf<Job>()
        synchronized(lock) {
            if (playedMs <= 0L) {
                recordSegmentLocked(song, 0L, countsAsPlay, endMs, zone, jobsToStart)
            } else {
                var cursor = startMs
                while (cursor < endMs) {
                    val atStart = Instant.ofEpochMilli(cursor).atZone(zone)
                    val candidateNextMs = atStart
                        .truncatedTo(java.time.temporal.ChronoUnit.HOURS)
                        .plusHours(1)
                        .toInstant()
                        .toEpochMilli()
                    val nextHourStartMs = if (candidateNextMs > cursor) {
                        candidateNextMs
                    } else {
                        val remainingInHourMs =
                            ((60 - atStart.minute).toLong() * 60_000L) -
                                (atStart.second.toLong() * 1_000L) -
                                (atStart.nano.toLong() / 1_000_000L)
                        cursor + remainingInHourMs.coerceAtLeast(1L)
                    }
                    val segEnd = minOf(endMs, nextHourStartMs)
                    val segMs = (segEnd - cursor).coerceAtLeast(0L)
                    val isFinal = segEnd >= endMs
                    if (segMs > 0L || (isFinal && countsAsPlay)) {
                        recordSegmentLocked(
                            song = song,
                            playedMs = segMs,
                            countsAsPlay = isFinal && countsAsPlay,
                            segmentAtMillis = cursor,
                            zone = zone,
                            jobsToStart = jobsToStart,
                        )
                    }
                    if (segEnd <= cursor) break
                    cursor = segEnd
                }
            }
        }
        jobsToStart.forEach { it.start() }
    }

    private fun recordSegmentLocked(
        song: Song,
        playedMs: Long,
        countsAsPlay: Boolean,
        segmentAtMillis: Long,
        zone: ZoneId,
        jobsToStart: MutableList<Job>,
    ) {
        val at = Instant.ofEpochMilli(segmentAtMillis).atZone(zone)
        val dayKey = at.toLocalDate().toString()
        val bucket = bucketFor(YearMonth.from(at), jobsToStart)
        val track = bucket.tracks.getOrPut(song.videoId) {
            TrackEntry(
                id = song.videoId,
                title = song.title,
                artist = song.artist,
                album = song.albumName,
                albumId = song.albumId,
                artistId = song.artistId,
                art = song.thumbnailUrl,
                first = segmentAtMillis,
                local = song.localUri != null || song.videoId.startsWith("local:"),
            )
        }
        if (song.localUri != null || song.videoId.startsWith("local:")) track.local = true
        track.ms += playedMs
        track.last = maxOf(track.last, segmentAtMillis)
        if (track.album == null) track.album = song.albumName
        if (track.albumId == null) track.albumId = song.albumId
        if (track.artistId == null) track.artistId = song.artistId
        if (track.art == null) track.art = song.thumbnailUrl
        if (countsAsPlay) track.plays++

        val trackDay = bucket.trackDays.computeIfAbsent(dayKey) { DayStats() }
        trackDay.ms += playedMs
        if (countsAsPlay) trackDay.plays++

        track.days.computeIfAbsent(dayKey) { DayStats() }.also { d ->
            d.ms += playedMs
            if (countsAsPlay) d.plays++
        }

        primaryArtist(song.artist)?.let { name ->
            ArtistFacts.noticed(name)
            val artist = bucket.artists.getOrPut(name.lowercase(Locale.ROOT)) {
                NameEntry(name = name, art = song.thumbnailUrl)
            }
            artist.ms += playedMs
            if (countsAsPlay) artist.plays++
            if (artist.id == null) artist.id = song.artistId

            val artistDay = bucket.artistDays.computeIfAbsent(dayKey) { DayStats() }
            artistDay.ms += playedMs
            if (countsAsPlay) artistDay.plays++

            artist.days.computeIfAbsent(dayKey) { DayStats() }.also { d ->
                d.ms += playedMs
                if (countsAsPlay) d.plays++
            }
            if (countsAsPlay) {
                ArtistFacts.genresFor(name).forEach { genre ->
                    if (genre.isNotBlank()) {
                        bucket.genreHints[genre] = (bucket.genreHints[genre] ?: 0) + 1
                    }
                }
            }
        }

        song.albumName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
            val key = albumKey(song.albumId, name, song.artist)
            val album = bucket.albums.getOrPut(key) {
                NameEntry(name = name, sub = song.artist, art = song.thumbnailUrl)
            }
            album.ms += playedMs
            if (countsAsPlay) album.plays++
            if (album.id == null) album.id = song.albumId

            val albumDay = bucket.albumDays.computeIfAbsent(dayKey) { DayStats() }
            albumDay.ms += playedMs
            if (countsAsPlay) albumDay.plays++

            album.days.computeIfAbsent(dayKey) { DayStats() }.also { d ->
                d.ms += playedMs
                if (countsAsPlay) d.plays++
            }
        }

        bucket.hours[at.hour] = safeAddLong(bucket.hours[at.hour], playedMs)
        val day = at.dayOfMonth
        bucket.days[day] = safeAddLong(bucket.days[day] ?: 0L, playedMs)
        if (playedMs > 0L) {
            val bins = bucket.dayHours.getOrPut(dayKey) { LongArray(24) }
            bins[at.hour] = safeAddLong(bins[at.hour], playedMs)
        }
        dirty = true
    }

    /**
     * Writes the open month out, if anything has changed.
     *
     * Called on a cadence rather than on every sample: the numbers are worth
     * losing a few seconds of, and a music player has better uses for its disk
     * than re-serialising a month every time a track ticks over.
     */
    fun flush() {
        if (!ready) return
        val jobsToStart = mutableListOf<Job>()
        synchronized(lock) {
            enqueueOpenIfDirtyLocked(jobsToStart)
            enqueueRetriesLocked(jobsToStart)
        }
        jobsToStart.forEach { it.start() }
    }

    /** As [flush], for a caller that is about to read back what it wrote. */
    private suspend fun flushAndAwait() {
        if (!ready) return
        val jobsToStart = mutableListOf<Job>()
        val jobsToAwait: List<Job>
        synchronized(lock) {
            enqueueOpenIfDirtyLocked(jobsToStart)
            enqueueRetriesLocked(jobsToStart)
            jobsToAwait = pendingWriteJobs.toList()
        }
        jobsToStart.forEach { it.start() }
        jobsToAwait.forEach { it.join() }
    }

    private fun enqueueOpenIfDirtyLocked(jobsToStart: MutableList<Job>) {
        if (!dirty) return
        val bucket = open ?: return
        dirty = false
        enqueueSnapshotLocked(bucket.key, bucket.snapshot(), jobsToStart)
    }

    private fun enqueueRetriesLocked(jobsToStart: MutableList<Job>) {
        val currentGen = generation.get()
        if (retryQueueByKey.isNotEmpty()) {
            val toRetry = retryQueueByKey.values.toList()
            retryQueueByKey.clear()
            toRetry.forEach { entry ->
                if (entry.epoch == currentGen && unpersistedByKey[entry.key]?.seq == entry.seq) {
                    enqueueSnapshotLocked(entry.key, entry.snapshot, jobsToStart)
                }
            }
        }
        if (retryDeletesByKey.isNotEmpty()) {
            val deletesToRetry = retryDeletesByKey.values.toList()
            retryDeletesByKey.clear()
            deletesToRetry.forEach { entry ->
                if (entry.epoch == currentGen && pendingDeletesByKey[entry.key]?.seq == entry.seq) {
                    enqueueDeleteLocked(entry.key, jobsToStart)
                }
            }
        }
    }

    private fun enqueueSnapshotLocked(
        key: String,
        snapshot: StoredBucket,
        jobsToStart: MutableList<Job>,
    ) {
        val epoch = generation.get()
        val seq = ++writeSeq
        val pending = PendingWrite(key, snapshot, epoch, seq, directory)
        pendingDeletesByKey.remove(key)
        retryDeletesByKey.remove(key)
        unpersistedByKey[key] = pending
        retryQueueByKey.remove(key)
        val job = writer.launch(start = CoroutineStart.LAZY) { write(pending) }
        pendingWriteJobs += job
        job.invokeOnCompletion { synchronized(lock) { pendingWriteJobs.remove(job) } }
        jobsToStart += job
    }

    private fun enqueueDeleteLocked(
        key: String,
        jobsToStart: MutableList<Job>,
    ) {
        val epoch = generation.get()
        val seq = ++writeSeq
        val pending = PendingDelete(key, epoch, seq, directory)
        unpersistedByKey.remove(key)
        retryQueueByKey.remove(key)
        pendingDeletesByKey[key] = pending
        retryDeletesByKey.remove(key)
        val job = writer.launch(start = CoroutineStart.LAZY) { deleteMonth(pending) }
        pendingWriteJobs += job
        job.invokeOnCompletion { synchronized(lock) { pendingWriteJobs.remove(job) } }
        jobsToStart += job
    }

    private suspend fun deleteMonth(pending: PendingDelete) {
        var acceptedDelete = false
        try {
            beforePruneDeleteForTest?.invoke(pending.key, pending.seq, pending.epoch)
            writeLock.withLock {
                if (pending.epoch != generation.get()) return@withLock
                if (lastWrittenEpoch != pending.epoch) {
                    lastWrittenEpoch = pending.epoch
                    lastWrittenSeqByKey.clear()
                }
                val lastSeq = lastWrittenSeqByKey[pending.key] ?: -1L
                if (pending.seq <= lastSeq) return@withLock
                val file = File(pending.targetDir, "${pending.key}.json")
                val temporary = File(pending.targetDir, "${pending.key}.json.tmp")
                val deleted = try {
                    val removed = !file.exists() || file.delete()
                    if (temporary.isFile) {
                        try {
                            temporary.delete()
                        } catch (cleanupError: Throwable) {
                            Log.w(TAG, "Could not delete temporary pruned bucket ${temporary.name}", cleanupError)
                        }
                    }
                    removed
                } catch (error: Throwable) {
                    Log.w(TAG, "Could not prune listening bucket ${pending.key}", error)
                    false
                }
                if (deleted) {
                    val accepted = synchronized(lock) {
                        if (pending.epoch != generation.get()) {
                            false
                        } else {
                            if ((pendingDeletesByKey[pending.key]?.seq ?: -1L) <= pending.seq) {
                                pendingDeletesByKey.remove(pending.key)
                            }
                            if ((retryDeletesByKey[pending.key]?.seq ?: -1L) <= pending.seq) {
                                retryDeletesByKey.remove(pending.key)
                            }
                            version.incrementAndGet()
                            true
                        }
                    }
                    if (accepted) {
                        lastWrittenSeqByKey[pending.key] = pending.seq
                        acceptedDelete = true
                    }
                } else {
                    synchronized(lock) {
                        if (pending.epoch == generation.get()) {
                            val current = pendingDeletesByKey[pending.key]
                            if (current == null || current.seq <= pending.seq) {
                                pendingDeletesByKey[pending.key] = pending
                                retryDeletesByKey[pending.key] = pending
                            }
                        }
                    }
                }
            }
        } finally {
            afterPruneDeleteForTest?.invoke(pending.key, pending.seq, pending.epoch, acceptedDelete)
        }
    }

    /**
     * Atomically writes [snapshot] into [targetDir]/`$key.json` without ever deleting
     * the previous valid file before the replacement move completes.
     *
     * Returns `true` when persisted, or `false` when aborted due to a generation mismatch.
     * Throws on I/O failures so callers preserve pending state for recovery.
     */
    private fun persistBucketAtomically(
        targetDir: File,
        key: String,
        snapshot: StoredBucket,
        seq: Long,
        expectedEpoch: Long?,
        useTestHook: Boolean,
    ): Boolean {
        val hook = if (useTestHook) persistBucketForTest else null
        if (hook != null) {
            if (expectedEpoch != null && expectedEpoch != generation.get()) return false
            if (hook(targetDir, key, snapshot, seq)) return true
        }
        if (expectedEpoch != null && expectedEpoch != generation.get()) return false
        if (!(targetDir.isDirectory || targetDir.mkdirs() || targetDir.isDirectory)) {
            throw IOException("Could not create listening directory $targetDir")
        }
        val file = File(targetDir, "$key.json")
        val temporary = File(targetDir, "$key.json.tmp")
        val bytes = json.encodeToString(StoredBucket.serializer(), snapshot).toByteArray(Charsets.UTF_8)
        var moved = false
        var primaryError: Throwable? = null
        try {
            FileOutputStream(temporary).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (expectedEpoch != null && expectedEpoch != generation.get()) return false
            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            moved = true
            return true
        } catch (error: Throwable) {
            primaryError = error
            throw error
        } finally {
            if (!moved && temporary.isFile) {
                try {
                    if (!temporary.delete() && temporary.exists()) {
                        Log.w(TAG, "Could not delete temporary listening bucket ${temporary.name}")
                    }
                } catch (cleanupError: Throwable) {
                    if (primaryError != null) {
                        primaryError.addSuppressed(cleanupError)
                    } else {
                        Log.w(TAG, "Could not clean up temporary listening bucket ${temporary.name}", cleanupError)
                    }
                }
            }
        }
    }

    /**
     * Serialises a month and swaps it into place under [writeLock].
     *
     * Never on the caller's thread. Enforces strict per-generation, per-month monotonic
     * sequencing so an older in-flight snapshot can never overwrite a newer file on disk.
     * On failure, the last valid file remains untouched and the pending snapshot is kept
     * in memory and queued for retry.
     */
    private suspend fun write(pending: PendingWrite) {
        var committed = false
        try {
            beforeWriteLockForTest?.invoke(pending.key, pending.seq, pending.epoch)
            writeLock.withLock {
                if (pending.epoch != generation.get()) return@withLock
                if (lastWrittenEpoch != pending.epoch) {
                    lastWrittenEpoch = pending.epoch
                    lastWrittenSeqByKey.clear()
                }
                val lastSeq = lastWrittenSeqByKey[pending.key] ?: -1L
                if (pending.seq <= lastSeq) return@withLock
                runCatching {
                    persistBucketAtomically(
                        targetDir = pending.targetDir,
                        key = pending.key,
                        snapshot = pending.snapshot,
                        seq = pending.seq,
                        expectedEpoch = pending.epoch,
                        useTestHook = true,
                    )
                }.onSuccess { written ->
                    if (!written) return@onSuccess
                    val accepted = synchronized(lock) {
                        if (pending.epoch != generation.get()) {
                            false
                        } else {
                            if ((unpersistedByKey[pending.key]?.seq ?: -1L) <= pending.seq) {
                                unpersistedByKey.remove(pending.key)
                            }
                            if ((retryQueueByKey[pending.key]?.seq ?: -1L) <= pending.seq) {
                                retryQueueByKey.remove(pending.key)
                            }
                            version.incrementAndGet()
                            true
                        }
                    }
                    if (accepted) {
                        lastWrittenSeqByKey[pending.key] = pending.seq
                        committed = true
                    }
                }.onFailure { error ->
                    Log.w(TAG, "Could not write listening bucket ${pending.key}", error)
                    synchronized(lock) {
                        if (pending.epoch == generation.get()) {
                            val current = unpersistedByKey[pending.key]
                            if (current == null || current.seq <= pending.seq) {
                                unpersistedByKey[pending.key] = pending
                                retryQueueByKey[pending.key] = pending
                                if (open?.key == pending.key) {
                                    dirty = true
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            afterWriteAttemptForTest?.invoke(pending.key, pending.seq, pending.epoch, committed)
        }
    }

    /** The bucket for [month], preferring any unpersisted in-memory snapshot over disk. */
    private fun bucketFor(
        month: YearMonth,
        jobsToStart: MutableList<Job>,
        pruneOverflow: Boolean = true,
    ): OpenBucket {
        val key = month.toString()
        open?.takeIf { it.key == key }?.let { return it }
        // The month rolled over mid-session. Whatever the last one still held
        // has to reach disk before it is dropped on the floor.
        open?.let { previous ->
            if (dirty || unpersistedByKey.containsKey(previous.key)) {
                enqueueSnapshotLocked(previous.key, previous.snapshot(), jobsToStart)
            }
            dirty = false
        }
        val currentGen = generation.get()
        val pendingDelete = pendingDeletesByKey[key]?.takeIf { it.epoch == currentGen }
        val loaded = if (pendingDelete != null) {
            pendingDeletesByKey.remove(key)
            retryDeletesByKey.remove(key)
            StoredBucket(month = key)
        } else {
            val pending = unpersistedByKey[key]?.takeIf { it.epoch == currentGen }
            pending?.snapshot ?: read(key) ?: StoredBucket(month = key)
        }
        val openedFromPending = pendingDelete == null &&
            unpersistedByKey[key]?.epoch == currentGen
        return OpenBucket.of(key, loaded).also {
            open = it
            dirty = openedFromPending
            if (pruneOverflow) prune(jobsToStart)
        }
    }

    // ── Reading ─────────────────────────────────────────────────────────────

    private data class ConsistentBucketsSnapshot(
        val generation: Long,
        val version: Long,
        val cacheable: Boolean,
        val allMonths: List<YearMonth>,
        val buckets: Map<YearMonth, StoredBucket>,
    )

    private suspend fun readConsistentBuckets(
        flushFirst: Boolean = true,
        includeMonth: (YearMonth) -> Boolean = { true },
    ): ConsistentBucketsSnapshot = withContext(Dispatchers.IO) {
        if (flushFirst) flushAndAwait()
        writeLock.withLock {
            val snapDir: File
            val snapGen: Long
            val snapVer: Long
            val overlay = LinkedHashMap<String, StoredBucket>()
            val deletedKeys = HashSet<String>()
            val hasUnpersisted: Boolean
            synchronized(lock) {
                snapDir = directory
                snapGen = generation.get()
                snapVer = version.get()
                pendingDeletesByKey.forEach { (key, pending) ->
                    if (pending.epoch == snapGen) {
                        deletedKeys += key
                    }
                }
                unpersistedByKey.forEach { (key, pending) ->
                    if (pending.epoch == snapGen && key !in deletedKeys) {
                        overlay[key] = pending.snapshot
                    }
                }
                open?.takeIf { dirty }?.let { bucket ->
                    overlay[bucket.key] = bucket.snapshot()
                    deletedKeys.remove(bucket.key)
                }
                hasUnpersisted = overlay.isNotEmpty() || deletedKeys.isNotEmpty()
            }
            val allMonthsSet = sortedSetOf<YearMonth>()
            snapDir.listFiles()?.forEach { file ->
                val rawKey = file.name.removeSuffix(".json").takeIf { it != file.name } ?: return@forEach
                if (rawKey in deletedKeys) return@forEach
                runCatching { YearMonth.parse(rawKey) }.getOrNull()?.let { allMonthsSet += it }
            }
            overlay.forEach { (key, bucket) ->
                if (bucket.hasRecordedData()) {
                    runCatching { YearMonth.parse(key) }.getOrNull()?.let { allMonthsSet += it }
                }
            }
            val allMonths = allMonthsSet.toList()
            val loaded = LinkedHashMap<YearMonth, StoredBucket>()
            allMonths.forEach { ym ->
                if (includeMonth(ym)) {
                    val key = ym.toString()
                    val bucket = overlay[key] ?: readFrom(snapDir, key)
                    if (bucket != null) loaded[ym] = bucket
                }
            }
            ConsistentBucketsSnapshot(
                generation = snapGen,
                version = snapVer,
                cacheable = !hasUnpersisted,
                allMonths = allMonths,
                buckets = loaded,
            )
        }
    }

    /** Metadata snapshot of the listening store without decoding any monthly JSON bucket. */
    internal data class ListeningStoreState(
        val generation: Long,
        val version: Long,
        val availableMonths: List<YearMonth>,
        val hasUnpersisted: Boolean,
    )

    /** Flushes pending writes (optionally) and reads store revision + month index without parsing JSON. */
    internal suspend fun readStoreState(flushFirst: Boolean = true): ListeningStoreState = withContext(Dispatchers.IO) {
        if (!ready) {
            return@withContext ListeningStoreState(
                generation = generation.get(),
                version = version.get(),
                availableMonths = emptyList(),
                hasUnpersisted = false,
            )
        }
        if (flushFirst) flushAndAwait()
        writeLock.withLock {
            val snapDir: File
            val snapGen: Long
            val snapVer: Long
            val deletedKeys = HashSet<String>()
            val overlayKeysWithData = HashSet<String>()
            val hasUnpersisted: Boolean
            synchronized(lock) {
                snapDir = directory
                snapGen = generation.get()
                snapVer = version.get()
                var hasOverlay = false
                pendingDeletesByKey.forEach { (key, pending) ->
                    if (pending.epoch == snapGen) {
                        deletedKeys += key
                    }
                }
                unpersistedByKey.forEach { (key, pending) ->
                    if (pending.epoch == snapGen && key !in deletedKeys) {
                        hasOverlay = true
                        if (pending.snapshot.hasRecordedData()) {
                            overlayKeysWithData += key
                        }
                    }
                }
                open?.takeIf { dirty }?.let { bucket ->
                    hasOverlay = true
                    deletedKeys.remove(bucket.key)
                    if (bucket.hasRecordedData()) {
                        overlayKeysWithData += bucket.key
                    }
                }
                hasUnpersisted = hasOverlay || deletedKeys.isNotEmpty()
            }
            val allMonthsSet = sortedSetOf<YearMonth>()
            snapDir.listFiles()?.forEach { file ->
                val rawKey = file.name.removeSuffix(".json").takeIf { it != file.name } ?: return@forEach
                if (rawKey in deletedKeys) return@forEach
                runCatching { YearMonth.parse(rawKey) }.getOrNull()?.let { allMonthsSet += it }
            }
            overlayKeysWithData.forEach { key ->
                runCatching { YearMonth.parse(key) }.getOrNull()?.let { allMonthsSet += it }
            }
            ListeningStoreState(
                generation = snapGen,
                version = snapVer,
                availableMonths = allMonthsSet.toList(),
                hasUnpersisted = hasUnpersisted,
            )
        }
    }

    /**
     * Streams a consistent chronological view of monthly buckets, keeping at most one decoded
     * disk [StoredBucket] live at a time. Supports cooperative cancellation between months.
     */
    internal suspend fun forEachBucketConsistent(
        months: Set<YearMonth>? = null,
        flushFirst: Boolean = true,
        consumer: (YearMonth, StoredBucket) -> Unit,
    ): ListeningStoreState = withContext(Dispatchers.IO) {
        if (!ready) {
            return@withContext ListeningStoreState(
                generation = generation.get(),
                version = version.get(),
                availableMonths = emptyList(),
                hasUnpersisted = false,
            )
        }
        if (flushFirst) flushAndAwait()
        writeLock.withLock {
            val snapDir: File
            val snapGen: Long
            val snapVer: Long
            val overlay = LinkedHashMap<String, StoredBucket>()
            val deletedKeys = HashSet<String>()
            val hasUnpersisted: Boolean
            synchronized(lock) {
                snapDir = directory
                snapGen = generation.get()
                snapVer = version.get()
                pendingDeletesByKey.forEach { (key, pending) ->
                    if (pending.epoch == snapGen) {
                        deletedKeys += key
                    }
                }
                unpersistedByKey.forEach { (key, pending) ->
                    if (pending.epoch == snapGen && key !in deletedKeys) {
                        overlay[key] = pending.snapshot
                    }
                }
                open?.takeIf { dirty }?.let { bucket ->
                    overlay[bucket.key] = bucket.snapshot()
                    deletedKeys.remove(bucket.key)
                }
                hasUnpersisted = overlay.isNotEmpty() || deletedKeys.isNotEmpty()
            }
            val allMonthsSet = sortedSetOf<YearMonth>()
            snapDir.listFiles()?.forEach { file ->
                val rawKey = file.name.removeSuffix(".json").takeIf { it != file.name } ?: return@forEach
                if (rawKey in deletedKeys) return@forEach
                runCatching { YearMonth.parse(rawKey) }.getOrNull()?.let { allMonthsSet += it }
            }
            overlay.forEach { (key, bucket) ->
                if (bucket.hasRecordedData()) {
                    runCatching { YearMonth.parse(key) }.getOrNull()?.let { allMonthsSet += it }
                }
            }
            val allMonths = allMonthsSet.toList()
            for (ym in allMonths) {
                if (months != null && ym !in months) continue
                currentCoroutineContext().ensureActive()
                val key = ym.toString()
                val bucket = overlay[key] ?: readFrom(snapDir, key)
                if (bucket != null) {
                    consumer(ym, bucket)
                }
            }
            ListeningStoreState(
                generation = snapGen,
                version = snapVer,
                availableMonths = allMonths,
                hasUnpersisted = hasUnpersisted,
            )
        }
    }

    /**
     * The Replay for [period], merged from a consistent snapshot of durable files
     * plus any unpersisted overlay.
     *
     * Runs off the main thread and releases all locks before merging, enriching
     * artists, or computing annual details.
     */
    suspend fun summary(
        period: ReplayPeriod,
        resolveMissingArtistFacts: Boolean = true,
        month: YearMonth? = null,
        year: Int? = null,
    ): ReplaySummary = withContext(Dispatchers.IO) {
        flushAndAwait()
        val zone = zoneIdProvider()
        val today = Instant.ofEpochMilli(clockMillis()).atZone(zone).toLocalDate()
        val facts = ArtistFacts.revision.value
        val targetMonth = if (period == ReplayPeriod.THIS_MONTH) month ?: YearMonth.from(today) else null
        val targetYear = if (period == ReplayPeriod.THIS_YEAR) year ?: today.year else null
        val cacheKey = CacheKey(period, targetMonth, targetYear, resolveMissingArtistFacts, zone.id)
        val currentGen: Long
        val currentVer: Long
        val canUseCache: Boolean
        synchronized(lock) {
            currentGen = generation.get()
            currentVer = version.get()
            canUseCache = !dirty && unpersistedByKey.isEmpty() && pendingDeletesByKey.isEmpty()
        }
        // Every input to the merge, so the cache cannot be stale: which generation
        // and version are durable on disk, what is known about the artists in them,
        // which period/month/year was asked for, the timezone, and what day it is.
        if (canUseCache) {
            synchronized(cacheLock) {
                cache[cacheKey]?.takeIf {
                    it.generation == currentGen &&
                        it.version == currentVer &&
                        it.facts == facts &&
                        it.day == today
                }?.summary
            }?.let { return@withContext it }
        }

        val dayWeekRange = if (period == ReplayPeriod.TODAY || period == ReplayPeriod.THIS_WEEK) {
            period.range(today)!!
        } else {
            null
        }
        val snapshot = readConsistentBuckets(
            flushFirst = false,
            includeMonth = { ym ->
                when (period) {
                    ReplayPeriod.TODAY, ReplayPeriod.THIS_WEEK -> ym <= YearMonth.from(dayWeekRange!!.second)
                    ReplayPeriod.THIS_MONTH -> ym <= targetMonth!!
                    ReplayPeriod.THIS_YEAR -> ym.year <= targetYear!!
                    ReplayPeriod.ALL_TIME -> true
                }
            },
        )
        val merged = MergedBucket()
        var annual: AnnualListeningDetails? = null
        val allMonths = snapshot.allMonths
        when (period) {
            ReplayPeriod.TODAY, ReplayPeriod.THIS_WEEK -> {
                // Day and week ranges share the same day-filtered engine (week may span two months).
                val range = dayWeekRange!!
                val rangeBuckets = allMonths.filter { ym ->
                    val start = ym.atDay(1)
                    val end = ym.atEndOfMonth()
                    !(end < range.first || start > range.second)
                }.mapNotNull { snapshot.buckets[it] }
                rangeBuckets.forEach { bucket -> merged.add(bucket, range) }
                val earlierBuckets = allMonths.filter { it < YearMonth.from(range.first) }
                    .mapNotNull { snapshot.buckets[it] }
                val sameMonthEarlierUnknown = rangeBuckets.any { bucket ->
                    bucket.artists.any { it.ms > 0L && it.days.isEmpty() }
                }
                val earlierArtists = buildSet {
                    earlierBuckets.asSequence()
                        .flatMap { it.artists.asSequence() }
                        .mapNotNull { primaryArtist(it.name) }
                        .forEach { add(it.lowercase(Locale.ROOT)) }
                    rangeBuckets.asSequence()
                        .flatMap { it.artists.asSequence() }
                        .filter { artist ->
                            artist.days.entries.any { (dateStr, stats) ->
                                stats.ms > 0L &&
                                    runCatching { LocalDate.parse(dateStr) }.getOrNull()
                                        ?.isBefore(range.first) == true
                            }
                        }
                        .mapNotNull { primaryArtist(it.name) }
                        .forEach { add(it.lowercase(Locale.ROOT)) }
                }
                annual = annualListeningDetails(
                    buckets = rangeBuckets,
                    earlierArtists = earlierArtists,
                    earlierBuckets = earlierBuckets,
                    dateRange = range,
                    sameMonthEarlierUnknown = sameMonthEarlierUnknown,
                )
            }
            ReplayPeriod.THIS_MONTH -> {
                val selected = targetMonth!!
                val buckets = listOfNotNull(snapshot.buckets[selected])
                buckets.forEach(merged::add)
                val earlierBuckets = allMonths.filter { it < selected }.mapNotNull { snapshot.buckets[it] }
                val earlierArtists = earlierBuckets.asSequence()
                    .flatMap { it.artists.asSequence() }.mapNotNull { primaryArtist(it.name) }
                    .map { it.lowercase(Locale.ROOT) }.toSet()
                annual = annualListeningDetails(buckets, earlierArtists, earlierBuckets)
            }
            ReplayPeriod.THIS_YEAR -> {
                val selected = targetYear!!
                val buckets = allMonths.filter { it.year == selected }.mapNotNull { snapshot.buckets[it] }
                buckets.forEach(merged::add)
                val earlierBuckets = allMonths.filter { it.year < selected }.mapNotNull { snapshot.buckets[it] }
                val earlierArtists = earlierBuckets.asSequence()
                    .flatMap { it.artists.asSequence() }.mapNotNull { primaryArtist(it.name) }
                    .map { it.lowercase(Locale.ROOT) }.toSet()
                annual = annualListeningDetails(buckets, earlierArtists, earlierBuckets)
            }
            ReplayPeriod.ALL_TIME -> {
                val buckets = allMonths.mapNotNull { snapshot.buckets[it] }
                buckets.forEach(merged::add)
                annual = annualListeningDetails(buckets, emptySet(), emptyList())
            }
        }
        val result = merged.toSummary(
            period = period,
            today = today,
            resolveMissingArtistFacts = resolveMissingArtistFacts,
            targetMonth = targetMonth,
            targetYear = targetYear,
            allMonthsCount = allMonths.size,
        ).copy(annual = annual)
        beforeSummaryCacheStoreForTest?.invoke()
        if (snapshot.cacheable &&
            generation.get() == snapshot.generation &&
            version.get() == snapshot.version &&
            ArtistFacts.revision.value == facts
        ) {
            synchronized(cacheLock) {
                cache[cacheKey] = Cached(snapshot.generation, snapshot.version, facts, today, result)
            }
        }
        result
    }

    /** Every calendar month with recorded history (on disk or in the open/pending buckets), oldest first. */
    fun months(): List<YearMonth> {
        if (!ready) return emptyList()
        repeat(4) {
            val snapDir: File
            val genBefore: Long
            val verBefore: Long
            synchronized(lock) {
                snapDir = directory
                genBefore = generation.get()
                verBefore = version.get()
            }
            val diskMonths = scanMonthFiles(snapDir)
            synchronized(lock) {
                if (generation.get() == genBefore && version.get() == verBefore) {
                    return mergeOverlayMonthsLocked(diskMonths, genBefore)
                }
            }
        }
        return synchronized(lock) {
            val diskMonths = scanMonthFiles(directory)
            mergeOverlayMonthsLocked(diskMonths, generation.get())
        }
    }

    private fun scanMonthFiles(dir: File): java.util.SortedSet<YearMonth> {
        val result = sortedSetOf<YearMonth>()
        dir.listFiles()?.forEach { file ->
            file.name.removeSuffix(".json").takeIf { it != file.name }
                ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
                ?.let { result += it }
        }
        return result
    }

    private fun mergeOverlayMonthsLocked(
        diskMonths: java.util.SortedSet<YearMonth>,
        currentGen: Long,
    ): List<YearMonth> {
        pendingDeletesByKey.values.forEach { pending ->
            if (pending.epoch == currentGen) {
                runCatching { YearMonth.parse(pending.key) }.getOrNull()?.let { diskMonths.remove(it) }
            }
        }
        open?.takeIf { it.hasRecordedData() }?.key
            ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
            ?.let { diskMonths += it }
        unpersistedByKey.values.forEach { pending ->
            if (pending.epoch == currentGen && pending.snapshot.hasRecordedData()) {
                runCatching { YearMonth.parse(pending.key) }.getOrNull()?.let { diskMonths += it }
            }
        }
        return diskMonths.toList()
    }

    /** Distinct calendar years that have recorded listening history, oldest first. */
    fun availableYears(): List<Int> = months().map { it.year }.distinct().sorted()

    private fun read(key: String): StoredBucket? = readFrom(directory, key)

    private fun readFrom(dir: File, key: String): StoredBucket? {
        val file = File(dir, "$key.json")
        if (!file.exists()) return null
        return runCatching { json.decodeFromString(StoredBucket.serializer(), file.readText()) }
            .onFailure { Log.w(TAG, "Discarding unreadable listening bucket $key", it) }
            .getOrNull()
    }

    private fun OpenBucket.hasRecordedData(): Boolean = tracks.isNotEmpty() || days.isNotEmpty()
    private fun StoredBucket.hasRecordedData(): Boolean = tracks.isNotEmpty() || days.isNotEmpty()

    // ── Housekeeping ────────────────────────────────────────────────────────

    /**
     * Keeps the folder to [KEEP_MONTHS] and each bucket to its entry caps.
     *
     * Both are the same bet: what survives is what was actually listened to, so
     * eviction is by time played rather than by recency. A track heard once in
     * passing is the first thing out of a full bucket, and it was never going to
     * appear on any page this data exists to draw.
     */
    private fun prune(jobsToStart: MutableList<Job>) {
        val openKey = open?.key
        val existing = sortedSetOf<YearMonth>().apply {
            addAll(months())
            openKey?.let { key -> runCatching { YearMonth.parse(key) }.getOrNull() }?.let { add(it) }
        }
        if (existing.size > KEEP_MONTHS) {
            existing.take(existing.size - KEEP_MONTHS).forEach { ym ->
                val key = ym.toString()
                if (key == openKey) return@forEach
                enqueueDeleteLocked(key, jobsToStart)
            }
        }
        val bucket = open ?: return
        bucket.tracks.trimTo(MAX_TRACKS) { it.ms }
        bucket.artists.trimTo(MAX_NAMES) { it.ms }
        bucket.albums.trimTo(MAX_NAMES) { it.ms }
    }

    /**
     * [this] keyed by [key], with anything that lands on the same key added
     * together rather than overwriting.
     *
     * Needed because a key is *recomputed* on load rather than read back from
     * the file — see [NameEntry.key]. Two entries written under different keys
     * by an older build can therefore arrive at the same key now, and the
     * obvious `associateByTo` would silently drop one of their totals.
     */
    private inline fun <T : Any> List<T>.mergedBy(
        into: LinkedHashMap<String, T>,
        key: (T) -> String,
    ): LinkedHashMap<String, T> {
        forEach { entry ->
            val k = key(entry)
            val existing = into[k]
            if (existing == null) {
                into[k] = entry
            } else {
                @Suppress("UNCHECKED_CAST")
                (existing as NameEntry).absorb(entry as NameEntry)
            }
        }
        return into
    }

    private inline fun <K, V> MutableMap<K, V>.trimTo(limit: Int, crossinline weight: (V) -> Long) {
        if (size <= limit) return
        entries.sortedBy { weight(it.value) }
            .take(size - limit)
            .forEach { remove(it.key) }
    }

    // ── Backup ──────────────────────────────────────────────────────────────

    /** Every bucket, for [Backup]. */
    suspend fun exportAll(): List<StoredBucket> = withContext(Dispatchers.IO) {
        if (!ready) return@withContext emptyList()
        val snap = readConsistentBuckets()
        snap.allMonths.mapNotNull { snap.buckets[it] }
    }

    /** Reads a consistent snapshot of all stored monthly buckets after flushing pending writes. */
    internal suspend fun readBucketsSnapshot(): List<StoredBucket> = withContext(Dispatchers.IO) {
        if (!ready) return@withContext emptyList()
        val snap = readConsistentBuckets()
        snap.allMonths.mapNotNull { snap.buckets[it] }
    }

    internal fun transaction(context: Context) = RestoreTransaction(
        File(context.filesDir, DIRECTORY), File(context.noBackupFilesDir, "listening-restore"),
    )

    internal suspend fun replaceHistory(install: () -> Unit) {
        check(ready)
        writeLock.withLock {
            synchronized(lock) {
                val currentGen = generation.get()
                val openKey = open?.key
                // Apply pending prune deletions and include any remaining rolled-over months
                // plus the latest playback tick in the rollback directory before install().
                pendingDeletesByKey.forEach { (key, pending) ->
                    if (pending.epoch == currentGen && key != openKey) {
                        val file = File(directory, "$key.json")
                        val tmp = File(directory, "$key.json.tmp")
                        if (file.exists()) file.delete()
                        if (tmp.isFile) tmp.delete()
                    }
                }
                unpersistedByKey.forEach { (key, pending) ->
                    if (pending.epoch == currentGen &&
                        key != openKey &&
                        pendingDeletesByKey[key]?.epoch != currentGen
                    ) {
                        check(
                            persistBucketAtomically(
                                targetDir = directory,
                                key = key,
                                snapshot = pending.snapshot,
                                seq = pending.seq,
                                expectedEpoch = null,
                                useTestHook = false,
                            ),
                        )
                    }
                }
                open?.let { bucket ->
                    check(
                        persistBucketAtomically(
                            targetDir = directory,
                            key = bucket.key,
                            snapshot = bucket.snapshot(),
                            seq = writeSeq,
                            expectedEpoch = null,
                            useTestHook = false,
                        ),
                    )
                }
                install()
                val nextGen = generation.incrementAndGet()
                open = null
                dirty = false
                pendingWriteJobs.clear()
                unpersistedByKey.clear()
                retryQueueByKey.clear()
                pendingDeletesByKey.clear()
                retryDeletesByKey.clear()
                lastWrittenEpoch = nextGen
                lastWrittenSeqByKey.clear()
                version.incrementAndGet()
                synchronized(cacheLock) { cache.clear() }
            }
        }
    }

    // ── Shapes ──────────────────────────────────────────────────────────────

    /**
     * The open month, in mutable form.
     *
     * Apart from [StoredBucket] because the stored shape is a schema and this
     * one is a working set: a counter that goes up thousands of times a session
     * wants to be a `var` in a map, and a file format wants to be immutable and
     * boring.
     */
    private class OpenBucket(
        val key: String,
        val tracks: MutableMap<String, TrackEntry>,
        val artists: MutableMap<String, NameEntry>,
        val albums: MutableMap<String, NameEntry>,
        val hours: LongArray,
        val days: MutableMap<Int, Long>,
        /** Per-day sub-buckets for track/artist/album. Key: "YYYY-MM-DD". */
        val trackDays: MutableMap<String, DayStats> = mutableMapOf(),
        val artistDays: MutableMap<String, DayStats> = mutableMapOf(),
        val albumDays: MutableMap<String, DayStats> = mutableMapOf(),
        val genreHints: MutableMap<String, Int> = mutableMapOf(),
        /** Per-day 24-hour listening bins. Key: "YYYY-MM-DD". */
        val dayHours: MutableMap<String, LongArray> = mutableMapOf(),
    ) {
        fun snapshot() = StoredBucket(
            month = key,
            tracks = tracks.values.map { it.deepCopy() },
            artists = artists.map { (key, entry) -> entry.deepCopy(key = key) },
            albums = albums.map { (key, entry) -> entry.deepCopy(key = key) },
            hours = hours.toList(),
            days = days.toMap(),
            trackDays = trackDays.mapValues { it.value.copy() },
            artistDays = artistDays.mapValues { it.value.copy() },
            albumDays = albumDays.mapValues { it.value.copy() },
            genreHints = genreHints.toMap(),
            dayHours = dayHours.takeIf { it.isNotEmpty() }?.mapValues { (_, bins) -> bins.toList() },
        )

        companion object {
            fun of(key: String, stored: StoredBucket) = OpenBucket(
                key = key,
                tracks = stored.tracks.map { it.deepCopy() }.associateByTo(LinkedHashMap()) { it.id },
                // Re-keyed on the lead artist, so entries a previous build
                // filed under a whole credit fold into the person on read
                // instead of sitting beside them forever.
                artists = stored.artists
                    .map { it.deepCopy(name = primaryArtist(it.name) ?: it.name) }
                    .mergedBy(LinkedHashMap()) { it.name.lowercase(Locale.ROOT) },
                albums = stored.albums
                    .map { it.deepCopy() }
                    .mergedBy(LinkedHashMap()) { albumKey(it.id, it.name, it.sub.orEmpty()) },
                hours = LongArray(24) { stored.hours.getOrElse(it) { 0L }.coerceAtLeast(0L) },
                days = stored.days.toMutableMap(),
                trackDays = stored.trackDays?.mapValuesTo(mutableMapOf()) { it.value.copy() } ?: mutableMapOf(),
                artistDays = stored.artistDays?.mapValuesTo(mutableMapOf()) { it.value.copy() } ?: mutableMapOf(),
                albumDays = stored.albumDays?.mapValuesTo(mutableMapOf()) { it.value.copy() } ?: mutableMapOf(),
                genreHints = stored.genreHints.toMutableMap(),
                dayHours = validateDayHours(key, stored.dayHours).validByDate.entries
                    .associateTo(mutableMapOf()) { (date, bins) -> date.toString() to bins.copyOf() },
            )
        }
    }

    /** Several months added together, on the way to a [ReplaySummary]. */
    private class MergedBucket {
        val tracks = HashMap<String, TrackEntry>()
        val artists = HashMap<String, NameEntry>()
        val albums = HashMap<String, NameEntry>()
        val hours = LongArray(24)
        val days = HashMap<String, Long>()
        val recordedDays = HashMap<String, Long>()
        var recordedTracksMs = 0L
        /** Per-day sub-buckets for tracks. Key: "YYYY-MM-DD". */
        val trackDays = HashMap<String, DayStats>()
        /** Per-day sub-buckets for artists. Key: "YYYY-MM-DD". */
        val artistDays = HashMap<String, DayStats>()
        /** Per-day sub-buckets for albums. Key: "YYYY-MM-DD". */
        val albumDays = HashMap<String, DayStats>()
        val dayHoursByDate = HashMap<LocalDate, LongArray>()
        val trackDaysMsByDate = HashMap<LocalDate, Long>()
        var earliest: String? = null

        private var tracksTruncated = false
        private var artistsTruncated = false
        private var albumsTruncated = false
        private var legacyTracksWithoutDays = 0
        private var tracksWithDays = 0
        private var legacyArtistsWithoutDays = 0
        private var artistsWithDays = 0
        private var legacyAlbumsWithoutDays = 0
        private var albumsWithDays = 0
        private var legacyBucketsWithoutDays = 0
        private var bucketsWithDays = 0
        private var invalidDayHoursEntries = 0
        private var monthlyHoursAvailableCount = 0
        private var monthlyHoursMissingOrPartialCount = 0
        private var monthlyHoursPartialCount = 0
        private var monthlyHoursInvalid = false

        fun add(bucket: StoredBucket) {
            if (bucket.tracks.size >= MAX_TRACKS) tracksTruncated = true
            if (bucket.artists.size >= MAX_NAMES) artistsTruncated = true
            if (bucket.albums.size >= MAX_NAMES) albumsTruncated = true

            var bucketTracksSum = 0L
            bucket.tracks.forEach { entry ->
                bucketTracksSum = safeAddLong(bucketTracksSum, entry.ms)
                tracks.merge(entry.id, entry.deepCopy()) { a, b -> a.also { it.absorb(b) } }
            }
            recordedTracksMs = safeAddLong(recordedTracksMs, bucketTracksSum)
            bucket.artists.forEach { entry ->
                val lead = entry.deepCopy(name = primaryArtist(entry.name) ?: entry.name)
                artists.merge(lead.name.lowercase(Locale.ROOT), lead) { a, b -> a.also { it.absorb(b) } }
            }
            bucket.albums.forEach { entry ->
                val key = albumKey(entry.id, entry.name, entry.sub.orEmpty())
                albums.merge(key, entry.deepCopy()) { a, b -> a.also { it.absorb(b) } }
            }

            val parsedMonth = runCatching { YearMonth.parse(bucket.month) }.getOrNull()
            var bucketDaysSum = 0L
            bucket.days.forEach { (day, ms) ->
                if (ms < 0L || (parsedMonth != null && day !in 1..parsedMonth.lengthOfMonth())) return@forEach
                bucketDaysSum = safeAddLong(bucketDaysSum, ms)
                val date = "${bucket.month}-%02d".format(Locale.ROOT, day)
                days[date] = safeAddLong(days[date] ?: 0L, ms)
                recordedDays[date] = safeAddLong(recordedDays[date] ?: 0L, ms)
            }
            val bucketRecorded = maxOf(bucketDaysSum, bucketTracksSum)
            val hasDayEntries = bucket.days.isNotEmpty() || bucket.tracks.any { it.days.isNotEmpty() }
            if (bucketRecorded > 0L && !hasDayEntries) {
                legacyBucketsWithoutDays++
            } else if (hasDayEntries) {
                bucketsWithDays++
            }

            val validHoursSum = if (bucket.hours.size == 24) safeSumOrNull(bucket.hours) else null
            if (validHoursSum == null) {
                monthlyHoursInvalid = true
            } else if (bucketRecorded == 0L) {
                if (validHoursSum > 0L) {
                    repeat(24) { hours[it] = safeAddLong(hours[it], bucket.hours[it]) }
                    monthlyHoursPartialCount++
                }
            } else if (validHoursSum == bucketRecorded ||
                (bucket.tracks.size >= MAX_TRACKS && validHoursSum >= bucketRecorded)
            ) {
                repeat(24) { hours[it] = safeAddLong(hours[it], bucket.hours[it]) }
                monthlyHoursAvailableCount++
            } else if (validHoursSum == 0L) {
                monthlyHoursMissingOrPartialCount++
            } else {
                repeat(24) { hours[it] = safeAddLong(hours[it], bucket.hours[it]) }
                monthlyHoursPartialCount++
            }
            if (earliest == null || bucket.month < earliest!!) earliest = bucket.month
        }

        /** Add all day-level sub-buckets for partial-range queries. */
        fun addDaySubs(bucket: StoredBucket) {
            bucket.trackDays?.forEach { (dateStr, stats) ->
                trackDays.merge(dateStr, stats.copy()) { a, b -> DayStats(safeAddLong(a.ms, b.ms), a.plays + b.plays) }
            }
            bucket.artistDays?.forEach { (dateStr, stats) ->
                artistDays.merge(dateStr, stats.copy()) { a, b -> DayStats(safeAddLong(a.ms, b.ms), a.plays + b.plays) }
            }
            bucket.albumDays?.forEach { (dateStr, stats) ->
                albumDays.merge(dateStr, stats.copy()) { a, b -> DayStats(safeAddLong(a.ms, b.ms), a.plays + b.plays) }
            }
        }

        /** Add only the days and dayHours that fall within [range], keyed as "YYYY-MM-DD". */
        fun add(bucket: StoredBucket, range: Pair<LocalDate, LocalDate>) {
            if (bucket.tracks.size >= MAX_TRACKS) tracksTruncated = true
            if (bucket.artists.size >= MAX_NAMES) artistsTruncated = true
            if (bucket.albums.size >= MAX_NAMES) albumsTruncated = true

            val bucketHasTrackWithMs = bucket.tracks.any { it.ms > 0L }
            val bucketHasDayTrack = bucket.tracks.any { it.ms > 0L && it.days.isNotEmpty() }
            if (bucket.tracks.any { it.ms > 0L && it.days.isEmpty() }) legacyTracksWithoutDays++
            if (bucketHasDayTrack) tracksWithDays++
            if (bucket.artists.any { it.ms > 0L && it.days.isEmpty() }) legacyArtistsWithoutDays++
            if (bucket.artists.any { it.ms > 0L && it.days.isNotEmpty() }) artistsWithDays++
            if (bucket.albums.any { it.ms > 0L && it.days.isEmpty() }) legacyAlbumsWithoutDays++
            if (bucket.albums.any { it.ms > 0L && it.days.isNotEmpty() }) albumsWithDays++
            if (bucketHasTrackWithMs && bucket.days.isEmpty() && !bucketHasDayTrack) {
                legacyBucketsWithoutDays++
            } else if (bucket.days.isNotEmpty() || bucketHasDayTrack) {
                bucketsWithDays++
            }

            // Merge entity-level data (tracks/artists/albums) so weekRange() can read .days safely.
            bucket.tracks.forEach { entry ->
                tracks.merge(entry.id, entry.deepCopy()) { a, b -> a.also { it.absorb(b) } }
            }
            bucket.artists.forEach { entry ->
                val lead = entry.deepCopy(name = primaryArtist(entry.name) ?: entry.name)
                artists.merge(lead.name.lowercase(Locale.ROOT), lead) { a, b -> a.also { it.absorb(b) } }
            }
            bucket.albums.forEach { entry ->
                val key = albumKey(entry.id, entry.name, entry.sub.orEmpty())
                albums.merge(key, entry.deepCopy()) { a, b -> a.also { it.absorb(b) } }
            }
            // Merge day-level sub-buckets for cross-month tracking.
            addDaySubs(bucket)
            bucket.trackDays?.forEach { (dateStr, stats) ->
                if (stats.ms <= 0L) return@forEach
                val date = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return@forEach
                if (date >= range.first && date <= range.second) {
                    trackDaysMsByDate[date] = safeAddLong(trackDaysMsByDate[date] ?: 0L, stats.ms)
                }
            }

            var hasEvidenceInRange = false
            val validatedHours = validateDayHours(bucket.month, bucket.dayHours)
            invalidDayHoursEntries += validatedHours.invalidEntries
            for ((date, bins) in validatedHours.validByDate) {
                if (date >= range.first && date <= range.second) {
                    val target = dayHoursByDate.getOrPut(date) { LongArray(24) }
                    var anyPositive = false
                    for (h in 0 until 24) {
                        if (bins[h] > 0L) anyPositive = true
                        target[h] = safeAddLong(target[h], bins[h])
                    }
                    if (anyPositive) hasEvidenceInRange = true
                }
            }

            val parsedMonth = runCatching { YearMonth.parse(bucket.month) }.getOrNull()
            bucket.days.forEach { (day, ms) ->
                if (ms < 0L || (parsedMonth != null && day !in 1..parsedMonth.lengthOfMonth())) return@forEach
                val candidate = "${bucket.month}-%02d".format(Locale.ROOT, day)
                val date = runCatching { LocalDate.parse(candidate) }.getOrNull()
                    ?: return@forEach
                if (date >= range.first && date <= range.second) {
                    days[candidate] = safeAddLong(days[candidate] ?: 0L, ms)
                    recordedDays[candidate] = safeAddLong(recordedDays[candidate] ?: 0L, ms)
                    if (ms > 0L) hasEvidenceInRange = true
                }
            }
            if (!hasEvidenceInRange) {
                hasEvidenceInRange = bucket.tracks.any { entry ->
                    entry.days.entries.any { (dateStr, stats) ->
                        stats.ms > 0L && runCatching { LocalDate.parse(dateStr) }.getOrNull()
                            ?.let { it >= range.first && it <= range.second } == true
                    }
                }
            }
            if (hasEvidenceInRange && (earliest == null || bucket.month < earliest!!)) {
                earliest = bucket.month
            }
        }

        fun toSummary(
            period: ReplayPeriod,
            today: LocalDate,
            resolveMissingArtistFacts: Boolean,
            targetMonth: YearMonth? = null,
            targetYear: Int? = null,
            allMonthsCount: Int = 0,
        ): ReplaySummary {
            // For TODAY and THIS_WEEK, compute per-entity totals strictly from day-level sub-buckets.
            val weekRange = if (period.needsDayFilter()) period.range(today) else null

            // Only count tracks that cleared the real play threshold (plays > 0) so short skips
            // never inflate distinctSongs, top charts, or qualified totalMs.
            val rankedSongs = if (weekRange != null) {
                tracks.values
                    .mapNotNull { entry ->
                        val (ms, plays) = entry.weekRange(weekRange)
                        if (ms > 0 && plays > 0) entry to (ms to plays) else null
                    }
                    .sortedWith(
                        compareByDescending<Pair<TrackEntry, Pair<Long, Int>>> { it.second.second }
                            .thenByDescending { it.second.first }
                            .thenBy { it.first.id },
                    )
                    .map { (entry, msPlays) ->
                        val (ms, plays) = msPlays
                        RankedSong(
                            song = Song(
                                videoId = entry.id,
                                title = entry.title,
                                artist = entry.artist,
                                thumbnailUrl = entry.art,
                                artistId = entry.artistId,
                                albumId = entry.albumId,
                                albumName = entry.album,
                            ),
                            ms = ms,
                            plays = plays,
                        )
                    }
            } else {
                tracks.values
                    .filter { it.ms > 0 && it.plays > 0 }
                    .sortedWith(
                        compareByDescending<TrackEntry> { it.plays }
                            .thenByDescending { it.ms }
                            .thenBy { it.id },
                    )
                    .map {
                        RankedSong(
                            song = Song(
                                videoId = it.id,
                                title = it.title,
                                artist = it.artist,
                                thumbnailUrl = it.art,
                                artistId = it.artistId,
                                albumId = it.albumId,
                                albumName = it.album,
                            ),
                            ms = it.ms,
                            plays = it.plays,
                        )
                    }
            }

            // The artist's own picture and page where one has been found, and
            // the track's sleeve where one hasn't -- see [ArtistFacts].
            val rankedArtists = if (weekRange != null) {
                artists.values
                    .mapNotNull { entry ->
                        val (ms, plays) = entry.weekRange(weekRange)
                        if (ms > 0 && plays > 0) entry to (ms to plays) else null
                    }
                    .sortedWith(
                        compareByDescending<Pair<NameEntry, Pair<Long, Int>>> { it.second.second }
                            .thenByDescending { it.second.first }
                            .thenBy { it.first.name.lowercase(Locale.ROOT) },
                    )
                    .map { (entry, msPlays) ->
                        val (ms, plays) = msPlays
                        RankedEntry(
                            title = entry.name,
                            subtitle = entry.sub,
                            artworkUrl = ArtistFacts.imageFor(entry.name) ?: entry.art,
                            browseId = entry.id ?: ArtistFacts.browseIdFor(entry.name),
                            ms = ms,
                            plays = plays,
                        )
                    }
            } else {
                artists.values
                    .filter { it.ms > 0 && it.plays > 0 }
                    .sortedWith(
                        compareByDescending<NameEntry> { it.plays }
                            .thenByDescending { it.ms }
                            .thenBy { it.name.lowercase(Locale.ROOT) },
                    )
                    .map {
                        RankedEntry(
                            title = it.name,
                            subtitle = it.sub,
                            artworkUrl = ArtistFacts.imageFor(it.name) ?: it.art,
                            browseId = it.id ?: ArtistFacts.browseIdFor(it.name),
                            ms = it.ms,
                            plays = it.plays,
                        )
                    }
            }

            val rankedAlbums = if (weekRange != null) {
                albums.values
                    .mapNotNull { entry ->
                        val (ms, plays) = entry.weekRange(weekRange)
                        if (ms > 0 && plays > 0) entry to (ms to plays) else null
                    }
                    .sortedWith(
                        compareByDescending<Pair<NameEntry, Pair<Long, Int>>> { it.second.second }
                            .thenByDescending { it.second.first }
                            .thenBy { albumKey(it.first.id, it.first.name, it.first.sub.orEmpty()) },
                    )
                    .map { (entry, msPlays) ->
                        val (ms, plays) = msPlays
                        RankedEntry(entry.name, entry.sub, entry.art, entry.id, ms, plays)
                    }
            } else {
                albums.values
                    .filter { it.ms > 0 && it.plays > 0 }
                    .sortedWith(
                        compareByDescending<NameEntry> { it.plays }
                            .thenByDescending { it.ms }
                            .thenBy { albumKey(it.id, it.name, it.sub.orEmpty()) },
                    )
                    .map { RankedEntry(it.name, it.sub, it.art, it.id, it.ms, it.plays) }
            }

            // Conservative deterministic genre proration across unique tags per artist.
            val genreResult = prorateArtistGenres(rankedArtists, ArtistFacts::genresFor)
            if (resolveMissingArtistFacts) {
                rankedArtists.take(ARTISTS_TO_RESOLVE)
                    .filter { it.artworkUrl == null || it.browseId == null }
                    .forEach { ArtistFacts.noticed(it.title) }
            }
            val rankedGenres = genreResult.rankedGenres
            val genreCoverage = genreResult.coverage

            val tracksCoverage = if (weekRange != null) {
                when {
                    legacyTracksWithoutDays > 0 && tracksWithDays == 0 -> DataCoverage.UNAVAILABLE
                    legacyTracksWithoutDays > 0 || tracksTruncated -> DataCoverage.PARTIAL
                    else -> DataCoverage.COMPLETE
                }
            } else {
                if (tracksTruncated) DataCoverage.PARTIAL else DataCoverage.COMPLETE
            }
            val artistsCoverage = if (weekRange != null) {
                when {
                    legacyArtistsWithoutDays > 0 && artistsWithDays == 0 -> DataCoverage.UNAVAILABLE
                    legacyArtistsWithoutDays > 0 || artistsTruncated -> DataCoverage.PARTIAL
                    else -> DataCoverage.COMPLETE
                }
            } else {
                if (artistsTruncated) DataCoverage.PARTIAL else DataCoverage.COMPLETE
            }
            val albumsCoverage = if (weekRange != null) {
                when {
                    legacyAlbumsWithoutDays > 0 && albumsWithDays == 0 -> DataCoverage.UNAVAILABLE
                    legacyAlbumsWithoutDays > 0 || albumsTruncated -> DataCoverage.PARTIAL
                    else -> DataCoverage.COMPLETE
                }
            } else {
                if (albumsTruncated) DataCoverage.PARTIAL else DataCoverage.COMPLETE
            }
            val daysCoverage = if (weekRange != null) {
                when {
                    legacyBucketsWithoutDays > 0 && bucketsWithDays == 0 && recordedDays.isEmpty() ->
                        DataCoverage.UNAVAILABLE
                    legacyBucketsWithoutDays > 0 || legacyTracksWithoutDays > 0 || tracksTruncated ->
                        DataCoverage.PARTIAL
                    else -> DataCoverage.COMPLETE
                }
            } else {
                when {
                    legacyBucketsWithoutDays > 0 && bucketsWithDays == 0 && recordedDays.isEmpty() ->
                        DataCoverage.UNAVAILABLE
                    legacyBucketsWithoutDays > 0 || tracksTruncated ->
                        DataCoverage.PARTIAL
                    else -> DataCoverage.COMPLETE
                }
            }

            // Hourly coverage: partial ranges (TODAY / THIS_WEEK) strictly read validated dayHours.
            val effectiveHours: List<Long>
            val hoursCoverage: DataCoverage
            val hasUnknownHourlyDetail: Boolean
            if (weekRange != null) {
                val rangeHours = LongArray(24)
                val activeDates = sortedSetOf<LocalDate>()
                val expectedByDate = HashMap<LocalDate, Long>()
                recordedDays.forEach { (dateStr, ms) ->
                    if (ms > 0L) {
                        val d = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return@forEach
                        if (d >= weekRange.first && d <= weekRange.second) {
                            activeDates += d
                            expectedByDate[d] = maxOf(expectedByDate[d] ?: 0L, ms)
                        }
                    }
                }
                trackDaysMsByDate.forEach { (d, ms) ->
                    if (ms > 0L) {
                        activeDates += d
                        expectedByDate[d] = maxOf(expectedByDate[d] ?: 0L, ms)
                    }
                }
                tracks.values.forEach { entry ->
                    entry.days.forEach { (dateStr, stats) ->
                        if (stats.ms > 0L) {
                            val d = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return@forEach
                            if (d >= weekRange.first && d <= weekRange.second) {
                                activeDates += d
                            }
                        }
                    }
                }
                dayHoursByDate.forEach { (d, bins) ->
                    if (d >= weekRange.first && d <= weekRange.second && (safeSumOrNull(bins.toList()) ?: 0L) > 0L) {
                        activeDates += d
                    }
                }
                var missingHourlyDays = 0
                var partialHourlyDays = 0
                var completeHourlyDays = 0
                for (d in activeDates) {
                    val expectedMs = expectedByDate[d] ?: 0L
                    val bins = dayHoursByDate[d]
                    if (bins == null) {
                        missingHourlyDays++
                        continue
                    }
                    val binSum = safeSumOrNull(bins.toList())
                    if (binSum == null) {
                        missingHourlyDays++
                        continue
                    }
                    for (h in 0 until 24) {
                        rangeHours[h] = safeAddLong(rangeHours[h], bins[h])
                    }
                    if (expectedMs > 0L && binSum != expectedMs) {
                        partialHourlyDays++
                    } else {
                        completeHourlyDays++
                    }
                }
                hoursCoverage = when {
                    activeDates.isEmpty() ->
                        if (daysCoverage == DataCoverage.COMPLETE && invalidDayHoursEntries == 0) {
                            DataCoverage.COMPLETE
                        } else {
                            DataCoverage.UNAVAILABLE
                        }
                    completeHourlyDays == 0 && partialHourlyDays == 0 -> DataCoverage.UNAVAILABLE
                    missingHourlyDays == 0 && partialHourlyDays == 0 && invalidDayHoursEntries == 0 ->
                        DataCoverage.COMPLETE
                    else -> DataCoverage.PARTIAL
                }
                hasUnknownHourlyDetail = invalidDayHoursEntries > 0 ||
                    missingHourlyDays > 0 ||
                    partialHourlyDays > 0 ||
                    hoursCoverage != DataCoverage.COMPLETE
                effectiveHours = if (hoursCoverage == DataCoverage.UNAVAILABLE) {
                    List(24) { 0L }
                } else {
                    rangeHours.toList()
                }
            } else {
                hoursCoverage = when {
                    monthlyHoursAvailableCount == 0 &&
                        monthlyHoursPartialCount == 0 &&
                        (monthlyHoursMissingOrPartialCount > 0 || monthlyHoursInvalid) -> DataCoverage.UNAVAILABLE
                    monthlyHoursMissingOrPartialCount > 0 || monthlyHoursPartialCount > 0 || monthlyHoursInvalid ->
                        DataCoverage.PARTIAL
                    else -> DataCoverage.COMPLETE
                }
                hasUnknownHourlyDetail = monthlyHoursMissingOrPartialCount > 0 ||
                    monthlyHoursPartialCount > 0 ||
                    monthlyHoursInvalid
                effectiveHours = if (hoursCoverage == DataCoverage.UNAVAILABLE) {
                    List(24) { 0L }
                } else {
                    hours.toList()
                }
            }

            // Reconcile per-day milliseconds with the qualifying tracks included in totalMs.
            val qualifyingTrackIds = rankedSongs.map { it.song.videoId }.toHashSet()
            val qualifyingTracks = tracks.values.filter { it.id in qualifyingTrackIds }
            val effectiveDailyMs: Map<String, Long> = if (
                qualifyingTracks.isNotEmpty() && qualifyingTracks.all { it.days.isNotEmpty() }
            ) {
                val perDay = sortedMapOf<String, Long>()
                qualifyingTracks.forEach { entry ->
                    entry.days.forEach { (dateStr, stats) ->
                        if (stats.ms <= 0L) return@forEach
                        if (weekRange != null) {
                            val date = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return@forEach
                            if (date < weekRange.first || date > weekRange.second) return@forEach
                        }
                        perDay[dateStr] = safeAddLong(perDay[dateStr] ?: 0L, stats.ms)
                    }
                }
                perDay
            } else {
                days.filterValues { it > 0L }.toSortedMap()
            }
            val totalMs = rankedSongs.fold(0L) { acc, item -> safeAddLong(acc, item.ms) }
            val totalPlays = rankedSongs.sumOf { it.plays }
            val tracksInRangeAllMs = if (weekRange != null) {
                tracks.values.fold(0L) { acc, entry ->
                    safeAddLong(acc, entry.weekRange(weekRange).first)
                }
            } else {
                recordedTracksMs
            }
            val recordedDailyMap = recordedDays.filterValues { it > 0L }.toSortedMap()
            val recordedMs = maxOf(
                recordedDailyMap.values.fold(0L, ::safeAddLong),
                tracksInRangeAllMs,
                totalMs,
            )

            val busiest = effectiveDailyMs.entries.maxByOrNull { it.value }
            val resolvedLabel = when (period) {
                ReplayPeriod.THIS_MONTH -> {
                    val ym = targetMonth ?: YearMonth.from(today)
                    ym.month.name.lowercase(Locale.ROOT)
                        .replaceFirstChar { it.uppercase(Locale.ROOT) } + " ${ym.year}"
                }
                ReplayPeriod.THIS_YEAR -> (targetYear ?: today.year).toString()
                ReplayPeriod.THIS_WEEK, ReplayPeriod.ALL_TIME, ReplayPeriod.TODAY -> period.label(today)
            }
            val sourceBreakdown = if (weekRange != null) {
                var localMs = 0L
                var localPlays = 0
                var localTracks = 0
                var streamingMs = 0L
                var streamingPlays = 0
                var streamingTracks = 0
                for (entry in tracks.values) {
                    val (ms, plays) = entry.weekRange(weekRange)
                    if (ms <= 0L || plays <= 0) continue
                    if (isLocalTrackEntry(entry)) {
                        localMs = safeAddLong(localMs, ms)
                        localPlays += plays
                        localTracks++
                    } else {
                        streamingMs = safeAddLong(streamingMs, ms)
                        streamingPlays += plays
                        streamingTracks++
                    }
                }
                ReplaySourceBreakdown(
                    localMs = localMs,
                    localPlays = localPlays,
                    localTracks = localTracks,
                    streamingMs = streamingMs,
                    streamingPlays = streamingPlays,
                    streamingTracks = streamingTracks,
                )
            } else {
                computeSourceBreakdown(tracks.values)
            }
            val localTrackIds = tracks.values
                .filter { entry ->
                    isLocalTrackEntry(entry) && (weekRange == null || entry.weekRange(weekRange).first > 0L)
                }
                .mapTo(LinkedHashSet()) { it.id }
            val hasHybridLocalTrack = rankedSongs.any {
                it.song.videoId in localTrackIds &&
                    !it.song.videoId.startsWith("local:") &&
                    !it.song.videoId.startsWith("content://") &&
                    !it.song.videoId.startsWith("file://")
            }
            val sourceCoverage = when {
                sourceBreakdown.totalMs == 0L && tracksCoverage != DataCoverage.COMPLETE ->
                    DataCoverage.UNAVAILABLE
                hasHybridLocalTrack || tracksCoverage == DataCoverage.PARTIAL ->
                    DataCoverage.PARTIAL
                else -> DataCoverage.COMPLETE
            }
            val hasUnknownLegacyDays = if (weekRange != null) {
                legacyBucketsWithoutDays > 0 ||
                    legacyTracksWithoutDays > 0 ||
                    legacyArtistsWithoutDays > 0 ||
                    legacyAlbumsWithoutDays > 0
            } else {
                legacyBucketsWithoutDays > 0
            }
            val coverage = ReplayCoverage(
                days = daysCoverage,
                hours = hoursCoverage,
                tracks = tracksCoverage,
                artists = artistsCoverage,
                albums = albumsCoverage,
                genres = genreCoverage.coverage,
                source = sourceCoverage,
                mayBeTruncated = tracksTruncated || artistsTruncated || albumsTruncated,
                mayHitRetentionLimit = allMonthsCount >= KEEP_MONTHS,
                hasUnknownLegacyDays = hasUnknownLegacyDays,
                hasUnknownHourlyDetail = hasUnknownHourlyDetail,
            )

            return ReplaySummary(
                period = period,
                label = resolvedLabel,
                totalMs = totalMs,
                totalPlays = totalPlays,
                songs = rankedSongs,
                artists = rankedArtists,
                albums = rankedAlbums,
                genres = rankedGenres,
                hourOfDay = effectiveHours,
                busiestDay = busiest?.key,
                busiestDayMs = busiest?.value ?: 0L,
                dailyMs = effectiveDailyMs,
                distinctSongs = rankedSongs.size,
                distinctArtists = rankedArtists.size,
                distinctAlbums = rankedAlbums.size,
                since = earliest,
                targetMonth = targetMonth,
                targetYear = targetYear,
                sourceBreakdown = sourceBreakdown,
                recordedMs = recordedMs,
                recordedDailyMs = recordedDailyMap,
                coverage = coverage,
                genreCoverage = genreCoverage,
                localTrackIds = localTrackIds,
            )
        }
    }

    /**
     * How an album is filed: uses [albumId] as the primary key when available
     * (stable across different artist-credit strings), falling back to name+artist
     * for local files that have no ID.
     *
     * Joined on a NUL rather than a space, because that is the one character
     * neither half can contain: with a space, "Greatest Hits" by "Vol 2" and
     * "Greatest Hits Vol" by "2" are the same key. Contrived, but the class of
     * bug is not, and a separator that cannot collide costs nothing.
     *
     * Concatenated rather than interpolated so the separator is visible in the
     * source — a NUL inside a template string is an invisible character in the
     * middle of a line, which is exactly how this file spent a while being
     * treated as a binary by every tool that looked at it.
     */
    private fun albumKey(name: String, artist: String): String =
        name.lowercase(Locale.ROOT) + ALBUM_KEY_SEPARATOR + artist.lowercase(Locale.ROOT)

    /** @see albumKey(albumId, name, artist) — overload for keyed lookups. */
    internal fun albumKey(albumId: String?, name: String, artist: String): String =
        albumId?.let { it } ?: albumKey(name, artist)

    /** @see albumKey */
    private val ALBUM_KEY_SEPARATOR = Char(UNIT_SEPARATOR).toString()

    /**
     * ASCII 0x1F, which exists for exactly this and cannot occur in a title.
     *
     * Built from its code point rather than written as an escape: a control
     * character spelt out in a string literal is an invisible byte in the
     * middle of a line, and this file spent a while being treated as a binary
     * by every tool that looked at it because of one.
     */
    private const val UNIT_SEPARATOR = 31

    /**
     * The people named on a track's credit.
     *
     * Split conservatively, and on punctuation rather than on words: `,`, `&`,
     * `x` and the feature markers are how every catalogue this app reads joins
     * two artists, while " and " and " with " are as often part of a band's
     * actual name — "Florence and the Machine", "Nick Cave and the Bad Seeds" —
     * so they are left alone. A name is still split wrongly now and then
     * ("Simon & Garfunkel"), which costs one duplicated chart row; not splitting
     * at all costs a row for every collaboration anyone has ever recorded.
     */
    fun primaryArtist(credit: String): String? {
        lastCredit?.let { (raw, name) -> if (raw == credit) return name }
        val name = credit.split(CREDIT_SEPARATORS)
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        // Memoised on the last credit seen, because the caller is the playback
        // sampler: it asks about the same string a dozen times a minute for as
        // long as a track is playing, and a regex split per tick is work with a
        // known answer.
        lastCredit = credit to name
        return name
    }

    @Volatile
    private var lastCredit: Pair<String, String?>? = null

    private val CREDIT_SEPARATORS = Regex(
        """\s*,\s*|\s+&\s+|\s+x\s+|\s+feat\.?\s+|\s+ft\.?\s+|\s+featuring\s+""",
        RegexOption.IGNORE_CASE,
    )

    private const val TAG = "AurelisListening"
    private const val DIRECTORY = "listening"

    /** How far down the artist chart a page opening will send lookups for. */
    private const val ARTISTS_TO_RESOLVE = 15

    /** Ten years of monthly buckets so long-term All-Time and historical replays stay intact. */
    internal const val KEEP_MONTHS = 120

    private const val MAX_CACHE_ENTRIES = 16

    /**
     * Per-month caps. Generous enough that nobody reaches them by listening,
     * tight enough that a bucket stays well under a hundred kilobytes.
     */
    internal const val MAX_TRACKS = 600
    internal const val MAX_NAMES = 400
}

/** Daily-level listening for a single track or artist. */
@Serializable
public data class DayStats(
    var ms: Long = 0L,
    var plays: Int = 0,
)

/** One track's totals inside a bucket. */
@Serializable
data class TrackEntry(
    val id: String,
    val title: String = "",
    val artist: String = "",
    var album: String? = null,
    var albumId: String? = null,
    var artistId: String? = null,
    var art: String? = null,
    var ms: Long = 0L,
    var plays: Int = 0,
    var last: Long = 0L,
    val first: Long? = null,
    /** Per-day breakdown for day-filtered queries. Key: "YYYY-MM-DD". */
    var days: MutableMap<String, DayStats> = mutableMapOf(),
    /** Whether this track was played from a local device file. */
    var local: Boolean = false,
) {
    fun deepCopy(): TrackEntry = copy(
        days = days.mapValuesTo(LinkedHashMap()) { (_, stats) -> stats.copy() },
    )

    fun absorb(other: TrackEntry) {
        ms = safeAddLong(ms, other.ms)
        if (other.local) local = true
        plays += other.plays
        last = maxOf(last, other.last)
        if (album == null) album = other.album
        if (albumId == null) albumId = other.albumId
        if (artistId == null) artistId = other.artistId
        if (art == null) art = other.art
        // Merge per-day sub-buckets.
        if (other.days.isNotEmpty()) {
            other.days.forEach { (dateKey, stats) ->
                days.computeIfAbsent(dateKey) { DayStats() }.also { existing ->
                    existing.ms = safeAddLong(existing.ms, stats.ms)
                    existing.plays += stats.plays
                }
            }
        }
    }

    /** Sum ms/plays strictly for days within [range]. Returns 0/0 when .days is absent (no legacy leak). */
    fun weekRange(range: Pair<LocalDate, LocalDate>): Pair<Long, Int> {
        if (days.isEmpty()) return 0L to 0
        var totalMs = 0L
        var totalPlays = 0
        for ((dateStr, stats) in days) {
            val date = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: continue
            if (date >= range.first && date <= range.second) {
                totalMs = safeAddLong(totalMs, stats.ms)
                totalPlays += stats.plays
            }
        }
        return totalMs to totalPlays
    }
}

/**
 * One artist's or album's totals.
 *
 * [key] is the map key it was stored under. Written for a reader's benefit and
 * for anything downstream of an export; it is deliberately *not* read back.
 *
 * Reading it was the original design, on the reasoning that a stored key cannot
 * be spelt differently by a later build. What that actually buys is the
 * opposite: an entry keyed by an older build keeps its old key forever, so the
 * same artist ends up in two rows the moment the spelling changes and there is
 * no way back. Recomputing on load means a change heals itself — see
 * [OpenBucket.of] and the merge it does on the way in.
 */
@Serializable
data class NameEntry(
    val name: String = "",
    val sub: String? = null,
    var art: String? = null,
    var id: String? = null,
    var ms: Long = 0L,
    var plays: Int = 0,
    val key: String? = null,
    /** Per-day breakdown for day-filtered queries. Key: "YYYY-MM-DD". */
    var days: MutableMap<String, DayStats> = mutableMapOf(),
) {
    fun deepCopy(name: String = this.name, key: String? = this.key): NameEntry = copy(
        name = name,
        key = key,
        days = days.mapValuesTo(LinkedHashMap()) { (_, stats) -> stats.copy() },
    )

    fun absorb(other: NameEntry) {
        ms = safeAddLong(ms, other.ms)
        plays += other.plays
        if (art == null) art = other.art
        if (id == null) id = other.id
        // Merge per-day sub-buckets.
        if (other.days.isNotEmpty()) {
            other.days.forEach { (dateKey, stats) ->
                days.computeIfAbsent(dateKey) { DayStats() }.also { existing ->
                    existing.ms = safeAddLong(existing.ms, stats.ms)
                    existing.plays += stats.plays
                }
            }
        }
    }

    /** Sum ms/plays strictly for days within [range]. Returns 0/0 when .days is absent (no legacy leak). */
    fun weekRange(range: Pair<LocalDate, LocalDate>): Pair<Long, Int> {
        if (days.isEmpty()) return 0L to 0
        var totalMs = 0L
        var totalPlays = 0
        for ((dateStr, stats) in days) {
            val date = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: continue
            if (date >= range.first && date <= range.second) {
                totalMs = safeAddLong(totalMs, stats.ms)
                totalPlays += stats.plays
            }
        }
        return totalMs to totalPlays
    }
}

/** One calendar month on disk. */
@Serializable
data class StoredBucket(
    val version: Int = 1,
    val month: String,
    val tracks: List<TrackEntry> = emptyList(),
    val artists: List<NameEntry> = emptyList(),
    val albums: List<NameEntry> = emptyList(),
    /** Milliseconds played per hour of the day, 0..23. */
    val hours: List<Long> = List(24) { 0L },
    /** Milliseconds played per day of the month. */
    val days: Map<Int, Long> = emptyMap(),
    /** Per-day sub-buckets for tracks. Key: "YYYY-MM-DD". */
    val trackDays: Map<String, DayStats>? = null,
    /** Per-day sub-buckets for artists. Key: "YYYY-MM-DD". */
    val artistDays: Map<String, DayStats>? = null,
    /** Per-day sub-buckets for albums. Key: "YYYY-MM-DD". */
    val albumDays: Map<String, DayStats>? = null,
    /** Persisted genre hints from real plays & recommendations for AI and Replay. */
    val genreHints: Map<String, Int> = emptyMap(),
    /** Additive per-day 24-hour listening bins. Key: "YYYY-MM-DD", value size == 24. */
    val dayHours: Map<String, List<Long>>? = null,
)

/** A row on one of the four charts. */
data class RankedEntry(
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    val browseId: String?,
    val ms: Long,
    val plays: Int,
)

/** A song row, which keeps the whole [Song] so tapping it can play it. */
data class RankedSong(val song: Song, val ms: Long, val plays: Int)

/** How far back a Replay reaches. */
enum class ReplayPeriod(val chip: String) {
    THIS_WEEK("This week"),
    THIS_MONTH("This month"),
    THIS_YEAR("This year"),
    ALL_TIME("All time"),
    TODAY("Today"),
    ;

    /** The inclusive date range this period covers. Null for ALL_TIME. */
    fun range(today: LocalDate): Pair<LocalDate, LocalDate>? = when (this) {
        THIS_WEEK -> {
            val start = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            start to today
        }
        THIS_MONTH -> {
            val ym = YearMonth.from(today)
            ym.atDay(1) to ym.atEndOfMonth()
        }
        THIS_YEAR -> LocalDate.of(today.year, 1, 1) to LocalDate.of(today.year, 12, 31)
        ALL_TIME -> null
        TODAY -> today to today
    }

    fun covers(month: YearMonth, today: LocalDate): Boolean = when (this) {
        THIS_WEEK -> {
            val range = month.atDay(1)..month.atEndOfMonth()
            val weekStart = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            val weekEnd = today
            !(weekEnd < range.start || weekStart > range.endInclusive)
        }
        THIS_MONTH -> month == YearMonth.from(today)
        THIS_YEAR -> month.year == today.year
        ALL_TIME -> true
        TODAY -> month == YearMonth.from(today)
    }

    /** Whether this period needs day-level filtering (day or week spanning potentially multiple months). */
    fun needsDayFilter(): Boolean = this == THIS_WEEK || this == TODAY

    fun label(today: LocalDate): String = when (this) {
        THIS_WEEK -> "This week"
        THIS_MONTH -> YearMonth.from(today).month.name.lowercase(Locale.ROOT)
            .replaceFirstChar { it.uppercase(Locale.ROOT) } + " ${today.year}"
        THIS_YEAR -> today.year.toString()
        ALL_TIME -> "All time"
        TODAY -> "Today"
    }
}

/**
 * Everything the Replay page and the stories draw, worked out once.
 *
 * Deliberately a plain value with the charts already sorted: the stories flip
 * between eight views of the same numbers, and recomputing a ranking per page
 * would put a sort on the swipe.
 */
data class ReplaySummary(
    val period: ReplayPeriod,
    val label: String,
    val totalMs: Long,
    val totalPlays: Int,
    val songs: List<RankedSong>,
    val artists: List<RankedEntry>,
    val albums: List<RankedEntry>,
    val genres: List<RankedEntry>,
    val hourOfDay: List<Long>,
    /** `YYYY-MM-DD` of the day with the most listening, or null. */
    val busiestDay: String?,
    val busiestDayMs: Long,
    val distinctSongs: Int,
    /** Milliseconds listened per calendar day (`YYYY-MM-DD`) for this period. */
    val dailyMs: Map<String, Long> = emptyMap(),
    val distinctArtists: Int,
    val distinctAlbums: Int,
    /** The earliest month with anything in it, `YYYY-MM`. */
    val since: String?,
    val annual: AnnualListeningDetails? = null,
    /** Explicit calendar month when [period] is [ReplayPeriod.THIS_MONTH]. */
    val targetMonth: YearMonth? = null,
    /** Explicit calendar year when [period] is [ReplayPeriod.THIS_YEAR]. */
    val targetYear: Int? = null,
    /** Local vs. streaming breakdown for the local receipt sheet. */
    val sourceBreakdown: ReplaySourceBreakdown = ReplaySourceBreakdown(),
    /** Total listening ms recorded in ListeningStats (including non-qualified segments). */
    val recordedMs: Long = totalMs,
    /** Recorded listening ms per calendar day (including non-qualified segments). */
    val recordedDailyMs: Map<String, Long> = dailyMs,
    /** Per-dimension coverage and retention/truncation metadata. */
    val coverage: ReplayCoverage = ReplayCoverage(),
    /** Prorated genre classification coverage over qualified artists. */
    val genreCoverage: GenreCoverage = GenreCoverage(),
    /** Track IDs classified as local inside this period (never synthesized URIs). */
    val localTrackIds: Set<String> = emptySet(),
) {
    val minutes: Long get() = totalMs / 60_000
    val hours: Long get() = totalMs / 3_600_000

    /** True when any positive listening time was recorded, even without qualified plays. */
    val hasRecordedListening: Boolean get() = recordedMs > 0L || totalMs > 0L

    /**
     * Whether there is anything at all to draw.
     *
     * One track is enough. There was a minimum here — five minutes, on the
     * reasoning that a chart of two songs is not a chart — and it was wrong in
     * the only way that matters: someone who has just played a couple of songs
     * and gone looking for the page they heard about is told they have not
     * listened to anything, which is both untrue and indistinguishable from the
     * feature being broken. A small Replay is a small Replay, and it grows.
     */
    val isEmpty: Boolean get() = songs.isEmpty()

    /** The hour of the day with the most listening, or null when hourly coverage is incomplete. */
    val peakHour: Int? get() {
        if (coverage.hours != DataCoverage.COMPLETE) return null
        return hourOfDay.withIndex()
            .filter { it.value > 0 }
            .maxByOrNull { it.value }
            ?.index
    }
}
