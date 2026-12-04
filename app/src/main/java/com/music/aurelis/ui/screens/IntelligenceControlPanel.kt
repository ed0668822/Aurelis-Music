// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.annotation.StringRes
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.LocalProfile
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.playback.rememberPlayerState
import com.music.aurelis.playback.playSongs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.cos
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.aurelis.R
import com.music.aurelis.data.lyrics.LyricsSource
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceCore
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.intelligence.LearnedTrack
import com.music.aurelis.playback.AutoMixVisualFeed
import com.music.aurelis.ui.LyricsProviderState
import com.music.aurelis.ui.components.IosSwitch
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

@Composable
internal fun IntelligenceOverview(
    enabled: Boolean,
    storageError: Boolean,
    reduceMotion: Boolean,
    onActivity: () -> Unit,
    onUpcoming: () -> Unit,
    onMixes: () -> Unit,
    onPreferences: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val installation by AndroidFusionCore.state.collectAsStateWithLifecycle()
    val runtime by AndroidFusionCore.onnxState.collectAsStateWithLifecycle()
    val processing by AndroidFusionCore.isProcessing.collectAsStateWithLifecycle()
    val activity by IntelligenceCore.activity.collectAsStateWithLifecycle()
    val learned by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val upcoming = studioUpcomingSongs().firstOrNull()
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val fusionUses by AndroidFusionCore.successfulInferenceCalls.collectAsStateWithLifecycle()
    val masterLabel = stringResource(R.string.intelligence_personalization)
    val status = when {
        !enabled -> R.string.studio_panel_paused
        storageError -> R.string.studio_panel_save_failed
        else -> R.string.studio_panel_active
    }
    V2Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                V2Caption(stringResource(R.string.studio_v2_aurelis_status))
                Text(stringResource(status), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Switch(checked = enabled, onCheckedChange = AppSettings::setIntelligenceEnabled, modifier = Modifier.semantics { contentDescription = masterLabel })
        }
        V2Wave(active = enabled && processing, reduceMotion = reduceMotion, modifier = Modifier.fillMaxWidth().height(64.dp))
        StudioStatus(status)
    }
    V2Resources(enabled, reduceMotion, activity.values.sum(), fusionUses, processing,
        installation.verifiedCurrent && runtime.initializationFailure == null && runtime.inferenceFailure == null)
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_intelligence_in_action), Icons.Rounded.AutoAwesome)
        val recommendations = listOf(IntelligenceWorker.HOME, IntelligenceWorker.SEARCH, IntelligenceWorker.DISCOVERY)
            .sumOf { activity[it] ?: 0L }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            V2Metric(stringResource(R.string.studio_v2_recommendations), recommendations.toString(), Modifier.weight(1f), reduceMotion)
            V2Metric(stringResource(R.string.studio_v2_recorded_mixes), mixes.size.toString(), Modifier.weight(1f), reduceMotion)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            V2Metric(stringResource(R.string.studio_v2_learned_songs), learned.tracks.size.toString(), Modifier.weight(1f), reduceMotion)
            V2Metric(stringResource(R.string.studio_v2_learning_actions), (activity[IntelligenceWorker.LEARNING] ?: 0L).toString(), Modifier.weight(1f), reduceMotion)
        }
        V2Caption(stringResource(R.string.studio_v2_session_activity_and_saved_learning))
    }
    V2Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.studio_v2_up_next), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onUpcoming) { Text(stringResource(R.string.studio_v2_view_queue)) }
        }
        if (upcoming == null) V2Caption(stringResource(R.string.studio_panel_no_upcoming))
        else V2SongRow(upcoming, highlighted = true, reduceMotion = reduceMotion, onClick = {
            val c = controller
            val target = player.queue.indexOfFirst { it == upcoming }
            if (c != null && target >= 0 && target < c.mediaItemCount) {
                c.seekToDefaultPosition(target)
                c.prepare()
                c.play()
            }
        })
        V2NavigationButton(R.string.studio_panel_view_activity, onActivity)
        V2NavigationButton(R.string.studio_panel_preferences, onPreferences)
    }
}

