// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback

import com.music.aurelis.data.YtMusicRepository
import com.music.aurelis.data.listentogether.ListenTogether
import com.music.aurelis.data.model.SearchFilter
import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.QueueTier
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.isLiveStream
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.playback.QueueCoordinator.asQueueEntry
import kotlinx.coroutines.CancellationException

/** Most AutoPlay-suggested tracks kept queued ahead of the current one at once. */
const val MAX_QUEUED_AUTOPLAY = 10

/**
 * Whether AutoPlay is on for the music this device is playing.
 *
 * In a party it is the party's setting and not this phone's: AutoPlay is shared
 * there, so one member's preference cannot be what decides. [localPreference] is
 * `AppSettings.autoplay` and applies everywhere else.
 *
 * Shared by the playback service and by every surface that draws the toggle,
 * because they went their own ways once and the result was a button that lied:
 * the player read the local preference while the service obeyed the party's, so
 * a listener could sit under "AutoPlay on" getting no suggestions at all, press
 * it, and watch the label stay exactly as it was.
 */
fun autoplayEnabledFor(party: ListenTogether.State, localPreference: Boolean): Boolean =
    if (party.inParty) party.playback.autoplayEnabled else localPreference

/**
 * The one device in a party that tops the queue up, or null if there is none.
 *
 * Everybody runs this over the same membership and gets the same answer, which
 * is what stops five phones appending five different sets of suggestions to one
 * queue. The host supplies while it is connected; otherwise the lowest member id
 * takes over, chosen for being stable rather than for meaning anything.
 *
 * Except in a party locked to its host, where there is no stand-in. The server
 * refuses a `queueAdd` from a listener outright — `host_only`, whatever the
 * listener believes it is doing — so electing one produced a control that was
 * always refused, an error on that listener's phone and suggestions for nobody.
 * Returning null instead lets AutoPlay wait for the host, which is what the
 * party's own policy already says should happen.
 */
fun autoplaySupplierId(party: ListenTogether.State): String? {
    if (!party.inParty) return null
    val host = party.members.firstOrNull { it.isHost && it.connected }?.memberId
    if (party.hostOnlyControl) return host
    return host ?: party.members.asSequence()
        .filter { it.connected }
        .minByOrNull { it.memberId }
        ?.memberId
}

/**
 * Whether AutoPlay should forget its last seed and try the current track again.
 *
 * A completed load normally leaves its seed behind to de-duplicate the several
 * player callbacks caused by one queue edit. If that edit leaves the current
 * track with nothing after it, however, the seed is no longer useful: keeping
 * it would make an enabled AutoPlay queue stay empty forever.
 */
fun autoplayQueueNeedsRefresh(
    enabled: Boolean,
    repeatAll: Boolean,
    currentIndex: Int,
    itemCount: Int,
    loadInProgress: Boolean,
): Boolean = enabled &&
    !repeatAll &&
    !loadInProgress &&
    currentIndex >= 0 &&
    currentIndex == itemCount - 1

/**
 * Finds the YouTube id that should seed AutoPlay for a song. Module tracks do not
 * carry YouTube ids, so they are matched on YouTube before the radio request.
 */
private val YOUTUBE_RADIO_ID = Regex("^[A-Za-z0-9_-]{11}$")

/**
 * Downloaded audio with a genuine YouTube video ID needs no search, but
 * MediaStore/local:// IDs and module keys must be matched to a YouTube song.
 */
fun radioNeedsYouTubeMatch(song: Song): Boolean =
    SourceRegistry.parseTrackKey(song.videoId) != null ||
        !YOUTUBE_RADIO_ID.matches(song.videoId)

/**
 * True only for on-device files (`content://`, `file://`, etc.). Remote cloud streams
 * store an `http(s)://` URL in [Song.localUri] and must not be routed to local MediaStore AutoPlay.
 */
fun isLocalDeviceFile(song: Song): Boolean {
    val uri = song.localUri?.trim().orEmpty()
    if (uri.isEmpty()) return false
    return !uri.startsWith("http://", ignoreCase = true) &&
        !uri.startsWith("https://", ignoreCase = true)
}

/**
 * ExoPlayer does not auto-advance out of [androidx.media3.common.Player.STATE_ENDED]
 * when new items are appended with `addMediaItems`; AutoPlay must explicitly seek and play.
 */
fun shouldResumeEndedAutoplay(
    wasEnded: Boolean,
    playWhenReady: Boolean,
    insertIndex: Int,
    newItemCount: Int,
): Boolean = wasEnded && playWhenReady && insertIndex >= 0 && insertIndex < newItemCount

suspend fun youtubeSeedFor(song: Song): String? {
    if (!radioNeedsYouTubeMatch(song)) return song.videoId
    val target = TrackMatcher.targetOf(song)
    for (query in TrackMatcher.queries(target)) {
        val candidates = YtMusicRepository.search(query, SearchFilter.SONGS)
            .getOrNull()
            ?.filterIsInstance<SearchResult.Track>()
            ?.map { it.song }
            ?: continue
        TrackMatcher.best(candidates, target)?.let { return it.videoId }
    }
    return null // No reliable match: never pass a content:// URI to YouTube Radio.
}

/**
 * Loads, de-duplicates and resolves one AutoPlay batch. The playback service is
 * the only caller for the AutoPlay toggle; the player UI's explicit radio start
 * uses this same helper for its initial station batch.
 */
suspend fun loadAutoplayTracks(
    existing: List<Song>,
    seedSong: Song,
    limit: Int = MAX_QUEUED_AUTOPLAY,
    rankCandidates: suspend (List<Song>) -> List<Song> = { it },
): Result<List<Song>> {
    if (isLiveStream(seedSong)) return Result.success(emptyList())
    val seed = youtubeSeedFor(seedSong) ?: return Result.success(emptyList())
    // A music video plays on with music videos, as YouTube Music does — unless
    // they would only be converted again, when the station's songs are the answer.
    val videos = seedSong.isVideo && seed == seedSong.videoId && !MusicOnlyPlayback.isActive()
    val related = YtMusicRepository.radio(seed, preferVideo = videos).getOrElse { return Result.failure(it) }
    val extra = QueueBuilder.extend(existing, rankCandidates(related), limit, preferVideos = videos)
    if (extra.isEmpty()) return Result.success(emptyList())

    return Result.success(extra.map {
        it.copy(
            radioName = seedSong.radioName,
            playbackSource = seedSong.playbackSource,
            playbackSourceType = seedSong.playbackSourceType,
            playbackSourceId = seedSong.playbackSourceId,
        ).asQueueEntry(QueueTier.AUTOPLAY)
    })
}
