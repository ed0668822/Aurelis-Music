// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import com.music.aurelis.playback.AutoMixVisualFeed
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.music.aurelis.R
import com.music.aurelis.data.model.QueueTier
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.RankedEntry
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.AutoplayDiscovery
import com.music.aurelis.data.settings.AutoplayDiscoverySettings
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceDiagnostics
import com.music.aurelis.intelligence.IntelligenceCore
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceProfileFacts
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.intelligence.NeuralPreferenceModel
import com.music.aurelis.playback.AutoplayReason
import com.music.aurelis.playback.LocalAutoplaySource
import com.music.aurelis.playback.rememberMediaController
import com.music.aurelis.playback.rememberPlayerState
import com.music.aurelis.ui.components.IosSwitch
import com.music.aurelis.ui.components.BottomTab
import com.music.aurelis.ui.components.FloatingBottomBar
import com.music.aurelis.ui.components.GlassNavBar
import com.music.aurelis.ui.components.LocalLiquidGlassEnabled
import com.music.aurelis.ui.components.isGlassSupported
import com.music.aurelis.ui.components.floatingtabbar.rememberFloatingTabBarScrollConnection
import dev.chrisbanes.haze.HazeState
import java.text.DateFormat
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

internal enum class IntelligenceSettingsPage(val title: Int) {
    ACTIVITY(R.string.activity),
    MEMORY(R.string.intelligence_memory_storage),
    PROFILE(R.string.intelligence_profile_title),
    LEARNING(R.string.intelligence_studio_learning_signals),
    ADVANCED(R.string.intelligence_v2_model),
    RESOURCES(R.string.studio_resources),
    MODEL_DETAILS(R.string.studio_model_technical),
    PRIVACY(R.string.intelligence_privacy),
    DIAGNOSTICS(R.string.intelligence_dashboard_diagnostics),
    AUTOMIX(R.string.smart_mix_title),
    AUTOPLAY(R.string.intelligence_autoplay_title),
}

@Composable
internal fun IntelligenceProfileContent(
    snapshot: IntelligenceSnapshot,
    hasStorageError: Boolean,
    clearing: Boolean,
    displayName: String,
    avatarUrl: String?,
    reduceMotion: Boolean,
    onReplay: () -> Unit,
    onClear: () -> Unit,
    onLearning: () -> Unit,
    onMemory: () -> Unit,
) {
    val rows = snapshot.tracks.values
    val empty = stringResource(R.string.intelligence_no_data)
    // Keying the calculation also clears a stale summary immediately after reset.
    val summary = key(snapshot) {
        val computed by produceState<IntelligenceTasteSummary?>(null) {
            if (rows.isNotEmpty()) {
                value = withContext(Dispatchers.Default) { IntelligenceTasteSummary.from(rows, snapshot.model()) }
            }
        }
        computed
    }

    var detailsExpanded by rememberSaveable(snapshot.resetEpoch) { mutableStateOf(false) }
    val counts = remember(snapshot.tracks) { IntelligenceProfileFacts.counts(snapshot.tracks) }

    MusicProfileHeader(displayName, avatarUrl, rows.size, reduceMotion)
    StudioMetricGrid(listOf(
        StudioMetric(R.string.intelligence_v2_remembered, counts.remembered),
        StudioMetric(R.string.artists, counts.artists),
        StudioMetric(R.string.like, counts.likes),
        StudioMetric(R.string.dislike, counts.dislikes),
    ), onClick = onMemory, reduceMotion = reduceMotion)
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(icon = Icons.Rounded.BarChart, title = stringResource(R.string.intelligence_studio_learning_signals), onClick = onLearning)
        RowDivider()
        SettingsRow(icon = Icons.Rounded.Memory, title = stringResource(R.string.intelligence_memory_storage), onClick = onMemory)
    }
    MusicProfileReplay(reduceMotion, onReplay)
    StudioPersonalDetails()
    summary?.let { taste ->
        if (taste.preferred.isNotEmpty() || taste.albums.isNotEmpty()) {
            SettingsGroup(header = stringResource(R.string.intelligence_personalization)) {
                if (taste.preferred.isNotEmpty()) {
                    SettingsRow(
                        icon = Icons.Rounded.LibraryMusic,
                        title = stringResource(R.string.intelligence_preferred),
                        subtitle = taste.preferred.joinToString("\n"),
                        subtitleMaxLines = Int.MAX_VALUE,
                    )
                }
                if (taste.albums.isNotEmpty()) {
                    if (taste.preferred.isNotEmpty()) RowDivider()
                    SettingsRow(
                        icon = Icons.Rounded.LibraryMusic,
                        title = stringResource(R.string.intelligence_profile_albums),
                        subtitle = taste.albums.joinToString("\n") { (album, artist) -> "$album · $artist" },
                        subtitleMaxLines = Int.MAX_VALUE,
                    )
                }
            }
        }
    }
    if (summary != null) SettingsGroup(header = stringResource(R.string.intelligence_knowledge)) {
        if (summary != null) {
            SettingsRow(
                icon = Icons.Rounded.BarChart,
                title = stringResource(R.string.intelligence_studio_learning_signals),
                onClick = { detailsExpanded = !detailsExpanded },
                trailing = {
                    SettingsGlyph(
                        R.drawable.settings_next,
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        Modifier.size(18.dp).graphicsLayer { rotationZ = if (detailsExpanded) -90f else 90f },
                        stringResource(if (detailsExpanded) R.string.less else R.string.more),
                    )
                },
            )
        }
        if (detailsExpanded) summary?.let { taste ->
            RowDivider()
            SettingsRow(
                title = stringResource(R.string.intelligence_profile_title),
                subtitle = stringResource(
                    R.string.intelligence_learned_counts, rows.size, taste.artists,
                    rows.sumOf { it.plays }, rows.count { it.rating == 1 },
                    rows.sumOf { it.skips }, rows.count { it.rating == -1 },
                ),
                subtitleMaxLines = Int.MAX_VALUE,
            )
            if (taste.lowerAffinity.isNotEmpty()) {
                RowDivider()
                SettingsRow(
                    icon = Icons.Rounded.MusicOff,
                    title = stringResource(R.string.intelligence_avoided),
                    subtitle = taste.lowerAffinity.joinToString("\n"),
                    subtitleMaxLines = Int.MAX_VALUE,
                )
            }
            RowDivider()
            val tempo = taste.meanBpm?.let { stringResource(R.string.intelligence_bpm, it) } ?: empty
            SettingsRow(
                icon = Icons.Rounded.GraphicEq,
                title = stringResource(R.string.intelligence_acoustic),
                subtitle = stringResource(R.string.intelligence_acoustic_counts, taste.acousticTracks, tempo),
            )
            taste.updatedAt?.let {
                RowDivider()
                SettingsRow(
                    title = stringResource(R.string.intelligence_profile_updated),
                    subtitle = DateFormat.getDateTimeInstance().format(Date(it)),
                )
            }
        }
    }
    if (rows.isNotEmpty() || hasStorageError) {
        SettingsGroup {
            SettingsRow(icon = Icons.Rounded.DeleteSweep, title = stringResource(R.string.intelligence_clear),
                subtitle = stringResource(R.string.intelligence_clear_description), enabled = !clearing,
                iconTint = MaterialTheme.colorScheme.error, onClick = onClear)
        }
    }
}

