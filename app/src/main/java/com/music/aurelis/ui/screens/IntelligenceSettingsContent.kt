// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.music.aurelis.R
import com.music.aurelis.data.stats.ListeningStats
import com.music.aurelis.data.stats.RankedEntry
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.ReplaySummary
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceDiagnostics
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligenceProfileFacts
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceSnapshot
import com.music.aurelis.intelligence.IntelligenceTasteSummary
import com.music.aurelis.intelligence.NeuralPreferenceModel
import com.music.aurelis.ui.components.IosSwitch
import java.text.DateFormat
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class IntelligenceSettingsPage(val title: Int) {
    PROFILE(R.string.intelligence_profile_title),
    LEARNING(R.string.intelligence_knowledge),
    ADVANCED(R.string.intelligence_studio_engine),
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

    var detailsExpanded by rememberSaveable(snapshot.resetEpoch) { mutableStateOf(true) }

    MusicProfileHeader(displayName, avatarUrl, rows.size, reduceMotion)
    IntelligenceMemoryPanel(snapshot)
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
    MusicProfileReplay(reduceMotion, onReplay)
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
    val violet = Color(0xFF7965EA)
    val teal = Color(0xFF2EBAA7)
    val gradient = remember(palette.surfaceContainer) {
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
                .padding(horizontal = 20.dp, vertical = 22.dp),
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
    val state by produceState<ProfileReplayState>(ProfileReplayState.Loading) {
        try {
            value = ProfileReplayState.Ready(ListeningStats.summary(ReplayPeriod.ALL_TIME, resolveMissingArtistFacts = false))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = ProfileReplayState.Unavailable
        }
    }
    val replay = (state as? ProfileReplayState.Ready)?.summary
    SettingsGroup(header = stringResource(R.string.intelligence_studio_listening_activity)) {
        if (state == ProfileReplayState.Loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        } else if (replay == null || replay.totalMs <= 0L) {
            SettingsRow(
                title = stringResource(R.string.replay_period_lifetime),
                subtitle = stringResource(if (state == ProfileReplayState.Unavailable) R.string.something_went_wrong else R.string.intelligence_no_data),
            )
        } else {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.replay_period_lifetime), style = MaterialTheme.typography.labelLarge)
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
            if (replay.genres.isNotEmpty()) {
                RowDivider()
                MusicProfileChart(stringResource(R.string.top_genres), replay.genres, reduceMotion)
            }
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
        if (!reduceMotion) progress.animateTo(1f, tween(420))
    }
    val best = items.take(5)
    val maximum = best.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        best.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.primary.copy(alpha = 0.12f))) {
                    val fraction = (entry.ms.toDouble() / maximum).coerceIn(0.0, 1.0).toFloat()
                    Box(Modifier.fillMaxWidth(fraction * progress.value).fillMaxHeight().background(colors.primary.copy(alpha = 0.82f)))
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
internal fun IntelligenceAutoPlayContent(modelReady: Boolean, intelligenceEnabled: Boolean, autoplayEnabled: Boolean, personalized: Boolean) {
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(
            icon = Icons.Rounded.PlaylistPlay,
            title = stringResource(R.string.intelligence_autoplay_title),
            subtitle = stringResource(R.string.intelligence_dashboard_autoplay),
            trailing = { IosSwitch(checked = autoplayEnabled, onCheckedChange = AppSettings::setAutoplay) },
            onClick = { AppSettings.setAutoplay(!autoplayEnabled) },
        )
        RowDivider()
        if (!modelReady) {
            SettingsRow(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.intelligence_autoplay),
                subtitle = stringResource(R.string.intelligence_model_bundled_inactive),
            )
        } else {
            val available = intelligenceEnabled && autoplayEnabled
            SettingsRow(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.intelligence_autoplay),
                subtitle = stringResource(R.string.intelligence_autoplay_description),
                enabled = available,
                trailing = {
                    IosSwitch(checked = personalized, enabled = available, onCheckedChange = { if (available) AppSettings.setIntelligenceAutoplay(it) })
                },
                onClick = if (available) ({ AppSettings.setIntelligenceAutoplay(!personalized) }) else null,
            )
        }
    }
}

