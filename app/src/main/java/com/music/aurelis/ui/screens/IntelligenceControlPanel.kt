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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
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
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
import com.music.aurelis.streamintelligence.routing.ProviderRouteSnapshot
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.playback.AutoMixVisualFeed
import com.music.aurelis.playback.StudioCompletedMix
import com.music.aurelis.ui.LyricsProviderState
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
    visible: Boolean,
    onUpcoming: () -> Unit,
) {
    val installation by AndroidFusionCore.state.collectAsStateWithLifecycle()
    val runtime by AndroidFusionCore.onnxState.collectAsStateWithLifecycle()
    val processing by AndroidFusionCore.isProcessing.collectAsStateWithLifecycle()
    val learning by IntelligenceMemory.isLearning.collectAsStateWithLifecycle()
    val activity by IntelligenceCore.activity.collectAsStateWithLifecycle()
    val learned by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val upcoming = rememberStudioUpcoming(player).firstOrNull()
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
                Text(stringResource(status), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            V3Switch(enabled, true, masterLabel, reduceMotion, AppSettings::setIntelligenceEnabled)
        }
        val checking = installation.checking || runtime.checking
        val failed = installation.failed || runtime.initializationFailure != null || runtime.inferenceFailure != null
        val workLabel = when {
            !enabled -> R.string.studio_panel_paused
            storageError -> R.string.studio_panel_save_failed
            checking -> R.string.checking
            processing -> R.string.studio_refine_processing
            learning -> R.string.studio_v2_learning
            failed -> R.string.failed
            !installation.verifiedCurrent || !runtime.sessionReady -> R.string.song_info_unavailable
            else -> R.string.studio_refine_ready
        }
        V3Thinking(
            working = enabled && !storageError && (checking || processing || learning),
            enabled = enabled,
            label = workLabel,
            reduceMotion = reduceMotion,
        )
    }
    V2Resources(visible, reduceMotion, activity.values.sum(), fusionUses)
    StudioModelUsage(enabled, reduceMotion, fusionUses, processing, installation, runtime)
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_intelligence_in_action), Icons.Rounded.AutoAwesome)
        val recommendations = listOf(IntelligenceWorker.HOME, IntelligenceWorker.SEARCH, IntelligenceWorker.DISCOVERY)
            .sumOf { activity[it] ?: 0L }
        listOf(
            stringResource(R.string.studio_v2_recommendations) to recommendations.toString(),
            stringResource(R.string.studio_v2_recorded_mixes) to mixes.size.toString(),
            stringResource(R.string.studio_v2_learned_songs) to learned.tracks.size.toString(),
            stringResource(R.string.studio_v2_learning_actions) to (activity[IntelligenceWorker.LEARNING] ?: 0L).toString(),
            "AutoPlay" to (activity[IntelligenceWorker.AUTOPLAY] ?: 0L).toString(),
            stringResource(R.string.studio_v2_uses) to fusionUses.toString(),
        ).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, value) -> V2Metric(label, value, Modifier.weight(1f), reduceMotion) }
            }
        }
        V2Caption(stringResource(R.string.studio_v2_session_activity_and_saved_learning))
    }
    V2Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.studio_v2_up_next), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onUpcoming) { Text(stringResource(R.string.studio_v2_view_queue)) }
        }
        if (upcoming == null) V3Empty(Icons.Rounded.PlaylistPlay, stringResource(R.string.studio_panel_no_upcoming))
        else V2SongRow(upcoming.song, highlighted = true, reduceMotion = reduceMotion,
            onClick = controller?.let { { it.playStudioQueueEntry(upcoming) } })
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
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val songs = rememberStudioUpcoming(player)
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val decisions by IntelligenceCore.decisionActivity.collectAsStateWithLifecycle()
    val diagnostics by IntelligenceMemory.diagnostics.collectAsStateWithLifecycle()
    val counts = decisions.values.sumOf { it.values.sum() }
    val fusionUses by AndroidFusionCore.successfulInferenceCalls.collectAsStateWithLifecycle()
    V2Resources(true, reduceMotion, counts, fusionUses)
    val context = LocalContext.current
    LaunchedEffect(context.applicationContext) { AsiDiagnostics.initialize(context.applicationContext) }
    val stream by AsiDiagnostics.state.collectAsStateWithLifecycle()
    val streamNumber = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0])
    val routeStats = remember { mutableStateOf(PlaybackRouteIntelligence.detailedSnapshot()) }
    DisposableEffect(Unit) {
        val observer: (Map<String, ProviderRouteSnapshot>) -> Unit = { routeStats.value = it }
        PlaybackRouteIntelligence.addObserver(observer)
        onDispose { PlaybackRouteIntelligence.removeObserver(observer) }
    }
    V2Panel {
        V2Heading("Stream Intelligence", Icons.Rounded.GraphicEq)
        if (stream.enabled) {
            V2Caption(stringResource(R.string.asi_audio_events, streamNumber.format(stream.audioAdvances)))
            V2Caption(stringResource(R.string.asi_buffer_events, streamNumber.format(stream.bufferingEntries)))
            V2Caption(stringResource(R.string.asi_error_events, streamNumber.format(stream.playbackErrors)))
            V2Caption(stringResource(R.string.asi_session_only))
        } else V2Caption(stringResource(R.string.asi_diagnostics_off))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        V2Caption(stringResource(R.string.asi_route_stats_title))
        listOf("innertubex", "newpipe").forEach { providerId ->
            val stats = routeStats.value[providerId]
            val label = stringResource(if (providerId == "innertubex") R.string.asi_route_innertubex else R.string.asi_route_newpipe)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    V2Caption(
                        if (stats == null) stringResource(R.string.asi_route_no_samples)
                        else stringResource(
                            R.string.asi_route_success_rate,
                            streamNumber.format(stats.successes),
                            streamNumber.format(stats.attempts),
                        ),
                    )
                }
                Text(
                    stats?.latencyEwmaMs?.takeIf { stats.attempts > 0 }?.let {
                        stringResource(R.string.studio_refine_milliseconds, NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0]).format(it))
                    } ?: "—",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        V2Caption(stringResource(R.string.asi_route_ewma_note))
    }
    V2Panel {
        V2Caption(stringResource(R.string.studio_v2_intelligent_actions_session))
        EnterpriseAnimatedValue(counts.toString(), reduceMotion, 30)
        StudioActivityChart(diagnostics.activity.map { it.timestamp }, reduceMotion)
    }
    V2Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { V2Heading(stringResource(R.string.studio_panel_upcoming), Icons.Rounded.PlaylistPlay) }
            V2Caption("AutoPlay")
        }
        if (songs.isEmpty()) {
            V3Empty(Icons.Rounded.MusicNote, stringResource(R.string.studio_panel_no_upcoming))
        } else {
            songs.take(3).forEachIndexed { index, entry ->
                key(entry.index, entry.song.videoId) {
                    V2SongRow(entry.song, highlighted = index == 0, reduceMotion = reduceMotion,
                        onClick = controller?.let { { it.playStudioQueueEntry(entry) } })
                }
            }
        }
        V3Outline(R.string.studio_panel_view_upcoming, onUpcoming)
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_panel_mixes), Icons.Rounded.GraphicEq)
        if (mixes.isEmpty()) V3Empty(Icons.Rounded.Shuffle, stringResource(R.string.studio_panel_no_mixes))
        mixes.take(3).forEach { mix ->
            key(mix.timestamp, mix.outgoingTitle, mix.incomingTitle) { StudioMixRow(mix, reduceMotion) }
        }
        V3Outline(R.string.studio_panel_view_mixes, onMixes)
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
        val home = stringResource(R.string.home)
        val recommendation = stringResource(R.string.studio_v2_recommendations)
        val transition = stringResource(R.string.studio_v2_transition_completed)
        val events = remember(diagnostics.activity, mixes, home, recommendation, transition) {
            val recommendations = diagnostics.activity.map {
                StudioTimelineEvent(it.timestamp, if (it.home) home else "AutoPlay", "$recommendation · ${it.candidates}")
            }
            (recommendations + mixes.map { StudioTimelineEvent(it.timestamp, "AutoMix", transition) })
                .sortedByDescending { it.timestamp }.take(6)
        }
        if (events.isEmpty() && rows.isEmpty()) V3Empty(Icons.Rounded.AccessTime, stringResource(R.string.intelligence_no_data))
        val time = rememberStudioTimeFormat()
        Column {
            events.forEachIndexed { index, event ->
                Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    V3TimelineDot(index > 0, index < events.lastIndex)
                    Column(Modifier.weight(1f)) {
                        Text(event.title, style = MaterialTheme.typography.titleMedium)
                        V2Caption(event.detail)
                    }
                    V2Caption(time.format(Date(event.timestamp)))
                }
            }
        }
        if (events.isNotEmpty() && rows.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        rows.forEach { (label, n) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                V3Symbol(when(label) { "AutoPlay" -> Icons.Rounded.PlaylistPlay; "AutoMix" -> Icons.Rounded.Shuffle; else -> Icons.Rounded.AutoAwesome }, 26)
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
        V2Panel {
            V2Heading(stringResource(R.string.settings_lyrics), Icons.Rounded.MusicNote)
            val current = player.song
            if (current != null && selected?.let(sources::get) == LyricsProviderState.FOUND) {
                V2Inner {
                    V2Caption(stringResource(R.string.studio_v2_lyrics_found))
                    V2SongRow(current)
                }
            } else V3Empty(Icons.Rounded.MusicNote, stringResource(R.string.intelligence_no_data))
        }
    }
}

