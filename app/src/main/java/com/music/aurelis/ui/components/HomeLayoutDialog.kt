package com.music.aurelis.ui.components

import com.music.aurelis.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.data.model.HomeLayout
import com.music.aurelis.data.model.HomeSectionPref
import com.music.aurelis.data.model.editableSections
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.ui.player.edgeScrollSpeed
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials

/** Build the same complete list for Settings, the header editor and Home. */
@Composable
internal fun homeSections(shelves: List<HomeSectionPref>): List<HomeSectionPref> {
    val hideRecent by AppSettings.hideRecents.collectAsStateWithLifecycle()
    val hideMixes by AppSettings.hideTopPicks.collectAsStateWithLifecycle()
    val shortcuts by AppSettings.homeSpeedDial.collectAsStateWithLifecycle()
    val hideMoods by AppSettings.hideHomeMoods.collectAsStateWithLifecycle()
    // The old artist shelf used its localized title as a key.
    val artistKey = HomeLayout.shelfKey(stringResource(R.string.compact_home_trending_top_artists))
    return listOf(
        HomeSectionPref(HomeLayout.SPEED_DIAL, stringResource(R.string.home_shortcuts), shortcuts),
        HomeSectionPref(HomeLayout.QUICK_PICKS, stringResource(R.string.compact_home_recommendations)),
        HomeSectionPref(HomeLayout.RECENTS, stringResource(R.string.compact_recently_played), !hideRecent),
        HomeSectionPref(HomeLayout.MIXES_REPLAY, stringResource(R.string.shelf_for_you), !hideMixes),
        HomeSectionPref(artistKey, stringResource(R.string.artists)),
        HomeSectionPref(HomeLayout.FIND_YOUR_MOOD, stringResource(R.string.find_your_mood), !hideMoods),
    ) + shelves
}

/**
 * The listener's Home order and visibility, in one card: tick a row to keep it
 * on Home, drag it by its handle to move it, and Reset puts the feed's own
 * order back with every row on.
 *
 * [sections] is the feed as it currently stands, in the feed's own order, so
 * the card can show rows the listener has never arranged and keep saved rows
 * that have disappeared for now (a shelf YouTube stopped serving) available to
 * switch back on.
 *
 * The row list is a plain [Column] inside a scroll cap rather than a lazy list:
 * the drag measures itself against a fixed row pitch, and a lazy list would
 * recycle the row being dragged out from under the finger.
 */
@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun HomeLayoutDialog(
    sections: List<HomeSectionPref>,
    hazeState: HazeState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val saved by AppSettings.homeLayout.collectAsStateWithLifecycle()
    val hideVideos by AppSettings.hideHomeVideos.collectAsStateWithLifecycle()
    val hideChips by AppSettings.hideHomeChips.collectAsStateWithLifecycle()
    val natural = homeSections(sections)
    val editable = saved.editableSections(natural)
    val shape = RoundedCornerShape(ALERT_CORNER)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SCRIM_COLOR)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            )
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = ALERT_WIDTH, max = 320.dp)
                .fillMaxWidth(0.88f)
                .liquidDialog(shape)
                .clip(shape)
                .then(
                    if (reduceDynamicBlur) {
                        Modifier.background(MaterialTheme.colorScheme.surface)
                    } else {
                        Modifier.optimizedHazeEffect(
                            state = hazeState,
                            style = HazeMaterials.regular(MaterialTheme.colorScheme.surface),
                        )
                    },
                )
                // Swallows the tap before it reaches the scrim behind.
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {},
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 19.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.customize_home),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.W600,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.customize_home_subtitle),
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }

            AlertRule()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                        val priorityKeys = when (hour) {
                            in 5..11 -> listOf(
                                HomeLayout.SPEED_DIAL,
                                HomeLayout.MIXES_REPLAY,
                                HomeLayout.QUICK_PICKS,
                                HomeLayout.RECENTS,
                            )
                            in 12..17 -> listOf(
                                HomeLayout.MIXES_REPLAY,
                                HomeLayout.QUICK_PICKS,
                                HomeLayout.RECENTS,
                                HomeLayout.SPEED_DIAL,
                            )
                            else -> listOf(
                                HomeLayout.RECENTS,
                                HomeLayout.MIXES_REPLAY,
                                HomeLayout.QUICK_PICKS,
                                HomeLayout.SPEED_DIAL,
                            )
                        }
                        val current = AppSettings.homeLayout.value.editableSections(natural)
                        val byKey = current.associateBy { it.key }
                        val prioritized = priorityKeys.mapNotNull { byKey[it] }
                        val prioritizedKeys = prioritized.mapTo(HashSet()) { it.key }
                        val remainder = current.filter { it.key !in prioritizedKeys }
                        AppSettings.setHomeLayout(HomeLayout(prioritized + remainder))
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.customize_home_ai_curate),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.W600,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.customize_home_ai_curate_subtitle),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            ReorderableHomeSectionList(
                modifier = Modifier.weight(1f, fill = false),
                order = editable,
                onReorder = { AppSettings.setHomeLayout(HomeLayout(it)) },
                onToggle = { section ->
                    // Read the whole list afresh: a reorder may have saved one
                    // since this row's callback was made.
                    val current = AppSettings.homeLayout.value.editableSections(natural)
                    AppSettings.setHomeLayout(
                        HomeLayout(
                            current.map { row ->
                                if (row.key == section.key) row.copy(visible = !row.visible) else row
                            },
                        ),
                    )
                },
            )

            AlertRule()
            AlertAction(
                label = stringResource(R.string.reset_to_default),
                emphasised = false,
                onClick = AppSettings::resetHomeLayout,
                enabled = !saved.isDefault || editable.any { !it.visible } || hideVideos || hideChips,
            )
            AlertRule()
            AlertAction(label = stringResource(R.string.done), emphasised = true, onClick = onDismiss)
        }
    }
}

