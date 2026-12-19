// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.music.aurelis.data.AppleArtistPhotos
import com.music.aurelis.data.LocalGroup
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.music.aurelis.data.LocalGroups
import com.music.aurelis.data.LocalMediaRepository
import com.music.aurelis.data.OfflinePlaylists
import com.music.aurelis.data.model.CARD_ART_PX
import com.music.aurelis.data.model.LibraryPage
import com.music.aurelis.data.model.PlaybackSourceType
import com.music.aurelis.data.model.ROW_ART_PX
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.UiState
import com.music.aurelis.data.model.playingRowMatcher
import com.music.aurelis.data.settings.LibrarySort
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.download.Downloads
import com.music.aurelis.localizedLabel
import com.music.aurelis.playback.BoundedQueuePlanner
import com.music.aurelis.playback.QueueShuffle
import com.music.aurelis.playback.QueueSource
import com.music.aurelis.playback.playBoundedContext
import com.music.aurelis.playback.playSongs
import com.music.aurelis.playback.rememberMediaController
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
import androidx.compose.animation.animateColorAsState
import com.music.aurelis.ui.components.compactTweenOrSnap
import com.music.aurelis.ui.components.pressScale
import com.music.aurelis.ui.components.rememberReducedMotion
import com.music.aurelis.ui.components.liquidGlassRim
import com.music.aurelis.ui.theme.AccentRed
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

private val LocalStorageSuccessGreen = Color(0xFF30D158)

private enum class LibrarySourceFilter {
    LOCAL,
    PLAYLISTS,
    DOWNLOADS,
}

private enum class LocalOrganizationTab {
    ALBUMS,
    ARTISTS,
    SONGS,
    FOLDERS,
}

