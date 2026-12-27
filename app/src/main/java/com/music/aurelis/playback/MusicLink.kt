// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.playback

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What an intent from outside the app turned out to be asking for. */
sealed interface LinkRequest {
    /** A song, by video id — `watch?v=`, a `youtu.be` short link, a Short. */
    data class Track(val videoId: String) : LinkRequest

    /** An album or playlist shared as a collection to play in its own order. */
    data class Playlist(val browseId: String) : LinkRequest

    /** An album or artist page, by browse id. */
    data class Page(val browseId: String) : LinkRequest

    /**
     * Words rather than an id: "play Blinding Lights", or a shared search URL.
     *
     * [play] separates the two. A spoken request is an instruction — it should
     * start the best match, not leave a list on screen for someone whose phone
     * is in their pocket — while a search *link* is a page somebody meant to
     * show you.
     */
    data class Search(val query: String, val play: Boolean) : LinkRequest

    /** "Play music", with nothing said about what. */
    data object Resume : LinkRequest

    /**
     * An audio file another app asked to have played — "Open with" from a file
     * manager, a tapped attachment — by the `content://` or `file://` uri it
     * handed over. See [com.music.aurelis.data.LocalMediaRepository.songFromUri].
     */
    data class LocalFile(val uri: Uri) : LinkRequest
}

/**
 * Links and voice requests handed to Aurelis from elsewhere on the device.
 *
 * The same relay [PlayerDeepLink] is, and for the same reason: what has to
 * happen — start a queue, push a page, run a search — is all inside
 * `AurelisApp`'s composition, which [MainActivity][com.music.aurelis.MainActivity]
 * has no handle on. The activity reads the intent, this holds the answer, and
 * the composition serves it once its controller and view model exist.
 *
 * Kept apart from [PlayerDeepLink] rather than folded into it because the two
 * are answered by different things at different times: opening the player is a
 * boolean the sheet reads, while this is a request that may take a network
 * round trip before anything happens on screen.
 */
object MusicLink {

    /**
     * Marks an intent as already read.
     *
     * MainActivity is `singleTask` and declares no `configChanges`, so a theme
     * or font-size change destroys and recreates it — with `getIntent()` still
     * returning the link that launched it. Without this, rotating the phone an
     * hour later would replay the shared song over whatever is playing.
     */
    private const val EXTRA_CONSUMED = "aurelis.linkConsumed"

    private val _pending = MutableStateFlow<LinkRequest?>(null)

    // These hosts match the explicit web filters in AndroidManifest.xml.
    private val webHosts = setOf(
        "music.youtube.com", "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be",
    )
    private var lastRoutingDiagnostic: String? = null