@Composable
private fun ReorderableHomeSectionList(
    modifier: Modifier,
    order: List<HomeSectionPref>,
    onReorder: (List<HomeSectionPref>) -> Unit,
    onToggle: (HomeSectionPref) -> Unit,
) {
    val latestOrder by androidx.compose.runtime.rememberUpdatedState(order)
    val saveOrder by androidx.compose.runtime.rememberUpdatedState(onReorder)
    var liveOrder by remember { mutableStateOf(order) }
    var draggedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(order, draggedKey) {
        if (draggedKey == null) liveOrder = order
    }

    /** Distance the finger has covered since this gesture began, in pixels. */
    var totalDrag by remember { mutableStateOf(0f) }

    /** Which slot of [liveOrder] it began on. */
    var startIndex by remember { mutableStateOf(0) }

    // The row-to-row pitch, measured off the wrapper that holds the row and
    // its hairline, then frozen for the gesture so a relayout can't move the
    // boundaries the drag is measured against.
    var pitchPx by remember { mutableStateOf(0f) }
    var lockedPitchPx by remember { mutableStateOf(0f) }

    val scrollState = rememberScrollState()
    var viewportHeightPx by remember { mutableStateOf(0f) }
    val autoScroll = remember { HomeDragAutoScroll() }
    val density = LocalDensity.current
    val edgeZonePx = with(density) { HOME_EDGE_SCROLL_ZONE.toPx() }
    val edgeSpeedPx = with(density) { HOME_EDGE_SCROLL_SPEED.toPx() }

    fun advanceDrag(delta: Float) {
        val dragged = draggedKey ?: return
        val pitch = lockedPitchPx
        if (pitch <= 0f) return
        var index = liveOrder.indexOfFirst { it.key == dragged }
        if (index < 0) return

        totalDrag = (totalDrag + delta).coerceIn(
            -startIndex * pitch,
            (liveOrder.lastIndex - startIndex) * pitch,
        )

        while (true) {
            val travelled = totalDrag / pitch
            val moved = (index - startIndex).toFloat()
            if (travelled > moved + HOME_SWAP_THRESHOLD && index < liveOrder.lastIndex) {
                liveOrder = liveOrder.toMutableList().apply { add(index + 1, removeAt(index)) }
                index++
            } else if (travelled < moved - HOME_SWAP_THRESHOLD && index > 0) {
                liveOrder = liveOrder.toMutableList().apply { add(index - 1, removeAt(index)) }
                index--
            } else {
                break
            }
        }

        val top = startIndex * pitch + totalDrag - scrollState.value
        val speed = edgeScrollSpeed(
            top = top,
            bottom = top + pitch,
            viewportStart = 0,
            viewportEnd = viewportHeightPx.toInt(),
            zone = edgeZonePx,
            speed = edgeSpeedPx,
        )
        val blocked = when {
            speed < 0f -> index <= 0 || !scrollState.canScrollBackward
            speed > 0f -> index >= liveOrder.lastIndex || !scrollState.canScrollForward
            else -> true
        }
        autoScroll.setSpeed(if (blocked) 0f else speed)
    }

    LaunchedEffect(autoScroll.dir) {
        if (autoScroll.dir == 0) return@LaunchedEffect
        scrollState.scroll {
            var previous = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(1f / 30f)
                previous = now
                val scrolled = scrollBy(autoScroll.speed * seconds)
                if (scrolled == 0f) break
                advanceDrag(scrolled)
            }
        }
    }

    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val dynamicMaxHeight = (screenHeight * 0.42f).coerceIn(180.dp, HOME_SECTIONS_MAX_HEIGHT)

    Column(
        modifier = modifier
            .heightIn(max = dynamicMaxHeight)
            .clipToBounds()
            .onSizeChanged { viewportHeightPx = it.height.toFloat() }
            .verticalScroll(scrollState),
    ) {
        liveOrder.forEach { section ->
            // Keyed by the section, not the slot: a swap must carry the row's
            // gesture coroutine with it rather than rebuild it in place.
            key(section.key) {
                val dragging = section.key == draggedKey
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (dragging) 1f else 0f)
                        .onSizeChanged { pitchPx = it.height.toFloat() }
                        .graphicsLayer {
                            translationY = if (dragging) {
                                totalDrag - (liveOrder.indexOfFirst { it.key == section.key } - startIndex) * lockedPitchPx
                            } else {
                                0f
                            }
                        },
                ) {
                    AlertRule()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ACTION_HEIGHT)
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                onClick = { onToggle(section) },
                            )
                            .padding(start = 4.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragHandle,
                            contentDescription = stringResource(R.string.drag_to_reorder),
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                            modifier = Modifier
                                .size(48.dp)
                                // A constant key on purpose — see the note on
                                // the row's [key] above: only the handle's own
                                // identity should ever restart this gesture.
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = {
                                            draggedKey = section.key
                                            totalDrag = 0f
                                            startIndex = liveOrder.indexOfFirst { it.key == section.key }
                                            lockedPitchPx = pitchPx
                                            autoScroll.setSpeed(0f)
                                        },
                                        onDrag = { change, delta ->
                                            change.consume()
                                            advanceDrag(delta.y)
                                        },
                                        onDragEnd = {
                                            draggedKey = null
                                            totalDrag = 0f
                                            autoScroll.setSpeed(0f)
                                            val latest = latestOrder.associateBy { it.key }
                                            val moved = liveOrder.mapNotNull { latest[it.key] }
                                            saveOrder((moved + latestOrder).distinctBy { it.key })
                                        },
                                        onDragCancel = {
                                            draggedKey = null
                                            totalDrag = 0f
                                            autoScroll.setSpeed(0f)
                                            liveOrder = latestOrder
                                        },
                                    )
                                }
                                .padding(12.dp),
                        )
                        Text(
                            text = section.title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = if (section.visible) 1f else 0.5f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(10.dp))
                        if (section.visible) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.enabled),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** How far past a neighbour a row must be carried before the two trade places. */
private const val HOME_SWAP_THRESHOLD = 0.6f

/** How tall the row list may get before it scrolls inside the card. */
private val HOME_SECTIONS_MAX_HEIGHT = 340.dp

/** Held within this of either edge, the list scrolls itself while dragging. */
private val HOME_EDGE_SCROLL_ZONE = 28.dp
private val HOME_EDGE_SCROLL_SPEED = 220.dp

/**
 * Which way the card is auto-scrolling while a row is held near an edge, and
 * how fast. [dir] is state because it starts and stops the scroll loop; the
 * speed changes every frame and only that loop reads it.
 */
private class HomeDragAutoScroll {
    var dir by mutableIntStateOf(0)
        private set
    var speed: Float = 0f
        private set

    fun setSpeed(value: Float) {
        speed = value
        val next = when {
            value > 0f -> 1
            value < 0f -> -1
            else -> 0
        }
        if (dir != next) dir = next
    }
}
