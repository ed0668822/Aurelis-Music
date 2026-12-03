// SPDX-License-Identifier: LGPL-3.0-or-later
// Daily feed selection adapted from mornyeapp/Mornye, home_top_picks_provider.dart (af9a4d6).
package com.music.aurelis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.aurelis.data.model.HomeShelf
import com.music.aurelis.data.model.ShelfItem
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.model.TopPickMood
import com.music.aurelis.sharedui.resources.*
import com.music.aurelis.ui.components.PAGE_GUTTER
import com.music.aurelis.ui.components.ShelfRow
import com.music.aurelis.ui.components.longPressMenuClickable
import com.music.aurelis.ui.icons.AurelisIcons
import com.music.aurelis.ui.theme.rememberArtworkPalette
import java.time.LocalDate
import kotlin.random.Random
import org.jetbrains.compose.resources.stringResource

private val chartName = Regex("""\b(top \d+|charts?)\b""", RegexOption.IGNORE_CASE)
private val PickShape = RoundedCornerShape(20.dp)

/** Ordered listening preferences; calculated on-device by the Android host. */
data class DailyPicksTaste(
    val artists: List<String> = emptyList(),
    val albums: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val genreMixes: Map<String, List<Song>> = emptyMap(),
    val intelligenceMix: List<Song> = emptyList(),
    val localMoodMixes: Map<TopPickMood, List<Song>> = emptyMap(),
    val localSimilar: Pair<Song, List<Song>>? = null,
    val artistMixes: Map<String, List<Song>> = emptyMap(),
)

private data class DailyPicks(
    val libraryAlbums: List<ShelfItem>,
    val releases: List<ShelfItem>,
    val feedAlbums: List<ShelfItem>,
    val playlists: List<ShelfItem>,
) {
    val provider = byTurns(feedAlbums, playlists)
    val featured = byTurns(byTurns(libraryAlbums, releases.take(3)), provider)
}

private fun byTurns(first: List<ShelfItem>, second: List<ShelfItem>): List<ShelfItem> =
    buildList(first.size + second.size) {
        for (index in 0 until maxOf(first.size, second.size)) {
            first.getOrNull(index)?.let(::add)
            second.getOrNull(index)?.let(::add)
        }
    }

private fun buildDailyPicks(
    feed: List<HomeShelf>,
    library: List<HomeShelf>,
    newReleaseShelves: List<HomeShelf>,
    localAlbums: List<ShelfItem>,
    day: Long,
    taste: DailyPicksTaste,
): DailyPicks {
    val savedAlbums = library.flatMap { it.items }.filter { it.browseId?.startsWith("MPRE") == true }
    val ownedIds = (localAlbums + savedAlbums).mapTo(hashSetOf()) { it.browseId }
    val shelfContext = feed.flatMap { shelf -> shelf.items.map { it.browseId to (shelf.title + " " + shelf.subtitle) } }
        .groupBy({ it.first }, { it.second }).mapValues { (_, titles) -> titles.joinToString(" ") }
    fun ranked(items: List<ShelfItem>): List<ShelfItem> = items
        .filter { !it.browseId.isNullOrBlank() }.distinctBy { it.browseId }
        .sortedBy { it.browseId }.shuffled(Random(day))
        .map { it to dailyPickAffinity(it, shelfContext[it.browseId].orEmpty(), taste) }
        .sortedByDescending { it.second }.map { it.first }
    val owned = ranked(localAlbums + savedAlbums).take(3)
    val releases = ranked(newReleaseShelves.flatMap(HomeShelf::items)
        .filter { item -> item.browseId?.startsWith("MPRE") == true && item.browseId !in ownedIds })
    val releaseIds = releases.mapTo(hashSetOf()) { it.browseId }
    val candidates = feed.asSequence().filterNot { chartName.containsMatchIn(it.title) }
        .flatMap { it.items.asSequence() }
        .filter { item ->
            item.videoId == null && item.browseId !in ownedIds && item.browseId !in releaseIds &&
                !item.thumbnailUrl.isNullOrBlank() && !chartName.containsMatchIn(item.title)
        }.toList()
    val albums = ranked(candidates.filter { it.browseId?.startsWith("MPRE") == true })
    val playlists = ranked(candidates.filter { it.browseId?.startsWith("VL") == true })
    val albumCount = minOf(albums.size, maxOf(4, 9 - playlists.size))
    return DailyPicks(owned, releases, albums.take(albumCount), playlists.take(9 - albumCount))
}

private val tasteWords = Regex("[^\\p{L}\\p{N}]+")
private fun tasteKey(text: String): String = text.lowercase(java.util.Locale.ROOT)
    .replace(tasteWords, " ").trim()

