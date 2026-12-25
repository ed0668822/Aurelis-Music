// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.stats

import com.music.aurelis.data.YtMusicRepository
import com.music.aurelis.data.presence.ListeningRankSync
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.durationMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * Turns the player's ticking into the numbers [ListeningStats] keeps.
 *
 * ## Why it samples rather than measures
 *
 * The tempting implementation reads the track's position when it ends and calls
 * that the listening. It is wrong in every direction that matters: a track
 * skipped at 0:20 reports twenty seconds it did play, a track seeked back over
 * reports less than it played, a track left paused for an hour reports the same
 * as one played through, and a track the process is killed under reports
 * nothing at all.
 *
 * So this is fed from the service's existing progress sampler, which only ticks
 * while audio is actually coming out, and each tick contributes the *wall-clock*
 * time since the last one. Seeking cannot inflate it because position is never
 * consulted. Pausing cannot inflate it because no tick happens. The gap either
 * side of a pause is capped at [MAX_STEP_MS], which is what stops an hour on the
 * lock screen from arriving as an hour of listening on the first tick after
 * resume.
 *
 * The cost is that the few seconds before the first tick of each track are not
 * counted. That is a systematic undercount of at most one sample interval per
 * track, and it is the right way to be wrong: every alternative overcounts, and
 * a Replay that flatters is worth less than one that is a little shy.
 *
 * ## Minutes and plays are different questions
 *
 * Minutes accumulate continuously. A *play* is counted once, when enough of the
 * track has gone by to call it listened to — the same half-or-four-minutes rule
 * the scrobbler uses, so the two never disagree about what a play is.
 */
object ListeningRecorder {

    private var currentId: String? = null
    private var intelligenceSong: Song? = null
    private var lastSampleAt: Long = 0L
    private var playedThisTrack: Long = 0L
    private var playCounted = false
    private var aiCounted = false
    private var aiCompleted = false
    private var aiListened = 0L
    private var aiEpoch = -1L
    private var acousticCaptured = false
    private var lastAcousticAttempt = 0L
    private var samplesSinceFlush = 0
    private var rankPendingMs = 0L
    private val pendingPrePlaySamples = mutableListOf<Pair<Long, Long>>()

    internal var elapsedClockMillis: () -> Long = { android.os.SystemClock.elapsedRealtime() }
    internal var wallClockMillis: () -> Long = { System.currentTimeMillis() }

    @Synchronized
    internal fun resetForTest() {
        currentId = null
        intelligenceSong = null
        lastSampleAt = 0L
        playedThisTrack = 0L
        playCounted = false
        aiCounted = false
        aiCompleted = false
        aiListened = 0L
        aiEpoch = -1L
        acousticCaptured = false
        lastAcousticAttempt = 0L
        samplesSinceFlush = 0
        rankPendingMs = 0L
        pendingPrePlaySamples.clear()
        elapsedClockMillis = { android.os.SystemClock.elapsedRealtime() }
        wallClockMillis = { System.currentTimeMillis() }
    }