private data class StudioTimelineEvent(val timestamp: Long, val title: String, val detail: String)

@Composable
private fun rememberStudioTimeFormat(): DateFormat {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { android.text.format.DateFormat.getTimeFormat(context) }
}

@Composable
private fun StudioActivityChart(timestamps: List<Long>, reduceMotion: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000L - now % 60_000L)
            }
        }
    }
    val end = maxOf(now, timestamps.maxOrNull() ?: now)
    val start = end - 60 * 60_000L
    val buckets = remember(timestamps, start, end) {
        MutableList(12) { 0f }.apply {
            timestamps.forEach { timestamp ->
                if (timestamp in start..end) {
                    val index = ((timestamp - start) / 300_000L).toInt().coerceAtMost(lastIndex)
                    this[index] += 1f
                }
            }
        }
    }
    V2Inner {
        V2Caption(stringResource(R.string.studio_v2_recorded_recommendation_activity))
        if (buckets.all { it == 0f }) V3Empty(Icons.Rounded.GraphicEq, stringResource(R.string.intelligence_no_data))
        else V2Bars(buckets, reduceMotion)
        val time = rememberStudioTimeFormat()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            V2Caption(time.format(Date(start)))
            V2Caption(time.format(Date(start + 30 * 60_000L)))
            V2Caption(time.format(Date(end)))
        }
    }
}