@Composable
internal fun IntelligenceEmblem(enabled: Boolean, reduceMotion: Boolean) {
    val palette = MaterialTheme.colorScheme
    val ink = if (enabled) palette.primary else palette.onSurfaceVariant
    val reveal = remember(enabled, reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(reveal) {
        if (!reduceMotion) reveal.animateTo(1f, tween(340))
    }
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(15.dp))
            .background(ink.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        SettingsGlyph(R.drawable.settings_intelligence, ink, Modifier.size(28.dp).graphicsLayer {
            scaleX = 0.82f + 0.18f * reveal.value
            scaleY = scaleX
            rotationZ = (reveal.value - 1f) * 8f
        })
    }
}

@Composable
private fun MusicProfileHeader(displayName: String, avatarUrl: String?, learnedTracks: Int, reduceMotion: Boolean) {
    val palette = MaterialTheme.colorScheme
    val context = LocalContext.current
    val violet = palette.onSurface
    val teal = palette.onSurfaceVariant
    val gradient = remember(palette.surfaceContainer, violet, teal) {
        Brush.linearGradient(listOf(
            violet.copy(alpha = 0.26f).compositeOver(palette.surfaceContainer),
            teal.copy(alpha = 0.13f).compositeOver(palette.surfaceContainer),
            palette.surfaceContainer,
        ))
    }
    val motion = remember(reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(motion) {
        if (!reduceMotion) motion.animateTo(1f, animationSpec = tween(330))
    }
    val avatar = remember(context, avatarUrl) {
        avatarUrl?.takeIf { it.isNotBlank() }?.let { url ->
            // Reuse an existing avatar without contacting a music provider.
            ImageRequest.Builder(context).data(url).networkCachePolicy(CachePolicy.DISABLED).build()
        }
    }
    SettingsGroup(topSpacing = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .graphicsLayer {
                    alpha = motion.value
                    translationY = (1f - motion.value) * 10.dp.toPx()
                }
                .background(gradient)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier.size(66.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(violet, teal))).padding(2.dp)
                    .clip(CircleShape).background(palette.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                SettingsGlyph(R.drawable.settings_profile, palette.primary, Modifier.size(30.dp))
                if (avatar != null) {
                    AsyncImage(avatar, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    displayName.ifBlank { stringResource(R.string.default_replay_holder) },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.intelligence_profile_private),
                    color = palette.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.intelligence_profile_summary, learnedTracks),
                    color = palette.onSurface, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private sealed interface ProfileReplayState {
    data object Loading : ProfileReplayState
    data object Unavailable : ProfileReplayState
    data class Ready(val summary: ReplaySummary) : ProfileReplayState
}

@Composable
private fun MusicProfileReplay(reduceMotion: Boolean, onReplay: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(ReplayPeriod.ALL_TIME) }
    val periodLabel = stringResource(
        if (period == ReplayPeriod.ALL_TIME) R.string.replay_period_lifetime else R.string.this_month,
    )
    val state by produceState<ProfileReplayState>(ProfileReplayState.Loading, period) {
        value = ProfileReplayState.Loading
        try {
            value = ProfileReplayState.Ready(ListeningStats.summary(period, resolveMissingArtistFacts = false))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = ProfileReplayState.Unavailable
        }
    }
    val replay = (state as? ProfileReplayState.Ready)?.summary
    SettingsGroup(header = stringResource(R.string.intelligence_studio_listening_activity)) {
        SettingsRow(
            title = stringResource(R.string.studio_profile_period),
            value = periodLabel,
            onClick = {
                period = if (period == ReplayPeriod.ALL_TIME) ReplayPeriod.THIS_MONTH else ReplayPeriod.ALL_TIME
            },
        )
        RowDivider()
        if (state == ProfileReplayState.Loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        } else if (replay == null || replay.totalMs <= 0L) {
            SettingsRow(
                title = periodLabel,
                subtitle = stringResource(if (state == ProfileReplayState.Unavailable) R.string.something_went_wrong else R.string.intelligence_no_data),
            )
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = profileDuration(replay.totalMs),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.intelligence_studio_activity_summary, replay.distinctSongs, replay.distinctArtists, replay.totalPlays),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.replay_private_counting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (replay.artists.isNotEmpty()) {
                RowDivider()
                MusicProfileChart(stringResource(R.string.top_artists), replay.artists, reduceMotion)
            }
            if (replay.albums.isNotEmpty()) {
                RowDivider()
                MusicProfileChart(stringResource(R.string.top_albums), replay.albums, reduceMotion)
            }
            if (replay.songs.isNotEmpty()) {
                RowDivider()
                val songs = remember(replay.songs) {
                    replay.songs.take(5).map { (song, millis, plays) ->
                        RankedEntry(song.title, song.artist, null, null, millis, plays)
                    }
                }
                MusicProfileChart(stringResource(R.string.top_songs), songs, reduceMotion)
            }
            val context = LocalContext.current
            val hours = remember(context, replay.hourOfDay) {
                val time = android.text.format.DateFormat.getTimeFormat(context)
                replay.hourOfDay.mapIndexedNotNull { hour, millis ->
                    if (millis <= 0) return@mapIndexedNotNull null
                    val calendar = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, hour)
                        set(java.util.Calendar.MINUTE, 0)
                    }
                    RankedEntry(time.format(calendar.time), null, null, null, millis, 0)
                }.sortedByDescending { it.ms }
            }
            if (hours.isNotEmpty()) {
                RowDivider()
                MusicProfileChart(stringResource(R.string.studio_memory_hours), hours, reduceMotion)
            }
            if (replay.genres.isNotEmpty()) {
                RowDivider()
                MusicProfileChart(stringResource(R.string.top_genres), replay.genres, reduceMotion)
            }
            StudioReleaseEra(replay.songs)
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.BarChart,
                title = stringResource(R.string.replay),
                onClick = onReplay,
            )
        }
    }
}