/** Match complete words (not arbitrary substrings), weighting long-term rank. */
internal fun dailyPickAffinity(item: ShelfItem, context: String, taste: DailyPicksTaste): Int {
    val title = tasteKey(item.title)
    val description = " " + tasteKey(item.title + " " + item.subtitle + " " + context) + " "
    fun matches(name: String): Boolean {
        val key = tasteKey(name)
        return key.length >= 2 && description.contains(" " + key + " ")
    }
    val artistScore = taste.artists.take(24).mapIndexed { index, artist ->
        if (matches(artist)) 72 - index * 2 else 0
    }.maxOrNull() ?: 0
    val genreScore = taste.genres.take(12).mapIndexed { index, genre ->
        if (matches(genre)) 60 - index * 3 else 0
    }.maxOrNull() ?: 0
    val albumScore = taste.albums.take(24).mapIndexed { index, album ->
        if (title.isNotBlank() && title == tasteKey(album)) 90 - index * 2 else 0
    }.maxOrNull() ?: 0
    return artistScore + genreScore + albumScore
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DailyPicksShelf(
    feed: List<HomeShelf>,
    library: List<HomeShelf>,
    newReleaseShelves: List<HomeShelf>,
    localAlbums: List<ShelfItem>,
    favorites: List<Song>,
    taste: DailyPicksTaste,
    play: (List<Song>, String) -> Unit,
    onOpenPick: (ShelfItem, String) -> Unit,
    longPress: ((ShelfItem) -> Unit)?,
    intelligenceMixTitle: String?,
    playIntelligence: ((List<Song>, String) -> Unit)?,
    playMood: ((TopPickMood, String) -> Unit)?,
    online: Boolean,
) {
    val day = LocalDate.now().toEpochDay()
    val picks = remember(feed, library, newReleaseShelves, localAlbums, day, taste, online) {
        buildDailyPicks(
            feed.takeIf { online }.orEmpty(),
            library.takeIf { online }.orEmpty(),
            newReleaseShelves.takeIf { online }.orEmpty(),
            localAlbums, day, taste,
        )
    }
    val favoriteMix = remember(favorites, online) { favorites.availableForPicks(online) }
    val intelligenceMix = remember(taste.intelligenceMix, online) { taste.intelligenceMix.availableForPicks(online) }
    val genreMixes = remember(taste.genreMixes, online) {
        taste.genreMixes.mapValues { it.value.availableForPicks(online) }.filterValues { it.size >= 3 }
    }
    val artistMixes = remember(taste.artistMixes, online) {
        taste.artistMixes.mapValues { it.value.availableForPicks(online) }.filterValues { it.size >= 3 }
    }
    val localSimilar = taste.localSimilar
    val localMoods = taste.localMoodMixes
    val showIntelligence = intelligenceMixTitle != null && playIntelligence != null && intelligenceMix.isNotEmpty()
    if (favoriteMix.isEmpty() && picks.featured.isEmpty() && genreMixes.isEmpty() &&
        artistMixes.isEmpty() && !showIntelligence && playMood == null && localSimilar == null && localMoods.isEmpty()
    ) return

    val sectionTitle = stringResource(Res.string.top_picks_for_you)
    val showAll = stringResource(Res.string.show_all)
    val mix = stringResource(Res.string.daily_favorites_mix)
    val madeForYou = stringResource(Res.string.top_pick_made_for_you)
    val libraryLabel = stringResource(Res.string.shelf_from_your_library)
    val playlistLabel = stringResource(Res.string.playlist_action)
    val albumLabel = stringResource(Res.string.top_pick_album)
    val artists = remember(favoriteMix) {
        favoriteMix.asSequence().map { it.artist }.filter { it.isNotBlank() }.distinct().take(3).joinToString(", ")
    }
    val releaseLabel = stringResource(Res.string.shelf_new_releases)
    var expanded by rememberSaveable { mutableStateOf(false) }
    var allReleases by rememberSaveable { mutableStateOf(false) }

    val collectionCard: @Composable (ShelfItem, Dp) -> Unit = { card, width ->
        val onClick = {
            allReleases = false
            expanded = false
            onOpenPick(card, sectionTitle)
        }
        val onLongClick = longPress?.let { action ->
            {
                allReleases = false
                expanded = false
                action(card)
            }
        }
        if (card.browseId?.startsWith("VL") == true && card.thumbnailUrl.isNullOrBlank()) {
            PickBanner(width, card.title, playlistLabel, card.subtitle, card.browseId.hashCode(), onClick, onLongClick)
        } else {
            val label = when {
                card in picks.libraryAlbums -> libraryLabel
                card in picks.releases -> releaseLabel
                card.browseId?.startsWith("VL") == true -> playlistLabel
                else -> albumLabel
            }
            AlbumPickCard(width, card, label, onClick, onLongClick)
        }
    }
    val mixCard: (@Composable (Dp) -> Unit)? = if (favoriteMix.isNotEmpty()) {
        { width ->
            PickBanner(width, mix, madeForYou, artists, 0, onClick = {
                expanded = false
                play(favoriteMix, mix)
            })
        }
    } else null

    val genreCards: List<@Composable (Dp) -> Unit> = genreMixes.map { (genre, songs) ->
        val label: @Composable (Dp) -> Unit = { width ->
            val artistsInMix = remember(songs) {
                songs.map(Song::artist).filter { it.isNotBlank() }.distinct().take(3).joinToString(", ")
            }
            PickBanner(width, genre, madeForYou, artistsInMix, genre.hashCode(), onClick = {
                expanded = false
                play(songs, genre)
            })
        }
        label
    }
    val intelligenceCard: (@Composable (Dp) -> Unit)? = if (showIntelligence) {
        { width ->
            val label = requireNotNull(intelligenceMixTitle)
            val mixArtists = remember(intelligenceMix) {
                intelligenceMix.map(Song::artist).filter { it.isNotBlank() }.distinct().take(3).joinToString(", ")
            }
            PickBanner(width, label, madeForYou, mixArtists, label.hashCode(), onClick = {
                expanded = false
                playIntelligence?.invoke(intelligenceMix, label)
            })
        }
    } else null
    val moodCard: (@Composable (Dp) -> Unit)? = if (playMood != null || localMoods.isNotEmpty()) {
        { width ->
            val moods = localMoods.keys.toList().ifEmpty { TopPickMood.entries.filter { it.isCoreMood } }
            val mood = moods[Math.floorMod(day, moods.size.toLong()).toInt()]
            val label = stringResource(mood.titleRes())
            PickBanner(width, label, madeForYou, "", mood.ordinal, onClick = {
                expanded = false
                val localQueue = localMoods[mood]
                if (localQueue != null) play(localQueue, label) else playMood?.invoke(mood, label)
            })
        }
    } else null
    val similarCard: (@Composable (Dp) -> Unit)? = localSimilar?.let { (seed, tracks) ->
        { width ->
            val label = stringResource(Res.string.shelf_similar_to, seed.title)
            PickBanner(width, label, libraryLabel, "", seed.videoId.hashCode(), onClick = {
                expanded = false
                play(tracks, label)
            })
        }
    }
    val artistCards: List<@Composable (Dp) -> Unit> = artistMixes.map { (artist, tracks) ->
        val card: @Composable (Dp) -> Unit = { width ->
            val label = stringResource(Res.string.top_pick_featuring, artist)
            PickBanner(width, artist, label, "", artist.hashCode(), onClick = {
                expanded = false
                play(tracks, artist)
            })
        }
        card
    }
    val mixCards = listOfNotNull(intelligenceCard, similarCard, mixCard) + genreCards + artistCards + listOfNotNull(moodCard)

    Column(Modifier.padding(bottom = 24.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = showAll, role = Role.Button) { expanded = true }
                .padding(horizontal = PAGE_GUTTER, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(sectionTitle, Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(showAll, style = MaterialTheme.typography.labelMedium)
            Icon(AurelisIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PicksRow(picks.featured, mixCards, collectionCard)
    }

    if (expanded) ModalBottomSheet(
        onDismissRequest = {
            if (allReleases) allReleases = false else expanded = false
        },
        sheetMaxWidth = 720.dp,
    ) {
        key(allReleases) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item {
                    Text(if (allReleases) releaseLabel else sectionTitle,
                        Modifier.padding(horizontal = PAGE_GUTTER).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                if (allReleases) {
                    item {
                        TextButton(onClick = { allReleases = false }, modifier = Modifier.padding(horizontal = PAGE_GUTTER)) {
                            Text(sectionTitle)
                        }
                    }
                    items(picks.releases, key = { requireNotNull(it.browseId) }) { release ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER)) {
                            collectionCard(release, 240.dp)
                        }
                    }
                } else {
                    if (mixCards.isNotEmpty()) item {
                        Text(madeForYou, Modifier.padding(horizontal = PAGE_GUTTER).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium)
                        PicksRow(emptyList(), mixCards, collectionCard)
                    }
                    if (picks.libraryAlbums.isNotEmpty()) item {
                        PicksGroup(libraryLabel, picks.libraryAlbums, collectionCard)
                    }
                    if (picks.releases.isNotEmpty()) item {
                        PicksGroup(releaseLabel, picks.releases.take(6), collectionCard) { allReleases = true }
                    }
                    if (picks.provider.isNotEmpty()) item {
                        PicksGroup("YouTube Music", picks.provider, collectionCard)
                    }
                }
            }
        }
    }
}

private fun List<Song>.availableForPicks(online: Boolean): List<Song> =
    if (online) this else filter { !it.localUri.isNullOrBlank() }

@Composable
private fun PicksGroup(
    title: String,
    cards: List<ShelfItem>,
    card: @Composable (ShelfItem, Dp) -> Unit,
    onShowAll: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PAGE_GUTTER),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (onShowAll != null) TextButton(onClick = onShowAll) {
                Text(stringResource(Res.string.show_all))
            }
        }
        PicksRow(cards, mixes = emptyList(), card = card)
    }
}