@Composable
private fun StudioStatus(@StringRes status: Int) {
    val icon = when (status) {
        R.string.studio_panel_paused -> Icons.Rounded.PauseCircleOutline
        R.string.studio_panel_save_failed -> Icons.Rounded.ErrorOutline
        else -> Icons.Rounded.CheckCircle
    }
    val colors = MaterialTheme.colorScheme
    val tint = when (status) {
        R.string.studio_panel_save_failed -> colors.error
        R.string.studio_panel_active -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(stringResource(status), style = MaterialTheme.typography.titleMedium, color = tint)
    }
}

@Composable
internal fun IntelligenceActivityPanel(
    onUpcoming: () -> Unit,
    onMixes: () -> Unit,
    lyricsProviderStates: StateFlow<Map<LyricsSource, LyricsProviderState>>?,
    lyricsSource: StateFlow<LyricsSource?>?,
    reduceMotion: Boolean,
) {
    val songs = studioUpcomingSongs()
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val decisions by IntelligenceCore.decisionActivity.collectAsStateWithLifecycle()
    val diagnostics by IntelligenceMemory.diagnostics.collectAsStateWithLifecycle()
    val counts = decisions.values.sumOf { it.values.sum() }
    var allSongs by rememberSaveable { mutableStateOf(false) }
    V2Panel {
        V2Caption(stringResource(R.string.studio_v2_intelligent_actions_session))
        EnterpriseAnimatedValue(counts.toString(), reduceMotion, 34)
        val buckets = diagnostics.activity.sortedBy { it.timestamp }.takeLast(12).map { it.candidates.toFloat() }
        V2Bars(buckets, reduceMotion)
        V2Caption(stringResource(R.string.studio_v2_recorded_recommendation_activity))
    }
    V2Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { V2Heading(stringResource(R.string.studio_panel_upcoming), Icons.Rounded.PlaylistPlay) }
            V2Caption("AutoPlay")
        }
        if (songs.isEmpty()) {
            V2Caption(stringResource(R.string.studio_panel_no_upcoming))
        } else {
            songs.take(if (allSongs) songs.size else 3).forEachIndexed { index, song ->
                val playSong: () -> Unit = {
                    val c = controller
                    val target = player.queue.indexOfFirst { it == song }
                    if (c != null && target >= 0 && target < c.mediaItemCount) {
                        c.seekToDefaultPosition(target)
                        c.prepare()
                        c.play()
                    }
                }
                V2SongRow(song, highlighted = index == 0, onClick = playSong,
                    playing = player.isPlaying && player.song?.videoId == song.videoId, reduceMotion = reduceMotion)
            }
            if (songs.size > 3) OutlinedButton(onClick = { allSongs = !allSongs }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (allSongs) R.string.less else R.string.more))
            }
        }
        V2NavigationButton(R.string.studio_panel_view_upcoming, onUpcoming)
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_panel_mixes), Icons.Rounded.GraphicEq)
        if (mixes.isEmpty()) V2Caption(stringResource(R.string.studio_panel_no_mixes))
        mixes.take(3).forEach { mix ->
            var expanded by rememberSaveable(mix.timestamp) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { expanded = !expanded }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                V2Art(null, mix.outgoingTitle, 48)
                Column(Modifier.weight(1f)) {
                    Text(mix.outgoingTitle + " → " + mix.incomingTitle, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    V2Caption(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(mix.timestamp)))
                    Text(stringResource(R.string.studio_v2_transition_completed), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text(if (expanded) "⌃" else "›")
            }
            V2Expand(expanded, reduceMotion) {
                V2Inner {
                    V2Caption(stringResource(R.string.studio_v2_mix_summary))
                    Text(NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(mix.durationSeconds) + " s")
                    V2Wave(false, reduceMotion, Modifier.fillMaxWidth().height(28.dp))
                }
            }
        }
        V2NavigationButton(R.string.studio_panel_view_mixes, onMixes)
    }
    val workers = listOf(
        IntelligenceWorker.AUTOPLAY to "AutoPlay",
        IntelligenceWorker.AUTOMIX to "AutoMix",
        IntelligenceWorker.LEARNING to stringResource(R.string.studio_v2_learning),
        IntelligenceWorker.HOME to stringResource(R.string.home),
        IntelligenceWorker.SEARCH to stringResource(R.string.search),
        IntelligenceWorker.LIBRARY to stringResource(R.string.library),
        IntelligenceWorker.LYRICS to stringResource(R.string.settings_lyrics),
    )
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_recent_activity), Icons.Rounded.GraphicEq)
        val rows = workers.mapNotNull { (worker, label) ->
            val n = decisions[worker]?.values?.sum() ?: 0L
            if (n > 0) label to n else null
        }
        if (rows.isEmpty()) V2Caption(stringResource(R.string.intelligence_no_data))
        rows.forEach { (label, n) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                V2Caption(n.toString())
            }
        }
    }
    val personalized = workers.filter { (worker, _) ->
        val modes = decisions[worker].orEmpty()
        (modes[DecisionMode.NEURAL] ?: 0L) > 0 || (modes[DecisionMode.LEARNING] ?: 0L) > 0
    }
    V2Disclosure(stringResource(R.string.studio_panel_session), personalized.size.toString(), reduceMotion) {
        if (personalized.isEmpty()) V2Caption(stringResource(R.string.intelligence_no_data))
        personalized.forEach { (_, title) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    if (lyricsProviderStates != null && lyricsSource != null) {
        val sources by lyricsProviderStates.collectAsStateWithLifecycle()
        val selected by lyricsSource.collectAsStateWithLifecycle()
        if (selected?.let(sources::get) == LyricsProviderState.FOUND) {
            V2Disclosure(stringResource(R.string.studio_v2_lyrics_found), "1", reduceMotion) {
                val current = player.song
                if (current != null) V2SongRow(current)
                V2Caption(stringResource(R.string.studio_refine_found))
            }
        }
    }
}

@Composable
internal fun IntelligenceUpcomingPanel() {
    val songs = studioUpcomingSongs()
    SettingsGroup(topSpacing = 12.dp) {
        if (songs.isEmpty()) SettingsRow(title = stringResource(R.string.studio_panel_no_upcoming))
        songs.forEachIndexed { index, song ->
            if (index > 0) RowDivider()
            SettingsRow(title = song.title, subtitle = song.artist, iconContent = {
                AsyncImage(
                    model = song.thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop,
                )
            })
        }
    }
}

@Composable
internal fun IntelligenceMixesPanel() {
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val time = remember(locale) { DateFormat.getTimeInstance(DateFormat.SHORT, locale) }
    SettingsGroup(topSpacing = 12.dp) {
        if (mixes.isEmpty()) SettingsRow(title = stringResource(R.string.studio_panel_no_mixes))
        mixes.forEachIndexed { index, mix ->
            if (index > 0) RowDivider()
            SettingsRow(
                icon = Icons.Rounded.GraphicEq,
                title = stringResource(R.string.studio_panel_mix_pair, mix.outgoingTitle, mix.incomingTitle),
                subtitle = time.format(Date(mix.timestamp)),
            )
        }
    }
}

@Composable
internal fun IntelligenceTastesPanel(
    snapshot: IntelligenceSnapshot,
    reduceMotion: Boolean,
    onReplay: () -> Unit,
    accountName: String? = null,
    accountPhoto: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val localName by LocalProfile.displayName.collectAsStateWithLifecycle()
    val localPhoto by LocalProfile.photoUri.collectAsStateWithLifecycle()
    val profileStore = remember(context) { context.getSharedPreferences("aurelis_intelligence_profile", android.content.Context.MODE_PRIVATE) }
    var gender by remember { mutableStateOf(profileStore.getInt("gender", 0).coerceIn(0, 4)) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(localName) { mutableStateOf(localName) }
    var draftGender by rememberSaveable(gender) { mutableStateOf(gender) }
    val photoError = stringResource(R.string.local_profile_photo_error)
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) { LocalProfile.setPhoto(context, uri) }
            if (!saved) Toast.makeText(context, photoError, Toast.LENGTH_SHORT).show()
        }
    }
    val summary by produceState<ReplaySummary?>(null, snapshot.revision) {
        value = try { ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = false) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }
    val tracks = snapshot.tracks.values
    val preferences by produceState<List<String>>(emptyList(), snapshot) {
        value = withContext(Dispatchers.Default) {
            IntelligenceTasteSummary.from(snapshot.tracks.values, snapshot.model()).preferred
        }
    }
    val colors = MaterialTheme.colorScheme
    val name = accountName?.takeIf { it.isNotBlank() } ?: localName
    val genderLabels = listOf(stringResource(R.string.studio_v2_not_specified), stringResource(R.string.studio_v2_male),
        stringResource(R.string.studio_v2_female), stringResource(R.string.studio_v2_other), stringResource(R.string.studio_v2_prefer_not_to_say))
    V2Panel {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            V2Art(if (accountName != null) accountPhoto else localPhoto, name.ifBlank { "?" }, 80, round = true)
            Text(name.ifBlank { stringResource(R.string.studio_v2_user) }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            V2Caption(stringResource(R.string.studio_v2_your_personalized_music_profile))
            if (gender != 0 && gender != 4) V2Caption(genderLabels[gender])
            OutlinedButton(onClick = { editing = !editing }) { Text(stringResource(R.string.studio_v2_edit_profile)) }
        }
        V2Expand(editing, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (accountName == null) {
                    OutlinedTextField(value = draft, onValueChange = { draft = it.take(40) },
                        label = { Text(stringResource(R.string.name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.local_profile_change_photo))
                    }
                }
                V2Caption(stringResource(R.string.studio_v2_gender_optional))
                genderLabels.forEachIndexed { index, label ->
                    Row(Modifier.fillMaxWidth().clickable { draftGender = index }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = index == draftGender, onClick = { draftGender = index })
                        Text(label)
                    }
                }
                Button(onClick = {
                    if (accountName == null) LocalProfile.setName(draft)
                    gender = draftGender
                    profileStore.edit().putInt("gender", gender).apply()
                    editing = false
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            V2Metric(stringResource(R.string.songs), (summary?.distinctSongs ?: tracks.size).toString(), Modifier.weight(1f), reduceMotion)
            V2Metric(stringResource(R.string.artists), (summary?.distinctArtists ?: tracks.map { it.artist }.distinct().size).toString(), Modifier.weight(1f), reduceMotion)
            V2Metric(stringResource(R.string.studio_v2_preferences), preferences.size.toString(), Modifier.weight(1f), reduceMotion)
        }
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_what_aurelis_knows_about_you), Icons.Rounded.AutoAwesome)
        val replay = summary
        val unknown = stringResource(R.string.song_info_unavailable)
        val favoriteGenre = replay?.genres?.firstOrNull()?.title ?: unknown
        val favoriteArtist = preferences.firstOrNull() ?: unknown
        val peakHour = replay?.peakHour?.let { "%02d:00".format(it) } ?: unknown
        val listeningTime = replay?.let { "${it.hours} h ${it.minutes % 60} min" } ?: unknown
        val info = listOf(
            stringResource(R.string.studio_v2_favorite_genre) to favoriteGenre,
            stringResource(R.string.studio_v2_preferred_artist) to favoriteArtist,
            stringResource(R.string.studio_v2_usual_listening_hour) to peakHour,
            stringResource(R.string.studio_v2_listening_time) to listeningTime,
            stringResource(R.string.studio_v2_learned_songs) to tracks.size.toString(),
            stringResource(R.string.studio_v2_recorded_plays) to (replay?.totalPlays?.toString() ?: unknown),
        )
        info.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(colors.surfaceContainerHighest).padding(12.dp)) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                        V2Caption(label)
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    var selected by rememberSaveable { mutableStateOf(0) }
    var all by rememberSaveable { mutableStateOf(false) }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_your_music_memories), Icons.Rounded.FavoriteBorder)
        SegmentedControl(
            options = listOf(stringResource(R.string.artists), stringResource(R.string.songs), stringResource(R.string.studio_v2_memories)),
            selectedIndex = selected, onSelect = { selected = it; all = false }, modifier = Modifier.fillMaxWidth(),
        )
        val replay = summary
        when (selected) {
            0 -> {
                val artists = replay?.artists.orEmpty()
                val ranked = if (artists.isNotEmpty()) artists.map { Triple(it.title, it.artworkUrl, it.plays) }
                else tracks.groupBy { it.artist }.map { (artist, rows) -> Triple(artist, null, rows.sumOf { it.plays }) }
                    .filter { it.first.isNotBlank() && it.third > 0 }.sortedByDescending { it.third }
                val leader = ranked.firstOrNull()
                if (leader == null) V2Caption(stringResource(R.string.studio_panel_empty_tastes))
                else {
                    V2Inner {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            V2Art(leader.second, leader.first, 64, round = true)
                            Column(Modifier.weight(1f)) {
                                V2Caption(stringResource(R.string.studio_v2_your_no_1_artist))
                                Text(leader.first, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                V2Caption("${leader.third} " + stringResource(R.string.studio_v2_plays))
                            }
                        }
                    }
                    ranked.take(if (all) ranked.size.coerceAtMost(30) else 3).forEachIndexed { index, artist ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            V2Caption((index + 1).toString())
                            V2Art(artist.second, artist.first, 49, round = true)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(artist.first, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                V2Caption("${artist.third} " + stringResource(R.string.studio_v2_plays))
                                V2Progress(artist.third.toFloat() / leader.third.coerceAtLeast(1), reduceMotion)
                            }
                        }
                    }
                    if (ranked.size > 3) OutlinedButton(onClick = { all = !all }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (all) stringResource(R.string.less) else stringResource(R.string.studio_v2_view_all_artists))
                    }
                }
            }
            1 -> {
                val ranked = replay?.songs.orEmpty()
                if (ranked.isEmpty()) {
                    val learned = tracks.filter { !it.title.isNullOrBlank() && it.plays > 0 }.sortedByDescending { it.plays }
                    if (learned.isEmpty()) V2Caption(stringResource(R.string.studio_panel_empty_tastes))
                    learned.take(if (all) 30 else 3).forEachIndexed { index, track ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            V2Caption((index + 1).toString())
                            V2Art(null, track.title.orEmpty(), 48)
                            Column(Modifier.weight(1f)) {
                                Text(track.title.orEmpty(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                V2Caption(track.artist)
                                V2Progress(track.plays.toFloat() / learned.first().plays.coerceAtLeast(1), reduceMotion)
                            }
                        }
                    }
                    if (learned.size > 3) OutlinedButton(onClick = { all = !all }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (all) R.string.less else R.string.more)) }
                } else {
                    ranked.take(if (all) 30 else 3).forEachIndexed { index, track ->
                        V2SongRow(track.song, rank = index + 1, plays = track.plays,
                            progress = track.ms.toFloat() / ranked.first().ms.coerceAtLeast(1L),
                            playing = player.isPlaying && player.song?.videoId == track.song.videoId,
                            reduceMotion = reduceMotion, onClick = {
                                val c = controller
                                if (c != null) scope.launch {
                                    if (player.song?.videoId == track.song.videoId) {
                                        if (player.isPlaying) c.pause() else c.play()
                                    } else c.playSongs(listOf(track.song), 0)
                                }
                            })
                    }
                    if (ranked.size > 3) OutlinedButton(onClick = { all = !all }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (all) R.string.less else R.string.more)) }
                }
            }
            else -> {
                if (preferences.isEmpty()) V2Caption(stringResource(R.string.studio_panel_empty_tastes))
                preferences.take(5).forEach { artist ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.primary)
                        Column(Modifier.weight(1f)) {
                            Text(artist, fontWeight = FontWeight.SemiBold)
                            V2Caption(stringResource(R.string.studio_v2_learned_preference))
                        }
                    }
                }
            }
        }
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_your_music_genres), Icons.Rounded.MusicNote)
        val genres = summary?.genres.orEmpty()
        val total = genres.sumOf { it.ms }.coerceAtLeast(1)
        if (genres.isEmpty()) V2Caption(stringResource(R.string.genres_pending))
        genres.take(5).forEach { genre ->
            val ratio = genre.ms.toFloat() / total
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(genre.title, Modifier.weight(1f))
                V2Caption(NumberFormat.getPercentInstance().format(ratio.toDouble()))
            }
            V2Progress(ratio, reduceMotion)
        }
    }
    SettingsGroup(topSpacing = 12.dp) {
        StudioMemoryExplorer(snapshot)
        RowDivider()
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.studio_panel_open_replay), onClick = onReplay)
    }
}