    /**
     * One tick of the player's sampler.
     *
     * [durationMs] is the decoder's figure when it has one; the row's stated
     * runtime stands in until it does, and a track with neither simply has to
     * clear the thirty-second floor to count as a play.
     */
    @Synchronized
    internal fun onSample(
        song: Song,
        durationMs: Long,
        acousticFor: () -> com.music.aurelis.intelligence.AcousticSignature? = { null },
    ) {
        val now = elapsedClockMillis()
        if (song.videoId != currentId) {
            // A new track anchors the clock and contributes nothing yet — see
            // the class note on undercounting.
            currentId = song.videoId
            intelligenceSong = song
            lastSampleAt = now
            playedThisTrack = 0L
            playCounted = false
            pendingPrePlaySamples.clear()
            aiCounted = false
            aiCompleted = false
            aiListened = 0L
            acousticCaptured = false
            lastAcousticAttempt = 0L
            com.music.aurelis.data.innertube.PlaybackTracker.recordLocalPlay(song)
            return
        }
        if (lastSampleAt == 0L) {
            lastSampleAt = now
            return
        }
        val step = (now - lastSampleAt).coerceIn(0L, MAX_STEP_MS)
        lastSampleAt = now
        if (step <= 0L) return
        playedThisTrack += step

        val length = durationMs.takeIf { it > 0 } ?: song.durationMillis()
        val threshold = if (length > 0) {
            min((length * 3L) / 4L, PLAY_TARGET_MS).coerceAtLeast(PLAY_FLOOR_MS)
        } else {
            PLAY_TARGET_MS
        }
        val counts = !playCounted && playedThisTrack >= threshold
        if (counts) playCounted = true

        val memory = com.music.aurelis.intelligence.IntelligenceMemory
        val epoch = memory.snapshot.value.resetEpoch
        if (epoch != aiEpoch) {
            aiEpoch = epoch
            aiCounted = false
            aiCompleted = false
            aiListened = 0L
            acousticCaptured = false
            lastAcousticAttempt = 0L
        }
        if (com.music.aurelis.data.settings.AppSettings.intelligenceEnabled.value) {
            aiListened += step
            if (aiCounted && !aiCompleted && length > 0 && aiListened >= length - minOf(5_000, length / 10)) {
                memory.complete(song, expectedEpoch = aiEpoch)
                aiCompleted = true
            }
            if (!aiCounted && aiListened >= intelligenceThreshold(length)) {
                val signature = acousticFor()
                memory.play(song, signature, expectedEpoch = aiEpoch)
                aiCounted = true
                acousticCaptured = signature?.approvedVector?.isNotEmpty() == true
                lastAcousticAttempt = aiListened
            } else if (aiCounted && !acousticCaptured && aiListened - lastAcousticAttempt >= 20_000L) {
                // AutoMix may finish analysis after the listening event. Reuse
                // its cache without adding another play or launching a decode.
                lastAcousticAttempt = aiListened
                acousticFor()?.let { signature ->
                    memory.enrichAcoustic(song, signature, expectedEpoch = aiEpoch)
                    acousticCaptured = signature.approvedVector.isNotEmpty()
                }
            }
        } else {
            aiListened = 0L
        }

        val wallNow = wallClockMillis()
        val resolvedSong = enriched(song)
        if (!playCounted) {
            // Hold pre-threshold ticks in memory so short skips never inflate
            // daily/hourly buckets relative to qualified totalMs.
            pendingPrePlaySamples += step to wallNow
            return
        }
        if (counts && pendingPrePlaySamples.isNotEmpty()) {
            for ((bufferedStep, bufferedAt) in pendingPrePlaySamples) {
                ListeningStats.record(resolvedSong, bufferedStep, countsAsPlay = false, atMillis = bufferedAt)
                rankPendingMs = (rankPendingMs + bufferedStep).coerceAtMost(Long.MAX_VALUE / 2)
            }
            pendingPrePlaySamples.clear()
        }
        ListeningStats.record(resolvedSong, step, countsAsPlay = counts, atMillis = wallNow)
        rankPendingMs = (rankPendingMs + step).coerceAtMost(Long.MAX_VALUE / 2)

        // Persist immediately when a play crosses the 15-25s threshold so offline
        // listening is never lost even if the process exits right after.
        if (counts || ++samplesSinceFlush >= FLUSH_EVERY) {
            samplesSinceFlush = 0
            ListeningStats.flush()
            ListeningRankSync.recordListeningMs(rankPendingMs)
            rankPendingMs = 0L
        }
    }

    /**
     * Playback stopped, paused, or moved on.
     *
     * Forgetting the current track is what makes the *next* tick anchor rather
     * than contribute: without it, a player paused for an afternoon would hand
     * [MAX_STEP_MS] of listening to whatever was on screen when it resumed.
     */
    @Synchronized
    fun onUserTransition(nextId: String?, justMixedId: String? = null) {
        val song = intelligenceSong ?: return
        if (nextId != null && nextId != currentId && !aiCounted && aiListened in 1_000L..29_999L && aiEpoch == com.music.aurelis.intelligence.IntelligenceMemory.snapshot.value.resetEpoch) {
            com.music.aurelis.intelligence.IntelligenceMemory.skip(
                song, expectedEpoch = aiEpoch, justMixed = song.videoId == justMixedId,
            )
        }
    }