@Composable
private fun PicksRow(
    cards: List<ShelfItem>,
    mixes: List<@Composable (Dp) -> Unit>,
    card: @Composable (ShelfItem, Dp) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = ((maxWidth - PAGE_GUTTER * 2) * 0.84f).coerceIn(1.dp, 290.dp)
        ShelfRow(PaddingValues(horizontal = PAGE_GUTTER), Arrangement.spacedBy(12.dp)) {
            items(mixes.size, key = { "taste-mix-$it" }) { index -> mixes[index](width) }
            items(cards.size, key = { requireNotNull(cards[it].browseId) }) { index ->
                card(cards[index], width)
            }
        }
    }
}

@Composable
private fun PickBanner(
    width: Dp,
    title: String,
    category: String,
    subtitle: String,
    seed: Int,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val palette = bannerPalettes[Math.floorMod(seed, bannerPalettes.size)]
    Box(
        Modifier.width(width).aspectRatio(0.75f).clip(PickShape)
            .background(palette.base)
            .drawWithCache {
                val upper = Brush.radialGradient(listOf(palette.upper, Color.Transparent),
                    center = Offset(size.width * 0.15f, size.height * 0.18f), radius = size.width)
                val lower = Brush.radialGradient(listOf(palette.lower, Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 0.65f), radius = size.width * 0.9f)
                val shade = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.54f))
                onDrawBehind {
                    drawRect(upper)
                    drawRect(lower)
                    drawRect(shade)
                }
            }
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(Modifier.fillMaxSize().padding(18.dp)) {
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AurelisIcons.MusicNote, contentDescription = null,
                    modifier = Modifier.size(17.dp), tint = Color.White)
                Text("Aurelis", style = MaterialTheme.typography.labelLarge, color = Color.White,
                    fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(title, style = MaterialTheme.typography.headlineLarge, color = Color.White,
                    textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, maxLines = 3,
                    overflow = TextOverflow.Ellipsis)
            }
            PickCategory(category)
            PickSubtitle(subtitle)
        }
    }
}

