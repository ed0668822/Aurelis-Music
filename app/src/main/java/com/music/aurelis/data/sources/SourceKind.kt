// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.data.sources

/**
 * The kinds of source this build knows how to talk to.
 *
 * Fixed and small on purpose. **[rank] is the order sources are tried** — see
 * `SourceRegistry.active()`, which sorts on it — while Aurelis Unified
 * Intelligence (ASI) dynamically scores and reorders enabled providers by
 * observed latency, reliability, and stream quality. Adding a source means
 * adding a [MusicSource] implementation and an entry here, which is the point —
 * every protocol the app speaks is one someone can read in this repo, and a
 * source can't teach the app a new way to behave after it ships.
 *
 * What varies per *instance* — which index, whose module — is [SourceConfig].
 */
enum class SourceKind(
    val label: String,
    val detail: String,
    /** The chips under the name on the sources screen. */
    val labels: List<String>,
    /** Whether an instance needs a URL before it can do anything — and so needs an editor. */
    val needsServer: Boolean,
    /** Whether this kind can serve bit-exact audio when asked. */
    val canServeLossless: Boolean,
    /**
     * Whether this kind answers quickly enough to be worth asking *before* a
     * track is played, so its copy can be pinned and cached ahead of time.
     *
     * Measured on this device, the gap is not close: fast catalogs like Audius
     * answer a search and hand back a stream URL in under half a second, while a
     * module index takes 7-13s to walk its backends — and read-ahead runs on
     * the track *after* the one playing, so a lookup that slow is usually still
     * going when the listener arrives.
     *
     * False for [YOUTUBE] as well, though it *is* warmed ahead of time — that
     * happens through its own read-ahead in
     * [AudioCache][com.music.aurelis.playback.AudioCache], which speaks video
     * ids directly and needs no cross-source match to find the track.
     */
    val worthPrefetching: Boolean = false,
    /**
     * Whether this kind can stand in for an on-demand track during cross-source
     * substitution, upgrade, or download matching. False for live radio
     * directories such as [RADIO_BROWSER].
     */
    val supportsTrackMatching: Boolean = true,
    /**
     * Where this kind sits in the walk, low first.
     *
     * Separate from [ordinal] because two kinds share a position: an addon and
     * a module index are both sources the user added on purpose, and which of
     * *those* is asked first is theirs to set by dragging — see
     * [SourceRegistry.reorderAddons][com.music.aurelis.data.sources.SourceRegistry.reorderAddons].
     */
    val rank: Int,
) {
    ADDON(
        label = "Addon",
        detail = "An addon server you host or were given a link to. Searched and streamed over " +
            "plain HTTP — no code is downloaded or run.",
        labels = listOf("FLAC", "Lossless", "Hi-Res"),
        needsServer = true,
        canServeLossless = true,
        rank = 0,
    ),

    CUSTOM_MODULE(
        label = "Custom module",
        detail = "Your own compatible module index. Tried before the built-in one.",
        labels = listOf("FLAC", "Lossless", "Hi-Res", "Plugins"),
        needsServer = true,
        canServeLossless = true,
        rank = 0,
    ),

    MODULE(
        label = "Module source",
        detail = "A URL to a compatible module index. Modules are JS plugins that " +
            "can search and stream from services like Tidal, Qobuz, Apple Music and more.",
        labels = listOf("FLAC", "Lossless", "Hi-Res", "Plugins"),
        needsServer = true,
        canServeLossless = true,
        rank = 1,
    ),

    JIOSAAVN(
        label = "JioSaavn",
        detail = "Optional link to the official JioSaavn catalogue; in-app access requires an authorized catalogue API.",
        labels = listOf("Catalogue only"),
        needsServer = false,
        canServeLossless = false,
        supportsTrackMatching = false,
        rank = 2,
    ),

    AUDIUS(
        label = "Audius",
        detail = "Official Open Audio Protocol catalogue at 320kbps MP3. Keyless, fast, and immune to anti-bot blocks.",
        labels = listOf("High Quality", "320kbps", "Official API"),
        needsServer = false,
        canServeLossless = false,
        worthPrefetching = true,
        rank = 2,
    ),

    SOUNDCLOUD(
        label = "SoundCloud",
        detail = "Native SoundCloud audio streams up to 256kbps AAC/Opus via bundled NewPipeExtractor.",
        labels = listOf("High Quality", "Opus/AAC", "Native"),
        needsServer = false,
        canServeLossless = false,
        worthPrefetching = false,
        rank = 2,
    ),

    BANDCAMP(
        label = "Bandcamp",
        detail = "Independent artists and full public Bandcamp tracks via bundled NewPipeExtractor.",
        labels = listOf("Indie", "Full Tracks", "Native"),
        needsServer = false,
        canServeLossless = false,
        worthPrefetching = false,
        rank = 2,
    ),

    INTERNET_ARCHIVE(
        label = "Internet Archive",
        detail = "Official archive.org music and Live Music Archive collections up to lossless 16/24-bit FLAC.",
        labels = listOf("FLAC", "Lossless", "Official API"),
        needsServer = false,
        canServeLossless = true,
        worthPrefetching = false,
        rank = 2,
    ),

    /**
     * Personal Hi-Fi music server speaking OpenSubsonic / Subsonic REST API
     * (Navidrome, Jellyfin, Gonic, Subsonic). Integrated natively and kept off
     * by default until the listener connects their own server.
     */
    OPENSUBSONIC(
        label = "OpenSubsonic",
        detail = "Connect your own Navidrome, Jellyfin, or Gonic server for raw bit-exact FLAC/WAV streaming.",
        labels = listOf("FLAC", "Hi-Res", "Self-Hosted"),
        needsServer = true,
        canServeLossless = true,
        worthPrefetching = false,
        rank = 2,
    ),

    /**
     * Personal Hi-Fi music server speaking Jellyfin's native REST API.
     * Integrated natively and kept off by default until the listener configures
     * their server credentials or API key.
     */
    JELLYFIN(
        label = "Jellyfin",
        detail = "Connect your own Jellyfin server for bit-exact FLAC/ALAC/WAV streaming and optional server lyrics.",
        labels = listOf("FLAC", "Hi-Res", "Self-Hosted"),
        needsServer = true,
        canServeLossless = true,
        worthPrefetching = false,
        supportsTrackMatching = true,
        rank = 2,
    ),

    /**
     * The source the app was built on, listed here so it always has a fixed
     * fallback place behind higher-bitrate sources. It cannot be removed — see
     * [SourceRegistry]. Nothing else in the app can supply a home feed, a
     * radio station or a related-tracks queue.
     */
    YOUTUBE(
        label = "YouTube Music",
        detail = "The full catalogue, at Opus up to about 171 kbps. Lossy — there is no " +
            "lossless rendition to ask for.",
        labels = listOf("Lossy", "Full catalogue", "Radio"),
        needsServer = false,
        canServeLossless = false,
        rank = 3,
    ),

    RADIO_BROWSER(
        label = "Radio Browser",
        detail = "Official global internet radio directory with live FLAC and high-bitrate AAC/MP3 stations.",
        labels = listOf("Live Radio", "FLAC", "Official API"),
        needsServer = false,
        canServeLossless = true,
        worthPrefetching = false,
        supportsTrackMatching = false,
        rank = 4,
    ),
    ;

    /** Discovery only, never eligible for any audio or download route. */
    val isCatalogOnly: Boolean get() = this == JIOSAAVN

    /** Whether this is a source the user configured, rather than one that ships. */
    val isUserAdded: Boolean get() = rank == USER_ADDED

    companion object {
        /**
         * The shared rank of every source the user added. Their order among
         * themselves is the stored list order, which is what a drag rewrites.
         */
        const val USER_ADDED = 0
    }
}