@Composable
private fun StudioDisclosure(
    title: String,
    preview: String,
    reduceMotion: Boolean,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            title = title,
            subtitle = preview.takeUnless { expanded },
            value = stringResource(if (expanded) R.string.less else R.string.more),
            onClick = { expanded = !expanded },
        )
        if (reduceMotion) {
            if (expanded) Column { content() }
        } else {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(200)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(100)),
            ) {
                Column { content() }
            }
        }
    }
}

@Composable
internal fun IntelligenceControlPanel(
    enabled: Boolean,
    autoplayEnabled: Boolean,
    mixingEnabled: Boolean,
    clearing: Boolean,
    canClear: Boolean,
    onClear: () -> Unit,
) {
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val autoplayTaste by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val shareUsage by AppSettings.shareUsageData.collectAsStateWithLifecycle()

    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_personalization), Icons.Rounded.AutoAwesome)
        StudioToggleRow(R.string.studio_panel_home, Icons.Rounded.Home, home, AppSettings::setIntelligenceHome, enabled)
        RowDivider()
        StudioToggleRow(R.string.studio_panel_library, Icons.Rounded.LibraryMusic, library, AppSettings::setIntelligenceLibrary, enabled)
        RowDivider()
        StudioToggleRow(
            R.string.studio_panel_online, Icons.Rounded.Language, online, AppSettings::setIntelligenceOnlineDiscovery, enabled,
            subtitle = stringResource(R.string.studio_panel_online_note),
        )
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_panel_playback), Icons.Rounded.GraphicEq)
        StudioToggleRow(R.string.studio_panel_continue, Icons.Rounded.PlaylistPlay, autoplayEnabled, AppSettings::setAutoplay)
        RowDivider()
        StudioToggleRow(
            R.string.studio_panel_queue_tastes, null, autoplayTaste,
            AppSettings::setIntelligenceAutoplay, enabled && autoplayEnabled,
            subtitle = stringResource(R.string.studio_panel_queue_note),
        )
        RowDivider()
        StudioToggleRow(R.string.studio_panel_mix, Icons.Rounded.GraphicEq, mixingEnabled, AppSettings::setSmartFadeEnabled)
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_privacy), Icons.Rounded.Tune)
        // Reuse the single app-wide consent setting, not an independent telemetry switch.
        StudioToggleRow(R.string.share_usage_data, Icons.Rounded.Language, shareUsage,
            AppSettings::setShareUsageData, subtitle = stringResource(R.string.share_usage_data_subtitle))
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_your_data), Icons.Rounded.Tune)
        Text(stringResource(R.string.intelligence_privacy), style = MaterialTheme.typography.titleSmall)
        V2Caption(stringResource(R.string.studio_v2_your_music_profile_stays_on_this_device))
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.DeleteSweep,
            title = stringResource(R.string.studio_panel_clear),
            iconTint = MaterialTheme.colorScheme.error,
            enabled = canClear && !clearing,
            onClick = onClear,
        )
    }
}