@Composable
private fun AlbumPickCard(
    width: Dp,
    card: ShelfItem,
    category: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val palette = rememberArtworkPalette(card.thumbnailUrl, dark = true)
    val base = if (card.thumbnailUrl.isNullOrBlank()) Color(0xFF283044) else palette.wash
    Box(
        Modifier.width(width).aspectRatio(0.75f).clip(PickShape)
            .background(base)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).align(Alignment.TopCenter),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AurelisIcons.MusicNote, contentDescription = null,
                modifier = Modifier.size(64.dp), tint = Color.White.copy(alpha = 0.36f))
            AsyncImage(card.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.46f to Color.Transparent,
                    0.73f to base,
                    1f to Color(0xFF111219),
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            PickCategory(category)
            Text(card.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            PickSubtitle(card.subtitle)
        }
    }
}

@Composable
private fun PickCategory(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.84f),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PickSubtitle(text: String) {
    if (text.isNotBlank()) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private data class BannerPalette(val base: Color, val upper: Color, val lower: Color)

private val bannerPalettes = listOf(
    BannerPalette(Color(0xFF30215D), Color(0xFF9059CF), Color(0xFF5240C1)),
    BannerPalette(Color(0xFF183332), Color(0xFF388A84), Color(0xFF205D9C)),
    BannerPalette(Color(0xFF512642), Color(0xFFC25280), Color(0xFF8D403F)),
    BannerPalette(Color(0xFF233762), Color(0xFF3F69BE), Color(0xFF6450AE)),
)