@Composable
internal fun IntelligenceUpcomingPanel(reduceMotion: Boolean) {
    val controller = rememberMediaController()
    val player = rememberPlayerState(controller)
    val songs = rememberStudioUpcoming(player)
    V2Panel {
        if (songs.isEmpty()) V3Empty(Icons.Rounded.PlaylistPlay, stringResource(R.string.studio_panel_no_upcoming))
        songs.forEach { entry ->
            key(entry.index, entry.song.videoId) {
                V2SongRow(entry.song, highlighted = entry == songs.first(), reduceMotion = reduceMotion,
                    onClick = controller?.let { { it.playStudioQueueEntry(entry) } })
            }
        }
    }
}

@Composable
internal fun IntelligenceMixesPanel(reduceMotion: Boolean) {
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    V2Panel {
        if (mixes.isEmpty()) V3Empty(Icons.Rounded.Shuffle, stringResource(R.string.studio_panel_no_mixes))
        mixes.forEach { mix ->
            key(mix.timestamp, mix.outgoingTitle, mix.incomingTitle) { StudioMixRow(mix, reduceMotion) }
        }
    }
}

@Composable
private fun StudioMixRow(mix: StudioCompletedMix, reduceMotion: Boolean) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val time = rememberStudioTimeFormat()
    V2Inner {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            V3Symbol(Icons.Rounded.Shuffle, 32)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.studio_panel_mix_pair, mix.outgoingTitle, mix.incomingTitle),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                V2Caption(time.format(Date(mix.timestamp)))
            }
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                stringResource(if (expanded) R.string.less else R.string.more), tint = MaterialTheme.colorScheme.primary)
        }
        V2Expand(expanded, reduceMotion) {
            Column {
                V2Caption(stringResource(R.string.studio_v2_transition_completed))
                val duration = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
                Text(duration.format(mix.durationSeconds) + " s", style = MaterialTheme.typography.bodyMedium)
            }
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
    val learnedArtistCount = remember(snapshot) { tracks.map { it.artist }.filter { it.isNotBlank() }.distinct().size }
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
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(
            Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainer))
        ).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(60.dp).border(1.dp, colors.primary, CircleShape).padding(2.dp), contentAlignment = Alignment.Center) {
                V2Art(if (accountName != null) accountPhoto else localPhoto, name.ifBlank { "?" }, 56, round = true)
            }
            Column(Modifier.weight(1f)) {
                Text(name.ifBlank { stringResource(R.string.studio_v2_user) }, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                V2Caption(stringResource(R.string.studio_v2_your_personalized_music_profile))
                if (gender != 0 && gender != 4) V2Caption(genderLabels[gender])
                V2NavigationButton(R.string.studio_v2_edit_profile) { editing = !editing }
            }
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
            V2Metric(stringResource(R.string.artists), (summary?.distinctArtists ?: learnedArtistCount).toString(), Modifier.weight(1f), reduceMotion)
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
        val knowledgeIcons = listOf(Icons.Rounded.MusicNote, Icons.Rounded.FavoriteBorder, Icons.Rounded.AccessTime,
            Icons.Rounded.Headphones, Icons.Rounded.LibraryMusic, Icons.Rounded.GraphicEq)
        info.chunked(2).forEachIndexed { rowIndex, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { columnIndex, (label, value) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHighest).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(knowledgeIcons[rowIndex * 2 + columnIndex], contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                        V2Caption(label)
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    V2Panel { StudioMemoryExplorer(snapshot) }
    var selected by rememberSaveable { mutableStateOf(0) }
    var all by rememberSaveable { mutableStateOf(false) }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_your_music_memories), Icons.Rounded.FavoriteBorder)
        V3Segments(listOf(stringResource(R.string.artists), stringResource(R.string.songs), stringResource(R.string.studio_v2_memories)),
            selected) { selected = it; all = false }
        val replay = summary
        when (selected) {
            0 -> {
                val artists = replay?.artists.orEmpty()
                val ranked = remember(artists, snapshot) {
                    val entries = if (artists.isNotEmpty()) artists.map { Triple(it.title, it.artworkUrl, it.plays) }
                    else tracks.groupBy { it.artist }.map { (artist, rows) -> Triple(artist, null, rows.sumOf { it.plays }) }
                    entries.filter { it.first.isNotBlank() && it.third > 0 }.sortedByDescending { it.third }
                }
                val leader = ranked.firstOrNull()
                if (leader == null) V2Caption(stringResource(R.string.studio_panel_empty_tastes))
                else {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(
                        Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainerHighest))
                    ).padding(11.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            V2Art(leader.second, leader.first, 59, round = true)
                            Column(Modifier.weight(1f)) {
                                V2Caption(stringResource(R.string.studio_v2_your_no_1_artist))
                                Text(leader.first, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                V2Caption(studioPlayCount(leader.third))
                            }
                        }
                    }
                    ranked.take(if (all) 30 else 3).drop(1).forEachIndexed { index, artist ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            V2Caption((index + 2).toString())
                            V2Art(artist.second, artist.first, 43, round = true)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(artist.first, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                V2Caption(studioPlayCount(artist.third))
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
                val ranked = remember(replay) { replay?.songs.orEmpty().sortedByDescending { it.plays } }
                if (ranked.isEmpty()) {
                    val learned = tracks.filter { !it.title.isNullOrBlank() && it.plays > 0 }.sortedByDescending { it.plays }
                    if (learned.isEmpty()) V2Caption(stringResource(R.string.studio_panel_empty_tastes))
                    learned.take(if (all) 30 else 3).forEachIndexed { index, track ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            V2Caption((index + 1).toString())
                            V2Art(null, track.title.orEmpty(), 48)
                            Column(Modifier.weight(1f)) {
                                Text(track.title.orEmpty(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                V2Caption(track.artist + " · " + studioPlayCount(track.plays))
                                V2Progress(track.plays.toFloat() / learned.first().plays.coerceAtLeast(1), reduceMotion)
                            }
                        }
                    }
                    if (learned.size > 3) OutlinedButton(onClick = { all = !all }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(if (all) R.string.less else R.string.more)) }
                } else {
                    ranked.take(if (all) 30 else 3).forEachIndexed { index, track ->
                        V2SongRow(track.song, rank = index + 1, plays = track.plays,
                            progress = track.plays.toFloat() / ranked.first().plays.coerceAtLeast(1),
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
        if (genres.isEmpty()) V3Empty(Icons.Rounded.Headphones, stringResource(R.string.genres_pending))
        genres.take(5).forEach { genre ->
            val ratio = genre.ms.toFloat() / total
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(genre.title, Modifier.weight(1f))
                V2Caption(NumberFormat.getPercentInstance().format(ratio.toDouble()))
            }
            V2Progress(ratio, reduceMotion)
        }
    }
    V2Panel {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(
            Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainer))
        ).clickable(onClick = onReplay).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            V3Symbol(Icons.Rounded.AccessTime, 40)
            Column(Modifier.weight(1f)) {
                Text("Aurelis Replay", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                V2Caption(stringResource(R.string.replay_subtitle))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = colors.primary)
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
    reduceMotion: Boolean,
    onClear: () -> Unit,
) {
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val autoplayTaste by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val shareUsage by AppSettings.shareUsageData.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()

    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_personalization), Icons.Rounded.AutoAwesome)
        StudioToggleRow(R.string.intelligence_personalization, Icons.Rounded.AutoAwesome, enabled, AppSettings::setIntelligenceEnabled, reduceMotion)
        RowDivider()
        StudioToggleRow(R.string.studio_panel_home, Icons.Rounded.Home, home, AppSettings::setIntelligenceHome, reduceMotion, enabled)
        RowDivider()
        StudioToggleRow(R.string.studio_panel_library, Icons.Rounded.LibraryMusic, library, AppSettings::setIntelligenceLibrary, reduceMotion, enabled)
        RowDivider()
        StudioToggleRow(
            R.string.studio_panel_online, Icons.Rounded.Language, online, AppSettings::setIntelligenceOnlineDiscovery, reduceMotion, enabled,
            subtitle = stringResource(R.string.studio_panel_online_note),
        )
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_panel_playback), Icons.Rounded.GraphicEq)
        StudioToggleRow(R.string.studio_panel_continue, Icons.Rounded.PlaylistPlay, autoplayEnabled, AppSettings::setAutoplay, reduceMotion)
        RowDivider()
        StudioToggleRow(
            R.string.studio_panel_queue_tastes, Icons.Rounded.FavoriteBorder, autoplayTaste,
            AppSettings::setIntelligenceAutoplay, reduceMotion, enabled && autoplayEnabled,
            subtitle = stringResource(R.string.studio_panel_queue_note),
        )
        RowDivider()
        StudioToggleRow(R.string.studio_panel_mix, Icons.Rounded.Shuffle, mixingEnabled, AppSettings::setSmartFadeEnabled, reduceMotion)
    }
    V2Panel {
        V2Heading(stringResource(R.string.intelligence_performance), Icons.Rounded.Tune)
        V3Segments(listOf(stringResource(R.string.intelligence_mode_auto), stringResource(R.string.intelligence_mode_reduced),
            stringResource(R.string.intelligence_mode_balanced), stringResource(R.string.intelligence_mode_maximum)), performance.ordinal) {
            AppSettings.setIntelligencePerformance(IntelligencePerformanceMode.entries[it])
        }
        V2Caption(stringResource(R.string.intelligence_performance_description))
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_privacy), Icons.Rounded.Shield)
        // Reuse the single app-wide consent setting, not an independent telemetry switch.
        StudioToggleRow(R.string.share_usage_data, Icons.Rounded.Language, shareUsage,
            AppSettings::setShareUsageData, reduceMotion, subtitle = stringResource(R.string.share_usage_data_subtitle))
    }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_your_data), Icons.Rounded.PhoneAndroid)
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
    reduceMotion: Boolean,
    enabled: Boolean = true,
    subtitle: String? = null,
) {
    val title = stringResource(label)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        .semantics { contentDescription = title }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (icon != null) Icon(icon, null, tint = colors.primary.copy(alpha = if (enabled) 1f else .45f), modifier = Modifier.size(20.dp))
        else Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                color = colors.onSurface.copy(alpha = if (enabled) 1f else .45f))
            if (subtitle != null) V2Caption(subtitle)
        }
        V3SwitchVisual(checked, enabled, reduceMotion)
    }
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

