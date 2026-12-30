// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import java.time.format.DateTimeFormatter
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.ui.replay.cards
import com.music.aurelis.ui.replay.ReplayStoryPage
import com.music.aurelis.ui.replay.ReplayCardRow
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import com.music.aurelis.ui.replay.v2.ReplaySection
import android.Manifest
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LibraryViewType
import com.music.aurelis.ui.components.longPressMenuClickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.LocalGroup
import com.music.aurelis.data.LocalGroups
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.LibraryPage
import com.music.aurelis.data.model.PlaybackSourceType
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.data.settings.LibrarySort
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.download.Downloads
import com.music.aurelis.localizedLabel
import com.music.aurelis.playback.BoundedQueuePlanner
import com.music.aurelis.playback.QueueSource
import com.music.aurelis.playback.playBoundedContext
import com.music.aurelis.playback.playSongs
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.ui.components.CategoryActionButton
import com.music.aurelis.ui.components.CompactArtworkBox
import com.music.aurelis.ui.components.CompactEmptyCard
import com.music.aurelis.ui.components.CompactHairlineDivider
import com.music.aurelis.ui.components.CompactOfflineBanner
import com.music.aurelis.ui.components.CompactPageHeader
import com.music.aurelis.ui.components.CompactSectionHeader
import com.music.aurelis.ui.components.CompactShapes
import com.music.aurelis.ui.components.CompactSkeletonRow
import com.music.aurelis.ui.components.CompactSpacing
import com.music.aurelis.ui.components.CompactSquareCard
import com.music.aurelis.ui.components.CompactTrackRow
import com.music.aurelis.ui.components.EditorialTonalIconButton
import com.music.aurelis.ui.components.editorialAdaptiveColumns
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.theme.AccentRed
import com.music.aurelis.ui.icons.SfIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val DOWNLOAD_SHELF_MAX_ITEMS = 12
private val DOWNLOAD_CARD_WIDTH = 156.dp

/** Dedicated detail categories opened from the compact Library screen. */
enum class LibraryCategoryKind(val titleRes: Int) {
    PLAYLISTS(R.string.compact_library_playlists),
    ARTISTS(R.string.compact_library_artists),
    ALBUMS(R.string.compact_library_albums),
    SONGS(R.string.compact_library_songs),
    LOSSLESS(R.string.compact_library_lossless),
    FAVORITES(R.string.library_favorites),
}

private data class LibraryCategoryRowEntry(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val count: Int?,
    val onClick: () -> Unit,
    val countLabel: String? = null,
)

private data class LibraryCollection(
    val playlists: List<ShelfItem>,
    val albums: List<ShelfItem>,
    val artists: List<ShelfItem>,
    val songs: List<Song>,
    val favorites: List<Song>,
    val lossless: List<Song>,
)

/** The category counts, preview shelves and detail pages use the same membership rules. */
@Composable
private fun rememberLibraryCollection(
    page: LibraryPage?,
    localPlaylistItems: List<ShelfItem>,
    m3uPlaylistItems: List<ShelfItem>,
    deviceItems: List<ShelfItem>,
    hiddenPlaylistIds: Set<String>,
    localSongs: List<Song>,
    favoriteSongs: List<Song>,
): LibraryCollection {
    val shelves = page?.shelves.orEmpty()
    val collections by Downloads.collections.collectAsStateWithLifecycle()
    val sort by AppSettings.librarySort.collectAsStateWithLifecycle()
    val pins by AppSettings.pinnedPlaylists.collectAsStateWithLifecycle()
    val (downloadedPlaylists, downloadedAlbums) = remember(collections, deviceItems) {
        deviceItems.partition { item ->
            item.browseId?.let(Downloads::recordIdOf)?.let { collections[it]?.playlist } == true
        }
    }
    val playlistItems = remember(shelves, localPlaylistItems, m3uPlaylistItems, downloadedPlaylists, hiddenPlaylistIds, sort, pins) {
        val remote = shelves
            .filter { shelf ->
                val lower = shelf.title.lowercase()
                lower.contains("playlist") || lower.contains("lista")
            }
            .flatMap { it.items }
            .filter { it.browseId !in hiddenPlaylistIds }
        val items = (localPlaylistItems + m3uPlaylistItems + remote + downloadedPlaylists)
            .distinctBy { it.browseId ?: it.title }
        sortPlaylistsForLibrary(items.sortedBy { item ->
            item.browseId?.let { pins.indexOf(it) }?.takeIf { it >= 0 } ?: Int.MAX_VALUE
        }, sort)
    }

    val artistItems = remember(shelves, localSongs, sort) {
        val remote = shelves
            .filter { shelf ->
                val lower = shelf.title.lowercase()
                lower.contains("artist") || lower.contains("artista") || lower.contains("subscription")
            }
            .flatMap { it.items }
        val local = LocalGroups.artistsOf("local:all", localSongs).map { group ->
            ShelfItem(
                title = group.title,
                subtitle = "",
                thumbnailUrl = group.songs.firstNotNullOfOrNull { it.thumbnailUrl },
                videoId = null,
                browseId = group.browseId,
            )
        }
        sortPlaylistsForLibrary((remote + local).distinctBy { it.browseId ?: it.title.lowercase() }, sort)
    }

    val albumItems = remember(shelves, downloadedAlbums, localSongs, sort) {
        val remote = shelves
            .filter { shelf ->
                val lower = shelf.title.lowercase()
                lower.contains("album") || lower.contains("álbum")
            }
            .flatMap { it.items }
        val local = LocalGroups.albumsOf("local:all", localSongs, emptyList()).map { group ->
            val fmt = group.songs.firstNotNullOfOrNull(LocalMediaRepository::audioFormatLabel)
            val subtitle = if (fmt != null && !group.subtitle.contains(fmt, ignoreCase = true)) {
                if (group.subtitle.isNotBlank()) "${group.subtitle} · $fmt" else fmt
            } else {
                group.subtitle
            }
            ShelfItem(
                title = group.title,
                subtitle = subtitle,
                thumbnailUrl = group.thumbnailUrl,
                videoId = null,
                browseId = group.browseId,
            )
        }
        sortPlaylistsForLibrary((remote + downloadedAlbums + local).distinctBy { it.browseId ?: it.title.lowercase() }, sort)
    }

    val liked = remember(page, favoriteSongs) {
        (page?.likedSongs.orEmpty() + favoriteSongs).distinctBy { it.localUri ?: it.videoId }
    }
    val allSongs = remember(page, liked, localSongs) {
        (liked + page?.librarySongs.orEmpty() + localSongs).distinctBy { it.localUri ?: it.videoId }
    }

    val losslessSongs = remember(localSongs) {
        localSongs.filter(LocalMediaRepository::isLossless)
    }

    return LibraryCollection(playlistItems, albumItems, artistItems, allSongs, liked, losslessSongs)
}

