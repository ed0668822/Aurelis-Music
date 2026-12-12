// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.spotify

import com.music.aurelis.data.YtMusicRepository
import com.music.aurelis.data.model.SearchFilter
import com.music.aurelis.data.model.SearchResult
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.sources.TrackMatcher
import com.music.aurelis.data.spotify.SpotifyWebClient.arr
import com.music.aurelis.data.spotify.SpotifyWebClient.bool
import com.music.aurelis.data.spotify.SpotifyWebClient.int
import com.music.aurelis.data.spotify.SpotifyWebClient.obj
import com.music.aurelis.data.spotify.SpotifyWebClient.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicInteger

enum class SpotifyEntityType(val pathSegment: String) {
    TRACK("track"),
    ALBUM("album"),
    PLAYLIST("playlist"),
}

data class SpotifyLink(
    val type: SpotifyEntityType,
    val id: String,
)

/** Single track metadata extracted from a Spotify track, album, or playlist. */
data class SpotifyImportTrack(
    val title: String,
    val artist: String,
    val id: String? = null,
    val artists: List<String> = artist.split(",").map { it.trim() }.filter { it.isNotEmpty() },
    val albumName: String? = null,
    val albumArtist: String? = null,
    val durationMs: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val totalTracks: Int? = null,
    val releaseDate: String? = null,
    val isrc: String? = null,
    val explicit: Boolean? = null,
    val imageUrl: String? = null,
    val credits: List<String> = emptyList(),
    val relatedTracks: List<SpotifyImportTrack> = emptyList(),
)

/** Resolved Spotify track, album, or playlist with enriched metadata. */
data class SpotifyResolvedEntity(
    val type: SpotifyEntityType,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val releaseDate: String? = null,
    val totalTracks: Int = 0,
    val tracks: List<SpotifyImportTrack> = emptyList(),
)

/** The result of fetching and resolving a Spotify playlist's tracks. */
data class SpotifyImportResult(
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val totalTracks: Int,
    val resolvedVideoIds: List<String>,
    val unmatchedTracks: List<SpotifyImportTrack>,
)

object SpotifyImporter {

    /**
     * App-level bridge to [com.music.aurelis.data.sources.SourceResolver] so
     * Spotify tracks resolve through the user's active audio providers under ASI
     * before falling back to YouTube Music search.
     */
    fun interface ProviderTrackResolver {
        suspend fun resolve(target: TrackMatcher.Target, language: String?): Song?
    }

    @Volatile
    var providerResolver: ProviderTrackResolver? = null

    /** A Spotify entity id is 22 base-62 characters. */
    private val ENTITY_ID = Regex("""[A-Za-z0-9]{22}""")

    private fun isSpotifyHost(host: String) =
        host == "spotify.com" || host.endsWith(".spotify.com")