@Composable
private fun V2Caption(value: String) {
    Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun V2Heading(value: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun V2Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp)
        .clip(shape).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant, shape).padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun V2Inner(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
private fun V2Metric(label: String, value: String, modifier: Modifier, reduceMotion: Boolean) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        EnterpriseAnimatedValue(value, reduceMotion, 16)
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
private fun studioPlayCount(plays: Int): String =
    stringResource(R.string.studio_v3_play_count, NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(plays))

@Composable
private fun V2SongRow(song: Song, highlighted: Boolean = false, rank: Int? = null, plays: Int? = null,
    progress: Float? = null, playing: Boolean = false, reduceMotion: Boolean = true, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val base = Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
    val decorated = if (highlighted) base.background(Brush.linearGradient(listOf(colors.primaryContainer, colors.surfaceContainerHighest))).padding(10.dp) else base.padding(vertical = 3.dp)
    Row(decorated, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rank != null) V2Caption(rank.toString())
        V2Art(song.thumbnailUrl, song.title, if (highlighted) 48 else 42)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (highlighted) V2Caption(stringResource(R.string.studio_v2_next_in_queue))
            Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            V2Caption(listOfNotNull(song.artist, if (plays != null) studioPlayCount(plays) else song.durationText).joinToString(" · "))
            if (progress != null) V2Progress(progress, reduceMotion)
        }
        if (playing) V3Equalizer(reduceMotion)
        if (onClick != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (playing) R.string.pause else R.string.play), tint = colors.primary, modifier = Modifier.size(17.dp))
            }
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
            V3Symbol(if (title == stringResource(R.string.studio_panel_session)) Icons.Rounded.AutoAwesome else Icons.Rounded.MusicNote, 35)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                V2Caption(subtitle)
            }
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Canvas(Modifier.fillMaxWidth().height(68.dp)) {
        repeat(3) { i ->
            val y = size.height * (i + 1) / 3f
            drawLine(colors.outlineVariant.copy(alpha = .6f), Offset(0f, y), Offset(size.width, y))
        }
        val spacing = size.width / values.size
        values.forEachIndexed { index, value ->
            val width = (spacing * .56f).coerceAtMost(18.dp.toPx())
            if (value == 0f) return@forEachIndexed
            val height = value / maximum * (size.height - 5.dp.toPx()) * scale
            drawRoundRect(colors.primary.copy(alpha = if (index >= values.size - 4) 1f else .55f),
                topLeft = Offset(spacing * (index + .5f) - width / 2, size.height - height),
                size = Size(width, height), cornerRadius = CornerRadius(3.dp.toPx()))
        }
    }
}