private sealed interface DownloadPreviewEntry {
    data class Album(val group: LocalGroup) : DownloadPreviewEntry
    data class Track(val song: Song) : DownloadPreviewEntry
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CompactLibraryScreen(
    signedIn: Boolean,
    state: UiState<LibraryPage>,
    offline: Boolean,
    listState: LazyListState,
    librarySort: LibrarySort,
    onLibrarySortChange: (LibrarySort) -> Unit,
    replaySummary: ReplaySummary?,
    links: List<LibraryLink>,
    hiddenPlaylistIds: Set<String>,
    deviceItems: List<ShelfItem>,
    localPlaylistItems: List<ShelfItem>,
    localAlbums: List<ShelfItem>,
    deviceSongs: List<Song>,
    favoriteSongs: List<Song>,
    onShowAll: (HomeShelf, String) -> Unit,
    onHistory: () -> Unit,
    canReadLocal: Boolean,
    onLocalPermissionChanged: (Boolean) -> Unit,
    onOpenCategory: (LibraryCategoryKind) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    onOpenReplay: (ReplaySection) -> Unit,
    replayOwner: String? = null,
    replayReducedMotion: Boolean = false,
    onShelfItemClick: (ShelfItem) -> Unit,
    onShelfItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: () -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val controller = rememberMediaController()
    val savedDownloads by Downloads.saved.collectAsStateWithLifecycle()
    val savedCollections by Downloads.collections.collectAsStateWithLifecycle()
    val playlistPins by AppSettings.pinnedPlaylists.collectAsStateWithLifecycle()

    var addMenuOpen by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val order by AppSettings.libraryOrder.collectAsStateWithLifecycle()
    val hidden by AppSettings.libraryHidden.collectAsStateWithLifecycle()
    val localView by AppSettings.localMusicViewType.collectAsStateWithLifecycle()
    val localAlbumView = libraryView("section:local", localView)
    var auxiliaryReload by remember { mutableIntStateOf(0) }
    val localPinsPrefs = remember(context) {
        context.getSharedPreferences(
            AppleMusicRedesignCoordinator.LOCAL_PINS_PREFS_NAME,
            android.content.Context.MODE_PRIVATE,
        )
    }
    var pinnedKeys by remember(localPinsPrefs) {
        val raw = localPinsPrefs.getString(AppleMusicRedesignCoordinator.LOCAL_PINS_KEY, "")
        mutableStateOf(AppleMusicRedesignCoordinator.parseLocalPinnedKeys(raw))
    }
    val toggleLocalPin: (String) -> Unit = { key ->
        val updated = AppleMusicRedesignCoordinator.toggleLocalPinnedKey(pinnedKeys, key)
        pinnedKeys = updated
        localPinsPrefs.edit()
            .putString(AppleMusicRedesignCoordinator.LOCAL_PINS_KEY, updated.joinToString("|"))
            .apply()
    }
    val allPinnableItems = remember(localPlaylistItems, localAlbums, deviceItems, state) {
        val remoteItems = (state as? UiState.Success)?.data?.shelves.orEmpty().flatMap { it.items }
        (localPlaylistItems + localAlbums + deviceItems + remoteItems)
            .distinctBy { it.browseId ?: it.videoId ?: it.title }
    }
    val pinnedShelfItems = remember(pinnedKeys, playlistPins, allPinnableItems) {
        if (pinnedKeys.isEmpty() && playlistPins.isEmpty()) {
            emptyList()
        } else {
            val byKey = allPinnableItems.associateBy { it.browseId ?: it.videoId ?: it.title }
            (pinnedKeys + playlistPins).distinct().mapNotNull { byKey[it] }
        }
    }
    val mediaPermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val allowed = granted || LocalMediaRepository.hasStoragePermission(context)
        onLocalPermissionChanged(allowed)
        if (allowed) auxiliaryReload++
    }

    val downloadedSongs by produceState<List<Song>>(
        initialValue = emptyList(),
        savedDownloads,
        savedCollections,
        auxiliaryReload,
    ) {
        value = LocalMediaRepository.getDownloadedSongs(context)
    }

    val m3uPlaylists by produceState<List<LocalMediaRepository.LocalM3uPlaylist>>(
        initialValue = emptyList(),
        canReadLocal,
        deviceSongs,
        auxiliaryReload,
    ) {
        value = if (!canReadLocal || deviceSongs.isEmpty()) {
            emptyList()
        } else {
            LocalMediaRepository.scanM3uPlaylists(context, deviceSongs)
        }
    }