    internal fun intelligenceThreshold(duration: Long): Long =
        if (duration > 0L) (duration / 5).coerceIn(10_000L, 30_000L) else 20_000L

    @Synchronized
    fun onPaused() {
        lastSampleAt = 0L
        ListeningStats.flush()
        ListeningRankSync.recordListeningMs(rankPendingMs)
        rankPendingMs = 0L
        ListeningRankSync.flush()
    }

    @Synchronized
    fun onStopped() {
        currentId = null
        intelligenceSong = null
        playedThisTrack = 0L
        playCounted = false
        pendingPrePlaySamples.clear()
        samplesSinceFlush = 0
        ListeningRankSync.recordListeningMs(rankPendingMs)
        rankPendingMs = 0L
        ListeningRankSync.flush()
        aiCounted = false
        aiCompleted = false
        aiListened = 0L
        acousticCaptured = false
        lastAcousticAttempt = 0L
        lastSampleAt = 0L
        ListeningStats.flush()
    }

    // ── Filling in what the queue didn't carry ──────────────────────────────

    /**
     * What a lookup found out about a track, by video id.
     *
     * ## Why a lookup is needed at all
     *
     * Most tracks reach the player without an album. A row off the home feed,
     * a search hit, an AutoPlay suggestion — none of them state one, because
     * nothing on those surfaces draws one. That is invisible everywhere else in
     * the app and fatal here: an album chart counted off what the queue carries
     * is empty for almost everybody, and the artist rows have no page to open.
     *
     * The player already asks this same question, but only while its screen is
     * up (see MainActivity's `links`), so listening with the phone in a pocket —
     * which is most listening — would be exactly the listening that went
     * uncredited.
     *
     * One request per track, kept for the life of the process, and the answer is
     * cached a second time by the repository itself.
     */
    private val extras = ConcurrentHashMap<String, Song>()

    /** Ids already sent for, so a track on repeat is asked about once. */
    private val asked = ConcurrentHashMap.newKeySet<String>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * [song] with whatever the lookup has found so far.
     *
     * Returns the song unchanged while the request is in flight rather than
     * holding the sample back: a few seconds filed without an album is a few
     * seconds missing from the album chart, and blocking the sampler on a
     * network call would be a few seconds missing from everything.
     */
    private fun enriched(song: Song): Song {
        extras[song.videoId]?.let { extra ->
            return song.copy(
                artistId = song.artistId ?: extra.artistId,
                albumId = song.albumId ?: extra.albumId,
                albumName = song.albumName ?: extra.albumName,
            )
        }
        if (song.albumName != null && song.artistId != null) return song
        // Only tracks YouTube can answer for. A file on the device and a
        // source-module track both carry ids this endpoint has never heard of,
        // and asking would be a failed request per play, forever.
        if (song.localUri != null || song.videoId.length != YOUTUBE_ID_LENGTH) return song
        if (asked.add(song.videoId)) {
            scope.launch {
                YtMusicRepository.trackLinks(song.videoId).getOrNull()?.let {
                    extras[song.videoId] = it
                }
            }
        }
        return song
    }

    /**
     * The most a single tick may contribute.
     *
     * A shade over the sampler's interval, so an ordinary tick that arrived late
     * — a busy main thread, a device coming out of doze — is still counted in
     * full, while the unbounded gap across a pause is not.
     */
    private const val MAX_STEP_MS = 8_000L

    /** Minimum real listening floor for short tracks (15 seconds). */
    private const val PLAY_FLOOR_MS = 15_000L

    /** Standard real-play threshold (25 seconds, within the 15-30s Replay window). */
    private const val PLAY_TARGET_MS = 25_000L

    /** Six ticks — about half a minute of listening between disk writes. */
    private const val FLUSH_EVERY = 6

    /** What a YouTube video id looks like, and nothing else this app plays does. */
    private const val YOUTUBE_ID_LENGTH = 11
}