private data class V2ResourceSample(val at: Long, val cpu: Double?, val pss: Long?, val slots: Int, val slotLimit: Int, val threads: Int?)

@Composable
private fun V2Resources(visible: Boolean, reduceMotion: Boolean, actions: Long, fusionUses: Long) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var inViewport by remember { mutableStateOf(false) }
    var detailed by rememberSaveable { mutableStateOf(false) }
    var range by rememberSaveable { mutableStateOf(0) }
    var selected by rememberSaveable { mutableStateOf(0) }
    val window = listOf(60_000L, 300_000L, 900_000L)[range]
    val latency by AndroidFusionCore.latencyMs.collectAsStateWithLifecycle()
    val samples by produceState<List<V2ResourceSample>>(emptyList(), lifecycle, visible && inViewport) {
        if (!visible || !inViewport) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previousWall = SystemClock.elapsedRealtime()
            var previousCpu = Process.getElapsedCpuTime()
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            while (true) {
                delay(3000)
                val wall = SystemClock.elapsedRealtime()
                val cpu = Process.getElapsedCpuTime()
                val cpuLoad = if (wall > previousWall && cpu >= previousCpu) {
                    ((cpu - previousCpu).toDouble() / (wall - previousWall) / cores).coerceIn(0.0, 1.0)
                } else null
                previousWall = wall
                previousCpu = cpu
                val measured = withContext(Dispatchers.IO) {
                    val pss = runCatching { Debug.getPss() }.getOrNull()?.takeIf { it > 0 }?.times(1024L)
                    val threads = runCatching { java.io.File("/proc/self/status").useLines { lines ->
                        lines.firstOrNull { it.startsWith("Threads:") }?.substringAfter(':')?.trim()?.toIntOrNull()
                    } }.getOrNull()
                    V2ResourceSample(wall, cpuLoad, pss, IntelligenceComputeBudget.reservedSlots(), IntelligenceComputeBudget.workerLimit(), threads)
                }
                value = value.filter { wall - it.at <= 900_000L } + measured
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val last = samples.lastOrNull()
    val recent = remember(samples, window) { samples.filter { (last?.at ?: 0L) - it.at <= window } }
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 } }
    val number = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    val cpu = last?.cpu?.let { percent.format(it) } ?: "—"
    val ram = last?.pss?.let { Formatter.formatShortFileSize(context, it) } ?: "—"
    val duration = latency?.let { stringResource(R.string.studio_refine_milliseconds, number.format(it)) } ?: "—"
    val labels = listOf("CPU", "RAM", stringResource(R.string.studio_refine_fusion_duration),
        stringResource(R.string.studio_reserved_slots), stringResource(R.string.studio_v2_session_actions),
        "Fusion Core · " + stringResource(R.string.studio_v2_uses))
    val slots = last?.let { stringResource(R.string.studio_refine_slots, number.format(it.slots), number.format(it.slotLimit)) } ?: "—"
    val values = listOf(cpu, ram, duration, slots, number.format(actions), number.format(fusionUses))
    V2Panel(modifier = Modifier.onGloballyPositioned { inViewport = it.boundsInWindow().height > 0f }) {
        V2Heading(stringResource(R.string.studio_v2_live_resources), Icons.Rounded.GraphicEq)
        V3Segments(listOf(stringResource(R.string.seconds_short, 60), stringResource(R.string.minutes_short, 5),
            stringResource(R.string.minutes_short, 15)), range) { range = it }
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { column ->
                    val index = row * 3 + column
                    val shape = RoundedCornerShape(10.dp)
                    Column(Modifier.weight(1f).clip(shape)
                        .background(if (selected == index) colors.primaryContainer else colors.surfaceContainerHighest)
                        .selectable(selected == index, role = Role.Tab, onClick = { selected = index })
                        .padding(7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(labels[index], style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(values[index], style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (selected in listOf(0, 1, 3) && recent.isNotEmpty()) {
            V2Trend(recent, colors.primary, fixedMax = when (selected) { 0 -> 1.0; 3 -> IntelligenceComputeBudget.MAX_THREADS.toDouble(); else -> null }, windowMs = window) {
                when (selected) { 0 -> it.cpu; 1 -> it.pss?.toDouble(); else -> it.slots.toDouble() }
            }
        } else {
            Box(Modifier.fillMaxWidth().height(46.dp), contentAlignment = Alignment.Center) {
                V2Caption(stringResource(R.string.intelligence_no_data))
            }
        }
        V2Caption(stringResource(R.string.studio_v2_aurelis_music_process_usage_exclusive_per_model_usage_is_unavaila))
        TextButton(onClick = { detailed = !detailed }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (detailed) R.string.studio_v2_hide_statistics else R.string.studio_v2_view_full_statistics))
        }
        V2Expand(detailed, reduceMotion) {
            val loads = recent.mapNotNull { it.cpu }
            val memory = recent.mapNotNull { it.pss }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                V2Metric("CPU · max", loads.maxOrNull()?.let { percent.format(it) } ?: "—", Modifier.weight(1f), reduceMotion)
                V2Metric("CPU · Ø", loads.takeIf { it.isNotEmpty() }?.average()?.let { percent.format(it) } ?: "—", Modifier.weight(1f), reduceMotion)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                V2Metric(stringResource(R.string.studio_v2_peak_sampled_ram), memory.maxOrNull()?.let { Formatter.formatShortFileSize(context, it) } ?: "—", Modifier.weight(1f), reduceMotion)
                V2Metric("RAM · Ø", memory.takeIf { it.isNotEmpty() }?.average()?.toLong()?.let { Formatter.formatShortFileSize(context, it) } ?: "—", Modifier.weight(1f), reduceMotion)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                V2Metric(stringResource(R.string.studio_refine_process_threads), last?.threads?.toString() ?: "—", Modifier.weight(1f), reduceMotion)
                V2Metric(stringResource(R.string.studio_refine_ai_ram), "—", Modifier.weight(1f), reduceMotion)
            }
        }
    }
}

@Composable
private fun StudioModelUsage(
    enabled: Boolean,
    reduceMotion: Boolean,
    fusionUses: Long,
    processing: Boolean,
    installation: AndroidFusionCore.State,
    runtime: AndroidFusionCore.OnnxState,
) {
    val status = when {
        !enabled -> R.string.studio_panel_paused
        installation.checking || runtime.checking -> R.string.checking
        processing -> R.string.studio_refine_processing
        installation.failed || runtime.initializationFailure != null || runtime.inferenceFailure != null -> R.string.failed
        installation.verifiedCurrent && runtime.sessionReady -> R.string.studio_refine_ready
        else -> R.string.song_info_unavailable
    }
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    V2Panel {
        V2Heading(stringResource(R.string.studio_v2_intelligence_models), Icons.Rounded.AutoAwesome)
        StudioModelRow("Fusion Core 2.0", status, Icons.Rounded.AutoAwesome) {
            EnterpriseAnimatedValue(number.format(fusionUses), reduceMotion, 18)
            V2Caption(stringResource(R.string.studio_v2_uses))
        }
        StudioModelRow("Stream Intelligence", R.string.intelligence_beta, Icons.Rounded.GraphicEq) {}
    }
}

@Composable
private fun StudioModelRow(
    name: String,
    @StringRes status: Int,
    icon: ImageVector,
    statistics: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    V2Inner {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.semantics(mergeDescendants = true) { contentDescription = name }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            V3Symbol(icon, 30)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                V2Caption(stringResource(status))
            }
            Column(horizontalAlignment = Alignment.End, content = statistics)
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        if (expanded) {
            if (name == "Fusion Core 2.0") {
                val latency by AndroidFusionCore.latencyMs.collectAsStateWithLifecycle()
                V2Caption(stringResource(R.string.studio_refine_fusion_duration) + " · " + (latency?.let { stringResource(R.string.studio_refine_milliseconds, NumberFormat.getNumberInstance().format(it)) } ?: "—"))
                V2Caption(stringResource(R.string.studio_refine_ai_ram) + " · —")
            } else V2Caption(stringResource(R.string.asi_neural_unavailable))
        }
    }
}

