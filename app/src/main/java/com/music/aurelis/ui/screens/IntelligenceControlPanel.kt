// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.annotation.StringRes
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
    val upcoming = studioUpcomingSongs().firstOrNull()
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val lastMix = mixes.firstOrNull()
    val colors = MaterialTheme.colorScheme
    val installation by AndroidFusionCore.state.collectAsStateWithLifecycle()
    val runtime by AndroidFusionCore.onnxState.collectAsStateWithLifecycle()
    val rankingReady by ApprovedRankingStore.verifiedInstallation.collectAsStateWithLifecycle()
    val modelStatus = when {
        installation.checking || runtime.checking -> R.string.testing
        installation.failed || runtime.initializationFailure != null || runtime.inferenceFailure != null -> R.string.failed
        installation.verifiedCurrent && rankingReady -> R.string.studio_refine_verified
        else -> R.string.song_info_unavailable
    }
    val status = when {
        !enabled -> R.string.studio_panel_paused
        storageError -> R.string.studio_panel_save_failed
        else -> R.string.studio_panel_active
    }
    EnterprisePanel(Modifier.fillMaxWidth().padding(horizontal = GROUP_INSET, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.primary.copy(alpha = .12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.primary)
            }
            Text(
                stringResource(R.string.intelligence_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            if (reduceMotion) {
                StudioStatus(status)
            } else {
                AnimatedContent(
                    targetState = status,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "personalization status",
                ) { current -> StudioStatus(current) }
            }
        }
        Text(
            stringResource(R.string.studio_panel_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
    }
    if (upcoming != null || lastMix != null) {
        SettingsGroup(topSpacing = 0.dp) {
            upcoming?.let {
                SettingsRow(
                    icon = Icons.Rounded.PlaylistPlay,
                    title = stringResource(R.string.studio_panel_next_song, it.title),
                    onClick = onUpcoming,
                )
            }
            if (upcoming != null && lastMix != null) RowDivider()
            lastMix?.let {
                SettingsRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = stringResource(R.string.studio_panel_mix_pair, it.outgoingTitle, it.incomingTitle),
                    onClick = onMixes,
                )
            }
        }
    }
    SettingsGroup(topSpacing = 8.dp) {
        // Package availability is not the same as personalization or successful inference.
        SettingsRow(title = stringResource(R.string.studio_home_model_status),
            value = stringResource(modelStatus))
        RowDivider()
        SettingsRow(icon = Icons.Rounded.GraphicEq, title = stringResource(R.string.studio_panel_view_activity), onClick = onActivity)
        RowDivider()
        SettingsRow(icon = Icons.Rounded.Tune, title = stringResource(R.string.studio_panel_preferences), onClick = onPreferences)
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
    val nextSong = studioUpcomingSongs().firstOrNull()
    val mixes by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    val lastMix = mixes.firstOrNull()
    val decisions by IntelligenceCore.decisionActivity.collectAsStateWithLifecycle()
    val personalized = listOf(
        IntelligenceWorker.HOME to R.string.home,
        IntelligenceWorker.SEARCH to R.string.search,
        IntelligenceWorker.LIBRARY to R.string.library,
        IntelligenceWorker.AUTOPLAY to R.string.studio_panel_upcoming,
        IntelligenceWorker.AUTOMIX to R.string.studio_panel_mix,
        IntelligenceWorker.LYRICS to R.string.settings_lyrics,
    ).filter { (worker, _) ->
        val modes = decisions[worker].orEmpty()
        (modes[DecisionMode.NEURAL] ?: 0L) > 0L || (modes[DecisionMode.LEARNING] ?: 0L) > 0L
    }

    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(
            icon = Icons.Rounded.PlaylistPlay,
            title = stringResource(R.string.studio_panel_view_upcoming),
            subtitle = nextSong?.let { stringResource(R.string.studio_panel_next_song, it.title) }
                ?: stringResource(R.string.studio_panel_no_upcoming),
            onClick = onUpcoming,
        )
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.studio_panel_view_mixes),
            subtitle = lastMix?.let { stringResource(R.string.studio_panel_mix_pair, it.outgoingTitle, it.incomingTitle) }
                ?: stringResource(R.string.studio_panel_no_mixes),
            onClick = onMixes,
        )
        if (lyricsProviderStates != null && lyricsSource != null) {
            val sources by lyricsProviderStates.collectAsStateWithLifecycle()
            val selected by lyricsSource.collectAsStateWithLifecycle()
            if (selected?.let(sources::get) == LyricsProviderState.FOUND) {
                RowDivider()
                SettingsRow(title = stringResource(R.string.settings_lyrics), value = stringResource(R.string.studio_refine_found))
            }
        }
    }
    if (personalized.isNotEmpty()) {
        StudioDisclosure(
            title = stringResource(R.string.studio_panel_session),
            preview = stringResource(personalized.first().second),
            reduceMotion = reduceMotion,
        ) {
            personalized.forEach { (_, label) ->
                RowDivider()
                SettingsRow(title = stringResource(label))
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

private data class StudioTastes(val artists: List<String>, val songs: List<LearnedTrack>)

@Composable
internal fun IntelligenceTastesPanel(snapshot: IntelligenceSnapshot, reduceMotion: Boolean, onReplay: () -> Unit) {
    val summary = key(snapshot.resetEpoch) {
        val tastes by produceState<StudioTastes?>(null, snapshot) {
            value = if (snapshot.tracks.isEmpty()) null else withContext(Dispatchers.Default) {
                val tracks = snapshot.tracks.values
                val artists = IntelligenceTasteSummary.from(tracks, snapshot.model()).preferred.take(3)
                val songs = tracks.asSequence()
                    .filter { !it.title.isNullOrBlank() && (it.rating == 1 || (it.rating == 0 && it.plays > 0)) }
                    .sortedWith(compareByDescending<LearnedTrack> { it.rating }.thenByDescending { it.plays }.thenByDescending { it.last })
                    .distinctBy { it.title to it.artist }
                    .take(3)
                    .toList()
                StudioTastes(artists, songs)
            }
        }
        tastes
    }
    val artists = summary?.artists.orEmpty()
    val songs = summary?.songs.orEmpty()
    if (snapshot.tracks.isEmpty()) {
        SettingsGroup(topSpacing = 12.dp) {
            SettingsRow(title = stringResource(R.string.studio_panel_empty_tastes))
        }
    }
    if (artists.isNotEmpty()) {
        StudioDisclosure(stringResource(R.string.artists), artists.first(), reduceMotion) {
            artists.forEach { artist ->
                RowDivider()
                SettingsRow(title = artist)
            }
        }
    }
    if (songs.isNotEmpty()) {
        StudioDisclosure(stringResource(R.string.songs), songs.first().title.orEmpty(), reduceMotion) {
            songs.forEach { song ->
                RowDivider()
                SettingsRow(title = song.title.orEmpty(), subtitle = song.artist)
            }
        }
    }
    SettingsGroup(topSpacing = 12.dp) {
        StudioMemoryExplorer(snapshot)
        RowDivider()
        SettingsRow(
            icon = Icons.Rounded.GraphicEq,
            title = stringResource(R.string.studio_panel_open_replay),
            onClick = onReplay,
        )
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
    panelAnimations: Boolean,
    clearing: Boolean,
    canClear: Boolean,
    onClear: () -> Unit,
) {
    val home by AppSettings.intelligenceHome.collectAsStateWithLifecycle()
    val library by AppSettings.intelligenceLibrary.collectAsStateWithLifecycle()
    val autoplayTaste by AppSettings.intelligenceAutoplay.collectAsStateWithLifecycle()
    val online by AppSettings.intelligenceOnlineDiscovery.collectAsStateWithLifecycle()
    val shareUsage by AppSettings.shareUsageData.collectAsStateWithLifecycle()

    SettingsGroup(topSpacing = 12.dp) {
        StudioToggleRow(R.string.intelligence_personalization, Icons.Rounded.AutoAwesome, enabled, AppSettings::setIntelligenceEnabled)
        RowDivider()
        StudioToggleRow(R.string.studio_panel_home, Icons.Rounded.Home, home, AppSettings::setIntelligenceHome, enabled)
        RowDivider()
        StudioToggleRow(R.string.studio_panel_library, Icons.Rounded.LibraryMusic, library, AppSettings::setIntelligenceLibrary, enabled)
        RowDivider()
        StudioToggleRow(
            R.string.studio_panel_online, Icons.Rounded.Language, online, AppSettings::setIntelligenceOnlineDiscovery, enabled,
            subtitle = stringResource(R.string.studio_panel_online_note),
        )
    }
    SettingsGroup(header = stringResource(R.string.studio_panel_playback)) {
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
    SettingsGroup(header = stringResource(R.string.appearance)) {
        StudioToggleRow(
            R.string.studio_panel_animations, null, panelAnimations,
            AppSettings::setIntelligencePanelAnimations,
        )
    }
    SettingsGroup(header = stringResource(R.string.intelligence_privacy)) {
        // Reuse the single app-wide consent setting, not an independent telemetry switch.
        StudioToggleRow(R.string.share_usage_data, Icons.Rounded.Language, shareUsage,
            AppSettings::setShareUsageData, subtitle = stringResource(R.string.share_usage_data_subtitle))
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