@Composable
private fun MusicProfileChart(title: String, items: List<RankedEntry>, reduceMotion: Boolean) {
    val progress = remember(items, reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(progress) {
        if (!reduceMotion) progress.animateTo(1f, tween(420, easing = androidx.compose.animation.core.LinearEasing))
    }
    val best = items.take(5)
    val maximum = best.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        var selected by rememberSaveable(title) { mutableStateOf(-1) }
        best.forEachIndexed { index, entry ->
            val showsDetails = entry.plays > 0 || !entry.subtitle.isNullOrBlank()
            Column(
                modifier = if (showsDetails) Modifier.clickable(role = Role.Button) {
                    selected = if (selected == index) -1 else index
                }.padding(vertical = 6.dp) else Modifier,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(entry.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        profileDuration(entry.ms),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
                val fraction = (entry.ms.toDouble() / maximum).coerceIn(0.0, 1.0).toFloat()
                Canvas(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))) {
                    drawRect(colors.primary.copy(alpha = .12f))
                    val delay = index * .10f
                    val sweep = if (reduceMotion) 1f else ((progress.value - delay) / (1f - delay)).coerceIn(0f, 1f)
                    drawRect(colors.primary.copy(alpha = .82f), size = Size(size.width * fraction * sweep, size.height))
                }
                if (selected == index) {
                    val details = listOfNotNull(
                        entry.subtitle?.takeIf { it.isNotBlank() },
                        entry.plays.takeIf { it > 0 }?.let {
                            pluralStringResource(R.plurals.replay_play_count, it, NumberFormat.getIntegerInstance().format(it))
                        },
                    )
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun profileDuration(milliseconds: Long): String {
    val seconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    return if (seconds < 60L) stringResource(R.string.seconds_short, seconds)
    else profileMinutes(seconds / 60L)
}

@Composable
private fun profileMinutes(minutes: Long): String = pluralStringResource(
    R.plurals.replay_minutes_unit,
    minutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
    NumberFormat.getIntegerInstance().format(minutes),
)

@Composable
internal fun IntelligenceAutoPlayContent(
    intelligenceEnabled: Boolean,
    autoplayEnabled: Boolean,
    personalized: Boolean,
    diagnostics: IntelligenceDiagnostics,
    reduceMotion: Boolean,
) {
    val context = LocalContext.current
    val playback = rememberPlayerState(rememberMediaController())
    val evidence by LocalAutoplaySource.evidence.collectAsStateWithLifecycle()
    val queue = playback.queue
    val queueIndex = playback.queueIndex
    val preventRepeats by AppSettings.dontRepeatSuggestions.collectAsStateWithLifecycle()
    val upcoming = remember(queue, queueIndex) {
        queue.asSequence().drop((queueIndex + 1).coerceAtLeast(0))
            .filter { it.queueTier == QueueTier.AUTOPLAY }.toList()
    }
    SettingsGroup(topSpacing = 12.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = .09f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlaylistPlay, contentDescription = null, modifier = Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.intelligence_autoplay_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.intelligence_dashboard_autoplay), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.PlaylistPlay,
            title = stringResource(R.string.intelligence_autoplay_title),
            trailing = { IosSwitch(checked = autoplayEnabled, onCheckedChange = AppSettings::setAutoplay) },
            onClick = { AppSettings.setAutoplay(!autoplayEnabled) },
        )
        RowDivider()
        val available = intelligenceEnabled && autoplayEnabled
        SettingsRow(
            icon = Icons.Rounded.AutoAwesome,
            title = stringResource(R.string.intelligence_autoplay),
            subtitle = stringResource(R.string.intelligence_autoplay_description),
            enabled = available,
            trailing = {
                IosSwitch(checked = personalized && available, enabled = available,
                    onCheckedChange = AppSettings::setIntelligenceAutoplay)
            },
            onClick = if (available) ({ AppSettings.setIntelligenceAutoplay(!personalized) }) else null,
        )
    }
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            title = stringResource(R.string.dont_repeat_songs),
            subtitle = stringResource(R.string.dont_repeat_songs_subtitle),
            trailing = { IosSwitch(checked = preventRepeats, onCheckedChange = AppSettings::setDontRepeatSuggestions) },
            onClick = { AppSettings.setDontRepeatSuggestions(!preventRepeats) },
        )
    }
    val discovery by AutoplayDiscoverySettings.mode.collectAsStateWithLifecycle()
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { AutoplayDiscoverySettings.load(context) }
    }
    SettingsGroup(header = stringResource(R.string.studio_autoplay_local_discovery)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = when (discovery) {
                AutoplayDiscovery.FAMILIAR -> R.string.studio_autoplay_familiar
                AutoplayDiscovery.BALANCED -> R.string.studio_autoplay_balanced
                AutoplayDiscovery.EXPLORE -> R.string.studio_autoplay_explore
            }
            val localizedTitle = stringResource(title)
            Text(localizedTitle, style = MaterialTheme.typography.titleMedium)
            Slider(value = discovery.ordinal.toFloat(), valueRange = 0f..2f, steps = 1,
                onValueChange = { value ->
                    val option = AutoplayDiscovery.entries[kotlin.math.round(value).toInt().coerceIn(0, 2)]
                    if (option != AutoplayDiscoverySettings.mode.value) AutoplayDiscoverySettings.set(context, option)
                }, modifier = Modifier.semantics { contentDescription = localizedTitle })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.studio_autoplay_familiar), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.studio_autoplay_explore), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(when (discovery) {
                AutoplayDiscovery.FAMILIAR -> R.string.studio_discovery_familiar_note
                AutoplayDiscovery.BALANCED -> R.string.studio_discovery_balanced_note
                AutoplayDiscovery.EXPLORE -> R.string.studio_discovery_explore_note
            }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    StudioMetricGrid(
        listOf(
            StudioMetric(R.string.intelligence_v2_autoplay_runs, diagnostics.autoplayRuns),
            StudioMetric(R.string.queued, upcoming.size.toLong()),
            StudioMetric(R.string.artists, upcoming.map { it.artist }.distinct().size.toLong()),
        ),
        reduceMotion = reduceMotion,
    )
    val memory by IntelligenceMemory.snapshot.collectAsStateWithLifecycle()
    val feedbackScope = rememberCoroutineScope()
    if (upcoming.isNotEmpty()) SettingsGroup(header = stringResource(R.string.queue)) {
        upcoming.take(5).forEachIndexed { index, song ->
            if (index > 0) RowDivider()
            val details = song.queueEntryId?.let(evidence::get)
            val rationale = details?.let {
                stringResource(when (it.reason) {
                    AutoplayReason.FAVORITE -> R.string.like
                    AutoplayReason.MIX -> R.string.smart_mix_title
                    AutoplayReason.PREFERENCE -> R.string.intelligence_personalization
                    AutoplayReason.ARTIST -> R.string.studio_autoplay_same_artist
                    AutoplayReason.HISTORY -> R.string.studio_autoplay_played_before
                    AutoplayReason.LIBRARY -> R.string.local_music
                })
            }
            val similarity = details?.acousticSimilarity?.takeIf { it.isFinite() }?.let {
                stringResource(R.string.studio_autoplay_similarity, NumberFormat.getPercentInstance().format(it))
            }
            SettingsRow(
                title = song.title,
                subtitle = listOfNotNull(song.artist, rationale, similarity).joinToString(" · "),
                iconContent = {
                    AsyncImage(
                        model = song.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                },
            )
            if (intelligenceEnabled && autoplayEnabled && personalized && !song.localUri.isNullOrBlank()) {
                val rating = memory.tracks[song.localUri]?.rating ?: 0
                Row(Modifier.fillMaxWidth().padding(horizontal = ROW_INSET),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = rating != 1, onClick = {
                        feedbackScope.launch { withContext(Dispatchers.IO) { IntelligenceMemory.rate(song, 1) } }
                    }) { Text(stringResource(R.string.studio_more_like) + if (rating == 1) " ✓" else "") }
                    TextButton(enabled = rating != -1, onClick = {
                        feedbackScope.launch { withContext(Dispatchers.IO) { IntelligenceMemory.rate(song, -1) } }
                    }) { Text(stringResource(R.string.studio_less_like) + if (rating == -1) " ✓" else "") }
                }
            }
        }
        SettingsRow(title = stringResource(R.string.studio_feedback_note), subtitleMaxLines = Int.MAX_VALUE)
    }
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(title = stringResource(R.string.intelligence_privacy), subtitle = stringResource(R.string.intelligence_privacy_description), subtitleMaxLines = Int.MAX_VALUE)
    }
}