@Composable
private fun V2Trend(
    samples: List<V2ResourceSample>,
    color: Color,
    fixedMax: Double? = null,
    windowMs: Long = 60_000L,
    measure: (V2ResourceSample) -> Double?,
) {
    val values = remember(samples, measure) { samples.map(measure) }
    val latest = samples.lastOrNull()?.at ?: 0L
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(52.dp)) {
        repeat(3) { i -> val y = size.height * (i + 1) / 4; drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f) }
        val max = (fixedMax ?: ((values.filterNotNull().maxOrNull() ?: 0.0) * 1.15)).coerceAtLeast(0.001)
        var previous: Offset? = null
        values.forEachIndexed { i, value ->
            if (value == null) previous = null
            else {
                val x = size.width * (1f - (latest - samples[i].at).toFloat() / windowMs.toFloat())
                val point = Offset(x, size.height * (.95f - .90f * (value / max).toFloat().coerceIn(0f, 1f)))
                previous?.let { last ->
                    val fill = Path().apply { moveTo(last.x, last.y); lineTo(point.x, point.y); lineTo(point.x, size.height); lineTo(last.x, size.height); close() }
                    drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = .2f), Color.Transparent)))
                    drawLine(color, last, point, strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
                }
                drawCircle(color, 1.8.dp.toPx(), point)
                previous = point
            }
        }
    }
}