@Composable
private fun StudioToggleRow(
    @StringRes label: Int,
    icon: ImageVector?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    subtitle: String? = null,
) {
    SettingsRow(
        icon = icon,
        title = stringResource(label),
        subtitle = subtitle,
        enabled = enabled,
        checked = checked,
        trailing = { IosSwitch(checked, onCheckedChange = null) },
        onClick = { onCheckedChange(!checked) },
    )
}

@Composable
internal fun EnterprisePanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape).background(colors.surfaceVariant).border(1.dp, colors.outlineVariant, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
internal fun EnterpriseAnimatedValue(value: String, reduceMotion: Boolean, size: Int = 26) {
    if (reduceMotion) Text(value, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
    else AnimatedContent(targetState = value, transitionSpec = {
        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
    }, label = "enterprise metric") { current ->
        Text(current, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
    }
}

/* V2 native presentation. All measurements are observed, not demo constants. */
@Composable
private fun V2Caption(value: String) {
    Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun V2Heading(value: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun V2Panel(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(19.dp)
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = GROUP_INSET, vertical = 6.dp)
        .clip(shape).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant.copy(alpha = .5f), shape).padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun V2Inner(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun V2Metric(label: String, value: String, modifier: Modifier, reduceMotion: Boolean) {
    Column(modifier.clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        EnterpriseAnimatedValue(value, reduceMotion, 22)
        V2Caption(label)
    }
}

@Composable
private fun V2Art(url: String?, name: String, size: Int, round: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(size.dp).clip(if (round) CircleShape else RoundedCornerShape(10.dp))
        .background(colors.primaryContainer), contentAlignment = Alignment.Center) {
        Text(name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("").ifBlank { "♪" },
            color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold)
        if (!url.isNullOrBlank()) AsyncImage(model = url, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun V2Progress(progress: Float, reduceMotion: Boolean) {
    val safe = progress.coerceIn(0f, 1f)
    var target by remember { mutableStateOf(if (reduceMotion) safe else 0f) }
    LaunchedEffect(safe, reduceMotion) { target = safe }
    val animated by animateFloatAsState(targetValue = target,
        animationSpec = if (reduceMotion) snap() else tween(550), label = "music rank")
    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.fillMaxWidth(animated).height(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun V2Wave(active: Boolean, reduceMotion: Boolean, modifier: Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val phase = if (active && !reduceMotion) {
        val transition = rememberInfiniteTransition(label = "active intelligence")
        val p by transition.animateFloat(0f, 6.283185f,
            infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "wave")
        p
    } else 0f
    Canvas(modifier) {
        val step = size.width / 46
        repeat(45) { i ->
            val shape = abs(sin(i * .27f) * cos(i * .71f + phase))
            val height = size.height * (.07f + .64f * shape)
            drawLine(color.copy(alpha = if (active) .85f else .4f), Offset(step * (i + 1), (size.height - height) / 2),
                Offset(step * (i + 1), (size.height + height) / 2), strokeWidth = (step * .45f).coerceAtLeast(1f), cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun V2SongRow(song: Song, highlighted: Boolean = false, rank: Int? = null, plays: Int? = null,
    progress: Float? = null, playing: Boolean = false, reduceMotion: Boolean = true, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val base = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
    val decorated = if (highlighted) base.background(colors.surfaceContainerHighest).padding(11.dp) else base.padding(vertical = 5.dp)
    Row(decorated, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rank != null) V2Caption(rank.toString())
        V2Art(song.thumbnailUrl, song.title, if (highlighted) 60 else 48)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (highlighted) V2Caption(stringResource(R.string.studio_v2_next_in_queue))
            Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            V2Caption(listOfNotNull(song.artist, if (plays != null) "$plays " + stringResource(R.string.studio_v2_plays_2) else song.durationText).joinToString(" · "))
            if (progress != null) V2Progress(progress, reduceMotion)
        }
        if (playing) V2Wave(true, reduceMotion, Modifier.width(24.dp).height(24.dp))
        if (onClick != null) FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (playing) R.string.pause else R.string.play), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun V2Expand(expanded: Boolean, reduceMotion: Boolean, content: @Composable () -> Unit) {
    if (reduceMotion) { if (expanded) content() }
    else AnimatedVisibility(expanded, enter = expandVertically(tween(220)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(160)) + fadeOut(tween(120))) { content() }
}

@Composable
private fun V2Disclosure(title: String, subtitle: String, reduceMotion: Boolean, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    V2Panel {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                V2Caption(subtitle)
            }
            Text(if (expanded) "⌃" else "⌄")
        }
        V2Expand(expanded, reduceMotion) { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }
    }
}

@Composable
private fun V2Bars(values: List<Float>, reduceMotion: Boolean) {
    if (values.isEmpty()) { V2Caption(stringResource(R.string.intelligence_no_data)); return }
    val colors = MaterialTheme.colorScheme
    val maximum = values.maxOrNull()?.coerceAtLeast(1f) ?: 1f
    var target by remember { mutableStateOf(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(reduceMotion) { target = 1f }
    val scale by animateFloatAsState(target, animationSpec = if (reduceMotion) snap() else tween(550), label = "activity bars")
    Canvas(Modifier.fillMaxWidth().height(88.dp)) {
        val spacing = size.width / values.size
        values.forEachIndexed { index, value ->
            val x = spacing * (index + .5f)
            val height = (value / maximum * size.height * .92f * scale).coerceAtLeast(1f)
            drawLine(colors.primary.copy(alpha = if (index >= values.size - 4) 1f else .55f),
                Offset(x, size.height - height), Offset(x, size.height - 3), strokeWidth = spacing * .58f, cap = StrokeCap.Round)
        }
    }
}

private data class V2ResourceSample(val cpu: Double?, val pss: Long?)

@Composable
private fun V2Resources(enabled: Boolean, reduceMotion: Boolean, uses: Long, fusionUses: Long, processing: Boolean, verified: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val colors = MaterialTheme.colorScheme
    var detailed by rememberSaveable { mutableStateOf(false) }
    val samples by produceState<List<V2ResourceSample>>(emptyList(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previousWall = SystemClock.elapsedRealtime()
            var previousCpu = Process.getElapsedCpuTime()
            while (true) {
                delay(3000)
                val wall = SystemClock.elapsedRealtime()
                val cpu = Process.getElapsedCpuTime()
                val cpuPercent = if (wall > previousWall && cpu >= previousCpu)
                    (cpu - previousCpu).toDouble() / (wall - previousWall) / Runtime.getRuntime().availableProcessors().coerceAtLeast(1) else null
                previousWall = wall
                previousCpu = cpu
                val pss = withContext(Dispatchers.IO) { runCatching { Debug.getPss() }.getOrNull()?.takeIf { it > 0 }?.times(1024L) }
                value = (value + V2ResourceSample(cpuPercent, pss)).takeLast(20)
            }
        }
    }
    val last = samples.lastOrNull()
    val percent = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }
    val unknown = stringResource(R.string.song_info_unavailable)
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_live_resources), Icons.Rounded.GraphicEq)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(colors.surfaceContainerHighest).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                V2Caption(stringResource(R.string.studio_v2_processor))
                EnterpriseAnimatedValue(last?.cpu?.let { percent.format(it) } ?: "—", reduceMotion, 24)
                V2Trend(samples.map { it.cpu }, colors.primary)
                V2Caption(stringResource(R.string.studio_v2_last_60_s))
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(colors.surfaceContainerHighest).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                V2Caption(stringResource(R.string.studio_v2_ram))
                EnterpriseAnimatedValue(last?.pss?.let { Formatter.formatShortFileSize(context, it) } ?: "—", reduceMotion, 24)
                V2Trend(samples.map { it.pss?.toDouble() }, colors.tertiary)
                V2Caption(stringResource(R.string.studio_v2_last_60_s))
            }
        }
        V2Caption(stringResource(R.string.studio_v2_aurelis_music_process_usage_exclusive_per_model_usage_is_unavaila))
        HorizontalDivider(color = colors.outlineVariant)
        V2Heading(stringResource(R.string.studio_v2_intelligence_models), Icons.Rounded.AutoAwesome)
        val fusionStatus = when {
            !enabled -> stringResource(R.string.studio_panel_paused)
            processing -> stringResource(R.string.studio_refine_processing)
            verified -> stringResource(R.string.status_idle)
            else -> unknown
        }
        val models = listOf(Triple("Fusion Core 2.0", fusionStatus, fusionUses),
            Triple("Stream Intelligence", stringResource(R.string.asi_lab_model), 0L))
        models.forEach { (name, status, count) ->
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.onPrimaryContainer)
                    }
                    Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.SemiBold); V2Caption(status) }
                    V2Caption(count.toString() + " " + stringResource(R.string.studio_v2_uses))
                }
                V2Progress(if (fusionUses > 0L) count.toFloat() / fusionUses else 0f, reduceMotion)
            }
        }
        V2Caption(stringResource(R.string.studio_v2_inferences_this_session_asi_remains_experimental))
        OutlinedButton(onClick = { detailed = !detailed }, modifier = Modifier.fillMaxWidth()) {
            Text(if (detailed) stringResource(R.string.studio_v2_hide_statistics) else stringResource(R.string.studio_v2_view_full_statistics))
        }
        V2Expand(detailed, reduceMotion) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                V2Metric(stringResource(R.string.studio_v2_peak_sampled_ram), samples.mapNotNull { it.pss }.maxOrNull()?.let { Formatter.formatShortFileSize(context, it) } ?: unknown, Modifier.fillMaxWidth(), reduceMotion)
                V2Metric(stringResource(R.string.studio_v2_session_actions), uses.toString(), Modifier.fillMaxWidth(), reduceMotion)
                V2Caption(stringResource(R.string.studio_v2_no_model_parameters_files_or_internal_data_are_shown))
            }
        }
    }
}

@Composable
private fun V2Trend(values: List<Double?>, color: Color) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        repeat(3) { i -> val y = size.height * (i + 1) / 4; drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f) }
        val max = (values.filterNotNull().maxOrNull() ?: 0.0).coerceAtLeast(0.001)
        values.zipWithNext().forEachIndexed { i, (a, b) ->
            if (a != null && b != null) {
                val dx = size.width / 19f
                val y1 = size.height * (1f - (a / max).toFloat().coerceIn(0f, 1f))
                val y2 = size.height * (1f - (b / max).toFloat().coerceIn(0f, 1f))
                drawLine(color, Offset(dx * i, y1), Offset(dx * (i + 1), y2), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun V2NavigationButton(@StringRes label: Int, onClick: () -> Unit) {
    val title = stringResource(label)
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = title }) { Text(title) }
}