@Composable
internal fun StudioEngineLinks(
    onDiagnostics: () -> Unit,
    onResources: () -> Unit,
    onModelDetails: () -> Unit,
    onPrivacy: () -> Unit,
) {
    val engine = stringResource(R.string.intelligence_studio_engine_status)
    val resources = stringResource(R.string.studio_resources)
    val technical = stringResource(R.string.studio_model_technical)
    val privacy = stringResource(R.string.intelligence_privacy)
    SettingsGroup(topSpacing = 12.dp) {
        Row(Modifier.fillMaxWidth()) {
            EngineLink(engine, onDiagnostics, Modifier.weight(1f))
            EngineLink(resources, onResources, Modifier.weight(1f))
        }
        RowDivider()
        Row(Modifier.fillMaxWidth()) {
            EngineLink(technical, onModelDetails, Modifier.weight(1f))
            EngineLink(privacy, onPrivacy, Modifier.weight(1f))
        }
    }
}

@Composable
private fun EngineLink(label: String, onClick: () -> Unit, modifier: Modifier) {
    TextButton(onClick = onClick, modifier = modifier.semantics { contentDescription = label }) {
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun IntelligenceAdvancedContent(
    enabled: Boolean,
    personalizeHome: Boolean,
    personalizeLibrary: Boolean,
    online: Boolean,
    performance: IntelligencePerformanceMode,
) {
    SettingsGroup(header = stringResource(R.string.intelligence_personalization), topSpacing = 12.dp) {
        SettingsRow(
            icon = Icons.Rounded.LibraryMusic, title = stringResource(R.string.intelligence_home),
            subtitle = stringResource(R.string.intelligence_home_description), enabled = enabled,
            trailing = {
                IosSwitch(checked = personalizeHome, enabled = enabled, onCheckedChange = AppSettings::setIntelligenceHome)
            },
            onClick = if (enabled) ({ AppSettings.setIntelligenceHome(!personalizeHome) }) else null,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.LibraryMusic, title = stringResource(R.string.intelligence_library_order),
            subtitle = stringResource(R.string.intelligence_library_order_description), enabled = enabled,
            trailing = {
                IosSwitch(checked = personalizeLibrary, enabled = enabled, onCheckedChange = AppSettings::setIntelligenceLibrary)
            },
            onClick = if (enabled) ({ AppSettings.setIntelligenceLibrary(!personalizeLibrary) }) else null,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.AutoAwesome, title = stringResource(R.string.intelligence_online),
            subtitle = stringResource(R.string.intelligence_online_description), enabled = enabled,
            subtitleMaxLines = Int.MAX_VALUE,
            trailing = { IosSwitch(checked = online, enabled = enabled, onCheckedChange = AppSettings::setIntelligenceOnlineDiscovery) },
            onClick = if (enabled) ({ AppSettings.setIntelligenceOnlineDiscovery(!online) }) else null,
        )
    }
    SettingsGroup {
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_performance),
            subtitle = stringResource(R.string.intelligence_performance_description), enabled = enabled)
        SegmentedControl(
            options = listOf(
                stringResource(R.string.intelligence_mode_auto),
                stringResource(R.string.intelligence_mode_reduced),
                stringResource(R.string.intelligence_mode_balanced),
                stringResource(R.string.intelligence_mode_maximum),
            ),
            selectedIndex = performance.ordinal,
            onSelect = { AppSettings.setIntelligencePerformance(IntelligencePerformanceMode.entries[it]) },
            enabled = enabled,
            modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
        )
    }

}

@Composable
private fun IntelligenceMemoryUsageRow(snapshot: IntelligenceSnapshot) {
    val context = LocalContext.current
    // Reset immediately when the profile changes, and never serialize on the UI thread.
    val bytes = key(snapshot) {
        val computed by produceState<Long?>(null) {
            value = if (snapshot.tracks.isEmpty()) 0L else withContext(Dispatchers.Default) {
                IntelligenceProfileFacts.storedPayloadBytes(snapshot.tracks)
            }
        }
        computed
    }
    val size = bytes?.let { Formatter.formatShortFileSize(context, it) }
        ?: stringResource(R.string.checking)
    SettingsRow(
        icon = Icons.Rounded.BarChart,
        title = stringResource(R.string.intelligence_memory_storage),
        subtitle = stringResource(R.string.intelligence_memory_storage_description, snapshot.tracks.size, size),
        subtitleMaxLines = Int.MAX_VALUE,
    )
}

