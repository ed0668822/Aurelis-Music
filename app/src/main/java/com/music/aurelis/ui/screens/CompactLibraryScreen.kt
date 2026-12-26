// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import com.music.aurelis.ui.components.crimsonHeader
import android.Manifest
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import com.music.aurelis.data.OfflinePlaylists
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private const val DOWNLOAD_SHELF_MAX_ITEMS = 12
private val DOWNLOAD_CARD_WIDTH = 156.dp

/** Dedicated detail categories opened from the compact Library screen. */
enum class LibraryCategoryKind(val titleRes: Int) {
    PLAYLISTS(R.string.compact_library_playlists),
    ARTISTS(R.string.compact_library_artists),
    ALBUMS(R.string.compact_library_albums),
    SONGS(R.string.compact_library_songs),
    LOSSLESS(R.string.compact_library_lossless),
}

private data class LibraryCategoryRowEntry(
    val title: String,
    val icon: ImageVector,
    val count: Int,
    val onClick: () -> Unit,
    val countLabel: String? = null,
)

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
    onOpenCategory: (LibraryCategoryKind) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    onOpenReplay: () -> Unit,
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
    val offlinePlaylists by OfflinePlaylists.playlists.collectAsStateWithLifecycle()

    var editMenuOpen by remember { mutableStateOf(false) }
    var recentItemsAsList by rememberSaveable { mutableStateOf(false) }
    var scanTrigger by remember { mutableIntStateOf(0) }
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
    val pinnedShelfItems = remember(pinnedKeys, allPinnableItems) {
        if (pinnedKeys.isEmpty()) {
            emptyList()
        } else {
            val byKey = allPinnableItems.associateBy { it.browseId ?: it.videoId ?: it.title }
            pinnedKeys.mapNotNull { byKey[it] }.take(AppleMusicRedesignCoordinator.MAX_LOCAL_PINNED_ITEMS)
        }
    }
    var canReadLocal by remember(context) {
        mutableStateOf(LocalMediaRepository.hasStoragePermission(context))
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
        canReadLocal = granted || LocalMediaRepository.hasStoragePermission(context)
        if (canReadLocal) {
            scanTrigger++
            onRefresh()
        }
    }

    val deviceSongs by produceState<List<Song>>(
        initialValue = emptyList(),
        canReadLocal,
        scanTrigger,
        savedDownloads,
    ) {
        value = if (canReadLocal) {
            LocalMediaRepository.getLocalMusic(context)
        } else {
            emptyList()
        }
    }

    val downloadedSongs by produceState<List<Song>>(
        initialValue = emptyList(),
        savedDownloads,
        savedCollections,
        scanTrigger,
    ) {
        value = LocalMediaRepository.getDownloadedSongs(context)
    }

    val m3uPlaylists by produceState<List<LocalMediaRepository.LocalM3uPlaylist>>(
        initialValue = emptyList(),
        canReadLocal,
        deviceSongs,
        scanTrigger,
    ) {
        value = if (!canReadLocal || deviceSongs.isEmpty()) {
            emptyList()
        } else {
            LocalMediaRepository.scanM3uPlaylists(context, deviceSongs)
        }
    }

    val m3uPlaylistItems = m3uPlaylists.map { playlist ->
        ShelfItem(
            title = playlist.title,
            subtitle = stringResource(R.string.compact_library_m3u_subtitle, playlist.songs.size),
            thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl },
            videoId = null,
            browseId = playlist.browseId,
        )
    }

    val year = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val libraryTitle = stringResource(R.string.library)
    val libraryQueueSource = remember(libraryTitle) {
        QueueSource(libraryTitle, PlaybackSourceType.BROWSE, "local:all")
    }

    val libraryPage = (state as? UiState.Success)?.data
    val shelves = libraryPage?.shelves.orEmpty()
    val offlineLikedSongs = remember(offlinePlaylists) {
        offlinePlaylists.firstOrNull { it.isLiked }?.songs.orEmpty()
    }
    val localArtists = remember(deviceSongs) {
        LocalGroups.artistsOf("local:all", deviceSongs)
    }
    val unifiedLikedSongs = remember(libraryPage, offlineLikedSongs) {
        (offlineLikedSongs + libraryPage?.likedSongs.orEmpty())
            .distinctBy { it.videoId }
    }
    val unifiedPlaylists = remember(shelves, localPlaylistItems, m3uPlaylistItems, hiddenPlaylistIds) {
        val remotePlaylists = shelves
            .filter { it.title.contains("playlist", ignoreCase = true) }
            .flatMap { it.items }
            .filter { it.browseId == null || it.browseId !in hiddenPlaylistIds }
        (localPlaylistItems + m3uPlaylistItems + remotePlaylists)
            .distinctBy { it.browseId ?: it.title }
    }
    val allLibrarySongs = remember(unifiedLikedSongs, deviceSongs) {
        (deviceSongs + unifiedLikedSongs)
            .distinctBy { it.videoId }
    }
    val triggerScanOrPermission: () -> Unit = {
        if (canReadLocal) {
            scanTrigger++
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
    val sortedPlaylists = remember(unifiedPlaylists, librarySort) {
        sortPlaylistsForLibrary(unifiedPlaylists, librarySort)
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

    val bentoPlaylistCount = remember(shelves, localPlaylistItems, m3uPlaylistItems, hiddenPlaylistIds) {
        val remotePlaylists = shelves
            .filter { it.title.contains("playlist", ignoreCase = true) }
            .flatMap { it.items }
            .filter { it.browseId == null || it.browseId !in hiddenPlaylistIds }
        (remotePlaylists + localPlaylistItems + m3uPlaylistItems)
            .distinctBy { it.browseId ?: it.title }
            .size
    }
    val bentoAlbumCount = remember(shelves, localAlbums) {
        val remoteAlbums = shelves
            .filter { it.title.contains("album", ignoreCase = true) || it.title.contains("álbum", ignoreCase = true) }
            .flatMap { it.items }
        (remoteAlbums + localAlbums).distinctBy { it.browseId ?: it.title }.size
    }
    val bentoArtistCount = remember(shelves, localArtists) {
        val remoteArtists = shelves
            .filter { it.title.contains("artist", ignoreCase = true) || it.title.contains("artista", ignoreCase = true) }
            .flatMap { it.items }
        (remoteArtists.map { it.title.lowercase(Locale.ROOT) } + localArtists.map { it.title.lowercase(Locale.ROOT) })
            .distinct()
            .size
    }

    val playlistsLabel = stringResource(R.string.compact_library_playlists)
    val artistsLabel = stringResource(R.string.compact_library_artists)
    val albumsLabel = stringResource(R.string.compact_library_albums)
    val songsLabel = stringResource(R.string.compact_library_songs)
    val downloadsLabel = stringResource(R.string.downloads)

    val categoryRows = remember(
        playlistsLabel,
        artistsLabel,
        albumsLabel,
        songsLabel,
        downloadsLabel,
        bentoPlaylistCount,
        bentoArtistCount,
        bentoAlbumCount,
        allLibrarySongs.size,
        downloadsCountLabel,
        links,
    ) {
        buildList {
            add(LibraryCategoryRowEntry(playlistsLabel, Icons.Rounded.QueueMusic, bentoPlaylistCount, onClick = { onOpenCategory(LibraryCategoryKind.PLAYLISTS) }))
            add(LibraryCategoryRowEntry(artistsLabel, Icons.Rounded.Mic, bentoArtistCount, onClick = { onOpenCategory(LibraryCategoryKind.ARTISTS) }))
            add(LibraryCategoryRowEntry(albumsLabel, Icons.Rounded.Album, bentoAlbumCount, onClick = { onOpenCategory(LibraryCategoryKind.ALBUMS) }))
            add(LibraryCategoryRowEntry(songsLabel, Icons.Rounded.MusicNote, allLibrarySongs.size, onClick = { onOpenCategory(LibraryCategoryKind.SONGS) }))
            add(
                LibraryCategoryRowEntry(
                    downloadsLabel,
                    Icons.Rounded.DownloadForOffline,
                    downloadedSongs.size,
                    onOpenDownloads,
                    countLabel = downloadsCountLabel,
                ),
            )
            links.forEach { link ->
                add(LibraryCategoryRowEntry(link.item.title, link.icon, 0, onClick = { onShelfItemClick(link.item) }))
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = refreshing,
                state = pullState,
                onRefresh = {
                    if (canReadLocal) scanTrigger++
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
        ) {
            crimsonHeader("library:header") {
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
                            EditorialTonalIconButton(
                                icon = Icons.Rounded.Sync,
                                contentDescription = stringResource(R.string.compact_library_scan),
                                tint = headerAccent,
                                onClick = triggerScanOrPermission,
                                modifier = Modifier.testTag("library_scan_button"),
                            )
                            EditorialTonalIconButton(
                                icon = if (recentItemsAsList) Icons.Rounded.GridView else Icons.Rounded.ViewList,
                                contentDescription = stringResource(R.string.compact_library_change_view),
                                onClick = { recentItemsAsList = !recentItemsAsList },
                                modifier = Modifier.testTag("library_toggle_view"),
                            )
                            Box {
                                Box(
                                    modifier = Modifier
                                        .clip(CompactShapes.Pill)
                                        .background(headerAccent.copy(alpha = 0.13f))
                                        .pressScale()
                                        .clickable { editMenuOpen = true }
                                        .heightIn(min = 38.dp)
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
                                DropdownMenu(
                                    expanded = editMenuOpen,
                                    onDismissRequest = { editMenuOpen = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.new_playlist)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.PlaylistAdd,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        onClick = {
                                            editMenuOpen = false
                                            onNewPlaylist()
                                        },
                                    )
                                    val firstPinnable = allPinnableItems.firstOrNull { item ->
                                        val key = item.browseId ?: item.videoId ?: item.title
                                        key !in pinnedKeys
                                    }
                                    if (firstPinnable != null && pinnedKeys.size < AppleMusicRedesignCoordinator.MAX_LOCAL_PINNED_ITEMS) {
                                        DropdownMenuItem(
                                            text = { Text("${stringResource(R.string.pin)}: ${firstPinnable.title}") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.PushPin,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            },
                                            onClick = {
                                                editMenuOpen = false
                                                val key = firstPinnable.browseId ?: firstPinnable.videoId ?: firstPinnable.title
                                                toggleLocalPin(key)
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.import_spotify)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.LibraryAdd,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        onClick = {
                                            editMenuOpen = false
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
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                editMenuOpen = false
                                                onLibrarySortChange(option)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }

            if (offline) {
                item(key = "library:offline") {
                    Spacer(Modifier.height(CompactSpacing.GutterMd))
                    CompactOfflineBanner(message = stringResource(R.string.compact_offline_banner))
                }
            }

            // Pinned music elevated to the top of Library (max 6 local-only items)
            if (pinnedShelfItems.isNotEmpty()) {
                item(key = "library:pinned") {
                    Spacer(Modifier.height(CompactSpacing.GutterMd))
                    CompactSectionHeader(
                        title = stringResource(R.string.pinned),
                        leadingIcon = Icons.Rounded.PushPin,
                    )
                    Spacer(Modifier.height(CompactSpacing.GutterSm))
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
                                            onLongPress = { toggleLocalPin(pinKey) },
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
                                                imageVector = Icons.Rounded.PushPin,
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

            // Neutral category index + discrete Replay row
            item(key = "library:summary_controls") {
                Spacer(Modifier.height(CompactSpacing.GutterLg))
                LibraryEditorialCategoryList(rows = categoryRows)
                Spacer(Modifier.height(CompactSpacing.GutterMd))
                LibraryReplayRow(
                    year = year,
                    replaySummary = replaySummary,
                    onClick = onOpenReplay,
                    modifier = Modifier.testTag("library_replay_hero"),
                )
            }

            // Downloads shelf (only when downloads exist; max 5 items)
            if (downloadedSongs.isNotEmpty()) {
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
                                        fallbackIcon = Icons.Rounded.Album,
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
                                        fallbackIcon = Icons.Rounded.DownloadForOffline,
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

            // Every local album on the device (grid/list toggle)
            item(key = "library:local_albums_header") {
                Spacer(Modifier.height(CompactSpacing.Section))
                CompactSectionHeader(
                    title = stringResource(R.string.compact_library_local_music),
                    actionLabel = stringResource(R.string.show_all),
                    showChevron = true,
                    onActionClick = onOpenLocalMusic,
                )
                Spacer(Modifier.height(CompactSpacing.GutterMd))
            }

            if (deviceAlbums.isEmpty()) {
                item(key = "library:locally_added_empty") {
                    when {
                        !canReadLocal -> CompactEmptyCard(
                            title = stringResource(R.string.compact_library_local_storage_permission),
                            actionLabel = stringResource(R.string.local_music_allow_access),
                            onAction = triggerScanOrPermission,
                            icon = Icons.Rounded.Folder,
                        )
                        else -> CompactEmptyCard(
                            title = stringResource(R.string.library_empty),
                            subtitle = stringResource(R.string.compact_library_empty_category_hint),
                            actionLabel = stringResource(R.string.compact_library_scan),
                            onAction = triggerScanOrPermission,
                            icon = Icons.Rounded.MusicNote,
                        )
                    }
                }
            } else if (recentItemsAsList) {
                itemsIndexed(
                    items = deviceAlbums,
                    key = { index, item -> "library:local_row:${item.browseId ?: item.videoId ?: item.title}:$index" },
                ) { index, item ->
                    LibraryLocalGroupRow(
                        title = item.title,
                        subtitle = item.subtitle,
                        artworkUrl = item.thumbnailUrl,
                        fallbackIcon = Icons.Rounded.Album,
                        circular = false,
                        onClick = { onShelfItemClick(item) },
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
                                fallbackIcon = Icons.Rounded.Album,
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
    }
}

@Composable
private fun LibraryLocalGroupRow(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    fallbackIcon: ImageVector,
    circular: Boolean,
    onClick: () -> Unit,
    showDivider: Boolean,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .pressScale(pressedScale = 0.985f)
                .clickable(onClick = onClick)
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
                imageVector = Icons.Rounded.ChevronRight,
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

@Composable
private fun LibraryReplayRow(
    year: Int,
    replaySummary: ReplaySummary?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = when {
        replaySummary == null || !replaySummary.hasRecordedListening ->
            stringResource(R.string.compact_replay_start_listening)
        replaySummary.hours >= 1L ->
            stringResource(
                R.string.compact_replay_strip_stats,
                replaySummary.hours.toInt(),
                replaySummary.distinctArtists,
            )
        else ->
            stringResource(
                R.string.compact_replay_strip_minutes,
                ((replaySummary.totalMs.takeIf { it > 0L } ?: replaySummary.recordedMs) / 60_000L).toInt().coerceAtLeast(1),
                replaySummary.distinctArtists,
            )
    }

    // The arrow winds back once as the card appears; the system animator scale applies.
    var wound by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { wound = true }
    val spin by animateFloatAsState(
        targetValue = if (wound) 0f else 220f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "replayMarkSpin",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .pressScale(pressedScale = 0.985f)
            .clip(CompactShapes.Large)
            .background(Brush.linearGradient(listOf(Color(0xFF5C0716), Color(0xFFB80F2E), Color(0xFFE8274B))))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ReplayMark(spin = spin, modifier = Modifier.size(52.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .testTag("library_replay_strip"),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringResource(R.string.compact_replay_strip_title, year),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.84f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** A circular "play again" arrow around three equalizer bars. */
@Composable
private fun ReplayMark(spin: Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.075f
        val radius = size.minDimension / 2f - stroke * 1.5f
        rotate(-spin) {
            drawArc(
                color = Color.White,
                startAngle = -55f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val angle = Math.toRadians(245.0)
            val end = Offset(center.x + radius * cos(angle).toFloat(), center.y + radius * sin(angle).toFloat())
            val head = stroke * 1.7f
            val arrow = Path().apply {
                // Points along the direction of travel at the end of the arc.
                val tx = -sin(angle).toFloat()
                val ty = cos(angle).toFloat()
                val nx = cos(angle).toFloat()
                val ny = sin(angle).toFloat()
                moveTo(end.x + tx * head * 1.3f, end.y + ty * head * 1.3f)
                lineTo(end.x + nx * head, end.y + ny * head)
                lineTo(end.x - nx * head, end.y - ny * head)
                close()
            }
            drawPath(arrow, Color.White)
        }
        listOf(0.24f, 0.40f, 0.31f).forEachIndexed { index, fraction ->
            val x = center.x + (index - 1) * stroke * 2f
            val half = size.minDimension * fraction / 2f
            drawLine(
                color = Color.White,
                start = Offset(x, center.y - half),
                end = Offset(x, center.y + half),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}
@Composable
fun CompactLibraryCategoryScreen(
    kind: LibraryCategoryKind,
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
    val shelves = page?.shelves.orEmpty()
    val localSongs = deviceSongs.orEmpty()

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

    val m3uPlaylistItems = m3uPlaylists.map { playlist ->
        ShelfItem(
            title = playlist.title,
            subtitle = stringResource(R.string.compact_library_m3u_subtitle, playlist.songs.size),
            thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl },
            videoId = null,
            browseId = playlist.browseId,
        )
    }

    val playlistItems = remember(shelves, localPlaylistItems, m3uPlaylistItems, deviceItems, hiddenPlaylistIds) {
        val remote = shelves
            .filter { shelf ->
                val lower = shelf.title.lowercase()
                lower.contains("playlist") || lower.contains("lista")
            }
            .flatMap { it.items }
            .filter { it.browseId !in hiddenPlaylistIds }
        val downloadedPlaylists = deviceItems.filter { item ->
            item.browseId?.startsWith("local:download:") == true
        }
        (remote + localPlaylistItems + m3uPlaylistItems + downloadedPlaylists)
            .distinctBy { it.browseId ?: it.title }
    }

    val artistItems = remember(shelves, localSongs) {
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
        (remote + local).distinctBy { it.browseId ?: it.title.lowercase() }
    }

    val albumItems = remember(shelves, deviceItems, localSongs) {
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
        (remote + deviceItems + local).distinctBy { it.browseId ?: it.title.lowercase() }
    }

    val allSongs = remember(page, favoriteSongs, localSongs) {
        (page?.likedSongs.orEmpty() + favoriteSongs + localSongs)
            .distinctBy { it.videoId }
    }

    val losslessSongs = remember(localSongs) {
        localSongs.filter(LocalMediaRepository::isLossless)
    }

    val isTrackCategory = kind == LibraryCategoryKind.SONGS || kind == LibraryCategoryKind.LOSSLESS
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val gridColumns = editorialAdaptiveColumns(maxWidth = maxWidth, compactColumns = 2, maxColumns = 4)
        LazyColumn(
            contentPadding = contentPadding,
            verticalArrangement = if (isTrackCategory) Arrangement.Top else Arrangement.spacedBy(CompactSpacing.GutterMd),
            modifier = Modifier
                .fillMaxSize()
                .testTag("compact_library_category_${kind.name.lowercase()}"),
        ) {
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
                                icon = Icons.Rounded.PlaylistAdd,
                                onClick = onNewPlaylist,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("category_new_playlist_button"),
                            )
                            CategoryActionButton(
                                label = stringResource(R.string.import_spotify),
                                icon = Icons.Rounded.LibraryAdd,
                                onClick = onImportSpotifyPlaylist,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("category_import_spotify_button"),
                            )
                        }
                    }
                    categoryGridContent(
                        items = playlistItems,
                        columns = gridColumns,
                        isLoading = libraryState is UiState.Loading,
                        errorMessage = (libraryState as? UiState.Error)?.message,
                        isCircular = false,
                        fallbackIcon = Icons.Rounded.QueueMusic,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        onRetry = onRetry,
                    )
                }

                LibraryCategoryKind.ARTISTS -> {
                    categoryGridContent(
                        items = artistItems,
                        columns = gridColumns,
                        isLoading = libraryState is UiState.Loading,
                        errorMessage = (libraryState as? UiState.Error)?.message,
                        isCircular = true,
                        fallbackIcon = Icons.Rounded.Mic,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        onRetry = onRetry,
                    )
                }

                LibraryCategoryKind.ALBUMS -> {
                    categoryGridContent(
                        items = albumItems,
                        columns = gridColumns,
                        isLoading = libraryState is UiState.Loading,
                        errorMessage = (libraryState as? UiState.Error)?.message,
                        isCircular = false,
                        fallbackIcon = Icons.Rounded.Album,
                        onItemClick = onItemClick,
                        onItemLongPress = onItemLongPress,
                        onRetry = onRetry,
                    )
                }

                LibraryCategoryKind.SONGS -> {
                    item(key = "cat:songs:storage") {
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
                                imageVector = Icons.Rounded.Folder,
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
                                    imageVector = Icons.Rounded.ChevronRight,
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
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = { onSongClick(allSongs, 0) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_songs_play_button"),
                                )
                                CategoryActionButton(
                                    label = stringResource(R.string.shuffle),
                                    icon = Icons.Rounded.Shuffle,
                                    onClick = { onShuffleSongs(allSongs) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_songs_shuffle_button"),
                                )
                            }
                        }
                        val isCurrentRow = playingRowMatcher(allSongs, currentSong)
                        itemsIndexed(
                            items = allSongs,
                            key = { index, song -> "cat:song:${song.videoId}:$index" },
                        ) { index, song ->
                            val isCurrent = isCurrentRow(song)
                            Column {
                                CompactTrackRow(
                                    song = song,
                                    isCurrent = isCurrent,
                                    isPlaying = isCurrent && isPlaying,
                                    onClick = { onSongClick(allSongs, index) },
                                    onMoreClick = { onSongLongPress(song) },
                                )
                                if (index < allSongs.lastIndex) {
                                    CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                }
                            }
                        }
                    } else if (libraryState is UiState.Loading) {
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
                                    icon = Icons.Rounded.PlayArrow,
                                    onClick = { onSongClick(losslessSongs, 0) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_lossless_play_button"),
                                )
                                CategoryActionButton(
                                    label = stringResource(R.string.shuffle),
                                    icon = Icons.Rounded.Shuffle,
                                    onClick = { onShuffleSongs(losslessSongs) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("category_lossless_shuffle_button"),
                                )
                            }
                        }
                        val isCurrentRow = playingRowMatcher(losslessSongs, currentSong)
                        itemsIndexed(
                            items = losslessSongs,
                            key = { index, song -> "cat:lossless:${song.videoId}:$index" },
                        ) { index, song ->
                            val isCurrent = isCurrentRow(song)
                            Column {
                                CompactTrackRow(
                                    song = song,
                                    isCurrent = isCurrent,
                                    isPlaying = isCurrent && isPlaying,
                                    onClick = { onSongClick(losslessSongs, index) },
                                    onMoreClick = { onSongLongPress(song) },
                                )
                                if (index < losslessSongs.lastIndex) {
                                    CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                }
                            }
                        }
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

private fun androidx.compose.foundation.lazy.LazyListScope.categoryGridContent(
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
 * Neutral Apple Music–style category index for Library:
 * crisp AccentRed icons, title hierarchy, tabular item counts, and hairline inset dividers.
 */
@Composable
private fun LibraryEditorialCategoryList(
    rows: List<LibraryCategoryRowEntry>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CompactShapes.Large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CompactShapes.Large)
            .testTag("library_editorial_category_list"),
    ) {
        rows.forEachIndexed { index, entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .pressScale(pressedScale = 0.985f)
                    .clickable(onClick = entry.onClick)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = entry.icon,
                        contentDescription = null,
                        tint = AccentRed,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val countText = entry.countLabel ?: entry.count.takeIf { it > 0 }?.toString()
                if (countText != null) {
                    Text(
                        text = countText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(18.dp),
                )
            }
            if (index < rows.lastIndex) {
                CompactHairlineDivider(startInset = 56.dp)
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
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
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
