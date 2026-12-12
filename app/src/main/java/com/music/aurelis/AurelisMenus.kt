// SPDX-FileCopyrightText: © 2026 Aurelis

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.music.aurelis

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.LibrarySort
import com.music.aurelis.data.settings.LibraryViewType
import com.music.aurelis.data.settings.LocalMusicSort
import com.music.aurelis.data.settings.SongSort
import com.music.aurelis.ui.components.BrowseTarget
import com.music.aurelis.ui.components.HeldContextMenu
import com.music.aurelis.ui.components.IosMenuPopover
import com.music.aurelis.ui.components.backdrop.backdrops.SnapshotBackdrop
import com.music.aurelis.ui.components.isGlassSupported
import com.music.aurelis.ui.components.lightweightLiquidGlass
import com.music.aurelis.ui.components.optimizedHazeEffect
import com.music.aurelis.ui.icons.AurelisIcons
import com.music.aurelis.ui.screens.localizedLabel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
import kotlinx.coroutines.delay




internal val OnboardingDismissEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

internal fun tween(durationMillis: Int) =
    androidx.compose.animation.core.tween<Float>(durationMillis)

@Composable
internal fun LibrarySort.localizedLabel(): String = when (this) {
    LibrarySort.DEFAULT -> stringResource(R.string.sort_default)
    LibrarySort.TITLE_ASC -> stringResource(R.string.sort_title_ascending)
    LibrarySort.TITLE_DESC -> stringResource(R.string.sort_title_descending)
}

/**
 * The track-list sort menu, styled after the account switcher: a full-screen
 * scrim to catch the dismissal tap, and the options on a frosted panel that
 * blurs the page behind it. Composed here in the main hierarchy rather than
 * as a popup window — which is exactly what lets the haze see the content it
 * is blurring.
 */
@Composable
internal fun FrostedSortMenu(
    hazeState: HazeState,
    selected: SongSort,
    onSelect: (SongSort) -> Unit,
    onFlipDateDirection: () -> Unit,
    onDismiss: () -> Unit,
) {
    FrostedMenuPanel(hazeState = hazeState, onDismiss = onDismiss) {
        // Date added is one row, Spotify-style: the arrow on it shows
        // the direction — up for newest first, down for oldest — and
        // tapping flips it, the rotation animating the flip. Up is
        // also where a fresh activation lands, newest first being the
        // point of the feature.
        val dateActive = selected == SongSort.DATE_ADDED_ASC ||
            selected == SongSort.DATE_ADDED_DESC
        val arrowRotation by animateFloatAsState(
            targetValue = if (selected == SongSort.DATE_ADDED_ASC) 180f else 0f,
            animationSpec = tween(durationMillis = 200),
            label = "dateAddedArrow",
        )
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onFlipDateDirection() }
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.sort_date_added_toggle),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            if (dateActive) {
                Icon(
                    Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.rotate(arrowRotation),
                )
            }
        }
        SongSort.entries
            .filter { it != SongSort.DATE_ADDED_ASC && it != SongSort.DATE_ADDED_DESC }
            .forEach { option ->
                FrostedMenuRow(
                    label = option.localizedLabel(),
                    checked = option == selected,
                    onClick = { onSelect(option) },
                )
            }
    }
}

/**
 * A device folder's menu, off the same button: list or grid for its tabs, then
 * its sort orders — the Files app's arrangement, view first and order under it.
 */
@Composable
internal fun FrostedFolderMenu(
    hazeState: HazeState,
    sort: LocalMusicSort,
    viewType: LibraryViewType,
    onSort: (LocalMusicSort) -> Unit,
    onToggleViewType: () -> Unit,
    onDismiss: () -> Unit,
    sortOptions: List<LocalMusicSort>,
) {
    FrostedMenuPanel(hazeState = hazeState, onDismiss = onDismiss) {
        val grid = viewType == LibraryViewType.GRID
        FrostedMenuRow(
            label = stringResource(if (grid) R.string.switch_to_list_view else R.string.switch_to_grid_view),
            checked = false,
            onClick = onToggleViewType,
            icon = if (grid) AurelisIcons.ListView else AurelisIcons.GridView,
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 4.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )
        sortOptions.forEach { option ->
            FrostedMenuRow(
                label = option.localizedLabel(),
                checked = option == sort,
                onClick = { onSort(option) },
            )
        }
    }
}

/** The scrim and frosted panel both top-bar menus are drawn on. */
@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
internal fun FrostedMenuPanel(
    hazeState: HazeState,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val shape = MaterialTheme.shapes.extraLarge
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = .48f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.TopEnd,
    ) {
        Surface(
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = shape,
            modifier = Modifier
                .padding(top = 56.dp, end = 20.dp)
                .width(IntrinsicSize.Max)
                .clip(shape)
                .then(
                    if (reduceDynamicBlur) {
                        Modifier.background(MaterialTheme.colorScheme.surface)
                    } else {
                        Modifier.optimizedHazeEffect(
                            state = hazeState,
                            style = HazeMaterials.thin(MaterialTheme.colorScheme.surface),
                        )
                    },
                )
                .clickable(onClick = {}),
        ) {
            Column(Modifier.padding(vertical = 8.dp), content = content)
        }
    }
}