@Composable
private fun V2NavigationButton(@StringRes label: Int, onClick: () -> Unit) {
    val title = stringResource(label)
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = title }) { Text(title) }
}

@Composable
private fun V3Switch(checked: Boolean, enabled: Boolean, label: String, reduceMotion: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.size(width = 48.dp, height = 48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        V3SwitchVisual(checked, enabled, reduceMotion)
    }
}

@Composable
private fun V3SwitchVisual(checked: Boolean, enabled: Boolean, reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    val fraction by animateFloatAsState(if (checked) 1f else 0f, if (reduceMotion) snap() else tween(180), label = "switch position")
    Canvas(Modifier.size(36.dp, 22.dp)) {
        val alpha = if (enabled) 1f else .4f
        drawRoundRect((if (checked) colors.primary else colors.outlineVariant).copy(alpha = alpha), cornerRadius = CornerRadius(size.height / 2))
        val radius = 7.5.dp.toPx()
        val margin = 3.dp.toPx()
        drawCircle((if (checked) colors.onPrimary else colors.onSurfaceVariant).copy(alpha = alpha), radius,
            Offset(margin + radius + (size.width - 2 * (margin + radius)) * fraction, size.height / 2))
    }
}

@Composable
private fun V3Symbol(icon: ImageVector, size: Int) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(11.dp)).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size((size * .53f).dp))
    }
}