    /** Parses a Spotify track, album, or playlist URL or URI into a [SpotifyLink]. */
    fun extractLink(input: String): SpotifyLink? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        for (type in SpotifyEntityType.entries) {
            val prefix = "spotify:${type.pathSegment}:"
            if (trimmed.startsWith(prefix)) {
                val id = trimmed.removePrefix(prefix).substringBefore("?").substringBefore("/")
                return id.takeIf { ENTITY_ID.matches(it) }?.let { SpotifyLink(type, it) }
            }
        }

        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        if (!isSpotifyHost(uri.host?.lowercase().orEmpty())) return null
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        for (type in SpotifyEntityType.entries) {
            val idx = segments.indexOf(type.pathSegment)
            if (idx != -1 && idx + 1 < segments.size) {
                val candidate = segments[idx + 1]
                if (ENTITY_ID.matches(candidate)) {
                    return SpotifyLink(type, candidate)
                }
            }
        }
        return null
    }

    /** Parses a raw user string or link into a Spotify playlist ID if valid. */
    fun extractPlaylistId(input: String): String? =
        extractLink(input)?.takeIf { it.type == SpotifyEntityType.PLAYLIST }?.id

    /**
     * Fetches public Spotify track, album, or playlist metadata anonymously via
     * Spotify's embed endpoint, enriching missing fields (ISRC, disc/track
     * numbers, release date) using the anonymous token or authenticated session
     * fallback when available.
     */
    suspend fun fetchEntity(link: SpotifyLink): SpotifyResolvedEntity = withContext(Dispatchers.IO) {
        val nextData = SpotifyWebClient.fetchEmbedNextData(link.type.pathSegment, link.id)
        val parsed = parseEmbedEntity(link, nextData)

        val embedToken = nextData.obj("props")
            ?.obj("pageProps")
            ?.obj("state")
            ?.obj("settings")
            ?.obj("session")
            ?.str("accessToken")
        val tokens = SpotifyWebClient.resolveTokens(preferAuthenticated = false, embedToken = embedToken)

        var tracks = parsed.tracks.toMutableList()
        if (link.type == SpotifyEntityType.PLAYLIST && tracks.size >= EMBED_TRACK_LIMIT && tokens != null) {
            runCatching { fetchRemainingTracks(link.id, tokens, tracks.size) }
                .getOrNull()
                ?.let { tracks.addAll(it) }
        }

        if (tokens != null) {
            when (link.type) {
                SpotifyEntityType.TRACK -> {
                    val apiTrack = SpotifyWebClient.getWebApi("tracks/${link.id}", tokens)
                    if (apiTrack != null) {
                        val base = tracks.firstOrNull()
                        val enriched = mergeTrackWithWebApi(base, apiTrack)
                        if (enriched != null) {
                            tracks = mutableListOf(enriched)
                        }
                    }
                }
                SpotifyEntityType.ALBUM -> {
                    val apiAlbum = SpotifyWebClient.getWebApi("albums/${link.id}", tokens)
                    if (apiAlbum != null) {
                        tracks = mergeAlbumWithWebApi(tracks, apiAlbum).toMutableList()
                    }
                }
                SpotifyEntityType.PLAYLIST -> Unit
            }
        }

        if (tracks.isEmpty()) {
            error("No tracks found in public Spotify ${link.type.pathSegment}.")
        }

        val first = tracks.firstOrNull()
        parsed.copy(
            imageUrl = parsed.imageUrl ?: first?.imageUrl,
            releaseDate = parsed.releaseDate ?: first?.releaseDate,
            totalTracks = maxOf(parsed.totalTracks, tracks.size),
            tracks = tracks,
        )
    }

    /** Convenience helper to resolve any public Spotify track, album, or playlist URL/URI. */
    suspend fun fetchUrl(input: String): SpotifyResolvedEntity {
        val link = extractLink(input)
            ?: throw IllegalArgumentException("Invalid Spotify link (track, album, or playlist expected)")
        return fetchEntity(link)
    }

    /**
     * Fetches public Spotify playlist details from Spotify's embed endpoint.
     */
    suspend fun fetchPlaylistTracks(playlistId: String): Pair<String, List<SpotifyImportTrack>> {
        val entity = fetchEntity(SpotifyLink(SpotifyEntityType.PLAYLIST, playlistId))
        return Pair(entity.title, entity.tracks)
    }

    /** Pure parser for Spotify embed `__NEXT_DATA__` supporting track, album, and playlist payloads. */
    fun parseEmbedEntity(link: SpotifyLink, root: JsonObject): SpotifyResolvedEntity {
        val props = root.obj("props")?.obj("pageProps")
        val entity = props?.obj("state")?.obj("data")?.obj("entity")
            ?: props?.obj("entity")
            ?: error("Spotify ${link.type.pathSegment} entity missing or private")

        val title = entity.str("name")
            ?: entity.str("title")
            ?: when (link.type) {
                SpotifyEntityType.TRACK -> "Imported Spotify Track"
                SpotifyEntityType.ALBUM -> "Imported Spotify Album"
                SpotifyEntityType.PLAYLIST -> "Imported Spotify Playlist"
            }
        val subtitle = entity.str("subtitle")
            ?: entity.str("description")?.takeIf { it.isNotBlank() }
        val albumCoverSources = entity.obj("coverArt")?.arr("sources")
            ?: entity.obj("visualIdentity")?.arr("image")
            ?: entity.obj("albumOfTrack")?.obj("coverArt")?.arr("sources")
            ?: entity.arr("images")
        val entityImage = SpotifyWebClient.largestImageUrl(albumCoverSources)
        val entityReleaseDate = extractReleaseDate(entity)
            ?: extractReleaseDate(entity.obj("albumOfTrack"))
        val entityAlbumArtists = extractArtistNames(entity.arr("artists") ?: entity.obj("artists")?.arr("items"))
        val entityAlbumArtist = entityAlbumArtists.joinToString(", ").takeIf { it.isNotBlank() }

        if (link.type == SpotifyEntityType.TRACK) {
            val track = parseEmbedTrackObject(
                obj = entity,
                defaultAlbumName = entity.obj("albumOfTrack")?.str("name") ?: entity.obj("album")?.str("name"),
                defaultAlbumArtist = extractArtistNames(
                    entity.obj("albumOfTrack")?.arr("artists")
                        ?: entity.obj("albumOfTrack")?.obj("artists")?.arr("items"),
                ).joinToString(", ").ifBlank { entityAlbumArtist },
                defaultImageUrl = entityImage,
                defaultReleaseDate = entityReleaseDate,
                defaultTotalTracks = entity.obj("albumOfTrack")?.int("totalTracks")
                    ?: entity.obj("album")?.int("total_tracks"),
                fallbackTrackNumber = entity.int("trackNumber") ?: 1,
            )
            return SpotifyResolvedEntity(
                type = SpotifyEntityType.TRACK,
                id = link.id,
                title = track?.title ?: title,
                subtitle = track?.artist ?: subtitle,
                imageUrl = track?.imageUrl ?: entityImage,
                releaseDate = track?.releaseDate ?: entityReleaseDate,
                totalTracks = if (track != null) 1 else 0,
                tracks = listOfNotNull(track),
            )
        }

        val trackListJson = entity.arr("trackList")
            ?: entity.arr("tracks")
            ?: entity.obj("tracks")?.arr("items")
            ?: JsonArray(emptyList())
        val totalTracks = entity.int("totalTracks")
            ?: entity.int("total_tracks")
            ?: trackListJson.size

        val tracks = mutableListOf<SpotifyImportTrack>()
        trackListJson.forEachIndexed { index, element ->
            val rawObj = runCatching { element.jsonObject }.getOrNull() ?: return@forEachIndexed
            val trackObj = rawObj.obj("track") ?: rawObj
            val parsedTrack = parseEmbedTrackObject(
                obj = trackObj,
                defaultAlbumName = if (link.type == SpotifyEntityType.ALBUM) title else null,
                defaultAlbumArtist = if (link.type == SpotifyEntityType.ALBUM) entityAlbumArtist else null,
                defaultImageUrl = entityImage,
                defaultReleaseDate = entityReleaseDate,
                defaultTotalTracks = totalTracks.takeIf { it > 0 },
                fallbackTrackNumber = if (link.type == SpotifyEntityType.ALBUM) index + 1 else null,
            )
            if (parsedTrack != null) {
                tracks.add(parsedTrack)
            }
        }

        return SpotifyResolvedEntity(
            type = link.type,
            id = link.id,
            title = title,
            subtitle = subtitle ?: entityAlbumArtist,
            imageUrl = entityImage,
            releaseDate = entityReleaseDate,
            totalTracks = totalTracks,
            tracks = tracks,
        )
    }

    private fun parseEmbedTrackObject(
        obj: JsonObject,
        defaultAlbumName: String?,
        defaultAlbumArtist: String?,
        defaultImageUrl: String?,
        defaultReleaseDate: String?,
        defaultTotalTracks: Int?,
        fallbackTrackNumber: Int?,
    ): SpotifyImportTrack? {
        val title = (obj.str("title") ?: obj.str("name"))?.trim().orEmpty()
        if (title.isBlank()) return null

        val artistList = extractArtistNames(obj.arr("artists") ?: obj.obj("artists")?.arr("items"))
            .ifEmpty {
                obj.str("subtitle")
                    ?.split(",", "•")
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
            }
        val artist = artistList.joinToString(", ")

        val albumObj = obj.obj("albumOfTrack") ?: obj.obj("album")
        val albumName = albumObj?.str("name") ?: obj.str("albumName") ?: defaultAlbumName
        val albumArtist = extractArtistNames(
            albumObj?.arr("artists") ?: albumObj?.obj("artists")?.arr("items"),
        ).joinToString(", ").ifBlank { defaultAlbumArtist.orEmpty() }.takeIf { it.isNotBlank() }

        val durationMs = obj.int("duration")
            ?: obj.int("duration_ms")
            ?: obj.obj("duration")?.int("totalMilliseconds")
            ?: obj.obj("trackDuration")?.int("totalMilliseconds")
        val trackNumber = obj.int("trackNumber") ?: obj.int("track_number") ?: fallbackTrackNumber
        val discNumber = obj.int("discNumber") ?: obj.int("disc_number")
        val totalTracks = albumObj?.int("totalTracks") ?: albumObj?.int("total_tracks") ?: defaultTotalTracks
        val releaseDate = extractReleaseDate(obj) ?: extractReleaseDate(albumObj) ?: defaultReleaseDate
        val isrc = obj.obj("externalIds")?.str("isrc")
            ?: obj.obj("external_ids")?.str("isrc")
            ?: obj.str("isrc")
        val explicit = obj.bool("isExplicit")
            ?: obj.bool("explicit")
            ?: obj.obj("contentRating")?.str("label")?.equals("EXPLICIT", ignoreCase = true)

        val imageUrl = SpotifyWebClient.largestImageUrl(
            albumObj?.obj("coverArt")?.arr("sources")
                ?: albumObj?.arr("images")
                ?: obj.obj("coverArt")?.arr("sources")
                ?: obj.arr("images"),
        ) ?: defaultImageUrl

        val credits = extractCredits(obj)
        val relatedTracks = obj.arr("relatedTracks").orEmpty().mapNotNull { relEl ->
            val relObj = runCatching { relEl.jsonObject }.getOrNull() ?: return@mapNotNull null
            parseEmbedTrackObject(
                obj = relObj,
                defaultAlbumName = null,
                defaultAlbumArtist = null,
                defaultImageUrl = null,
                defaultReleaseDate = null,
                defaultTotalTracks = null,
                fallbackTrackNumber = null,
            )
        }

        val id = obj.str("id")
            ?: obj.str("uri")?.substringAfterLast(":")
            ?: obj.str("uid")

        return SpotifyImportTrack(
            title = title,
            artist = artist,
            id = id,
            artists = artistList,
            albumName = albumName,
            albumArtist = albumArtist,
            durationMs = durationMs?.takeIf { it > 0 },
            trackNumber = trackNumber,
            discNumber = discNumber,
            totalTracks = totalTracks,
            releaseDate = releaseDate,
            isrc = isrc,
            explicit = explicit,
            imageUrl = imageUrl,
            credits = credits,
            relatedTracks = relatedTracks,
        )
    }

    private fun extractArtistNames(array: JsonArray?): List<String> =
        array.orEmpty().mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            obj.str("name")?.takeIf { it.isNotBlank() }
                ?: obj.obj("profile")?.str("name")?.takeIf { it.isNotBlank() }
        }

    private fun extractReleaseDate(obj: JsonObject?): String? {
        if (obj == null) return null
        val direct = obj.str("release_date") ?: obj.str("releaseDate")
        if (!direct.isNullOrBlank()) return direct.substringBefore("T")
        val nested = obj.obj("releaseDate") ?: obj.obj("date")
        return nested?.str("isoString")?.substringBefore("T")
            ?: nested?.int("year")?.toString()
    }

    private fun extractCredits(obj: JsonObject): List<String> {
        val arr = obj.arr("credits") ?: return emptyList()
        return arr.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.content.takeIf { it.isNotBlank() }
                is JsonObject -> el.str("name")?.takeIf { it.isNotBlank() }
                else -> null
            }
        }
    }

    private fun mergeTrackWithWebApi(base: SpotifyImportTrack?, apiTrack: JsonObject): SpotifyImportTrack? {
        val parsedApi = parseEmbedTrackObject(
            obj = apiTrack,
            defaultAlbumName = base?.albumName,
            defaultAlbumArtist = base?.albumArtist,
            defaultImageUrl = base?.imageUrl,
            defaultReleaseDate = base?.releaseDate,
            defaultTotalTracks = base?.totalTracks,
            fallbackTrackNumber = base?.trackNumber,
        ) ?: return base
        if (base == null) return parsedApi
        return base.copy(
            id = base.id ?: parsedApi.id,
            artists = base.artists.ifEmpty { parsedApi.artists },
            albumName = base.albumName ?: parsedApi.albumName,
            albumArtist = base.albumArtist ?: parsedApi.albumArtist,
            durationMs = base.durationMs ?: parsedApi.durationMs,
            trackNumber = base.trackNumber ?: parsedApi.trackNumber,
            discNumber = base.discNumber ?: parsedApi.discNumber,
            totalTracks = base.totalTracks ?: parsedApi.totalTracks,
            releaseDate = base.releaseDate ?: parsedApi.releaseDate,
            isrc = base.isrc ?: parsedApi.isrc,
            explicit = base.explicit ?: parsedApi.explicit,
            imageUrl = parsedApi.imageUrl ?: base.imageUrl,
            credits = base.credits.ifEmpty { parsedApi.credits },
            relatedTracks = base.relatedTracks.ifEmpty { parsedApi.relatedTracks },
        )
    }

    private fun mergeAlbumWithWebApi(
        baseTracks: List<SpotifyImportTrack>,
        apiAlbum: JsonObject,
    ): List<SpotifyImportTrack> {
        val albumName = apiAlbum.str("name")
        val albumArtist = extractArtistNames(apiAlbum.arr("artists")).joinToString(", ").takeIf { it.isNotBlank() }
        val totalTracks = apiAlbum.int("total_tracks")
        val releaseDate = extractReleaseDate(apiAlbum)
        val imageUrl = SpotifyWebClient.largestImageUrl(apiAlbum.arr("images"))
        val apiItems = apiAlbum.obj("tracks")?.arr("items").orEmpty()
        if (apiItems.isEmpty()) return baseTracks

        val byId = baseTracks.mapNotNull { t -> t.id?.let { it to t } }.toMap()
        return apiItems.mapIndexedNotNull { idx, el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapIndexedNotNull null
            val existing = obj.str("id")?.let(byId::get) ?: baseTracks.getOrNull(idx)
            val parsed = parseEmbedTrackObject(
                obj = obj,
                defaultAlbumName = albumName ?: existing?.albumName,
                defaultAlbumArtist = albumArtist ?: existing?.albumArtist,
                defaultImageUrl = imageUrl ?: existing?.imageUrl,
                defaultReleaseDate = releaseDate ?: existing?.releaseDate,
                defaultTotalTracks = totalTracks ?: existing?.totalTracks,
                fallbackTrackNumber = idx + 1,
            ) ?: return@mapIndexedNotNull existing
            if (existing == null) {
                parsed
            } else {
                existing.copy(
                    id = existing.id ?: parsed.id,
                    artists = existing.artists.ifEmpty { parsed.artists },
                    albumName = existing.albumName ?: parsed.albumName,
                    albumArtist = existing.albumArtist ?: parsed.albumArtist,
                    durationMs = existing.durationMs ?: parsed.durationMs,
                    trackNumber = parsed.trackNumber ?: existing.trackNumber,
                    discNumber = parsed.discNumber ?: existing.discNumber,
                    totalTracks = parsed.totalTracks ?: existing.totalTracks,
                    releaseDate = parsed.releaseDate ?: existing.releaseDate,
                    isrc = existing.isrc ?: parsed.isrc,
                    explicit = parsed.explicit ?: existing.explicit,
                    imageUrl = parsed.imageUrl ?: existing.imageUrl,
                )
            }
        }
    }

    /**
     * Resolves [track] to a playable [Song] through the user's active audio
     * providers ([providerResolver] -> SourceResolver + ASI) first, falling
     * back to YouTube Music search if no active provider matched.
     */
    suspend fun matchTrack(track: SpotifyTrack): Song? {
        val target = TrackMatcher.Target(
            title = track.title,
            artist = track.artist,
            durationSec = track.durationMs.takeIf { it > 0 }?.div(1000),
            album = track.album,
            isExplicit = track.explicit,
            isrc = track.isrc,
        )
        providerResolver?.resolve(target, null)?.let { resolved ->
            return resolved.copy(
                thumbnailUrl = resolved.thumbnailUrl ?: track.imageUrl,
                albumName = resolved.albumName ?: track.album,
            )
        }

        val query = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
        val candidates = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull()
            ?.filterIsInstance<SearchResult.Track>()
            ?.map { it.song }
            .orEmpty()
        return TrackMatcher.best(candidates, target) ?: candidates.firstOrNull()
    }

    /** Tracks the embed page lists before it cuts off. */
    private const val EMBED_TRACK_LIMIT = 100
    private const val PAGE_SIZE = 100
    private const val FETCH_PLAYLIST_HASH = "19ff1327c29e99c208c86d7a9d8f1929cfdf3d3202a0ff4253c821f1901aa94d"

    /** Tracks from [start] to the end of the playlist, a page at a time. */
    private fun fetchRemainingTracks(
        playlistId: String,
        tokens: SpotifyLibrary.Tokens,
        start: Int,
    ): List<SpotifyImportTrack> {
        val out = mutableListOf<SpotifyImportTrack>()
        var offset = start
        while (true) {
            val variables =
                """{"uri":"spotify:playlist:$playlistId","offset":$offset,"limit":$PAGE_SIZE,"enableWatchFeedEntrypoint":false}"""
            val root = SpotifyWebClient.getPathfinderV1("fetchPlaylist", FETCH_PLAYLIST_HASH, variables, tokens)
            val content = root.obj("data")?.obj("playlistV2")?.obj("content") ?: break
            val items = content.arr("items") ?: break
            for (item in items) {
                val data = item.jsonObject.obj("itemV2")?.obj("data") ?: continue
                val parsed = parseEmbedTrackObject(
                    obj = data,
                    defaultAlbumName = null,
                    defaultAlbumArtist = null,
                    defaultImageUrl = null,
                    defaultReleaseDate = null,
                    defaultTotalTracks = null,
                    fallbackTrackNumber = null,
                ) ?: continue
                out.add(parsed)
            }
            val total = content.int("totalCount") ?: break
            offset += items.size
            if (items.isEmpty() || offset >= total) break
        }
        return out
    }

    /**
     * Resolves a list of Spotify tracks to full [Song] objects using the user's
     * active providers ([providerResolver] / SourceResolver + ASI) with YouTube
     * Music fallback, preserving clean Spotify metadata.
     */
    suspend fun resolveToSongs(
        tracks: List<SpotifyImportTrack>,
        language: String? = null,
        onProgress: (completed: Int, total: Int) -> Unit,
    ): Pair<List<Song>, List<SpotifyImportTrack>> = coroutineScope {
        val total = tracks.size
        val completedCount = AtomicInteger(0)
        val semaphore = Semaphore(4) // Bounded concurrency for search queries

        val cleanLang = language?.trim()?.takeIf {
            !it.equals("No Preference", ignoreCase = true) &&
                !it.equals("Multilingual", ignoreCase = true) &&
                it.isNotBlank()
        }

        val knownLanguages = listOf(
            "Tamil", "Telugu", "Kannada", "Malayalam", "Hindi",
            "English", "Punjabi", "Marathi", "Bengali", "Bhojpuri", "Gujarati",
        )

        val deferredResults = tracks.map { track ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val target = TrackMatcher.Target(
                        title = track.title,
                        artist = track.artist,
                        durationSec = track.durationMs?.takeIf { it > 0 }?.div(1000),
                        album = track.albumName,
                        isExplicit = track.explicit,
                        isrc = track.isrc,
                    )

                    val providerMatch = runCatching { providerResolver?.resolve(target, cleanLang) }.getOrNull()
                    val matchedSong = if (providerMatch != null) {
                        providerMatch.copy(
                            thumbnailUrl = providerMatch.thumbnailUrl ?: track.imageUrl,
                            albumName = providerMatch.albumName ?: track.albumName,
                        )
                    } else {
                        val query = if (cleanLang != null) {
                            "${track.title} ${track.artist} $cleanLang".trim()
                        } else {
                            "${track.title} ${track.artist}".trim()
                        }

                        val searchResult = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull()
                        val candidates = searchResult?.filterIsInstance<SearchResult.Track>()?.map { it.song }.orEmpty()
                        val bestMatch = TrackMatcher.best(candidates, target) ?: candidates.firstOrNull()

                        val resolved = if (cleanLang != null && candidates.isNotEmpty()) {
                            val conflictingLangs = knownLanguages.filter { !it.equals(cleanLang, ignoreCase = true) }
                            val nonConflictingCandidates = candidates.filter { candidate ->
                                val meta = "${candidate.title} ${candidate.artist} ${candidate.albumName.orEmpty()}".lowercase()
                                !conflictingLangs.any {
                                    meta.contains("(${it.lowercase()})") ||
                                        meta.contains("${it.lowercase()} version") ||
                                        meta.contains("${it.lowercase()} song")
                                }
                            }
                            TrackMatcher.best(nonConflictingCandidates, target)
                                ?: nonConflictingCandidates.firstOrNull()
                                ?: bestMatch
                        } else {
                            bestMatch
                        }
                        resolved?.copy(
                            thumbnailUrl = resolved.thumbnailUrl ?: track.imageUrl,
                            albumName = resolved.albumName ?: track.albumName,
                        )
                    }

                    val done = completedCount.incrementAndGet()
                    onProgress(done, total)

                    if (matchedSong != null) {
                        Pair(matchedSong, null)
                    } else {
                        Pair(null, track)
                    }
                }
            }
        }

        val results = deferredResults.awaitAll()
        val songs = results.mapNotNull { it.first }
        val unmatched = results.mapNotNull { it.second }

        Pair(songs, unmatched)
    }
}