@Composable
internal fun IntelligenceDiagnosticsContent(
    snapshot: IntelligenceSnapshot,
    diagnostics: IntelligenceDiagnostics,
    state: Int,
    reduceMotion: Boolean = true,
    learningOnly: Boolean = false,
) {
    val context = LocalContext.current
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val prepared by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val rows = snapshot.tracks.values
    val positives = rows.count { NeuralPreferenceModel.evidenceClass(it) == 1 }
    val negatives = rows.count { NeuralPreferenceModel.evidenceClass(it) == -1 }
    val budget = IntelligenceBudget.resolve(context, performance)
    val usableProfile = prepared?.takeIf { enabled && it.usableFor(snapshot, budget.examples) }
    val trained = usableProfile?.neural
    val trainingState = when {
        !enabled -> R.string.intelligence_profile_training_paused
        budget.examples < 48 -> R.string.intelligence_profile_training_limited
        positives < NeuralPreferenceModel.MIN_EXAMPLES_PER_CLASS ||
            negatives < NeuralPreferenceModel.MIN_EXAMPLES_PER_CLASS -> R.string.intelligence_profile_training_needs_evidence
        trained != null && usableProfile?.revision == snapshot.revision -> R.string.intelligence_profile_training_ready
        trained != null -> R.string.intelligence_profile_training_previous
        usableProfile?.revision == snapshot.revision -> R.string.intelligence_profile_training_adaptive
        else -> R.string.intelligence_profile_training_pending
    }
    val empty = stringResource(R.string.intelligence_no_data)
    val lastRun = diagnostics.lastRun.takeIf { it > 0L }?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: empty
    if (learningOnly) {
        StudioLearningOverview(snapshot, reduceMotion)
        SettingsGroup(header = stringResource(R.string.intelligence_training_readiness), topSpacing = 8.dp) {
            SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(trainingState),
                subtitle = stringResource(R.string.intelligence_training_readiness_description, positives, negatives),
                subtitleMaxLines = Int.MAX_VALUE)
            if (trained != null) {
                RowDivider()
                SettingsRow(title = stringResource(R.string.intelligence_v2_examples),
                    value = NumberFormat.getIntegerInstance().format(trained.examples),
                    subtitle = stringResource(R.string.studio_memory_examples, trained.positiveExamples, trained.negativeExamples))
            }
        }
    } else StudioMetricGrid(
        listOf(
            StudioMetric(R.string.intelligence_v2_home_runs, diagnostics.homeRuns),
            StudioMetric(R.string.intelligence_v2_autoplay_runs, diagnostics.autoplayRuns),
            StudioMetric(R.string.intelligence_v2_examples, trained?.examples?.toLong()),
            StudioMetric(R.string.intelligence_v2_acoustic, rows.count { it.acoustic != null }.toLong()),
        ), reduceMotion = reduceMotion,
    )
    SettingsGroup(topSpacing = 12.dp) {
        if (!learningOnly) {
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.intelligence_dashboard_model_name),
            subtitle = bundledIntelligenceModelLabel() + "\n" +
                stringResource(R.string.intelligence_dashboard_integrity),
            subtitleMaxLines = Int.MAX_VALUE,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.BarChart,
            title = stringResource(state),
            subtitle = stringResource(
                R.string.intelligence_diagnostic_counts,
                diagnostics.homeRuns, diagnostics.autoplayRuns, diagnostics.lastCandidates, lastRun,
            ),
        )
        RowDivider()
        }
        IntelligenceMemoryUsageRow(snapshot)
        RowDivider()
        SettingsRow(
            title = stringResource(R.string.intelligence_knowledge),
            subtitle = stringResource(
                R.string.intelligence_memory_signal_counts,
                rows.sumOf { it.plays }, rows.sumOf { it.skips },
                rows.count { it.rating == 1 }, rows.count { it.rating == -1 },
                rows.count { it.acoustic != null },
            ),
            subtitleMaxLines = Int.MAX_VALUE,
        )
        RowDivider()
        if (!learningOnly) {
            SettingsRow(icon = Icons.Rounded.BarChart, title = stringResource(R.string.intelligence_training_readiness),
                subtitle = stringResource(trainingState) + "\n" +
                    stringResource(R.string.intelligence_training_readiness_description, positives, negatives),
                subtitleMaxLines = Int.MAX_VALUE)
            RowDivider()
        }
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_neural),
            subtitle = stringResource(R.string.intelligence_neural_description, rows.count { it.acoustic?.neural != null }) +
                "\n" + stringResource(
                    R.string.intelligence_neural_training, trained?.examples ?: 0,
                    trained?.trainingLoss?.let { String.format(Locale.ROOT, "%.3f", it) } ?: empty,
                ) + "\n" + stringResource(
                    R.string.intelligence_local_architecture, NeuralPreferenceModel.ARCHITECTURE,
                    NeuralPreferenceModel.PARAMETERS,
                ),
            subtitleMaxLines = Int.MAX_VALUE)
    }
    if (!learningOnly) {
        StudioAuditPanel()
        val autoPlay by AppSettings.autoplay.collectAsStateWithLifecycle()
        val autoMix by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
        val mixing by AppSettings.smartMixInProgress.collectAsStateWithLifecycle()
        SettingsGroup(header = stringResource(R.string.intelligence_dashboard_playback)) {
            SettingsRow(
                title = stringResource(R.string.intelligence_autoplay_title),
                value = stringResource(if (autoPlay) R.string.enabled else R.string.off),
            )
            RowDivider()
            SettingsRow(
                title = stringResource(R.string.smart_mix_title),
                value = stringResource(when {
                    mixing -> R.string.intelligence_dashboard_mixing
                    autoMix -> R.string.enabled
                    else -> R.string.off
                }),
            )
        }
        SettingsGroup(header = stringResource(R.string.activity)) {
            StudioWorkerActivity()
            RowDivider()
            if (diagnostics.activity.isEmpty()) SettingsRow(title = empty)
            diagnostics.activity.forEachIndexed { index, event ->
                if (index > 0) RowDivider()
                SettingsRow(
                    title = stringResource(if (event.home) R.string.home else R.string.intelligence_autoplay_title),
                    subtitle = DateFormat.getDateTimeInstance().format(Date(event.timestamp)),
                    value = NumberFormat.getIntegerInstance().format(event.candidates),
                )
            }
        }
    }
}


/** Use the app's own floating navigation, without playback accessories. */
@Composable
internal fun IntelligenceHubNavigation(
    page: IntelligenceSettingsPage?,
    hazeState: HazeState,
    learningParent: IntelligenceSettingsPage = IntelligenceSettingsPage.PROFILE,
    playbackParent: IntelligenceSettingsPage? = null,
    privacyParent: IntelligenceSettingsPage? = null,
    onSelect: (IntelligenceSettingsPage?) -> Unit,
) {
    val destinations = remember {
        listOf(null, IntelligenceSettingsPage.ACTIVITY, IntelligenceSettingsPage.MEMORY,
            IntelligenceSettingsPage.PROFILE, IntelligenceSettingsPage.ADVANCED)
    }
    val home = stringResource(R.string.home)
    val profile = stringResource(R.string.intelligence_v2_profile)
    val activity = stringResource(R.string.activity)
    val memory = stringResource(R.string.intelligence_memory_storage)
    val model = stringResource(R.string.intelligence_v2_model)
    val tabs = remember(home, profile, activity, memory, model) {
        listOf(
            BottomTab(home, Icons.Rounded.AutoAwesome),
            BottomTab(activity, Icons.Rounded.BarChart),
            BottomTab(memory, Icons.Rounded.Memory),
            BottomTab(profile, Icons.Rounded.Person),
            BottomTab(model, Icons.Rounded.GraphicEq),
        )
    }
    val selectedPage = when (page) {
        IntelligenceSettingsPage.DIAGNOSTICS, IntelligenceSettingsPage.RESOURCES,
        IntelligenceSettingsPage.MODEL_DETAILS -> IntelligenceSettingsPage.ADVANCED
        IntelligenceSettingsPage.PRIVACY -> privacyParent
        IntelligenceSettingsPage.LEARNING -> learningParent
        IntelligenceSettingsPage.AUTOPLAY, IntelligenceSettingsPage.AUTOMIX -> playbackParent
        else -> page
    }
    val selectedIndex = destinations.indexOf(selectedPage).coerceAtLeast(0)
    val selectTab: (Int) -> Unit = { index ->
        if (index in destinations.indices) onSelect(destinations[index])
    }

    if (LocalLiquidGlassEnabled.current && isGlassSupported()) {
        GlassNavBar(
            tabs = tabs,
            selectedIndex = selectedIndex,
            onTabSelected = selectTab,
            scrollConnection = rememberFloatingTabBarScrollConnection(),
            song = null,
            isPlaying = false,
            isLoading = false,
            onPlayPause = {},
            onNext = {},
            onPrevious = {},
            onExpand = {},
        )
    } else {
        FloatingBottomBar(
            tabs = tabs,
            selectedIndex = selectedIndex,
            onTabSelected = selectTab,
            hazeState = hazeState,
        )
    }
}

@Composable
internal fun IntelligenceHubHeader(state: Int, enabled: Boolean, reduceMotion: Boolean, memoryRevision: Long) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.onSurface
    val status = when (state) {
        R.string.intelligence_no_data -> R.string.studio_home_waiting_for_listens
        R.string.intelligence_profile_ready -> R.string.studio_home_profile_ready
        else -> state
    }
    val statusColor = when (state) {
        R.string.intelligence_storage_error -> colors.error
        R.string.intelligence_profile_ready -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val largeType = LocalDensity.current.fontScale >= 1.4f
    SettingsGroup(topSpacing = 8.dp) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(
                    accent.copy(alpha = .10f).compositeOver(colors.surfaceVariant), colors.surfaceVariant,
                )))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.intelligence_beta),
                        modifier = Modifier.clip(CircleShape).background(accent.copy(alpha = .08f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        stringResource(R.string.intelligence_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                if (!largeType) {
                    StudioEmblem(enabled && state != R.string.intelligence_storage_error, reduceMotion, memoryRevision)
                }
            }
            Text(
                stringResource(R.string.intelligence_v2_description),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
            Row(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                Text(stringResource(status), style = MaterialTheme.typography.labelLarge)
            }
        }
        RowDivider()
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = enabled, role = Role.Switch, onValueChange = AppSettings::setIntelligenceEnabled)
                .heightIn(min = 64.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.intelligence_personalization), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            IosSwitch(checked = enabled, onCheckedChange = null)
        }
    }
}