@Composable
private fun V3Thinking(working: Boolean, enabled: Boolean, @StringRes label: Int, reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(label)
    // Only animate while the runtime reports actual work, never invented progress.
    var inViewport by remember { mutableStateOf(false) }
    val phase = if (working && inViewport && !reduceMotion) {
        rememberInfiniteTransition(label = "Aurelis processing").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1450, easing = LinearEasing)), label = "processing pulse")
    } else null
    Row(Modifier.fillMaxWidth().onGloballyPositioned { inViewport = it.boundsInWindow().height > 0f }
        .clip(RoundedCornerShape(13.dp)).background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.surfaceContainerHighest)))
        .padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val tint = if (enabled) colors.primary else colors.onSurfaceVariant
                val rotation = phase?.value ?: 0f
                val pulse = if (phase != null) .5f + .5f * sin(rotation * 6.283185f) else .35f
                drawCircle(tint.copy(alpha = .10f + pulse * .09f), radius = size.minDimension * (.38f + pulse * .08f))
                drawCircle(tint.copy(alpha = .28f), radius = size.minDimension * .43f, style = Stroke(1.dp.toPx()))
                if (working) {
                    drawArc(tint, startAngle = rotation * 360f - 90f, sweepAngle = 105f, useCenter = false,
                        topLeft = Offset(size.width * .07f, size.height * .07f), size = Size(size.width * .86f, size.height * .86f),
                        style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            Icon(if (enabled) Icons.Rounded.AutoAwesome else Icons.Rounded.Pause, null, tint = if (enabled) colors.primary else colors.onSurfaceVariant, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(description, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (working) {
                Canvas(Modifier.width(37.dp).height(8.dp)) {
                    repeat(3) { i ->
                        val v = phase?.let { .35f + .65f * abs(sin(it.value * 6.283185f - i * .85f)) } ?: 1f
                        drawCircle(colors.primary.copy(alpha = v), radius = 2.5.dp.toPx(), center = Offset((5 + i * 12).dp.toPx(), size.height / 2))
                    }
                }
            } else V2Caption(stringResource(R.string.intelligence_privacy))
        }
    }
}

@Composable
private fun V3Outline(@StringRes label: Int, onClick: () -> Unit) {
    val title = stringResource(label)
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun V3Empty(icon: ImageVector, label: String) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHighest).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(icon, null, tint = colors.primary, modifier = Modifier.size(25.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun V3Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(colors.background).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, label ->
            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
                .background(if (selected == i) colors.primaryContainer else Color.Transparent)
                .selectable(selected = selected == i, role = Role.Tab, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = if (selected == i) colors.primary else colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun V3TimelineDot(previous: Boolean, continuing: Boolean) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.width(12.dp).height(46.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        if (previous) drawLine(colors.outlineVariant, Offset(center.x, 0f), center)
        if (continuing) drawLine(colors.outlineVariant, center, Offset(center.x, size.height))
        drawCircle(colors.primary.copy(alpha = .16f), 5.dp.toPx())
        drawCircle(colors.primary, 3.dp.toPx())
    }
}

@Composable
private fun V3Equalizer(reduceMotion: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    var inViewport by remember { mutableStateOf(false) }
    val phase = if (inViewport && !reduceMotion) {
        rememberInfiniteTransition(label = "playing").animateFloat(
            0f, 6.283185f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "equalizer")
    } else null
    Canvas(Modifier.size(19.dp, 20.dp).onGloballyPositioned {
        inViewport = it.boundsInWindow().height > 0f
    }) {
        val position = phase?.value ?: 0f
        repeat(4) { i ->
            val h = size.height * (.3f + .6f * abs(sin(position + i * 1.1f)))
            val x = size.width * (i + .5f) / 4
            drawLine(color, Offset(x, (size.height-h)/2), Offset(x, (size.height+h)/2), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
