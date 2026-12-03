// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.clipRect
import com.music.aurelis.playback.AutoMixVisualFeed
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.MixDeck
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import java.text.NumberFormat
import kotlin.math.roundToInt

@Composable
internal fun StudioAutoMixMonitor(enabled: Boolean, bypassed: Boolean, reduceMotion: Boolean = true) {
    val live by AppSettings.smartMixView.collectAsStateWithLifecycle()
    val history by AutoMixVisualFeed.history.collectAsStateWithLifecycle()
    var previewRequested by rememberSaveable { mutableStateOf(false) }
    val canPreview = enabled && !bypassed
    val requestPreview = previewRequested && canPreview
    if (requestPreview) {
        DisposableEffect(Unit) {
            val alreadyOpen = AppSettings.mixViewOpen.value
            AppSettings.mixViewOpen.value = true
            onDispose {
                if (!alreadyOpen) AppSettings.mixViewOpen.value = false
            }
        }
    }
    val preview = if (requestPreview) AppSettings.smartMixPreview.collectAsStateWithLifecycle().value else null
    val view = (live ?: preview).takeIf { canPreview }
    SettingsGroup(topSpacing = 12.dp) {
        SettingsRow(
            title = stringResource(R.string.automix_overview),
            value = stringResource(if (previewRequested) R.string.less else R.string.more),
            enabled = canPreview,
            onClick = { previewRequested = !previewRequested },
        )
        if (view != null) {
            RowDivider()
            val progress = if (live != null) AppSettings.smartMixProgress.collectAsStateWithLifecycle() else null
            val palette = MaterialTheme.colorScheme
            SettingsRow(title = stringResource(if (live != null) R.string.studio_mix_live else R.string.studio_mix_preview))
            RowDivider()
            val duration = view.plannedDurationMs?.let { it / 1000.0 }
                ?: (view.outEnd - view.outStart).coerceAtLeast(0.0)
            SettingsRow(
                title = stringResource(R.string.automix_duration),
                value = stringResource(R.string.seconds_short, duration.roundToInt()),
            )
            view.phaseCorrectionEnabled?.let {
                RowDivider()
                SettingsRow(
                    title = stringResource(R.string.studio_mix_phase),
                    value = stringResource(if (it) R.string.enabled else R.string.off),
                )
            }
            RowDivider()
            SettingsRow(
                title = stringResource(R.string.studio_mix_vocal_overlap),
                value = view.vocalOverlap?.takeIf { it.isFinite() }?.let {
                    NumberFormat.getPercentInstance().format(it.coerceIn(0.0, 1.0))
                } ?: stringResource(R.string.intelligence_no_data),
            )
            if (view.usesLearnedFader == true) {
                RowDivider()
                SettingsRow(title = stringResource(R.string.studio_mix_learned_fader))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioMixDeck(view.outgoing, palette.onSurface)
                val curvesLabel = stringResource(R.string.automix_effect)
                if (view.fadeOut.isNotEmpty() && view.fadeIn.isNotEmpty()) {
                    val reveal = remember(view.outgoing.title, view.incoming.title, live != null, reduceMotion) {
                        Animatable(if (reduceMotion || live != null) 1f else 0f)
                    }
                    LaunchedEffect(reveal) {
                        if (!reduceMotion && live == null) reveal.animateTo(1f, tween(450))
                    }
                    Box(Modifier.fillMaxWidth().height(52.dp)
                        .semantics { contentDescription = curvesLabel }
                        .drawWithCache {
                            fun trace(values: FloatArray): Path = Path().apply {
                                values.forEachIndexed { index, gain ->
                                    val x = size.width * index / values.lastIndex.coerceAtLeast(1)
                                    val y = size.height * (1f - gain.coerceIn(0f, 1f))
                                    if (index == 0) moveTo(x, y) else lineTo(x, y)
                                }
                            }
                            val outgoing = trace(view.fadeOut)
                            val incoming = trace(view.fadeIn)
                            val curveStroke = Stroke(1.5.dp.toPx())
                            onDrawBehind {
                                view.beatMarks.forEach { mark ->
                                    val x = mark.coerceIn(0f, 1f) * size.width
                                    drawLine(palette.outlineVariant, Offset(x, 0f), Offset(x, size.height))
                                }
                                clipRect(right = size.width * reveal.value) {
                                    drawPath(outgoing, palette.onSurface, style = curveStroke)
                                    drawPath(incoming, palette.primary, style = curveStroke)
                                }
                                progress?.value?.let {
                                    val x = it.coerceIn(0f, 1f) * size.width
                                    drawLine(palette.onSurface, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                                }
                            }
                        },
                    )
                }
                StudioMixDeck(view.incoming, palette.primary)
            }
        } else if (requestPreview) {
            RowDivider()
            SettingsRow(title = stringResource(R.string.intelligence_no_data))
        }
    }
    SettingsGroup(header = stringResource(R.string.studio_mix_history), topSpacing = 12.dp) {
        if (history.isEmpty()) SettingsRow(title = stringResource(R.string.intelligence_no_data))
        history.forEachIndexed { index, entry ->
            if (index > 0) RowDivider()
            val unknownTempo = stringResource(R.string.intelligence_no_data)
            val outgoingTempo = if (entry.outgoingBpm.isFinite() && entry.outgoingBpm > 0)
                stringResource(R.string.intelligence_bpm, entry.outgoingBpm.roundToInt()) else unknownTempo
            val incomingTempo = if (entry.incomingBpm.isFinite() && entry.incomingBpm > 0)
                stringResource(R.string.intelligence_bpm, entry.incomingBpm.roundToInt()) else unknownTempo
            val tempo = "$outgoingTempo → $incomingTempo"
            val overlap = entry.vocalOverlap?.takeIf { it.isFinite() }?.let {
                NumberFormat.getPercentInstance().format(it.coerceIn(0.0, 1.0))
            } ?: stringResource(R.string.intelligence_no_data)
            val reason = when {
                entry.learnedFader == true -> R.string.studio_mix_learned_fader
                entry.phaseCorrection == true -> R.string.studio_mix_phase
                else -> R.string.studio_mix_standard
            }
            SettingsRow(title = "${entry.outgoingTitle} → ${entry.incomingTitle}",
                subtitle = listOf(DateFormat.getDateTimeInstance().format(Date(entry.timestamp)),
                    stringResource(R.string.seconds_short, entry.durationSeconds.roundToInt()), tempo,
                    stringResource(R.string.studio_mix_vocal_overlap) + ": " + overlap,
                    stringResource(reason)).joinToString("\n"), subtitleMaxLines = Int.MAX_VALUE)
        }
    }
}

@Composable
private fun StudioMixDeck(deck: MixDeck, color: Color) {
    Text(deck.title, style = MaterialTheme.typography.titleSmall)
    val hint = when {
        deck.analysing || deck.decoding -> stringResource(R.string.checking)
        deck.bpm.isFinite() && deck.bpm > 0 -> stringResource(R.string.intelligence_bpm, deck.bpm.roundToInt())
        else -> stringResource(R.string.intelligence_no_data)
    }
    Text(listOf(deck.artist, hint, deck.key).filter(String::isNotBlank).joinToString(" · "),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    val bins = minOf(deck.low.size, deck.mid.size, deck.high.size)
    if (bins <= 0) return
    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
        val columns = minOf(144, bins)
        repeat(columns) { column ->
            val index = column * bins / columns
            val level = maxOf(deck.low[index], deck.mid[index], deck.high[index]).coerceIn(0f, 1f)
            val x = size.width * (column + 0.5f) / columns
            val halfHeight = size.height * level / 2f
            drawLine(color, Offset(x, center.y - halfHeight), Offset(x, center.y + halfHeight), 1.dp.toPx())
        }
    }
}

/** Home summary uses the player's existing live mix; no analysis or preview is requested. */
@Composable
internal fun StudioLiveMixSummary(onOpen: () -> Unit) {
    val view by AppSettings.smartMixView.collectAsStateWithLifecycle()
    val active by AppSettings.smartMixInProgress.collectAsStateWithLifecycle()
    val enabled by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val bypassed by BitPerfectOutput.ready.collectAsStateWithLifecycle()
    val live = view.takeIf { active && enabled && !bypassed }
    val palette = MaterialTheme.colorScheme
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(title = stringResource(R.string.smart_mix_title),
            subtitle = when {
                live != null -> "${live.outgoing.title} → ${live.incoming.title}"
                bypassed && enabled -> stringResource(R.string.bit_perfect_bypassed_footer)
                enabled -> stringResource(R.string.studio_mix_idle)
                else -> stringResource(R.string.off)
            },
            badge = if (live != null) stringResource(R.string.studio_mix_live) else null,
            subtitleMaxLines = Int.MAX_VALUE, onClick = onOpen)
        if (live != null) {
            val progress = AppSettings.smartMixProgress.collectAsStateWithLifecycle()
            val label = stringResource(R.string.studio_mix_live)
            LinearProgressIndicator(
                progress = { progress.value.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = ROW_INSET, vertical = 8.dp)
                    .semantics { contentDescription = label },
                color = palette.primary, trackColor = palette.outlineVariant,
            )
        }
    }
}