    /**
     * Read only our own package's system link association on foreground entry.
     * No settings are changed and no URL, account, or track ID is logged.
     * Users grant or revoke these associations in Android's Open by default settings.
     */
    fun reportDomainRouting(context: Context) {
        val diagnostic = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            "Legacy Android link chooser/default settings"
        } else {
            val state = runCatching {
                context.getSystemService(DomainVerificationManager::class.java)
                    ?.getDomainVerificationUserState(context.packageName)
            }.getOrNull()
            if (state == null) {
                "Domain association unavailable"
            } else {
                val hosts = webHosts.joinToString { host ->
                    val status = when (state.hostToStateMap[host]) {
                        DomainVerificationUserState.DOMAIN_STATE_SELECTED -> "selected"
                        DomainVerificationUserState.DOMAIN_STATE_VERIFIED -> "verified"
                        DomainVerificationUserState.DOMAIN_STATE_NONE -> "not selected"
                        else -> "unavailable"
                    }
                    "$host=$status"
                }
                "Open supported links allowed=${state.isLinkHandlingAllowed}; $hosts"
            }
        }
        if (diagnostic != lastRoutingDiagnostic) {
            lastRoutingDiagnostic = diagnostic
            Log.i("AurelisMusicLink", diagnostic)
        }
    }

    /** The outstanding request, or null. Cleared by [handled]. */
    val pending: StateFlow<LinkRequest?> = _pending.asStateFlow()

    /**
     * Keep normal YouTube Music URLs so share targets can still show the
     * original title/artwork or open YouTube when Aurelis is not selected.
     * The source marker is informational: Android, not this query parameter,
     * decides which app handles the URL. Existing parse() ignores extra queries.
     */
    fun sharedTrackUrl(videoId: String): String = sharedUrl("watch", videoId, "v")

    fun sharedPlaylistUrl(browseId: String): String =
        sharedUrl("playlist", browseId.removePrefix("VL"), "list")

    fun sharedAlbumUrl(browseId: String): String = sharedUrl("browse", browseId)

    fun sharedArtistUrl(browseId: String): String = sharedUrl("channel", browseId)

    private fun sharedUrl(path: String, id: String, queryParameter: String? = null): String =
        Uri.Builder()
            .scheme("https")
            .authority("music.youtube.com")
            .appendPath(path)
            .apply {
                if (queryParameter == null) appendPath(id)
                else appendQueryParameter(queryParameter, id)
            }
            .appendQueryParameter("source", "aurelis")
            .build()
            .toString()

    /** Reads an incoming intent, and reports whether it carried a request. */
    fun consume(intent: Intent?): Boolean {
        if (intent == null || intent.getBooleanExtra(EXTRA_CONSUMED, false)) return false
        val request = when (intent.action) {
            // Only the audio filter in the manifest takes these two schemes, so
            // either one is a file to play rather than a link to look up.
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                if (uri.scheme == "content" || uri.scheme == "file") LinkRequest.LocalFile(uri) else parse(uri)
            }
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                ?.toString()
                ?.let(::parseSharedText)
            // The assistant's "play <something>". An empty query is the whole
            // point of the Resume case: "play music" names nothing, and the
            // useful answer is to carry on with what was already on.
            MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                val query = intent.getStringExtra(SearchManager.QUERY).orEmpty().trim()
                if (query.isEmpty()) LinkRequest.Resume else LinkRequest.Search(query, play = true)
            }
            else -> null
        } ?: return false
        intent.putExtra(EXTRA_CONSUMED, true)
        _pending.value = request
        return true
    }

    /**
     * Called once the request has actually been acted on.
     *
     * By whoever acted, not by whoever set it — this object outlives the
     * composition, and a request left standing would be served again by the
     * next one, which is the shared song starting over on the first
     * configuration change.
     */
    fun handled() {
        _pending.value = null
    }

    /**
     * What a YouTube or YouTube Music URL points at, or null for one this app
     * has nothing to show for.
     *
     * Deliberately forgiving about the host: `music.youtube.com`,
     * `www.youtube.com`, `m.youtube.com` and `youtu.be` all address the same
     * catalogue with the same ids, and a link is just as likely to arrive
     * through a share sheet — where the manifest's host list never applies —
     * as through the browser.
     */
    fun parse(uri: Uri): LinkRequest? {
        val scheme = uri.scheme?.lowercase()
        if (!uri.isHierarchical || (scheme != "https" && scheme != "http")) return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in webHosts || uri.userInfo != null) return null
        val defaultPort = if (scheme == "https") 443 else 80
        if (uri.port != -1 && uri.port != defaultPort) return null
        val segments = uri.pathSegments.orEmpty()
        if (host == "youtu.be") {
            return segments.singleOrNull()?.let(::track)
        }
        val list = uri.getQueryParameter("list")?.trim().orEmpty()
        return when (segments.firstOrNull()) {
            // A watch link often carries the playlist it was opened from as
            // well. The video is what was tapped, so it wins; the list only
            // stands in when the link names no video at all, which is how YT
            // Music writes "play this album" links.
            "watch" -> uri.getQueryParameter("v")?.let(::track) ?: playlist(list)
            "playlist" -> playlist(list)
            // A Short and an embed are both a bare id in the path.
            "shorts", "embed", "v", "live" -> segments.getOrNull(1)?.let(::track)
            // `channel/UC…` is an artist; `browse/MPREb…` is a release. Both
            // are browse ids already, so neither needs rewriting.
            "channel" -> segments.getOrNull(1)?.takeIf(::isCatalogueId)
                ?.let(LinkRequest::Page)
            "browse" -> segments.getOrNull(1)?.takeIf(::isCatalogueId)?.let { browseId ->
                // YouTube Music shares album browse ids directly (MPREb…),
                // while playlist browse ids use VL…. Both represent a
                // collection with a playable running order.
                if (browseId.startsWith("MPREb") || browseId.startsWith("VL")) {
                    LinkRequest.Playlist(browseId)
                } else {
                    LinkRequest.Page(browseId)
                }
            }
            "search", "results" -> uri.getQueryParameter(
                if (segments.firstOrNull() == "results") "search_query" else "q",
            )?.trim()?.takeIf { it.isNotEmpty() }?.let { LinkRequest.Search(it, play = false) }
            else -> null
        }
    }

    private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
    private val catalogueIdPattern = Regex("[A-Za-z0-9_-]{1,256}")

    private fun isCatalogueId(id: String): Boolean = catalogueIdPattern.matches(id)

    private fun track(videoId: String): LinkRequest.Track? =
        videoId.trim().takeIf(videoIdPattern::matches)?.let(LinkRequest::Track)

    /**
     * The player's shared-source action stays in the existing local link relay;
     * do not hand this app's own action back to Android's external resolver.
     */
    fun reopenSharedSource(sourceId: String) {
        val uri = Uri.parse(sourceId)
        val request = when {
            uri.scheme == "content" || uri.scheme == "file" -> LinkRequest.LocalFile(uri)
            videoIdPattern.matches(sourceId) -> track(sourceId)
            sourceId.startsWith("MPREb") && isCatalogueId(sourceId) -> LinkRequest.Playlist(sourceId)
            sourceId.startsWith("VL") -> playlist(sourceId)
            else -> null
        } ?: return
        _pending.value = request
    }

    /**
     * A playlist id as the browse id its page is fetched under.
     *
     * `VL` is the prefix every playlist browse carries — an album's
     * `OLAK5uy_…` share id included, which is the shape a "share this album"
     * link out of YT Music actually has.
     */
    private fun playlist(listId: String): LinkRequest.Playlist? {
        val unprefixed = listId.removePrefix("VL")
        if (!isCatalogueId(unprefixed)) return null
        return LinkRequest.Playlist("VL$unprefixed")
    }

    /**
     * The first supported link in shared text, not an unrelated URL preceding it.
     * The sender may wrap a URL in prose, Markdown, or angle brackets.
     */
    private fun parseSharedText(text: String): LinkRequest? =
        URL_IN_TEXT.findAll(text)
            .mapNotNull { match ->
                parse(Uri.parse(match.value.trimEnd('.', ',', ';', ':', ')', ']', '}', '!', '?')))
            }
            .firstOrNull()

    private val URL_IN_TEXT = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
}
