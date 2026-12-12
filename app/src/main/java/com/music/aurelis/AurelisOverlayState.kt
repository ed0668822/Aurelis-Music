// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import com.music.aurelis.auth.WebSessionMode
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.BitPerfectMode
import com.music.aurelis.data.sources.SourceConfig
import com.music.aurelis.data.sources.SourceRegistry
import com.music.aurelis.ui.components.BrowseTarget
import com.music.aurelis.ui.components.HeldItem

/**
 * Snapshot state owned by the track context menu surfaces.
 *
 * Keeping the MutableState instances together makes their lifetime explicit
 * without changing the state read/write semantics at their call sites.
 */
@Stable
internal class TrackMenuState {
    val songActions = mutableStateOf<Song?>(null)
    val menuFromPlayer = mutableStateOf(false)
    val menuFromHistory = mutableStateOf(false)
    val songMenuOrigin = mutableStateOf<HeldItem?>(null)
    val songMenuAnchor = mutableStateOf<Rect?>(null)
}

/** Snapshot state shared by the browse/playlist context menu surfaces. */
@Stable
internal class BrowseMenuState {
    val browseActions = mutableStateOf<BrowseTarget?>(null)
    val browseMenuOrigin = mutableStateOf<HeldItem?>(null)
    val browseMenuAnchor = mutableStateOf<Rect?>(null)
    val browseRenameInSheet = mutableStateOf(false)
}

/** Global sheets, dialogs and overlay selections hosted above the app content. */
@Stable
internal class AurelisOverlayState {
    val webSession = mutableStateOf<WebSessionMode?>(null)
    val showSpotifyCanvasAuth = mutableStateOf(false)
    val editingSource = mutableStateOf<SourceConfig?>(null)
    val choosingSourceQuality = mutableStateOf<SourceConfig?>(null)
    val explainingOutdatedAddon = mutableStateOf<SourceConfig?>(null)
    val confirmJioSaavn = mutableStateOf(false)
    val confirmBitPerfect = mutableStateOf<BitPerfectMode?>(null)
    val confirmFixedVolume = mutableStateOf(false)
    val showAui2CommandSheet = mutableStateOf(false)
    val blockedAddonSong = mutableStateOf<Song?>(null)
    val addonLeftOutOfDownload =
        mutableStateOf<Pair<String, SourceRegistry.DownloadExclusion>?>(null)
    val editingSignatureApi = mutableStateOf(false)
    val librarySortMenuOpen = mutableStateOf(false)
    val songSortMenuOpen = mutableStateOf(false)
    val folderMenuOpen = mutableStateOf(false)
    val showLyricsSources = mutableStateOf(false)
    val showLyricsOffset = mutableStateOf(false)
    val showAppLanguage = mutableStateOf(false)
    val showTranslationLanguage = mutableStateOf(false)
    val showAccountSelector = mutableStateOf(false)
    val showListenBrainzLogin = mutableStateOf(false)
    val showLastfmLogin = mutableStateOf(false)
    val showWebDavEditor = mutableStateOf(false)
    val showSmbEditor = mutableStateOf(false)
    val showSpotifyLogin = mutableStateOf(false)
    val showUpdateDialog = mutableStateOf(false)
    val playlistTarget = mutableStateOf<Song?>(null)
    val creatingPlaylist = mutableStateOf(false)
    val offlinePlaylistTarget = mutableStateOf<Song?>(null)
    val offlinePlaylistBatch = mutableStateOf<List<Song>>(emptyList())
    val creatingOfflinePlaylist = mutableStateOf(false)
    val choosingPlaylistDestination = mutableStateOf(false)
    val showSpotifyImportDialog = mutableStateOf(false)
}