@Composable
private fun StudioNotice(
    icon: ImageVector,
    title: Int,
    message: Int,
    action: Int,
    attention: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (attention) colors.error else colors.onSurfaceVariant
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().padding(start = ROW_INSET, end = ROW_INSET, top = 10.dp)
            .clip(shape).background(tint.copy(alpha = .08f).compositeOver(colors.surfaceVariant))
            .border(1.dp, tint.copy(alpha = .26f), shape)
            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(stringResource(message), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            TextButton(onClick = onClick, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(action))
            }
        }
    }
}

/** Finite pulses acknowledge memory changes; they do not represent audio or neural training. */
@Composable
private fun StudioEmblem(active: Boolean, reduceMotion: Boolean, memoryRevision: Long = 0L) {
    val colors = MaterialTheme.colorScheme
    val entrance = remember(reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(entrance) { if (!reduceMotion) entrance.animateTo(1f, tween(300)) }
    val pulse = remember(reduceMotion) { Animatable(0f) }
    var previousRevision by remember { mutableStateOf(memoryRevision) }
    LaunchedEffect(active, memoryRevision, reduceMotion) {
        val changed = previousRevision != memoryRevision
        previousRevision = memoryRevision
        pulse.snapTo(0f)
        if (changed && active && !reduceMotion && memoryRevision != 0L) {
            pulse.animateTo(1f, tween(150))
            pulse.animateTo(0f, tween(150))
        }
    }
    val amplitude = animateFloatAsState(if (active) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(300), label = "studio emblem state")
    val ink = if (active) colors.onSurface else colors.onSurfaceVariant
    Canvas(Modifier.size(82.dp).graphicsLayer { alpha = entrance.value }) {
        val r = size.minDimension / 2
        drawCircle(ink.copy(alpha = 0.08f), radius = r)
        drawCircle(ink.copy(alpha = 0.22f), radius = r * 0.84f, style = Stroke(width = 1.dp.toPx()))
        drawCircle(ink.copy(alpha = 0.13f), radius = r * 0.68f, style = Stroke(width = 1.dp.toPx()))
        val motion = if (reduceMotion) 0f else pulse.value
        val level = if (reduceMotion) (if (active) 1f else 0f) else amplitude.value
        for (index in -3..3) {
            val x = center.x + index * r * 0.20f
            val envelope = 1f - kotlin.math.abs(index) * 0.23f
            val half = r * (.05f + level * envelope * (.43f + .13f * motion))
            drawLine(ink, Offset(x, center.y - half), Offset(x, center.y + half),
                strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round)
        }
        for (index in -1..1) {
            val angle = index * PI * 2 / 3 - PI / 2
            val node = Offset(
                center.x + (kotlin.math.cos(angle) * r * 0.84).toFloat(),
                center.y + (sin(angle) * r * 0.84).toFloat(),
            )
            drawCircle(ink, radius = 2.dp.toPx(), center = node)
        }
    }
}

private data class StudioMetric(val label: Int, val value: Long?)

@Composable
private fun StudioAnimatedCount(value: Long, reduceMotion: Boolean, number: NumberFormat) {
    // Float interpolation is exact enough for ordinary counters; preserve large Long values.
    if (reduceMotion || value !in 0L..1_000_000L) {
        Text(number.format(value), style = MaterialTheme.typography.headlineMedium)
    } else {
        val animated = animateFloatAsState(value.toFloat(), tween(420, easing = LinearOutSlowInEasing), label = "studio count")
        Text(number.format(kotlin.math.round(animated.value).toLong()), style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun studioCardEntrance(index: Int, reduceMotion: Boolean): Modifier {
    val entrance = remember(reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(entrance) {
        if (!reduceMotion) entrance.animateTo(1f, tween(260, delayMillis = index.coerceIn(0, 4) * 40,
            easing = LinearOutSlowInEasing))
    }
    return if (reduceMotion) Modifier else Modifier.graphicsLayer {
        alpha = .82f + .18f * entrance.value
        translationY = (1f - entrance.value) * 8.dp.toPx()
        scaleX = .985f + .015f * entrance.value
        scaleY = .985f + .015f * entrance.value
    }
}

@Composable
private fun StudioMetricGrid(metrics: List<StudioMetric>, onClick: (() -> Unit)? = null, reduceMotion: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val number = remember { NumberFormat.getIntegerInstance() }
    val unavailable = stringResource(R.string.intelligence_no_data)
    val columns = if (LocalDensity.current.fontScale >= 1.4f) 1 else 2
    Column(Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.chunked(columns).forEachIndexed { rowIndex, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { columnIndex, metric ->
                    Column(
                        Modifier.weight(1f).then(studioCardEntrance(rowIndex * columns + columnIndex, reduceMotion)).clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceVariant)
                            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (metric.value != null) StudioAnimatedCount(metric.value, reduceMotion, number)
                        else Text("—", style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { stateDescription = unavailable })
                        Text(stringResource(metric.label), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudioLearningOverview(snapshot: IntelligenceSnapshot, reduceMotion: Boolean,
    onDetails: (() -> Unit)? = null) {
    val context = LocalContext.current
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val prepared by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val limit = IntelligenceBudget.resolve(context, performance).examples
    val trained = prepared?.takeIf { enabled && it.usableFor(snapshot, limit) }?.neural
    val facts = remember(snapshot.tracks) { IntelligenceProfileFacts.counts(snapshot.tracks) }
    val total = facts.remembered
    val acoustic = facts.acoustic
    val artists = facts.artists
    Text(stringResource(R.string.intelligence_knowledge), Modifier.padding(horizontal = ROW_INSET, vertical = 10.dp)
        .semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    val fraction = facts.acousticCoverage
    val progress by animateFloatAsState(fraction ?: 0f, animationSpec = if (reduceMotion) snap() else tween(360), label = "acoustic coverage")
    val coverageLabel = stringResource(R.string.intelligence_v2_coverage)
    val counts = if (fraction == null) stringResource(R.string.intelligence_no_data)
        else NumberFormat.getPercentInstance().format(fraction.toDouble()) + " · $acoustic / $total"
    SettingsGroup(topSpacing = 8.dp) {
        Column(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                contentDescription = coverageLabel
                stateDescription = counts
            }.padding(horizontal = ROW_INSET, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(coverageLabel, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                Text(counts, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (fraction != null) {
                Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = .12f))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary))
                }
            }
            Text(stringResource(R.string.intelligence_v2_coverage_note),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    StudioMetricGrid(listOf(
        StudioMetric(R.string.intelligence_v2_remembered, total),
        StudioMetric(R.string.intelligence_v2_acoustic, acoustic),
        StudioMetric(R.string.intelligence_v2_examples, trained?.examples?.toLong()),
        StudioMetric(R.string.artists, artists),
    ), onDetails, reduceMotion)
}

/** Memory inventory is distinct from Replay history and from examples actually used in fitting. */
@Composable
internal fun StudioMemoryOverview(snapshot: IntelligenceSnapshot, reduceMotion: Boolean, onLearning: () -> Unit) {
    val facts = remember(snapshot.tracks) { IntelligenceProfileFacts.counts(snapshot.tracks) }
    StudioMetricGrid(listOf(
        StudioMetric(R.string.intelligence_v2_remembered, facts.remembered),
        StudioMetric(R.string.intelligence_v2_acoustic, facts.acoustic),
        StudioMetric(R.string.like, facts.likes),
        StudioMetric(R.string.dislike, facts.dislikes),
    ), reduceMotion = reduceMotion)
    SettingsGroup(topSpacing = 8.dp) {
        IntelligenceMemoryUsageRow(snapshot)
        RowDivider()
        SettingsRow(title = stringResource(R.string.intelligence_profile_updated),
            value = facts.lastUpdated?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
                ?: stringResource(R.string.intelligence_no_data))
        RowDivider()
        SettingsRow(icon = Icons.Rounded.BarChart, title = stringResource(R.string.intelligence_studio_learning_signals),
            onClick = onLearning)
    }
}

/** Overview uses existing counters and never starts inference merely to fill a card. */
@Composable
internal fun StudioHomeOverview(snapshot: IntelligenceSnapshot, diagnostics: IntelligenceDiagnostics,
    modelReady: Boolean, enabled: Boolean, personalizedAutoplay: Boolean, reduceMotion: Boolean,
    onProfile: () -> Unit, onAutoPlay: () -> Unit, onAutoMix: () -> Unit,
    onActivity: () -> Unit, onMemory: () -> Unit, onModel: () -> Unit, onPrivacy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val number = remember { NumberFormat.getIntegerInstance() }
    if (diagnostics.storageError) {
        StudioNotice(Icons.Rounded.Warning, R.string.intelligence_storage_error,
            R.string.studio_home_storage_notice, R.string.intelligence_privacy, attention = true, onClick = onPrivacy)
    }
    val modelMessage = if (modelReady) R.string.studio_home_ranking_installed else R.string.studio_home_ranking_pending
    StudioNotice(Icons.Rounded.Info, R.string.studio_home_model_status,
        modelMessage, R.string.studio_home_view_model, onClick = onModel)

    val acoustic = remember(snapshot.tracks) { snapshot.tracks.values.count { it.acoustic != null } }
    val values = listOf(
        Triple(R.string.intelligence_v2_remembered, snapshot.tracks.size.toLong(), onMemory),
        Triple(R.string.intelligence_v2_acoustic, acoustic.toLong(), onMemory),
        Triple(R.string.intelligence_v2_home_runs, diagnostics.homeRuns, onActivity),
        Triple(R.string.intelligence_v2_autoplay_runs, diagnostics.autoplayRuns, onActivity),
    )
    val columns = if (LocalDensity.current.fontScale >= 1.4f) 1 else 2
    Column(Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.chunked(columns).forEachIndexed { rowIndex, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { index, (label, value, action) ->
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.weight(1f).then(studioCardEntrance(rowIndex * columns + index, reduceMotion))
                        .clip(shape).background(colors.surfaceVariant.copy(alpha = .60f).compositeOver(colors.surface))
                        .border(1.dp, colors.outlineVariant.copy(alpha = .55f), shape)
                            .clickable(role = Role.Button, onClick = action).heightIn(min = 88.dp).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant)
                        StudioAnimatedCount(value, reduceMotion, number)
                    }
                }
            }
        }
    }
    SettingsGroup(header = stringResource(R.string.intelligence_dashboard_playback), topSpacing = 8.dp) {
        SettingsRow(icon = Icons.Rounded.PlaylistPlay, title = stringResource(R.string.intelligence_autoplay_title),
            subtitle = stringResource(R.string.studio_home_autoplay_state,
                stringResource(if (personalizedAutoplay) R.string.enabled else R.string.off)),
            onClick = onAutoPlay)
    }
    StudioLiveMixSummary(onAutoMix)
    if (enabled && snapshot.tracks.isEmpty() && !diagnostics.storageError) {
        StudioNotice(Icons.Rounded.Person, R.string.studio_home_first_steps,
            R.string.studio_home_build_profile, R.string.intelligence_v2_profile, onClick = onProfile)
    }
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(title = stringResource(R.string.intelligence_privacy),
            subtitle = stringResource(R.string.intelligence_privacy_description), subtitleMaxLines = Int.MAX_VALUE,
            onClick = onPrivacy)
    }
}

@Composable
internal fun StudioPrivacyContent(snapshot: IntelligenceSnapshot, diagnostics: IntelligenceDiagnostics,
    clearing: Boolean, onClear: () -> Unit) {
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(title = stringResource(R.string.intelligence_privacy),
            subtitle = stringResource(R.string.intelligence_privacy_description), subtitleMaxLines = Int.MAX_VALUE)
        RowDivider()
        SettingsRow(title = stringResource(R.string.intelligence_personalization),
            value = stringResource(if (enabled) R.string.enabled else R.string.intelligence_paused),
            trailing = { IosSwitch(checked = enabled, onCheckedChange = AppSettings::setIntelligenceEnabled) },
            onClick = { AppSettings.setIntelligenceEnabled(!enabled) })
        RowDivider()
        SettingsRow(title = stringResource(R.string.intelligence_online),
            subtitle = stringResource(R.string.intelligence_online_description), subtitleMaxLines = Int.MAX_VALUE,
            enabled = enabled,
            trailing = { IosSwitch(checked = online, enabled = enabled, onCheckedChange = AppSettings::setIntelligenceOnlineDiscovery) },
            onClick = if (enabled) ({ AppSettings.setIntelligenceOnlineDiscovery(!online) }) else null)
    }
    SettingsGroup(header = stringResource(R.string.intelligence_memory_storage), topSpacing = 12.dp) {
        IntelligenceMemoryUsageRow(snapshot)
        if (diagnostics.storageError) {
            RowDivider()
            SettingsRow(title = stringResource(R.string.intelligence_storage_error),
                iconTint = MaterialTheme.colorScheme.error)
        }
        RowDivider()
        SettingsRow(icon = Icons.Rounded.DeleteSweep, title = stringResource(R.string.intelligence_clear),
            subtitle = stringResource(R.string.intelligence_clear_description), subtitleMaxLines = Int.MAX_VALUE,
            iconTint = MaterialTheme.colorScheme.error, enabled = !clearing &&
                (snapshot.tracks.isNotEmpty() || diagnostics.storageError || diagnostics.homeRuns > 0L || diagnostics.autoplayRuns > 0L),
            onClick = onClear)
    }
}

/** Live playback status and recorded events are separate: completed evaluations are not running tasks. */
@Composable
internal fun StudioActivityContent(diagnostics: IntelligenceDiagnostics, reduceMotion: Boolean,
    onAutoMix: () -> Unit, onAutoPlay: () -> Unit) {
    val number = remember { NumberFormat.getIntegerInstance() }
    val time = remember { DateFormat.getDateTimeInstance() }
    val history by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    StudioLiveMixSummary(onAutoMix)
    StudioMetricGrid(listOf(
        StudioMetric(R.string.intelligence_v2_home_runs, diagnostics.homeRuns),
        StudioMetric(R.string.intelligence_v2_autoplay_runs, diagnostics.autoplayRuns),
    ), reduceMotion = reduceMotion)
    SettingsGroup(header = stringResource(R.string.studio_home_recent_evaluations), topSpacing = 12.dp) {
        if (diagnostics.activity.isEmpty()) {
            SettingsRow(title = stringResource(R.string.studio_home_no_evaluations))
        }
        diagnostics.activity.forEachIndexed { index, event ->
            if (index > 0) RowDivider()
            SettingsRow(icon = if (event.home) Icons.Rounded.AutoAwesome else Icons.Rounded.PlaylistPlay,
                title = stringResource(if (event.home) R.string.home else R.string.intelligence_autoplay_title),
                subtitle = stringResource(R.string.studio_home_counted_tracks, number.format(event.candidates)) +
                    "\n" + time.format(Date(event.timestamp)),
                onClick = if (event.home) null else onAutoPlay)
        }
    }
    SettingsGroup(header = stringResource(R.string.studio_mix_history), topSpacing = 12.dp) {
        if (history.isEmpty()) SettingsRow(title = stringResource(R.string.intelligence_no_data))
        history.take(12).forEachIndexed { index, entry ->
            if (index > 0) RowDivider()
            SettingsRow(icon = Icons.Rounded.GraphicEq,
                title = "${entry.outgoingTitle} → ${entry.incomingTitle}",
                subtitle = time.format(Date(entry.timestamp)), onClick = onAutoMix)
        }
    }
}

@Composable
internal fun StudioServiceOverview(
    intelligenceEnabled: Boolean, autoplayEnabled: Boolean, personalizedAutoplay: Boolean,
    autoMixEnabled: Boolean, mixing: Boolean, bypassed: Boolean,
    onAutoPlay: () -> Unit, onAutoMix: () -> Unit,
) {
    SettingsGroup(header = stringResource(R.string.intelligence_dashboard_playback), topSpacing = 8.dp) {
        SettingsRow(icon = Icons.Rounded.PlaylistPlay,
            title = stringResource(R.string.intelligence_autoplay_title),
            subtitle = stringResource(R.string.intelligence_dashboard_autoplay),
            subtitleMaxLines = Int.MAX_VALUE,
            value = stringResource(if (autoplayEnabled) R.string.enabled else R.string.off),
            onClick = onAutoPlay)
        RowDivider()
        SettingsRow(title = stringResource(R.string.intelligence_autoplay),
            value = stringResource(if (intelligenceEnabled && autoplayEnabled && personalizedAutoplay) R.string.enabled else R.string.off),
            onClick = onAutoPlay)
        RowDivider()
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.smart_mix_title),
            subtitle = stringResource(if (bypassed) R.string.bit_perfect_bypassed_footer else R.string.intelligence_dashboard_automix),
            subtitleMaxLines = Int.MAX_VALUE,
            value = stringResource(when {
                bypassed -> R.string.off
                mixing && autoMixEnabled -> R.string.intelligence_dashboard_mixing
                autoMixEnabled -> R.string.enabled
                else -> R.string.off
            }), onClick = onAutoMix)
    }
}

@Composable
internal fun StudioModelOverview(
    modelReady: Boolean,
    state: Int,
    reduceMotion: Boolean,
    showCapabilities: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    SettingsGroup(topSpacing = 12.dp) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioEmblem(modelReady && state != R.string.intelligence_paused && state != R.string.intelligence_storage_error, reduceMotion)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.intelligence_dashboard_model_name), style = MaterialTheme.typography.titleLarge)
                Text(bundledIntelligenceModelLabel(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(stringResource(if (modelReady) state else R.string.intelligence_dashboard_model_included),
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(if (modelReady) R.string.studio_home_ranking_installed else R.string.studio_home_ranking_pending),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
    if (showCapabilities) {
        SettingsGroup(topSpacing = 8.dp) {
            SettingsRow(title = stringResource(R.string.studio_model_capabilities),
                subtitle = stringResource(R.string.studio_model_capabilities_note), subtitleMaxLines = Int.MAX_VALUE)
        }
    }
}

@Composable
internal fun StudioAutoMixStatus(enabled: Boolean, mixing: Boolean, bypassed: Boolean, reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    SettingsGroup(topSpacing = 12.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioEmblem(mixing && enabled && !bypassed, reduceMotion)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.smart_mix_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(when {
                    bypassed -> R.string.bit_perfect_bypassed_footer
                    mixing -> R.string.intelligence_dashboard_mixing
                    enabled -> R.string.enabled
                    else -> R.string.off
                }), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(stringResource(R.string.intelligence_dashboard_automix),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
    StudioAutoMixMonitor(enabled, bypassed, reduceMotion)
}

/** Counts persisted tracks separately from training examples and recorded signals. */
@Composable
internal fun IntelligenceMemoryPanel(snapshot: IntelligenceSnapshot, compact: Boolean = true) {
    val context = LocalContext.current
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val prepared by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val limit = IntelligenceBudget.resolve(context, performance).examples
    val trained = prepared?.takeIf { enabled && it.usableFor(snapshot, limit) }?.neural
    val rows = snapshot.tracks.values
    SettingsGroup(header = stringResource(R.string.intelligence_knowledge), topSpacing = 12.dp) {
        IntelligenceMemoryUsageRow(snapshot)
        if (trained != null) {
            RowDivider()
            SettingsRow(
                title = stringResource(R.string.intelligence_v2_examples),
                subtitle = stringResource(R.string.studio_memory_examples, trained.positiveExamples, trained.negativeExamples),
            )
        }
        if (!compact) {
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.BarChart,
            title = stringResource(R.string.intelligence_studio_learning_signals),
            subtitle = stringResource(R.string.intelligence_memory_signal_counts,
                rows.sumOf { it.plays }, rows.sumOf { it.skips }, rows.count { it.rating == 1 },
                rows.count { it.rating == -1 }, rows.count { it.acoustic != null }),
            subtitleMaxLines = Int.MAX_VALUE,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.intelligence_neural),
            subtitle = stringResource(R.string.intelligence_neural_training, trained?.examples ?: 0,
                trained?.trainingLoss?.let { String.format(Locale.ROOT, "%.3f", it) }
                    ?: stringResource(R.string.intelligence_no_data)),
            subtitleMaxLines = Int.MAX_VALUE,
        )
        }
    }
}


@Composable
private fun StudioWorkerActivity() {
    val activity by IntelligenceCore.activity.collectAsStateWithLifecycle()
    val labels = listOf(
        IntelligenceWorker.CORE to R.string.intelligence_title,
        IntelligenceWorker.AUDIO to R.string.intelligence_v2_acoustic,
        IntelligenceWorker.AUTOMIX to R.string.smart_mix_title,
        IntelligenceWorker.AUTOPLAY to R.string.intelligence_autoplay_title,
        IntelligenceWorker.HOME to R.string.home,
        IntelligenceWorker.SEARCH to R.string.search,
        IntelligenceWorker.LYRICS to R.string.lyrics_sources,
        IntelligenceWorker.DISCOVERY to R.string.explore,
        IntelligenceWorker.LEARNING to R.string.intelligence_training_readiness,
    )
    labels.forEachIndexed { index, (worker, label) ->
        if (index > 0) RowDivider()
        SettingsRow(title = stringResource(label),
            value = NumberFormat.getIntegerInstance().format(activity[worker] ?: 0L))
    }
}