@Composable
internal fun OfflineConnectionPill(glassEnabled: Boolean, reduceDynamicBlur: Boolean) {
    val shape = CircleShape
    val showLightweightGlass = glassEnabled && !reduceDynamicBlur
    val labelColor = if (showLightweightGlass) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    // This banner is drawn *inside* the page's layerBackdrop source.
    // Modifier.liquidGlass would sample that same layer from within itself and
    // may crash the renderer as soon as the network status turns offline.
    // The lightweight material keeps the glass tint, rim and highlights but
    // does not capture the backdrop, preventing a circular read on cold start
    // and during connectivity changes.
    Box(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .then(
                    if (showLightweightGlass) {
                        Modifier
                            .background(Color(0xD0161B25), shape)
                            .lightweightLiquidGlass(
                                shape = shape,
                                fallbackColor = Color(0xFF20252E),
                            )
                    } else {
                        Modifier.background(MaterialTheme.colorScheme.surfaceVariant, shape)
                    },
                )
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = labelColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.no_internet_connection),
                style = MaterialTheme.typography.labelLarge,
                color = labelColor,
            )
        }
    }
}

/**
 * An accessible destination choice with a subtle press animation. The entire row
 * is tappable; unlike a decorative chip, a disabled cloud choice cannot submit.
 */
@Composable
internal fun PlaylistDestinationOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "playlist-destination-press",
    )
    val shape = RoundedCornerShape(18.dp)
    val contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.40f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(contentColor.copy(alpha = if (enabled) 0.09f else 0.04f))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(contentColor.copy(alpha = 0.10f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = contentColor)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = contentColor)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.72f),
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.65f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** One option on a frosted menu: its label, and a tick or [icon] at the end. */
@Composable
internal fun FrostedMenuRow(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (checked) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        } else if (icon != null) {
            Spacer(Modifier.width(16.dp))
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun SongSort.localizedLabel(): String = when (this) {
    SongSort.DEFAULT -> stringResource(R.string.sort_default)
    SongSort.TITLE_ASC -> stringResource(R.string.sort_title_ascending)
    SongSort.TITLE_DESC -> stringResource(R.string.sort_title_descending)
    SongSort.DATE_ADDED_ASC -> stringResource(R.string.sort_date_added_oldest)
    SongSort.DATE_ADDED_DESC -> stringResource(R.string.sort_date_added)
}


@Composable
internal fun PageMenuBackdropSync(
    hasTrackMenu: Boolean,
    trackMenuHeld: Boolean,
    menuFromPlayer: Boolean,
    playerRaised: Boolean,
    hasBrowseMenu: Boolean,
    browseMenuHeld: Boolean,
    browseRenameInSheet: Boolean,
    reduceDynamicBlur: Boolean,
    pageBackdrop: SnapshotBackdrop,
) {
    val pageMenuUp =
        (hasTrackMenu && !trackMenuHeld && !(menuFromPlayer && playerRaised)) ||
            (hasBrowseMenu && !browseMenuHeld && !browseRenameInSheet)
    LaunchedEffect(pageMenuUp, reduceDynamicBlur) {
        if (pageMenuUp && !reduceDynamicBlur && isGlassSupported()) {
            pageBackdrop.capture()
        } else {
            delay(SNAPSHOT_RELEASE_DELAY_MS)
            pageBackdrop.release()
        }
    }
}

@Composable
internal fun TrackMenuHost(
    state: TrackMenuState,
    playerRaised: Boolean,
    pageBackdrop: SnapshotBackdrop,
    hazeState: HazeState,
    onOpenAlbum: (Song) -> Unit,
    content: @Composable (Song) -> Unit,
) {
    Isolated {
        HeldContextMenu(
            item = state.songActions.value,
            held = state.songMenuOrigin.value,
            hazeState = hazeState,
            onDismiss = { state.songActions.value = null },
            onPreviewClick = { song ->
                song.albumId?.let {
                    state.songActions.value = null
                    onOpenAlbum(song)
                }
            },
        ) { song -> content(song) }
        LaunchedEffect(playerRaised) {
            if (!playerRaised && state.menuFromPlayer.value) state.songActions.value = null
        }
        IosMenuPopover(
            item = state.songActions.value?.takeIf {
                state.songMenuOrigin.value == null &&
                    !(state.menuFromPlayer.value && playerRaised)
            },
            anchor = state.songMenuAnchor.value,
            onDismiss = { state.songActions.value = null },
            backdrop = pageBackdrop,
            hazeState = hazeState,
        ) { song -> content(song) }
        LaunchedEffect(state.songActions.value == null) {
            if (state.songActions.value == null) {
                state.songMenuOrigin.value = null
                state.songMenuAnchor.value = null
                state.menuFromHistory.value = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowseMenuHost(
    state: BrowseMenuState,
    pageBackdrop: SnapshotBackdrop,
    hazeState: HazeState,
    onOpenDetail: (BrowseTarget) -> Unit,
    content: @Composable (BrowseTarget) -> Unit,
) {
    Isolated {
        state.browseActions.value?.takeIf { state.browseRenameInSheet.value }?.let { target ->
            androidx.compose.material3.ModalBottomSheet(
                onDismissRequest = { state.browseActions.value = null },
                containerColor = MaterialTheme.colorScheme.background,
            ) { content(target) }
        }
        HeldContextMenu(
            item = state.browseActions.value,
            held = state.browseMenuOrigin.value,
            hazeState = hazeState,
            onDismiss = { state.browseActions.value = null },
            onPreviewClick = { target ->
                target.browseId?.let {
                    state.browseActions.value = null
                    onOpenDetail(target)
                }
            },
        ) { target -> content(target) }
        IosMenuPopover(
            item = state.browseActions.value?.takeIf {
                state.browseMenuOrigin.value == null && !state.browseRenameInSheet.value
            },
            anchor = state.browseMenuAnchor.value,
            onDismiss = { state.browseActions.value = null },
            backdrop = pageBackdrop,
            hazeState = hazeState,
        ) { target -> content(target) }
        LaunchedEffect(state.browseActions.value == null) {
            if (state.browseActions.value == null) {
                state.browseMenuOrigin.value = null
                state.browseMenuAnchor.value = null
                state.browseRenameInSheet.value = false
            }
        }
    }
}