    val m3uPlaylistItems = if (!canReadLocal) emptyList() else m3uPlaylists.map { playlist ->
        ShelfItem(
            title = playlist.title,
            subtitle = stringResource(R.string.compact_library_m3u_subtitle, playlist.songs.size),
            thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl },
            videoId = null,
            browseId = playlist.browseId,
        )
    }

    val libraryTitle = stringResource(R.string.library)
    val libraryQueueSource = remember(libraryTitle) {
        QueueSource(libraryTitle, PlaybackSourceType.BROWSE, "local:all")
    }

    val libraryPage = (state as? UiState.Success)?.data
    val shelves = libraryPage?.shelves.orEmpty()
    val collection = rememberLibraryCollection(
        libraryPage, localPlaylistItems, m3uPlaylistItems, deviceItems, hiddenPlaylistIds, deviceSongs, favoriteSongs,
    )
    val unifiedLikedSongs = collection.favorites
    val sortedPlaylists = collection.playlists
    val artistPreview = collection.artists
    val albumPreview = collection.albums
    val triggerScanOrPermission: () -> Unit = {
        if (canReadLocal) {
            auxiliaryReload++
            onRefresh()
        } else {
            permissionLauncher.launch(mediaPermission)
        }
    }

    val downloadedCollections = remember(downloadedSongs, savedCollections) {
        Downloads.collectionsAmong(downloadedSongs)
    }
    val downloadedSnapshot = remember(downloadedSongs, downloadedCollections, librarySort) {
        organizeDownloadedLibrary(downloadedSongs, downloadedCollections, librarySort)
    }
    val noAlbumTitle = stringResource(R.string.compact_library_no_album)
    // Every album of the music on this device, A to Z; untagged tracks close the list.
    val deviceAlbums = remember(deviceSongs, librarySort, noAlbumTitle) {
        val albums = LocalGroups.albumsOf("local:all", deviceSongs, emptyList())
        val sorted = if (librarySort == LibrarySort.TITLE_DESC) albums.asReversed() else albums
        val items = sorted.map { group ->
            ShelfItem(
                title = group.title,
                subtitle = group.subtitle,
                thumbnailUrl = group.thumbnailUrl,
                videoId = null,
                browseId = group.browseId,
            )
        }
        val untagged = deviceSongs.filter { it.albumName.isNullOrBlank() }
        if (untagged.isEmpty()) {
            items
        } else {
            items + ShelfItem(
                title = noAlbumTitle,
                subtitle = "",
                thumbnailUrl = untagged.firstNotNullOfOrNull { it.thumbnailUrl },
                videoId = null,
                browseId = LocalGroups.albumPageId("local:all", ""),
            )
        }
    }
    val downloadedBytes by produceState(initialValue = 0L, downloadedSongs) {
        value = withContext(Dispatchers.IO) {
            downloadedSongs.sumOf { song -> song.localPath?.let { File(it).length() } ?: 0L }
        }
    }
    val downloadsCountLabel = if (downloadedBytes > 0L) {
        "${downloadedSongs.size} · ${Formatter.formatShortFileSize(context, downloadedBytes)}"
    } else {
        downloadedSongs.size.toString()
    }
    // Newest downloads lead the shelf unless a title order was picked.
    val downloadShelf = remember(downloadedSnapshot, librarySort) {
        val entries = downloadedSnapshot.albums.map(DownloadPreviewEntry::Album) +
            downloadedSnapshot.standaloneSongs.map(DownloadPreviewEntry::Track)
        val ordered = if (librarySort == LibrarySort.DEFAULT) {
            entries.sortedByDescending { entry ->
                when (entry) {
                    is DownloadPreviewEntry.Album ->
                        entry.group.songs.maxOfOrNull { it.localDateAddedSeconds ?: 0L } ?: 0L
                    is DownloadPreviewEntry.Track -> entry.song.localDateAddedSeconds ?: 0L
                }
            }
        } else {
            entries
        }
        ordered.take(DOWNLOAD_SHELF_MAX_ITEMS)
    }

    val playDownloadedSong: (Song) -> Unit = { song ->
        val playIdx = downloadedSongs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
        val c = controller
        if (c != null) {
            coroutineScope.launch {
                if (downloadedSongs.size > BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT) {
                    c.playBoundedContext(downloadedSongs, playIdx, libraryQueueSource, null)
                } else {
                    c.playSongs(downloadedSongs, playIdx)
                }
            }
        } else {
            onOpenCategory(LibraryCategoryKind.SONGS)
        }
    }

    val recentCollections by produceState<List<ShelfItem>>(
        emptyList(), deviceSongs, localPlaylistItems, downloadedCollections, m3uPlaylistItems, m3uPlaylists,
    ) {
        value = withContext(Dispatchers.Default) {
            recentLibraryItems(deviceSongs, localPlaylistItems, downloadedCollections, m3uPlaylistItems, m3uPlaylists)
        }
    }
    val additions = remember(deviceSongs) {
        deviceSongs.asSequence().filter { (it.localDateAddedSeconds ?: 0L) > 0L }
            .sortedByDescending { it.localDateAddedSeconds }.take(8).toList()
    }
    val playPreview: (List<Song>, Int) -> Unit = { tracks, index ->
        val target = controller
        if (target != null) {
            coroutineScope.launch { target.playSongs(tracks, index) }
        } else {
            onOpenCategory(LibraryCategoryKind.SONGS)
        }
    }

    val playlistsLabel = stringResource(R.string.compact_library_playlists)
    val artistsLabel = stringResource(R.string.compact_library_artists)
    val albumsLabel = stringResource(R.string.compact_library_albums)
    val songsLabel = stringResource(R.string.compact_library_songs)
    val downloadsLabel = stringResource(R.string.downloads)

    val localMusicLabel = stringResource(R.string.compact_library_local_music)
    val favoritesLabel = stringResource(R.string.library_favorites)
    val recentLabel = stringResource(R.string.compact_library_recently_added)
    val podcastLabel = stringResource(R.string.library_podcasts)
    val podcasts = shelves.firstOrNull { it.title.equals("Podcasts", ignoreCase = true) }
    val rows = buildList<LibraryCategoryRowEntry> {
        fun category(kind: LibraryCategoryKind, label: String, icon: ImageVector, count: Int) {
            add(LibraryCategoryRowEntry(kind.name, label, icon, count, { onOpenCategory(kind) }))
        }
        category(LibraryCategoryKind.PLAYLISTS, playlistsLabel, SfIcons.PlaylistPlay, sortedPlaylists.size)
        category(LibraryCategoryKind.ARTISTS, artistsLabel, SfIcons.Artist, artistPreview.size)
        category(LibraryCategoryKind.ALBUMS, albumsLabel, SfIcons.Album, albumPreview.size)
        category(LibraryCategoryKind.SONGS, songsLabel, SfIcons.MusicNote, collection.songs.size)
        category(LibraryCategoryKind.FAVORITES, favoritesLabel, SfIcons.HeartFill, unifiedLikedSongs.size)
        add(LibraryCategoryRowEntry("local:downloads", downloadsLabel, SfIcons.Downloaded,
            downloadedSongs.size, onOpenDownloads, downloadsCountLabel))
        add(LibraryCategoryRowEntry("local:all", localMusicLabel, SfIcons.Folder, deviceSongs.size, onOpenLocalMusic))
        category(LibraryCategoryKind.LOSSLESS, stringResource(R.string.compact_library_lossless),
            SfIcons.Waves, collection.lossless.size)
        add(LibraryCategoryRowEntry("podcasts", podcastLabel, SfIcons.Radio, podcasts?.items.orEmpty().size, {
            if (!signedIn) onSignIn()
            else onShowAll(HomeShelf(podcastLabel, podcasts?.items.orEmpty()), "podcasts")
        }))
        add(LibraryCategoryRowEntry("history", stringResource(R.string.listening_history), SfIcons.History, null, onHistory))
        links.forEach { link ->
            val id = link.item.browseId ?: return@forEach
            add(LibraryCategoryRowEntry(id, link.item.title, link.icon, null, { onShelfItemClick(link.item) }))
        }
    }
    val categories = rows.map { LibraryOption(it.id, it.title) }.orderedBy(order)
    val categoryRows = categories.filterNot { it.id in hidden }.map { option -> rows.first { it.id == option.id } }
    val previews = mapOf(
        "section:playlists" to (LibraryCategoryKind.PLAYLISTS to sortedPlaylists),
        "section:albums" to (LibraryCategoryKind.ALBUMS to albumPreview),
        "section:artists" to (LibraryCategoryKind.ARTISTS to artistPreview),
    )
    val sections = listOf(
        LibraryOption("section:pins", stringResource(R.string.pinned)),
        LibraryOption("section:replay", stringResource(R.string.replay_v2_editorial_brand)),
        LibraryOption("section:recent", recentLabel),
        LibraryOption("section:favorites", favoritesLabel),
        LibraryOption("section:downloads", downloadsLabel),
        LibraryOption("section:playlists", playlistsLabel),
        LibraryOption("section:albums", albumsLabel),
        LibraryOption("section:artists", artistsLabel),
        LibraryOption("section:local", stringResource(R.string.compact_library_your_local_music)),
    ).orderedBy(order)
    if (editing) {
        LibraryLayoutEditor(categories, sections, hidden) { editing = false }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = refreshing,
                state = pullState,
                onRefresh = {
                    if (canReadLocal) auxiliaryReload++
                    onRefresh()
                },
            ),
    ) {
        val gridColumns = editorialAdaptiveColumns(maxWidth = maxWidth, compactColumns = 2, maxColumns = 4)
        val pinnedColumns = editorialAdaptiveColumns(maxWidth = maxWidth, compactColumns = 3, maxColumns = 6)

        com.music.aurelis.ui.components.CrimsonList(
            artwork = localAlbums.firstOrNull()?.thumbnailUrl ?: deviceItems.firstOrNull()?.thumbnailUrl,
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.Top,
            modifier = Modifier
                .fillMaxSize()
                .testTag("compact_library_list"),
            header = {
                val headerAccent = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
                    androidx.compose.ui.graphics.Color(0xFFFF6178)
                } else com.music.aurelis.ui.components.CrimsonAction
                CompactPageHeader(
                    title = libraryTitle,
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box {
                                EditorialTonalIconButton(
                                    icon = SfIcons.Add,
                                    contentDescription = stringResource(R.string.add_to_library),
                                    tint = headerAccent,
                                    onClick = { addMenuOpen = true },
                                )
                                DropdownMenu(
                                    expanded = addMenuOpen,
                                    onDismissRequest = { addMenuOpen = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.compact_library_scan)) },
                                        leadingIcon = { Icon(SfIcons.Cached, null, tint = headerAccent) },
                                        modifier = Modifier.testTag("library_scan_button"),
                                        onClick = {
                                            addMenuOpen = false
                                            triggerScanOrPermission()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.new_playlist)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = SfIcons.AddToPlaylist,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        onClick = {
                                            addMenuOpen = false
                                            onNewPlaylist()
                                        },
                                    )
                                    val firstPinnable = allPinnableItems.firstOrNull { item ->
                                        val key = item.browseId ?: item.videoId ?: item.title
                                        key !in pinnedKeys && key !in playlistPins
                                    }
                                    if (firstPinnable != null && pinnedKeys.size < AppleMusicRedesignCoordinator.MAX_LOCAL_PINNED_ITEMS) {
                                        DropdownMenuItem(
                                            text = { Text("${stringResource(R.string.pin)}: ${firstPinnable.title}") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = SfIcons.Pin,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            },
                                            onClick = {
                                                addMenuOpen = false
                                                val key = firstPinnable.browseId ?: firstPinnable.videoId ?: firstPinnable.title
                                                toggleLocalPin(key)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.import_spotify)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = SfIcons.LibraryMusic,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        onClick = {
                                            addMenuOpen = false
                                            onImportSpotifyPlaylist()
                                        },
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    LibrarySort.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.localizedLabel()) },
                                            trailingIcon = if (option == librarySort) {
                                                {
                                                    Icon(
                                                        imageVector = SfIcons.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                addMenuOpen = false
                                                onLibrarySortChange(option)
                                            },
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CompactShapes.Pill)
                                    .background(headerAccent.copy(alpha = 0.13f))
                                    .pressScale()
                                    .clickable { editing = true }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.compact_library_edit),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = headerAccent,
                                    modifier = Modifier.testTag("library_edit_button"),
                                )
                            }
                        }
                    },
                )
            },
        ) {

            if (offline) {
                item(key = "library:offline") {
                    Spacer(Modifier.height(CompactSpacing.GutterMd))
                    CompactOfflineBanner(message = stringResource(R.string.compact_offline_banner))
                }
            }

            if (categoryRows.isNotEmpty()) {
                item(key = "library:summary_controls") {
                    Spacer(Modifier.height(CompactSpacing.GutterMd))
                    LibraryEditorialCategoryList(rows = categoryRows)
                }
            }
            if (signedIn && state is UiState.Error) {
                item(key = "library:retry") {
                    CompactEmptyCard(title = state.message, actionLabel = stringResource(R.string.try_again), onAction = onRetry)
                }
            }

            sections.filterNot { it.id in hidden }.forEach { section ->
                when (section.id) {
                    "section:pins" -> {
                        item(key = "library:pinned") {
                            Spacer(Modifier.height(CompactSpacing.GutterMd))
                            CompactSectionHeader(
                                title = stringResource(R.string.pinned),
                                leadingIcon = SfIcons.Pin,
                            )
                            Spacer(Modifier.height(CompactSpacing.GutterSm))
                            if (pinnedShelfItems.isEmpty()) LibraryEmptyHint()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = CompactSpacing.PageMargin)
                                    .testTag("library_pinned_row"),
                                verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            ) {
                                pinnedShelfItems.chunked(pinnedColumns).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    ) {
                                        rowItems.forEach { pinnedItem ->
                                            val pinKey = pinnedItem.browseId ?: pinnedItem.videoId ?: pinnedItem.title
                                            Box(modifier = Modifier.weight(1f)) {
                                                CompactSquareCard(
                                                    title = pinnedItem.title,
                                                    subtitle = pinnedItem.subtitle,
                                                    artworkUrl = pinnedItem.thumbnailUrl,
                                                    isCircular = pinnedItem.browseId?.startsWith("UC") == true,
                                                    onClick = { onShelfItemClick(pinnedItem) },
                                                    onLongPress = {
                                                        if (pinKey in pinnedKeys) toggleLocalPin(pinKey)
                                                        else AppSettings.togglePinnedPlaylist(pinKey)
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(Color.Black.copy(alpha = 0.62f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = SfIcons.Pin,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(12.dp),
                                                    )
                                                }
                                            }
                                        }
                                        repeat(pinnedColumns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                    "section:replay" -> item(key = "library:replay") {
                        Spacer(Modifier.height(CompactSpacing.Section))
                        CompactSectionHeader(
                            title = section.title,
                            subtitle = stringResource(R.string.library_replay_story),
                            showChevron = true,
                            onActionClick = { onOpenReplay(ReplaySection.SUMMARY) },
                        )
                        Box(Modifier.testTag("library_replay_hero")) {
                            LibraryReplayCards(replaySummary, replayOwner, onOpenReplay)
                        }
                    }
                    "section:recent" -> item(key = "library:recent_additions") {
                        val open = {
                            if (recentCollections.isEmpty()) onOpenLocalMusic()
                            else onShowAll(HomeShelf(recentLabel, recentCollections), "section:recent")
                        }
                        LibraryShelf(section.title, recentCollections, false, open, onShelfItemClick,
                            onShelfItemLongPress, empty = additions.isEmpty())
                        if (additions.isNotEmpty()) CollectionTracks(additions, playPreview)
                    }
                    "section:favorites" -> item(key = "library:liked_preview") {
                        Spacer(Modifier.height(CompactSpacing.Section))
                        CompactSectionHeader(title = section.title, showChevron = true,
                            onActionClick = { onOpenCategory(LibraryCategoryKind.FAVORITES) })
                        if (unifiedLikedSongs.isEmpty()) LibraryEmptyHint()
                        else CollectionTracks(unifiedLikedSongs.take(8), playPreview)
                    }
                    "section:downloads" -> {
                        item(key = "library:downloads_header") {
                            Spacer(Modifier.height(CompactSpacing.Section))
                            CompactSectionHeader(
                                title = downloadsLabel,
                                actionLabel = stringResource(R.string.show_all),
                                showChevron = true,
                                onActionClick = onOpenDownloads,
                                large = false,
                            )
                            Spacer(Modifier.height(CompactSpacing.GutterMd))
                        }
                        item(key = "library:downloads_shelf") {
                            if (downloadShelf.isEmpty()) LibraryEmptyHint()
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                modifier = Modifier.testTag("library_downloads_shelf"),
                            ) {
                                items(
                                    items = downloadShelf,
                                    key = { entry ->
                                        when (entry) {
                                            is DownloadPreviewEntry.Album -> "dl_album:${entry.group.browseId}"
                                            is DownloadPreviewEntry.Track -> "dl_song:${entry.song.videoId}"
                                        }
                                    },
                                ) { entry ->
                                    when (entry) {
                                        is DownloadPreviewEntry.Album -> {
                                            val group = entry.group
                                            CompactSquareCard(
                                                title = group.title,
                                                subtitle = group.subtitle.ifBlank {
                                                    stringResource(R.string.compact_library_folder_tracks_only, group.songs.size)
                                                },
                                                artworkUrl = group.thumbnailUrl,
                                                isCircular = false,
                                                fallbackIcon = SfIcons.Album,
                                                onClick = {
                                                    onShelfItemClick(
                                                        ShelfItem(
                                                            title = group.title,
                                                            subtitle = group.subtitle,
                                                            thumbnailUrl = group.thumbnailUrl,
                                                            videoId = null,
                                                            browseId = group.browseId,
                                                        ),
                                                    )
                                                },
                                                modifier = Modifier.width(DOWNLOAD_CARD_WIDTH),
                                            )
                                        }
                                        is DownloadPreviewEntry.Track -> {
                                            val song = entry.song
                                            CompactSquareCard(
                                                title = song.title,
                                                subtitle = song.artist,
                                                artworkUrl = song.thumbnailUrl,
                                                isCircular = false,
                                                fallbackIcon = SfIcons.Downloaded,
                                                onClick = { playDownloadedSong(song) },
                                                onLongPress = {
                                                    onShelfItemLongPress(
                                                        ShelfItem(
                                                            title = song.title,
                                                            subtitle = song.artist,
                                                            thumbnailUrl = song.thumbnailUrl,
                                                            videoId = song.videoId,
                                                            browseId = null,
                                                        ),
                                                    )
                                                },
                                                modifier = Modifier.width(DOWNLOAD_CARD_WIDTH),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    "section:local" -> {
                        // Every local album on the device (grid/list toggle)
                        item(key = "library:local_albums_header") {
                            Spacer(Modifier.height(CompactSpacing.Section))
                            CompactSectionHeader(
                                title = stringResource(R.string.compact_library_your_local_music),
                                actionLabel = stringResource(R.string.show_all),
                                showChevron = true,
                                onActionClick = onOpenLocalMusic,
                            )
                            LibraryViewSelector("section:local", localAlbumView)
                            Spacer(Modifier.height(CompactSpacing.GutterMd))
                        }

                        if (deviceAlbums.isEmpty()) {
                            item(key = "library:locally_added_empty") {
                                when {
                                    !canReadLocal -> CompactEmptyCard(
                                        title = stringResource(R.string.compact_library_local_storage_permission),
                                        actionLabel = stringResource(R.string.local_music_allow_access),
                                        onAction = triggerScanOrPermission,
                                        icon = SfIcons.Folder,
                                    )
                                    else -> CompactEmptyCard(
                                        title = stringResource(R.string.library_empty),
                                        subtitle = stringResource(R.string.compact_library_empty_category_hint),
                                        actionLabel = stringResource(R.string.compact_library_scan),
                                        onAction = triggerScanOrPermission,
                                        icon = SfIcons.MusicNote,
                                    )
                                }
                            }
                        } else if (localAlbumView == LibraryViewType.LIST) {
                            itemsIndexed(
                                items = deviceAlbums,
                                key = { index, item -> "library:local_row:${item.browseId ?: item.videoId ?: item.title}:$index" },
                            ) { index, item ->
                                LibraryLocalGroupRow(
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    artworkUrl = item.thumbnailUrl,
                                    fallbackIcon = SfIcons.Album,
                                    circular = false,
                                    onClick = { onShelfItemClick(item) },
                                    onLongPress = { onShelfItemLongPress(item) },
                                    showDivider = index < deviceAlbums.lastIndex,
                                )
                            }
                        } else {
                            val albumRows = deviceAlbums.chunked(gridColumns)
                            itemsIndexed(
                                items = albumRows,
                                key = { index, row -> "library:local_grid:$index:${row.first().browseId ?: row.first().videoId ?: row.first().title}" },
                            ) { _, row ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = CompactSpacing.PageMargin)
                                        .padding(bottom = CompactSpacing.GutterMd),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                ) {
                                    row.forEach { item ->
                                        LibraryTaggedSquareCard(
                                            title = item.title,
                                            subtitle = item.subtitle,
                                            artworkUrl = item.thumbnailUrl,
                                            fallbackIcon = SfIcons.Album,
                                            onClick = { onShelfItemClick(item) },
                                            onLongPress = { onShelfItemLongPress(item) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(gridColumns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                    else -> {
                        val (category, entries) = previews.getValue(section.id)
                        item(key = section.id) {
                            LibraryShelf(section.title, entries, category == LibraryCategoryKind.ARTISTS,
                                { onOpenCategory(category) }, onShelfItemClick, onShelfItemLongPress)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryLocalGroupRow(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    fallbackIcon: ImageVector,
    circular: Boolean,
    onClick: () -> Unit,
    showDivider: Boolean,
    onLongPress: (() -> Unit)? = null,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .pressScale(pressedScale = 0.985f)
                .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
                .padding(horizontal = CompactSpacing.PageMargin, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.TrackTextGap),
        ) {
            CompactArtworkBox(
                artworkUrl = artworkUrl,
                contentDescription = title,
                fallbackIcon = fallbackIcon,
                artPx = CARD_ART_PX,
                shape = if (circular) CircleShape else CompactShapes.Medium,
                modifier = Modifier.size(64.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = SfIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        if (showDivider) {
            CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
        }
    }
}

/** BitChord's card row at the head of the Library; nothing until there is listening to show. */
@Composable
private fun LibraryReplayCards(summary: ReplaySummary?, owner: String?, onOpen: (ReplaySection) -> Unit) {
    val context = LocalContext.current
    val cards = remember(summary) { summary?.takeUnless { it.isEmpty }?.cards(context).orEmpty() }
    if (cards.isEmpty()) return
    val memberSince by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) {
            ListeningStats.months().minOrNull()?.format(DateTimeFormatter.ofPattern("MM/yy"))
        }
    }
    ReplayCardRow(
        cards = cards,
        holder = owner.orEmpty(),
        memberSince = memberSince,
        onCardClick = { page ->
            onOpen(
                when (page) {
                    ReplayStoryPage.SONGS -> ReplaySection.TRACKS
                    ReplayStoryPage.ARTISTS -> ReplaySection.ARTISTS
                    ReplayStoryPage.ALBUMS -> ReplaySection.ALBUMS
                    else -> ReplaySection.SUMMARY
                },
            )
        },
        modifier = Modifier.testTag("library_replay_strip"),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
    )
}

@Composable
internal fun ReplayMark(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = modifier)
}

@Composable
fun CompactLibraryCategoryScreen(
    kind: LibraryCategoryKind,
    remoteAvailable: Boolean,
    libraryState: UiState<LibraryPage>,
    hiddenPlaylistIds: Set<String>,
    localPlaylistItems: List<ShelfItem>,
    deviceItems: List<ShelfItem>,
    deviceSongs: List<Song>?,
    favoriteSongs: List<Song>,
    canReadLocal: Boolean,
    currentSong: Song?,
    isPlaying: Boolean,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onSongClick: (List<Song>, Int) -> Unit,
    onShuffleSongs: (List<Song>) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: () -> Unit,
    onRequestLocalPermission: () -> Unit,
    onRetry: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val page = (libraryState as? UiState.Success)?.data
    val localSongs = if (canReadLocal) deviceSongs.orEmpty() else emptyList()

    val localStorageBytes by produceState<Long?>(
        initialValue = null,
        kind,
        canReadLocal,
        localSongs,
    ) {
        value = if (kind == LibraryCategoryKind.SONGS && canReadLocal && localSongs.isNotEmpty()) {
            LocalMediaRepository.computeLocalStorageBytes(context, localSongs)
        } else {
            0L
        }
    }

    val storageSummaryText = when {
        !canReadLocal -> stringResource(R.string.compact_library_local_storage_permission)
        localStorageBytes != null && (localStorageBytes ?: 0L) > 0L -> stringResource(
            R.string.compact_library_local_storage_summary,
            localSongs.size,
            LocalMediaRepository.formatStorageSize(localStorageBytes ?: 0L),
        )
        else -> stringResource(
            R.string.compact_library_local_storage_no_size,
            localSongs.size,
        )
    }

    val m3uPlaylists by produceState<List<LocalMediaRepository.LocalM3uPlaylist>>(
        initialValue = emptyList(),
        kind,
        canReadLocal,
        localSongs,
    ) {
        value = if (kind == LibraryCategoryKind.PLAYLISTS && canReadLocal && localSongs.isNotEmpty()) {
            LocalMediaRepository.scanM3uPlaylists(context, localSongs)
        } else {
            emptyList()
        }
    }

    val m3uPlaylistItems = if (!canReadLocal) emptyList() else m3uPlaylists.map { playlist ->
        ShelfItem(
            title = playlist.title,
            subtitle = stringResource(R.string.compact_library_m3u_subtitle, playlist.songs.size),
            thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl },
            videoId = null,
            browseId = playlist.browseId,
        )
    }

    val collection = rememberLibraryCollection(
        page, localPlaylistItems, m3uPlaylistItems, deviceItems, hiddenPlaylistIds, localSongs, favoriteSongs,
    )
    val playlistItems = collection.playlists
    val albumItems = collection.albums
    val artistItems = collection.artists
    val allSongs = if (kind == LibraryCategoryKind.FAVORITES) collection.favorites else collection.songs
    val losslessSongs = collection.lossless

    val isTrackCategory = kind == LibraryCategoryKind.SONGS || kind == LibraryCategoryKind.LOSSLESS ||
        kind == LibraryCategoryKind.FAVORITES
    val view = libraryView(kind.name, if (isTrackCategory) LibraryViewType.LIST else LibraryViewType.GRID)
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val gridColumns = editorialAdaptiveColumns(maxWidth = maxWidth, compactColumns = 2, maxColumns = 4)
        LazyColumn(
            contentPadding = contentPadding,
            verticalArrangement = if (isTrackCategory) Arrangement.Top else Arrangement.spacedBy(CompactSpacing.GutterMd),
            modifier = Modifier
                .fillMaxSize()
                .testTag("compact_library_category_${kind.name.lowercase()}"),
        ) {
            item(key = "cat:view") { LibraryViewSelector(kind.name, view) }
            when (kind) {
                LibraryCategoryKind.PLAYLISTS -> {
                    item(key = "cat:playlists:actions") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CompactSpacing.PageMargin, vertical = CompactSpacing.GutterXs),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                        ) {
                            CategoryActionButton(
                                label = stringResource(R.string.new_playlist),
                                icon = SfIcons.AddToPlaylist,
                                onClick = onNewPlaylist,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("category_new_playlist_button"),
                            )
                            CategoryActionButton(
                                label = stringResource(R.string.import_spotify),
                                icon = SfIcons.LibraryMusic,
                                onClick = onImportSpotifyPlaylist,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("category_import_spotify_button"),
                            )
                        }
                    }
                    item(key = "cat:playlist:files") { PlaylistFileActions() }
                    categoryGridContent(
                        view = view,
                        items = playlistItems,
                        columns = gridColumns,
                        isLoading = remoteAvailable && libraryState is UiState.Loading,
                        errorMessage = (libraryState as? UiState.Error)?.message,
                        isCircular = false,
                        fallbackIcon = SfIcons.PlaylistPlay,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        onRetry = onRetry,
                    )
                }

                LibraryCategoryKind.ARTISTS -> {
                    categoryGridContent(
                        view = view,
                        items = artistItems,
                        columns = gridColumns,
                        isLoading = remoteAvailable && libraryState is UiState.Loading,
                        errorMessage = (libraryState as? UiState.Error)?.message,
                        isCircular = true,
                        fallbackIcon = SfIcons.Artist,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        onRetry = onRetry,
                    )
                }

                LibraryCategoryKind.ALBUMS -> {
                    categoryGridContent(
                        view = view,
                        items = albumItems,
                        columns = gridColumns,
                        isLoading = remoteAvailable && libraryState is UiState.Loading,
                        errorMessage = (libraryState as? UiState.Error)?.message,
                        isCircular = false,
                        fallbackIcon = SfIcons.Album,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        onRetry = onRetry,
                    )
                }

                LibraryCategoryKind.FAVORITES, LibraryCategoryKind.SONGS -> {
                    if (kind == LibraryCategoryKind.SONGS) item(key = "cat:songs:storage") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = CompactSpacing.PageMargin,
                                    end = CompactSpacing.PageMargin,
                                    top = CompactSpacing.GutterXs,
                                    bottom = CompactSpacing.GutterSm,
                                )
                                .clip(CompactShapes.Large)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Large)
                                .then(
                                    if (!canReadLocal) {
                                        Modifier.clickable(onClick = onRequestLocalPermission)
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("library_local_storage_strip"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = SfIcons.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = storageSummaryText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("library_local_storage_summary"),
                            )
                            if (!canReadLocal) {
                                Icon(
                                    imageVector = SfIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    if (allSongs.isNotEmpty()) {
                        item(key = "cat:songs:actions") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = CompactSpacing.PageMargin,
                                        end = CompactSpacing.PageMargin,
                                        top = CompactSpacing.GutterXs,
                                        bottom = CompactSpacing.GutterMd,
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            ) {
                                CategoryActionButton(
                                    label = stringResource(R.string.play),
                                    icon = SfIcons.Play,
                                    onClick = { onSongClick(allSongs, 0) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_songs_play_button"),
                                )
                                CategoryActionButton(
                                    label = stringResource(R.string.shuffle),
                                    icon = SfIcons.Shuffle,
                                    onClick = { onShuffleSongs(allSongs) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_songs_shuffle_button"),
                                )
                            }
                        }
                        categoryTracks(
                            allSongs, view, gridColumns, currentSong, isPlaying, onSongClick, onSongLongPress,
                        )
                    } else if (kind == LibraryCategoryKind.FAVORITES) {
                        item(key = "cat:favorites:empty") {
                            CompactEmptyCard(
                                title = stringResource(R.string.auto_empty_liked_title),
                                subtitle = stringResource(R.string.auto_empty_liked_subtitle),
                            )
                        }
                    } else if (remoteAvailable && libraryState is UiState.Loading) {
                        item(key = "cat:songs:loading") {
                            CompactSkeletonRow(cardWidth = 156.dp, count = 2)
                        }
                    } else {
                        item(key = "cat:songs:empty") {
                            CompactEmptyCard(
                                title = stringResource(R.string.compact_library_empty_category),
                                subtitle = stringResource(R.string.compact_library_empty_category_hint),
                                actionLabel = if (!canReadLocal) stringResource(R.string.local_music_allow_access) else null,
                                onAction = if (!canReadLocal) onRequestLocalPermission else null,
                            )
                        }
                    }
                }

                LibraryCategoryKind.LOSSLESS -> {
                    if (losslessSongs.isNotEmpty()) {
                        item(key = "cat:lossless:actions") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = CompactSpacing.PageMargin,
                                        end = CompactSpacing.PageMargin,
                                        top = CompactSpacing.GutterXs,
                                        bottom = CompactSpacing.GutterMd,
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                            ) {
                                CategoryActionButton(
                                    label = stringResource(R.string.play),
                                    icon = SfIcons.Play,
                                    onClick = { onSongClick(losslessSongs, 0) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_lossless_play_button"),
                                )
                                CategoryActionButton(
                                    label = stringResource(R.string.shuffle),
                                    icon = SfIcons.Shuffle,
                                    onClick = { onShuffleSongs(losslessSongs) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_lossless_shuffle_button"),
                                )
                            }
                        }
                        categoryTracks(
                            losslessSongs, view, gridColumns, currentSong, isPlaying, onSongClick, onSongLongPress,
                        )
                    } else {
                        item(key = "cat:lossless:empty") {
                            CompactEmptyCard(
                                title = stringResource(R.string.compact_library_lossless_empty),
                                subtitle = stringResource(R.string.compact_library_lossless_empty_hint),
                                actionLabel = if (!canReadLocal) stringResource(R.string.local_music_allow_access) else null,
                                onAction = if (!canReadLocal) onRequestLocalPermission else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.categoryTracks(
    songs: List<Song>,
    view: LibraryViewType,
    columns: Int,
    currentSong: Song?,
    isPlaying: Boolean,
    onSongClick: (List<Song>, Int) -> Unit,
    onSongLongPress: (Song) -> Unit,
) {
    val matches = playingRowMatcher(songs, currentSong)
    if (view == LibraryViewType.LIST) {
        itemsIndexed(songs, key = { index, song -> "cat:song:${song.videoId}:$index" }) { index, song ->
            val current = matches(song)
            Column {
                CompactTrackRow(
                    song = song,
                    isCurrent = current,
                    isPlaying = current && isPlaying,
                    onClick = { onSongClick(songs, index) },
                    onMoreClick = { onSongLongPress(song) },
                )
                if (index < songs.lastIndex) CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
            }
        }
    } else {
        items((songs.size + columns - 1) / columns, key = { "cat:trackGrid:$it" }) { row ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = CompactSpacing.PageMargin, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
            ) {
                repeat(columns) { column ->
                    val index = row * columns + column
                    val song = songs.getOrNull(index)
                    if (song == null) Spacer(Modifier.weight(1f))
                    else CompactSquareCard(
                        title = song.title,
                        subtitle = song.artist,
                        artworkUrl = song.thumbnailUrl,
                        badgeText = if (matches(song) && isPlaying) stringResource(R.string.now_playing) else null,
                        onClick = { onSongClick(songs, index) },
                        onLongPress = { onSongLongPress(song) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.categoryGridContent(
    view: LibraryViewType,
    items: List<ShelfItem>,
    columns: Int,
    isLoading: Boolean,
    errorMessage: String?,
    isCircular: Boolean,
    fallbackIcon: ImageVector,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onRetry: () -> Unit,
) {
    when {
        isLoading && items.isEmpty() -> {
            item(key = "cat:grid:loading") {
                CompactSkeletonRow(cardWidth = 156.dp, count = 2)
            }
        }
        errorMessage != null && items.isEmpty() -> {
            item(key = "cat:grid:error") {
                CompactEmptyCard(
                    title = errorMessage,
                    actionLabel = stringResource(R.string.try_again),
                    onAction = onRetry,
                )
            }
        }
        items.isEmpty() -> {
            item(key = "cat:grid:empty") {
                CompactEmptyCard(
                    title = stringResource(R.string.compact_library_empty_category),
                    subtitle = stringResource(R.string.compact_library_empty_category_hint),
                )
            }
        }
        view == LibraryViewType.LIST -> {
            itemsIndexed(items, key = { index, item -> "cat:list:$index:${item.browseId}" }) { index, item ->
                LibraryLocalGroupRow(
                    title = item.title,
                    subtitle = item.subtitle,
                    artworkUrl = item.thumbnailUrl,
                    fallbackIcon = fallbackIcon,
                    circular = isCircular,
                    onClick = { onItemClick(item) },
                    onLongPress = { onItemLongPress(item) },
                    showDivider = index < items.lastIndex,
                )
            }
        }
        else -> {
            val rows = items.chunked(columns)
            itemsIndexed(
                items = rows,
                key = { index, pair -> "cat:row:$index:${pair.first().browseId ?: pair.first().title}" },
            ) { _, pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CompactSpacing.PageMargin),
                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                ) {
                    pair.forEach { item ->
                        CompactSquareCard(
                            title = item.title,
                            subtitle = item.subtitle,
                            artworkUrl = item.thumbnailUrl,
                            isCircular = isCircular,
                            fallbackIcon = fallbackIcon,
                            onClick = { onItemClick(item) },
                            onLongPress = { onItemLongPress(item) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - pair.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Compact 2-column category grid for Library:
 * crimson accent icons, readable wrapping titles, tabular counts, and clean odd-row alignment.
 */
@Composable
private fun LibraryEditorialCategoryList(
    rows: List<LibraryCategoryRowEntry>,
    modifier: Modifier = Modifier,
) {
    val bgLuminance = MaterialTheme.colorScheme.background.luminance()
    val dark = bgLuminance < 0.5f
    val accent = if (dark) Color(0xFFFA2D48) else Color(0xFFE01E3A)
    val tileBg = if (dark) {
        Color(0xFF141416)
    } else if (bgLuminance > 0.9f) {
        Color(0xFFF2F2F5)
    } else {
        Color.White
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .testTag("library_editorial_category_list"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { entry ->
                    LibraryCategoryTile(
                        entry = entry,
                        accent = accent,
                        tileBg = tileBg,
                        shape = shape,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryCategoryTile(
    entry: LibraryCategoryRowEntry,
    accent: Color,
    tileBg: Color,
    shape: RoundedCornerShape,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(tileBg)
            .pressScale(pressedScale = 0.97f)
            .clickable(onClick = entry.onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                softWrap = true,
            )
            val countText = entry.countLabel ?: entry.count?.toString()
            if (countText != null) {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Square library card with an optional subtle source badge ("LOCAL" / "OFFLINE")
 * layered cleanly over the artwork corner without altering CompactSquareCard's signature.
 */
@Composable
private fun LibraryTaggedSquareCard(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    badgeText: String? = null,
    fallbackIcon: ImageVector = SfIcons.MusicNote,
    isCircular: Boolean = false,
) {
    Box(modifier = modifier) {
        CompactSquareCard(
            title = title,
            subtitle = subtitle,
            artworkUrl = artworkUrl,
            isCircular = isCircular,
            fallbackIcon = fallbackIcon,
            onClick = onClick,
            onLongPress = onLongPress,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!badgeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(CompactShapes.Pill)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.14f), CompactShapes.Pill)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badgeText.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CollectionTracks(
    tracks: List<Song>,
    play: (List<Song>, Int) -> Unit,
) {
    Spacer(Modifier.height(CompactSpacing.GutterSm))
    LazyRow(
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(tracks) { index, song ->
            CompactSquareCard(
                title = song.title,
                subtitle = song.artist,
                artworkUrl = song.thumbnailUrl,
                modifier = Modifier.width(124.dp),
                onClick = { play(tracks, index) },
            )
        }
    }
}

@Composable
private fun LibraryEmptyHint() {
    Text(
        stringResource(R.string.compact_library_empty_category),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin, vertical = 8.dp),
    )
}

@Composable
private fun LibraryShelf(
    title: String,
    entries: List<ShelfItem>,
    circular: Boolean,
    open: () -> Unit,
    onClick: (ShelfItem) -> Unit,
    onLongPress: (ShelfItem) -> Unit,
    empty: Boolean = true,
) {
    Spacer(Modifier.height(CompactSpacing.Section))
    CompactSectionHeader(title = title, showChevron = true, onActionClick = open)
    if (entries.isEmpty()) {
        if (empty) LibraryEmptyHint()
        return
    }
    Spacer(Modifier.height(CompactSpacing.GutterSm))
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
    ) {
        items(entries.take(8)) { entry ->
            CompactSquareCard(
                title = entry.title,
                subtitle = entry.subtitle,
                artworkUrl = entry.thumbnailUrl,
                isCircular = circular,
                modifier = Modifier.width(124.dp),
                onClick = { onClick(entry) },
                onLongPress = { onLongPress(entry) },
            )
        }
    }
}