/** Dedicated detail categories opened from the compact Library screen. */
enum class LibraryCategoryKind(val titleRes: Int) {
    PLAYLISTS(R.string.compact_library_playlists),
    ARTISTS(R.string.compact_library_artists),
    ALBUMS(R.string.compact_library_albums),
    SONGS(R.string.compact_library_songs),
    LOSSLESS(R.string.compact_library_lossless),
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
    var recentItemsAsList by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf(LibrarySourceFilter.LOCAL) }
    var localOrgTab by remember { mutableStateOf(LocalOrganizationTab.ALBUMS) }
    var scanTrigger by remember { mutableIntStateOf(0) }
    val localPinsPrefs = remember(context) {
        context.getSharedPreferences("aurelis_library_pins_local", android.content.Context.MODE_PRIVATE)
    }
    var pinnedKeys by remember(localPinsPrefs) {
        val raw = localPinsPrefs.getString("pinned_keys_v1", "").orEmpty()
        val parsed = raw.split("|").map { it.trim() }.filter { it.isNotEmpty() }.take(6)
        mutableStateOf(parsed)
    }
    val toggleLocalPin: (String) -> Unit = { key ->
        val updated = if (key in pinnedKeys) {
            pinnedKeys.filterNot { it == key }
        } else {
            (listOf(key) + pinnedKeys).distinct().take(6)
        }
        pinnedKeys = updated
        localPinsPrefs.edit().putString("pinned_keys_v1", updated.joinToString("|")).apply()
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
            pinnedKeys.mapNotNull { byKey[it] }.take(6)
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

    val localStorageBytes by produceState<Long?>(
        initialValue = null,
        canReadLocal,
        deviceSongs,
    ) {
        value = if (!canReadLocal || deviceSongs.isEmpty()) {
            0L
        } else {
            LocalMediaRepository.computeLocalStorageBytes(context, deviceSongs)
        }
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

    val localFolders = remember(deviceSongs) {
        LocalGroups.foldersOf("local:all", deviceSongs)
    }
    val localArtists = remember(deviceSongs) {
        LocalGroups.artistsOf("local:all", deviceSongs)
    }
    val localArtistPhotos by produceState<Map<String, String>>(
        initialValue = emptyMap(),
        localArtists,
    ) {
        if (localArtists.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        val resolved = LinkedHashMap<String, String>()
        val limiter = Semaphore(4)
        localArtists.chunked(8).forEach { batch ->
            val batchHits = coroutineScope {
                batch.map { artist ->
                    async {
                        limiter.withPermit {
                            val photo = AppleArtistPhotos.photoFor(artist.title) {
                                artist.songs.map { it.title }
                            }
                            photo?.let { artist.title to it }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            if (batchHits.isNotEmpty()) {
                batchHits.forEach { (name, url) -> resolved[name] = url }
                value = HashMap(resolved)
            }
        }
    }
    val localAlbumGroups = remember(deviceSongs) {
        LocalGroups.albumsOf("local:all", deviceSongs, emptyList())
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

    val storageBytes = localStorageBytes
    val storageSummaryText = when {
        !canReadLocal -> stringResource(R.string.compact_library_local_storage_permission)
        storageBytes != null && storageBytes > 0L -> stringResource(
            R.string.compact_library_local_storage_summary,
            deviceSongs.size,
            LocalMediaRepository.formatStorageSize(storageBytes),
        )
        else -> stringResource(
            R.string.compact_library_local_storage_no_size,
            deviceSongs.size,
        )
    }

    val triggerScanOrPermission: () -> Unit = {
        if (canReadLocal) {
            scanTrigger++
            onRefresh()
        } else {
            permissionLauncher.launch(mediaPermission)
        }
    }

    val playLibrarySongs: (Boolean) -> Unit = { shuffle ->
        if (allLibrarySongs.isNotEmpty()) {
            val c = controller
            if (c != null) {
                val startIndex = if (shuffle) {
                    QueueShuffle.enableForNextQueue()
                    allLibrarySongs.indices.random()
                } else {
                    0
                }
                coroutineScope.launch {
                    if (allLibrarySongs.size > BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT) {
                        c.playBoundedContext(allLibrarySongs, startIndex, libraryQueueSource, null)
                    } else {
                        c.playSongs(allLibrarySongs, startIndex)
                    }
                }
            } else {
                onOpenCategory(LibraryCategoryKind.SONGS)
            }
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

    val rawFilteredSavedSongs = remember(selectedFilter, downloadedSongs, deviceSongs, unifiedLikedSongs) {
        when (selectedFilter) {
            LibrarySourceFilter.LOCAL -> deviceSongs
            LibrarySourceFilter.PLAYLISTS -> unifiedLikedSongs
            LibrarySourceFilter.DOWNLOADS -> downloadedSongs
        }
    }
    val filteredSavedSongs = rememberIntelligentLibrarySongs(rawFilteredSavedSongs)

    val playSavedSongAt: (Int) -> Unit = { index ->
        if (index in filteredSavedSongs.indices) {
            val c = controller
            if (c != null) {
                coroutineScope.launch {
                    if (filteredSavedSongs.size > BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT) {
                        c.playBoundedContext(filteredSavedSongs, index, libraryQueueSource, null)
                    } else {
                        c.playSongs(filteredSavedSongs, index)
                    }
                }
            } else {
                onOpenCategory(LibraryCategoryKind.SONGS)
            }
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pullToRefresh(
                isRefreshing = refreshing,
                state = pullState,
                onRefresh = {
                    if (canReadLocal) scanTrigger++
                    onRefresh()
                },
            ),
    ) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.Top,
            modifier = Modifier
                .fillMaxSize()
                .testTag("compact_library_list"),
        ) {
            item(key = "library:header") {
                CompactPageHeader(
                    title = libraryTitle,
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = triggerScanOrPermission)
                                    .testTag("library_scan_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = stringResource(R.string.compact_library_scan),
                                    tint = AccentRed,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { recentItemsAsList = !recentItemsAsList }
                                    .testTag("library_toggle_view"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (recentItemsAsList) Icons.Rounded.GridView else Icons.Rounded.ViewList,
                                    contentDescription = stringResource(R.string.compact_library_change_view),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Box {
                                Box(
                                    modifier = Modifier
                                        .clip(CompactShapes.Small)
                                        .clickable { editMenuOpen = true }
                                        .heightIn(min = 40.dp)
                                        .padding(horizontal = CompactSpacing.GutterSm),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(R.string.compact_library_edit),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AccentRed,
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
                                                tint = AccentRed,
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
                                    if (firstPinnable != null && pinnedKeys.size < 6) {
                                        DropdownMenuItem(
                                            text = { Text("${stringResource(R.string.pin)}: ${firstPinnable.title}") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.PushPin,
                                                    contentDescription = null,
                                                    tint = AccentRed,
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
                                                tint = AccentRed,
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
                                                        tint = AccentRed,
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

            // Compact 3-tab source filter bar: Local | Playlists | Descargas (no FLAC/Lossless)
            item(key = "library:filters") {
                Spacer(Modifier.height(CompactSpacing.GutterMd))
                LibrarySegmentedFilterBar(
                    selected = selectedFilter,
                    onSelect = { selectedFilter = it },
                )
            }

            // Replay hero card replacing the old "Your Local Music" banner
            item(key = "library:summary_controls") {
                Spacer(Modifier.height(CompactSpacing.GutterLg))
                LibraryReplayHeroCard(
                    year = year,
                    replaySummary = replaySummary,
                    onClick = onOpenReplay,
                    modifier = Modifier.testTag("library_replay_hero"),
                )
                if (pinnedShelfItems.isNotEmpty()) {
                    Spacer(Modifier.height(CompactSpacing.GutterLg))
                    CompactSectionHeader(
                        title = stringResource(R.string.pinned),
                        leadingIcon = Icons.Rounded.PushPin,
                    )
                    Spacer(Modifier.height(CompactSpacing.GutterSm))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = CompactSpacing.PageMargin),
                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                        modifier = Modifier.testTag("library_pinned_row"),
                    ) {
                        items(
                            items = pinnedShelfItems,
                            key = { "pinned:${it.browseId ?: it.videoId ?: it.title}" },
                        ) { pinnedItem ->
                            val pinKey = pinnedItem.browseId ?: pinnedItem.videoId ?: pinnedItem.title
                            CompactSquareCard(
                                title = pinnedItem.title,
                                subtitle = pinnedItem.subtitle,
                                artworkUrl = pinnedItem.thumbnailUrl,
                                isCircular = pinnedItem.browseId?.startsWith("UC") == true,
                                onClick = { onShelfItemClick(pinnedItem) },
                                onLongPress = { toggleLocalPin(pinKey) },
                                modifier = Modifier.width(124.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(CompactSpacing.GutterMd))
                LibraryEditorialCategoryList(
                    playlistsCount = bentoPlaylistCount,
                    artistsCount = bentoArtistCount,
                    albumsCount = bentoAlbumCount,
                    songsCount = allLibrarySongs.size,
                    downloadsCount = downloadedSongs.size,
                    onPlaylists = { onOpenCategory(LibraryCategoryKind.PLAYLISTS) },
                    onArtists = { onOpenCategory(LibraryCategoryKind.ARTISTS) },
                    onAlbums = { onOpenCategory(LibraryCategoryKind.ALBUMS) },
                    onSongs = { onOpenCategory(LibraryCategoryKind.SONGS) },
                    onDownloads = onOpenDownloads,
                )
                Spacer(Modifier.height(CompactSpacing.GutterLg))
            }

            if (selectedFilter == LibrarySourceFilter.PLAYLISTS) {
                item(key = "library:playlists_header") {
                    CompactSectionHeader(
                        title = stringResource(R.string.compact_library_playlists),
                        actionLabel = stringResource(R.string.compact_library_new_short),
                        onActionClick = onNewPlaylist,
                    )
                    Spacer(Modifier.height(CompactSpacing.GutterMd))
                }

                // Quick row: Your Likes + New Playlist
                item(key = "library:playlists_quick_row") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CompactSpacing.PageMargin)
                            .padding(bottom = CompactSpacing.GutterMd),
                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFFD41E45), Color(0xFF4A0E23)),
                                    ),
                                )
                                .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                                .pressScale(pressedScale = 0.985f)
                                .clickable {
                                    if (unifiedLikedSongs.isNotEmpty()) {
                                        val c = controller
                                        if (c != null) {
                                            coroutineScope.launch {
                                                c.playSongs(unifiedLikedSongs, 0)
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.compact_library_unified_likes),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.compact_library_unified_likes_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.80f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = unifiedLikedSongs.size.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.92f),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                                .clickable(onClick = onNewPlaylist),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.new_playlist),
                                tint = AccentRed,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                if (sortedPlaylists.isEmpty()) {
                    item(key = "library:playlists_empty") {
                        CompactEmptyCard(
                            title = stringResource(R.string.compact_library_empty_category),
                            subtitle = stringResource(R.string.compact_library_empty_category_hint),
                            actionLabel = stringResource(R.string.new_playlist),
                            onAction = onNewPlaylist,
                        )
                    }
                } else if (recentItemsAsList) {
                    itemsIndexed(
                        items = sortedPlaylists,
                        key = { index, playlist -> "library:pl_list:${playlist.browseId ?: playlist.title}:$index" },
                    ) { index, playlist ->
                        LibraryLocalGroupRow(
                            title = playlist.title,
                            subtitle = playlist.subtitle,
                            artworkUrl = playlist.thumbnailUrl,
                            fallbackIcon = Icons.Rounded.QueueMusic,
                            circular = false,
                            onClick = { onShelfItemClick(playlist) },
                            showDivider = index < sortedPlaylists.lastIndex,
                        )
                    }
                } else {
                    val playlistRows = sortedPlaylists.chunked(3)
                    itemsIndexed(
                        items = playlistRows,
                        key = { index, pair -> "library:pl_grid:$index:${pair.first().browseId ?: pair.first().title}" },
                    ) { _, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = CompactSpacing.PageMargin)
                                .padding(bottom = CompactSpacing.GutterMd),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                        ) {
                            pair.forEach { playlist ->
                                LibraryTaggedSquareCard(
                                    title = playlist.title,
                                    subtitle = playlist.subtitle,
                                    artworkUrl = playlist.thumbnailUrl,
                                    badgeText = if (playlist.browseId?.startsWith("local:") == true) "LOCAL" else null,
                                    fallbackIcon = Icons.Rounded.QueueMusic,
                                    onClick = { onShelfItemClick(playlist) },
                                    onLongPress = { onShelfItemLongPress(playlist) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(3 - pair.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            } else if (selectedFilter == LibrarySourceFilter.DOWNLOADS) {
                item(key = "library:downloads_header") {
                    CompactSectionHeader(
                        title = stringResource(R.string.downloads),
                        actionLabel = stringResource(R.string.compact_see_all),
                        showChevron = true,
                        onActionClick = onOpenDownloads,
                    )
                    Spacer(Modifier.height(CompactSpacing.GutterSm))
                }
                if (downloadedSongs.isEmpty()) {
                    item(key = "library:downloads_empty") {
                        CompactEmptyCard(
                            title = stringResource(R.string.library_empty),
                            subtitle = stringResource(R.string.compact_library_empty_category_hint),
                        )
                    }
                } else {
                    val dlAlbums = downloadedSnapshot.albums
                    val dlStandalone = downloadedSnapshot.standaloneSongs
                    if (dlAlbums.isNotEmpty()) {
                        if (recentItemsAsList) {
                            itemsIndexed(
                                items = dlAlbums,
                                key = { index, group -> "library:dl_album_row:${group.browseId}:$index" },
                            ) { index, group ->
                                LibraryLocalGroupRow(
                                    title = group.title,
                                    subtitle = group.subtitle.ifBlank {
                                        stringResource(R.string.compact_library_folder_tracks_only, group.songs.size)
                                    },
                                    artworkUrl = group.thumbnailUrl,
                                    fallbackIcon = Icons.Rounded.Album,
                                    circular = false,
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
                                    showDivider = index < dlAlbums.lastIndex,
                                )
                            }
                        } else {
                            val dlAlbumRows = dlAlbums.chunked(3)
                            itemsIndexed(
                                items = dlAlbumRows,
                                key = { index, pair -> "library:dl_album_grid:$index:${pair.first().browseId}" },
                            ) { _, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = CompactSpacing.PageMargin)
                                        .padding(bottom = CompactSpacing.GutterMd),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                ) {
                                    pair.forEach { group ->
                                        LibraryTaggedSquareCard(
                                            title = group.title,
                                            subtitle = group.subtitle.ifBlank {
                                                stringResource(R.string.compact_library_folder_tracks_only, group.songs.size)
                                            },
                                            artworkUrl = group.thumbnailUrl,
                                            badgeText = "OFFLINE",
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
                                            onLongPress = {},
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - pair.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }

                    if (dlStandalone.isNotEmpty()) {
                        if (dlAlbums.isNotEmpty()) {
                            item(key = "library:downloads_singles_header") {
                                Spacer(Modifier.height(CompactSpacing.GutterLg))
                                CompactSectionHeader(
                                    title = stringResource(R.string.downloaded_songs),
                                )
                                Spacer(Modifier.height(CompactSpacing.GutterSm))
                            }
                        }
                        if (recentItemsAsList) {
                            itemsIndexed(
                                items = dlStandalone.take(80),
                                key = { index, song -> "library:dl_song_row:${song.videoId}:$index" },
                            ) { index, song ->
                                val playIdx = downloadedSongs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
                                Column {
                                    CompactTrackRow(
                                        song = song,
                                        onClick = { playSavedSongAt(playIdx) },
                                        onMoreClick = {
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
                                    )
                                    if (index < minOf(dlStandalone.size, 80) - 1) {
                                        CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                    }
                                }
                            }
                        } else {
                            val singleRows = dlStandalone.take(80).chunked(3)
                            itemsIndexed(
                                items = singleRows,
                                key = { index, pair -> "library:dl_song_grid:$index:${pair.first().videoId}" },
                            ) { _, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = CompactSpacing.PageMargin)
                                        .padding(bottom = CompactSpacing.GutterMd),
                                    horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                ) {
                                    pair.forEach { song ->
                                        val playIdx = downloadedSongs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
                                        LibraryTaggedSquareCard(
                                            title = song.title,
                                            subtitle = song.artist,
                                            artworkUrl = song.thumbnailUrl,
                                            badgeText = "OFFLINE",
                                            fallbackIcon = Icons.Rounded.DownloadForOffline,
                                            onClick = { playSavedSongAt(playIdx) },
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
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - pair.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            } else if (selectedFilter == LibrarySourceFilter.LOCAL) {
                // Local music organized by bar: Álbumes (default) | Artistas | Canciones | Carpetas
                item(key = "library:local_org_header") {
                    Column(
                        modifier = Modifier.padding(bottom = CompactSpacing.GutterMd),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = CompactSpacing.PageMargin)
                                .testTag("library_local_org_bar"),
                            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                        ) {
                            val orgTabs = listOf(
                                LocalOrganizationTab.ALBUMS to stringResource(R.string.compact_library_albums),
                                LocalOrganizationTab.ARTISTS to stringResource(R.string.compact_library_artists),
                                LocalOrganizationTab.SONGS to stringResource(R.string.compact_library_songs),
                                LocalOrganizationTab.FOLDERS to stringResource(R.string.compact_library_folders),
                            )
                            val reducedMotion = rememberReducedMotion()
                            orgTabs.forEach { (tab, label) ->
                                val active = tab == localOrgTab
                                val pillBg by animateColorAsState(
                                    targetValue = if (active) AccentRed else MaterialTheme.colorScheme.surface,
                                    animationSpec = compactTweenOrSnap(180, reducedMotion),
                                    label = "libOrgBg",
                                )
                                val pillFg by animateColorAsState(
                                    targetValue = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    animationSpec = compactTweenOrSnap(180, reducedMotion),
                                    label = "libOrgFg",
                                )
                                Box(
                                    modifier = Modifier
                                        .pressScale()
                                        .clip(CircleShape)
                                        .background(pillBg)
                                        .then(
                                            if (!active) {
                                                Modifier.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable { localOrgTab = tab }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                        .testTag("library_org_${tab.name.lowercase()}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = pillFg,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                if (!canReadLocal) {
                    item(key = "library:local_permission") {
                        CompactEmptyCard(
                            title = stringResource(R.string.compact_library_local_storage_permission),
                            actionLabel = stringResource(R.string.local_music_allow_access),
                            onAction = triggerScanOrPermission,
                        )
                    }
                } else if (deviceSongs.isEmpty()) {
                    item(key = "library:local_empty") {
                        CompactEmptyCard(
                            title = stringResource(R.string.library_empty),
                            subtitle = stringResource(R.string.compact_library_empty_category_hint),
                            actionLabel = stringResource(R.string.compact_library_scan),
                            onAction = triggerScanOrPermission,
                        )
                    }
                } else {
                    when (localOrgTab) {
                        LocalOrganizationTab.ALBUMS -> {
                            val sortedAlbums = when (librarySort) {
                                LibrarySort.TITLE_ASC -> localAlbumGroups.sortedBy { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.TITLE_DESC -> localAlbumGroups.sortedByDescending { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.DEFAULT -> localAlbumGroups
                            }
                            if (recentItemsAsList) {
                                itemsIndexed(
                                    items = sortedAlbums,
                                    key = { index, group -> "library:album:${group.browseId}:$index" },
                                ) { index, group ->
                                    LibraryLocalGroupRow(
                                        title = group.title,
                                        subtitle = group.subtitle.ifBlank {
                                            stringResource(R.string.compact_library_folder_tracks_only, group.songs.size)
                                        },
                                        artworkUrl = group.thumbnailUrl,
                                        fallbackIcon = Icons.Rounded.Album,
                                        circular = false,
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
                                        showDivider = index < sortedAlbums.lastIndex,
                                    )
                                }
                            } else {
                                val rows = sortedAlbums.chunked(3)
                                itemsIndexed(
                                    items = rows,
                                    key = { index, pair -> "library:album_grid:$index:${pair.first().browseId}" },
                                ) { _, pair ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = CompactSpacing.PageMargin)
                                            .padding(bottom = CompactSpacing.GutterMd),
                                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    ) {
                                        pair.forEach { group ->
                                            LibraryTaggedSquareCard(
                                                title = group.title,
                                                subtitle = group.subtitle,
                                                artworkUrl = group.thumbnailUrl,
                                                badgeText = "LOCAL",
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
                                                onLongPress = {},
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(3 - pair.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }

                        LocalOrganizationTab.ARTISTS -> {
                            val sortedArtists = when (librarySort) {
                                LibrarySort.TITLE_ASC -> localArtists.sortedBy { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.TITLE_DESC -> localArtists.sortedByDescending { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.DEFAULT -> localArtists.sortedByDescending { it.songs.size }
                            }
                            if (recentItemsAsList) {
                                itemsIndexed(
                                    items = sortedArtists,
                                    key = { index, group -> "library:artist:${group.browseId}:$index" },
                                ) { index, group ->
                                    val resolvedArt = localArtistPhotos[group.title]
                                        ?: group.thumbnailUrl
                                        ?: group.songs.firstNotNullOfOrNull { it.thumbnailUrl }
                                    LibraryLocalGroupRow(
                                        title = group.title,
                                        subtitle = stringResource(R.string.compact_library_folder_tracks_only, group.songs.size),
                                        artworkUrl = resolvedArt,
                                        fallbackIcon = Icons.Rounded.Mic,
                                        circular = true,
                                        onClick = {
                                            onShelfItemClick(
                                                ShelfItem(
                                                    title = group.title,
                                                    subtitle = group.subtitle,
                                                    thumbnailUrl = resolvedArt,
                                                    videoId = null,
                                                    browseId = group.browseId,
                                                ),
                                            )
                                        },
                                        showDivider = index < sortedArtists.lastIndex,
                                    )
                                }
                            } else {
                                val artistRows = sortedArtists.chunked(3)
                                itemsIndexed(
                                    items = artistRows,
                                    key = { index, pair -> "library:artist_grid:$index:${pair.first().browseId}" },
                                ) { _, pair ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = CompactSpacing.PageMargin)
                                            .padding(bottom = CompactSpacing.GutterMd),
                                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    ) {
                                        pair.forEach { group ->
                                            val resolvedArt = localArtistPhotos[group.title]
                                                ?: group.thumbnailUrl
                                                ?: group.songs.firstNotNullOfOrNull { it.thumbnailUrl }
                                            CompactSquareCard(
                                                title = group.title,
                                                subtitle = stringResource(R.string.compact_library_folder_tracks_only, group.songs.size),
                                                artworkUrl = resolvedArt,
                                                isCircular = true,
                                                fallbackIcon = Icons.Rounded.Mic,
                                                onClick = {
                                                    onShelfItemClick(
                                                        ShelfItem(
                                                            title = group.title,
                                                            subtitle = group.subtitle,
                                                            thumbnailUrl = resolvedArt,
                                                            videoId = null,
                                                            browseId = group.browseId,
                                                        ),
                                                    )
                                                },
                                                onLongPress = {},
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(3 - pair.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }

                        LocalOrganizationTab.SONGS -> {
                            val sortedSongs = when (librarySort) {
                                LibrarySort.TITLE_ASC -> deviceSongs.sortedBy { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.TITLE_DESC -> deviceSongs.sortedByDescending { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.DEFAULT -> deviceSongs
                            }
                            if (!recentItemsAsList) {
                                val songRows = sortedSongs.take(120).chunked(3)
                                itemsIndexed(
                                    items = songRows,
                                    key = { rowIndex, row -> "library:local_song_grid:$rowIndex:${row.firstOrNull()?.videoId}" },
                                ) { rowIndex, row ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = CompactSpacing.PageMargin)
                                            .padding(bottom = CompactSpacing.GutterMd),
                                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    ) {
                                        row.forEachIndexed { colIndex, song ->
                                            val songIndex = rowIndex * 3 + colIndex
                                            LibraryTaggedSquareCard(
                                                title = song.title,
                                                subtitle = song.artist,
                                                artworkUrl = song.thumbnailUrl,
                                                badgeText = "LOCAL",
                                                onClick = {
                                                    val c = controller
                                                    if (c != null) {
                                                        coroutineScope.launch {
                                                            if (sortedSongs.size > BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT) {
                                                                c.playBoundedContext(sortedSongs, songIndex, libraryQueueSource, null)
                                                            } else {
                                                                c.playSongs(sortedSongs, songIndex)
                                                            }
                                                        }
                                                    }
                                                },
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
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = sortedSongs.take(120),
                                    key = { index, song -> "library:local_song:${song.videoId}:$index" },
                                ) { index, song ->
                                    Column {
                                        CompactTrackRow(
                                            song = song,
                                            onClick = {
                                                val c = controller
                                                if (c != null) {
                                                    coroutineScope.launch {
                                                        if (sortedSongs.size > BoundedQueuePlanner.MAX_PHYSICAL_CONTEXT) {
                                                            c.playBoundedContext(sortedSongs, index, libraryQueueSource, null)
                                                        } else {
                                                            c.playSongs(sortedSongs, index)
                                                        }
                                                    }
                                                }
                                            },
                                            onMoreClick = {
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
                                        )
                                        if (index < minOf(sortedSongs.size, 120) - 1) {
                                            CompactHairlineDivider(startInset = CompactSpacing.TrackDividerInset)
                                        }
                                    }
                                }
                            }
                        }

                        LocalOrganizationTab.FOLDERS -> {
                            val sortedFolders = when (librarySort) {
                                LibrarySort.TITLE_ASC -> localFolders.sortedBy { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.TITLE_DESC -> localFolders.sortedByDescending { it.title.lowercase(Locale.ROOT) }
                                LibrarySort.DEFAULT -> localFolders
                            }
                            if (recentItemsAsList) {
                                itemsIndexed(
                                    items = sortedFolders,
                                    key = { index, group -> "library:folder:${group.browseId}:$index" },
                                ) { index, group ->
                                    LibraryLocalGroupRow(
                                        title = group.title,
                                        subtitle = stringResource(R.string.compact_library_folder_tracks_only, group.songs.size),
                                        artworkUrl = group.thumbnailUrl,
                                        fallbackIcon = Icons.Rounded.Folder,
                                        circular = false,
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
                                        showDivider = index < sortedFolders.lastIndex,
                                    )
                                }
                            } else {
                                val folderRows = sortedFolders.chunked(3)
                                itemsIndexed(
                                    items = folderRows,
                                    key = { index, pair -> "library:folder_grid:$index:${pair.first().browseId}" },
                                ) { _, pair ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = CompactSpacing.PageMargin)
                                            .padding(bottom = CompactSpacing.GutterMd),
                                        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
                                    ) {
                                        pair.forEach { group ->
                                            LibraryTaggedSquareCard(
                                                title = group.title,
                                                subtitle = stringResource(R.string.compact_library_folder_tracks_only, group.songs.size),
                                                artworkUrl = group.thumbnailUrl,
                                                badgeText = "LOCAL",
                                                fallbackIcon = Icons.Rounded.Folder,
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
                                                onLongPress = {},
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(3 - pair.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibrarySegmentedFilterBar(
    selected: LibrarySourceFilter,
    onSelect: (LibrarySourceFilter) -> Unit,
) {
    val tabs = listOf(
        LibrarySourceFilter.LOCAL to stringResource(R.string.compact_library_segment_local),
        LibrarySourceFilter.PLAYLISTS to stringResource(R.string.compact_library_playlists),
        LibrarySourceFilter.DOWNLOADS to stringResource(R.string.downloads),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
            .liquidGlassRim(CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val reducedMotion = rememberReducedMotion()
        tabs.forEach { (filter, label) ->
            val active = filter == selected
            val segBg by animateColorAsState(
                targetValue = if (active) AccentRed else Color.Transparent,
                animationSpec = compactTweenOrSnap(180, reducedMotion),
                label = "libSegBg",
            )
            val segFg by animateColorAsState(
                targetValue = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = compactTweenOrSnap(180, reducedMotion),
                label = "libSegFg",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pressScale()
                    .clip(CircleShape)
                    .background(segBg)
                    .clickable { onSelect(filter) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = segFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
private fun LibraryReplayHeroCard(
    year: Int,
    replaySummary: ReplaySummary?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = when {
        replaySummary == null || replaySummary.totalPlays == 0 ->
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
                replaySummary.minutes.toInt().coerceAtLeast(1),
                replaySummary.distinctArtists,
            )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CompactShapes.ExtraLarge)
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFFE61E4D).copy(alpha = 0.88f),
                        Color(0xFF5E0F28).copy(alpha = 0.90f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    ),
                ),
            )
            .liquidGlassRim(CompactShapes.ExtraLarge)
            .pressScale(pressedScale = 0.985f)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.compact_replay_strip_title, year),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun LibraryLocalCollectionCard(
    songs: List<Song>,
    storageSummary: String,
    losslessCount: Int,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CompactShapes.Large)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
            .liquidGlassRim(CompactShapes.Large)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("library_local_storage_strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompactArtworkBox(
            artworkUrl = songs.firstOrNull()?.thumbnailUrl,
            contentDescription = songs.firstOrNull()?.title,
            modifier = Modifier.size(44.dp),
            shape = CompactShapes.Default,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.compact_library_local_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (losslessCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(LocalStorageSuccessGreen.copy(alpha = 0.14f))
                            .border(0.5.dp, LocalStorageSuccessGreen.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.compact_library_flac_badge, losslessCount),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = LocalStorageSuccessGreen,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                text = storageSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("library_local_storage_summary"),
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .pressScale()
                .clip(CircleShape)
                .background(if (canPlay) AccentRed else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
                .clickable(enabled = canPlay, onClick = onPlay)
                .testTag("library_play_all_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = stringResource(R.string.play),
                tint = if (canPlay) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .pressScale()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f))
                .liquidGlassRim(CircleShape)
                .clickable(enabled = canPlay, onClick = onShuffle)
                .testTag("library_shuffle_all_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = stringResource(R.string.shuffle),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun LibraryBentoCategoryGrid(
    songsCount: Int,
    playlistsCount: Int,
    albumsCount: Int,
    artistsCount: Int,
    onSongs: () -> Unit,
    onPlaylists: () -> Unit,
    onAlbums: () -> Unit,
    onArtists: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin),
        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
        ) {
            LibraryBentoTile(
                title = stringResource(R.string.compact_library_songs),
                count = songsCount,
                icon = Icons.Rounded.MusicNote,
                iconTint = AccentRed,
                onClick = onSongs,
                modifier = Modifier.weight(1f),
            )
            LibraryBentoTile(
                title = stringResource(R.string.compact_library_playlists_m3u),
                count = playlistsCount,
                icon = Icons.Rounded.QueueMusic,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onPlaylists,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
        ) {
            LibraryBentoTile(
                title = stringResource(R.string.compact_library_albums),
                count = albumsCount,
                icon = Icons.Rounded.Album,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onAlbums,
                modifier = Modifier.weight(1f),
            )
            LibraryBentoTile(
                title = stringResource(R.string.compact_library_artists),
                count = artistsCount,
                icon = Icons.Rounded.Mic,
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onArtists,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LibraryBentoTile(
    title: String,
    count: Int,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .pressScale(pressedScale = 0.975f)
            .clip(CompactShapes.Large)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
            .liquidGlassRim(CompactShapes.Large)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
    }
}

@Composable
private fun LibraryQuickSourcesStrip(
    links: List<LibraryLink>,
    replayYear: Int,
    onOpenLink: (LibraryLink) -> Unit,
    onOpenReplay: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = CompactSpacing.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        links.forEach { link ->
            Row(
                modifier = Modifier
                    .pressScale()
                    .clip(CompactShapes.Pill)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                    .liquidGlassRim(CompactShapes.Pill)
                    .clickable { onOpenLink(link) }
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = link.icon,
                    contentDescription = null,
                    tint = LocalStorageSuccessGreen,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = link.item.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }

        // Compact Aurelis Replay chip with Liquid Glass crimson aurora
        Row(
            modifier = Modifier
                .pressScale()
                .clip(CompactShapes.Pill)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xFFC81D46).copy(alpha = 0.58f),
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.76f),
                        ),
                    ),
                )
                .liquidGlassRim(CompactShapes.Pill)
                .clickable(onClick = onOpenReplay)
                .padding(horizontal = 13.dp, vertical = 9.dp)
                .testTag("library_replay_strip"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = AccentRed,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.compact_replay_strip_title, replayYear),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }

        Row(
            modifier = Modifier
                .pressScale()
                .clip(CompactShapes.Pill)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                .liquidGlassRim(CompactShapes.Pill)
                .clickable(onClick = onOpenFolders)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.compact_library_folders),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }

        Row(
            modifier = Modifier
                .pressScale()
                .clip(CompactShapes.Pill)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                .liquidGlassRim(CompactShapes.Pill)
                .clickable(onClick = onOpenDownloads)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.DownloadForOffline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.downloads),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LibrarySectionHeading(
    title: String,
    onSeeAll: () -> Unit,
) {
    CompactSectionHeader(
        title = title,
        actionLabel = stringResource(R.string.compact_library_view_all),
        showChevron = true,
        onActionClick = onSeeAll,
    )
}

@Composable
private fun LibraryFolderShelf(
    folders: List<LocalGroup>,
    canReadLocal: Boolean,
    onOpenAll: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenFolder: (LocalGroup) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd)) {
        LibrarySectionHeading(
            title = stringResource(R.string.compact_library_device_folders),
            onSeeAll = onOpenAll,
        )
        if (!canReadLocal) {
            CompactEmptyCard(
                title = stringResource(R.string.compact_library_grant_local_title),
                subtitle = stringResource(R.string.compact_library_grant_local_subtitle),
                actionLabel = stringResource(R.string.compact_library_scan),
                onAction = onRequestPermission,
                modifier = Modifier.padding(horizontal = CompactSpacing.PageMargin),
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = CompactSpacing.PageMargin),
                horizontalArrangement = Arrangement.spacedBy(CompactSpacing.GutterMd),
            ) {
                folders.take(8).forEach { folder ->
                    val formats = folder.songs
                        .mapNotNull(LocalMediaRepository::audioFormatLabel)
                        .distinct()
                        .take(2)
                        .joinToString(" / ")
                    Column(
                        modifier = Modifier
                            .width(160.dp)
                            .pressScale(pressedScale = 0.975f)
                            .clip(CompactShapes.Medium)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                            .liquidGlassRim(CompactShapes.Medium)
                            .clickable { onOpenFolder(folder) }
                            .padding(CompactSpacing.GutterMd),
                        verticalArrangement = Arrangement.spacedBy(CompactSpacing.GutterSm),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = AccentRed,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = formats.ifBlank { "LOCAL" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = folder.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(
                                R.string.compact_library_folder_tracks_only,
                                folder.songs.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dedicated detail view opened from the Library category rows
 * (`Playlists`, `Artistas`, `Álbumes`, `Canciones`, `Audio Lossless / FLAC`) displaying real data.
 */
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
    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = if (isTrackCategory) Arrangement.Top else Arrangement.spacedBy(CompactSpacing.GutterMd),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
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
                            filled = true,
                            onClick = onNewPlaylist,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("category_new_playlist_button"),
                        )
                        CategoryActionButton(
                            label = stringResource(R.string.import_spotify),
                            icon = Icons.Rounded.LibraryAdd,
                            filled = false,
                            onClick = onImportSpotifyPlaylist,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("category_import_spotify_button"),
                        )
                    }
                }
                categoryGridContent(
                    items = playlistItems,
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
                                filled = true,
                                onClick = { onSongClick(allSongs, 0) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("category_songs_play_button"),
                            )
                            CategoryActionButton(
                                label = stringResource(R.string.shuffle),
                                icon = Icons.Rounded.Shuffle,
                                filled = false,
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
                                filled = true,
                                onClick = { onSongClick(losslessSongs, 0) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("category_lossless_play_button"),
                            )
                            CategoryActionButton(
                                label = stringResource(R.string.shuffle),
                                icon = Icons.Rounded.Shuffle,
                                filled = false,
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

private fun androidx.compose.foundation.lazy.LazyListScope.categoryGridContent(
    items: List<ShelfItem>,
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
            val rows = items.chunked(3)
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
                    repeat(3 - pair.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryActionButton(
    label: String,
    icon: ImageVector,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val bgColor = if (filled) AccentRed else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    val contentColor = if (filled) Color.White else AccentRed
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale()
            .clip(CompactShapes.Medium)
            .background(bgColor)
            .then(
                if (!filled) {
                    Modifier.liquidGlassRim(CompactShapes.Medium)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = CompactSpacing.GutterMd, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(CompactSpacing.GutterSm))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Apple Music–inspired editorial category index for Library:
 * Aurelis Crimson icons, crisp title hierarchy, tabular item counts, and hairline inset dividers.
 */
@Composable
private fun LibraryEditorialCategoryList(
    playlistsCount: Int,
    artistsCount: Int,
    albumsCount: Int,
    songsCount: Int,
    downloadsCount: Int,
    onPlaylists: () -> Unit,
    onArtists: () -> Unit,
    onAlbums: () -> Unit,
    onSongs: () -> Unit,
    onDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = listOf(
        Triple(stringResource(R.string.compact_library_playlists), Icons.Rounded.QueueMusic, playlistsCount to onPlaylists),
        Triple(stringResource(R.string.compact_library_artists), Icons.Rounded.Mic, artistsCount to onArtists),
        Triple(stringResource(R.string.compact_library_albums), Icons.Rounded.Album, albumsCount to onAlbums),
        Triple(stringResource(R.string.compact_library_songs), Icons.Rounded.MusicNote, songsCount to onSongs),
        Triple(stringResource(R.string.downloads), Icons.Rounded.DownloadForOffline, downloadsCount to onDownloads),
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CompactSpacing.PageMargin)
            .clip(CompactShapes.Large)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
            .liquidGlassRim(CompactShapes.Large)
            .testTag("library_editorial_category_list"),
    ) {
        rows.forEachIndexed { index, (title, icon, countAction) ->
            val (count, onClick) = countAction
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .pressScale(pressedScale = 0.985f)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentRed.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = AccentRed,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (count > 0) {
                    Text(
                        text = count.toString(),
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
 * layered cleanly over the artwork bottom-start corner without altering CompactSquareCard's signature.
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
) {
    Box(modifier = modifier) {
        CompactSquareCard(
            title = title,
            subtitle = subtitle,
            artworkUrl = artworkUrl,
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
