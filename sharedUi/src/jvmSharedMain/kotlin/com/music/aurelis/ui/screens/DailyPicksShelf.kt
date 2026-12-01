// SPDX-License-Identifier: LGPL-3.0-or-later
// Daily feed selection adapted from mornyeapp/Mornye, home_top_picks_provider.dart (af9a4d6).
package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.sharedui.resources.*
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.components.ShelfRow
import com.music.aurelis.ui.components.longPressMenuClickable
import com.music.aurelis.ui.icons.AurelisIcons
import java.time.LocalDate
import kotlin.random.Random
import org.jetbrains.compose.resources.stringResource

private val chartName = Regex("""\b(top \d+|charts?)\b""", RegexOption.IGNORE_CASE)

private fun dailyFeed(shelves: List<HomeShelf>, seed: Long): List<ShelfItem> {
    val candidates = shelves.filterNot { chartName.containsMatchIn(it.title) }.flatMap { it.items }
        .filter { it.videoId == null && !it.thumbnailUrl.isNullOrBlank() && !chartName.containsMatchIn(it.title) }
        .distinctBy { it.browseId }.sortedBy { it.browseId }
    val albums = candidates.filter { it.browseId?.startsWith("MPRE") == true }.shuffled(Random(seed))
    val playlists = candidates.filter { it.browseId?.startsWith("VL") == true }.shuffled(Random(seed))
    val albumCount = minOf(albums.size, maxOf(4, 9 - playlists.size), 9)
    val playlistCount = minOf(playlists.size, 9 - albumCount)
    return buildList {
        for (i in 0 until maxOf(albumCount, playlistCount)) {
            if (i < albumCount) add(albums[i])
            if (i < playlistCount) add(playlists[i])
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DailyPicksShelf(
    feed: List<HomeShelf>,
    library: List<HomeShelf>,
    favorites: List<Song>,
    play: (List<Song>, String) -> Unit,
    open: (ShelfItem, String) -> Unit,
    longPress: ((ShelfItem) -> Unit)?,
) {
    val day = LocalDate.now().toEpochDay()
    val owned = remember(library, day) {
        library.flatMap { it.items }.filter { it.browseId?.startsWith("MPRE") == true }
            .distinctBy { it.browseId }.sortedBy { it.browseId }.shuffled(Random(day)).take(4)
    }
    val cards = remember(feed, owned, day) { (owned + dailyFeed(feed, day)).distinctBy { it.browseId } }
    if (favorites.isEmpty() && cards.isEmpty()) return
    val heading = stringResource(Res.string.top_picks_for_you)
    val mix = stringResource(Res.string.daily_favorites_mix)
    val madeForYou = stringResource(Res.string.top_pick_made_for_you)
    val libraryLabel = stringResource(Res.string.shelf_from_your_library)
    val artists = remember(favorites) { favorites.map { it.artist }.filter { it.isNotBlank() }.distinct().take(3).joinToString(", ") }
    var expanded by remember { mutableStateOf(false) }

    Column(Modifier.padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = PAGE_GUTTER, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(heading, style = MaterialTheme.typography.titleLarge)
            Icon(AurelisIcons.ChevronRight, contentDescription = null, modifier = Modifier.padding(start = 6.dp).size(16.dp))
        }
        BoxWithConstraints {
            val width = (maxWidth * .77f).coerceAtMost(360.dp)
            ShelfRow(PaddingValues(horizontal = 12.dp), Arrangement.spacedBy(14.dp)) {
                if (favorites.isNotEmpty()) item(key = "favorites") {
                    DailyPickCard(width, mix, madeForYou, artists, null, true, { play(favorites, mix) }, null)
                }
                items(cards, key = { requireNotNull(it.browseId) }) { card ->
                    DailyPickCard(width, card.title, if (card in owned) libraryLabel else heading,
                        card.subtitle, card.thumbnailUrl, false, { open(card, heading) },
                        longPress?.let { action -> { action(card) } })
                }
            }
        }
    }
    if (expanded) ModalBottomSheet(onDismissRequest = { expanded = false }) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Text(heading, Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall) }
            if (favorites.isNotEmpty()) item {
                ListItem(headlineContent = { Text(mix) }, supportingContent = { Text(artists) },
                    leadingContent = { Icon(AurelisIcons.HeartFilled, null) },
                    modifier = Modifier.clickable {
                        expanded = false
                        play(favorites, mix)
                    })
            }
            items(cards, key = { requireNotNull(it.browseId) }) { card ->
                ListItem(headlineContent = { Text(card.title) }, supportingContent = { Text(card.subtitle) },
                    leadingContent = { AsyncImage(card.thumbnailUrl, null, Modifier.size(48.dp), contentScale = ContentScale.Crop) },
                    modifier = Modifier.clickable {
                        expanded = false
                        open(card, heading)
                    })
            }
        }
    }
}

@Composable
private fun DailyPickCard(
    width: Dp, title: String, category: String, subtitle: String,
    image: String?, mix: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?,
) {
    Box(Modifier.width(width).aspectRatio(.77f).clip(RoundedCornerShape(15.dp))
        .background(if (mix) Color(0xff513493) else Color(0xff303036))
        .longPressMenuClickable(onClick = onClick, onLongClick = onLongClick)) {
        if (mix) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xffba8cff), Color(0xff7350cb), Color(0xff26175e)))))
            Row(Modifier.align(Alignment.TopEnd).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AurelisIcons.MusicNote, null, Modifier.size(19.dp), tint = Color.White)
                Text("Aurelis", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Text(title, Modifier.align(Alignment.Center).padding(horizontal = 26.dp), color = Color.White,
                fontSize = 39.sp, lineHeight = 41.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        } else {
            AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = .9f)))))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(category, color = Color.White.copy(alpha = .86f), style = MaterialTheme.typography.labelMedium)
            if (!mix) Text(title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}