@Composable
internal fun IntelligenceAdvancedContent(
    enabled: Boolean,
    modelReady: Boolean,
    personalizeHome: Boolean,
    personalizeLibrary: Boolean,
    online: Boolean,
    performance: IntelligencePerformanceMode,
    onDiagnostics: () -> Unit,
) {
    if (modelReady) {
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
    SettingsGroup(topSpacing = 12.dp) {
        if (!modelReady) {
            SettingsRow(
                icon = Icons.Rounded.AutoAwesome,
                title = stringResource(R.string.intelligence_personalization),
                subtitle = stringResource(R.string.intelligence_studio_engine_disabled),
                subtitleMaxLines = Int.MAX_VALUE,
            )
            RowDivider()
        }
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.intelligence_studio_engine_status), onClick = onDiagnostics)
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
    SettingsGroup(topSpacing = 12.dp) {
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
        SettingsRow(icon = Icons.Rounded.BarChart, title = stringResource(R.string.intelligence_training_readiness),
            subtitle = stringResource(trainingState) + "\n" +
                stringResource(R.string.intelligence_training_readiness_description, positives, negatives),
            subtitleMaxLines = Int.MAX_VALUE)
        RowDivider()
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
}


/** Hub navigation stays outside the scrolling content and reuses existing settings routes. */
@Composable
internal fun IntelligenceHubNavigation(
    page: IntelligenceSettingsPage?,
    onSelect: (IntelligenceSettingsPage?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val destinations = listOf(
        Triple(null, R.string.intelligence_title, Icons.Rounded.AutoAwesome),
        Triple(IntelligenceSettingsPage.LEARNING, R.string.intelligence_knowledge, Icons.Rounded.BarChart),
        Triple(IntelligenceSettingsPage.PROFILE, R.string.intelligence_profile_title, Icons.Rounded.LibraryMusic),
        Triple(IntelligenceSettingsPage.ADVANCED, R.string.settings, Icons.Rounded.GraphicEq),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp)).background(colors.surfaceContainer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        destinations.forEach { (destination, label, image) ->
            val selected = page == destination || (page == IntelligenceSettingsPage.DIAGNOSTICS && destination == IntelligenceSettingsPage.ADVANCED)
            val ink = if (selected) colors.primary else colors.onSurfaceVariant
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                    .background(if (selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(destination) }
                    .padding(horizontal = 2.dp, vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(image, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
                Text(stringResource(label), color = ink, style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun IntelligenceHubHeader(modelReady: Boolean, state: Int, enabled: Boolean, reduceMotion: Boolean) {
    val colors = MaterialTheme.colorScheme
    SettingsGroup(topSpacing = 12.dp) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(80.dp).clip(CircleShape).background(colors.primary.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center) {
                IntelligenceEmblem(enabled && modelReady, reduceMotion)
            }
            Text(stringResource(R.string.intelligence_title), style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center)
            Text(stringResource(state), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center)
            IosSwitch(checked = enabled && modelReady, enabled = modelReady,
                onCheckedChange = AppSettings::setIntelligenceEnabled)
            Text(stringResource(R.string.intelligence_personalization), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant)
            Text(bundledIntelligenceModelLabel(), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** Counts persisted tracks separately from training examples and recorded signals. */
@Composable
internal fun IntelligenceMemoryPanel(snapshot: IntelligenceSnapshot) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val enabled by AppSettings.intelligenceEnabled.collectAsStateWithLifecycle()
    val performance by AppSettings.intelligencePerformance.collectAsStateWithLifecycle()
    val prepared by IntelligenceMemory.preparedProfile.collectAsStateWithLifecycle()
    val limit = IntelligenceBudget.resolve(context, performance).examples
    val trained = prepared?.takeIf { enabled && it.usableFor(snapshot, limit) }?.neural
    val rows = snapshot.tracks.values
    val format = remember { NumberFormat.getIntegerInstance() }
    SettingsGroup(header = stringResource(R.string.intelligence_knowledge), topSpacing = 16.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(format.format(rows.size), style = MaterialTheme.typography.displayLarge, color = colors.onSurface)
            Text(stringResource(R.string.intelligence_profile_summary, rows.size),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        RowDivider()
        IntelligenceMemoryUsageRow(snapshot)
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
