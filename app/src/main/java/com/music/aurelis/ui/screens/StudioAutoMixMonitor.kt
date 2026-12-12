// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.MixDeck
import com.music.aurelis.playback.AutoMixVisualFeed
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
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
    val exec = rememberExecutivePalette()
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
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ROW_INSET, vertical = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(exec.cardInner)
                    .border(1.dp, exec.cardBorder, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.ai_exec_automix_visual_hint),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(exec.secondary))
                        Text(
                            stringResource(R.string.ai_exec_automix_outgoing),
                            style = MaterialTheme.typography.labelSmall,
                            color = exec.secondary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(exec.accent))
                        Text(
                            stringResource(R.string.ai_exec_automix_incoming),
                            style = MaterialTheme.typography.labelSmall,
                            color = exec.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                StudioMixDeck(view.outgoing, exec.secondary)
                val curvesLabel = stringResource(R.string.automix_effect)
                if (view.fadeOut.isNotEmpty() && view.fadeIn.isNotEmpty()) {
                    val reveal = remember(view.outgoing.title, view.incoming.title, live != null, reduceMotion) {
                        Animatable(if (reduceMotion || live != null) 1f else 0f)
                    }
                    LaunchedEffect(reveal) {
                        if (!reduceMotion && live == null) reveal.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .semantics { contentDescription = curvesLabel }
                            .drawWithCache {
                                fun trace(values: FloatArray): Path = Path().apply {
                                    values.forEachIndexed { index, gain ->
                                        val x = size.width * index / values.lastIndex.coerceAtLeast(1)
                                        val y = size.height * (0.94f - 0.88f * gain.coerceIn(0f, 1f))
                                        if (index == 0) moveTo(x, y) else lineTo(x, y)
                                    }
                                }
                                fun fillArea(line: Path): Path = Path().apply {
                                    addPath(line)
                                    lineTo(size.width, size.height)
                                    lineTo(0f, size.height)
                                    close()
                                }
                                val outgoing = trace(view.fadeOut)
                                val incoming = trace(view.fadeIn)
                                val outgoingFill = fillArea(outgoing)
                                val incomingFill = fillArea(incoming)
                                val curveStroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)
                                val outBrush = Brush.verticalGradient(listOf(exec.secondary.copy(alpha = 0.24f), Color.Transparent))
                                val inBrush = Brush.verticalGradient(listOf(exec.accent.copy(alpha = 0.28f), Color.Transparent))
                                onDrawBehind {
                                    view.beatMarks.forEach { mark ->
                                        val x = mark.coerceIn(0f, 1f) * size.width
                                        drawLine(exec.gridLine.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                                    }
                                    clipRect(right = size.width * reveal.value) {
                                        drawPath(outgoingFill, outBrush)
                                        drawPath(incomingFill, inBrush)
                                        drawPath(outgoing, exec.secondary, style = curveStroke)
                                        drawPath(incoming, exec.accent, style = curveStroke)
                                    }
                                    progress?.value?.let {
                                        val x = it.coerceIn(0f, 1f) * size.width
                                        drawLine(exec.ok, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx(), cap = StrokeCap.Round)
                                        drawCircle(exec.ok, 4.dp.toPx(), Offset(x, size.height * 0.5f))
                                    }
                                }
                            },
                    )
                }
                StudioMixDeck(view.incoming, exec.accent)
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
            SettingsRow(
                title = "${entry.outgoingTitle} → ${entry.incomingTitle}",
                subtitle = listOf(
                    DateFormat.getDateTimeInstance().format(Date(entry.timestamp)),
                    stringResource(R.string.seconds_short, entry.durationSeconds.roundToInt()),
                    tempo,
                    stringResource(R.string.studio_mix_vocal_overlap) + ": " + overlap,
                    stringResource(reason),
                ).joinToString("\n"),
                subtitleMaxLines = Int.MAX_VALUE,
            )
        }
    }
}

@Composable
private fun StudioMixDeck(deck: MixDeck, color: Color) {
    Text(deck.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    val hint = when {
        deck.analysing || deck.decoding -> stringResource(R.string.checking)
        deck.bpm.isFinite() && deck.bpm > 0 -> stringResource(R.string.intelligence_bpm, deck.bpm.roundToInt())
        else -> stringResource(R.string.intelligence_no_data)
    }
    Text(
        listOf(deck.artist, hint, deck.key).filter(String::isNotBlank).joinToString(" · "),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    val bins = minOf(deck.low.size, deck.mid.size, deck.high.size)
    if (bins <= 0) return
    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
        val columns = minOf(96, bins)
        repeat(columns) { column ->
            val index = column * bins / columns
            val level = maxOf(deck.low[index], deck.mid[index], deck.high[index]).coerceIn(0.08f, 1f)
            val x = size.width * (column + 0.5f) / columns
            val halfHeight = size.height * level / 2f
            drawLine(
                color = color.copy(alpha = 0.85f),
                start = Offset(x, center.y - halfHeight),
                end = Offset(x, center.y + halfHeight),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
            )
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
    val exec = rememberExecutivePalette()
    SettingsGroup(topSpacing = 8.dp) {
        SettingsRow(
            title = stringResource(R.string.smart_mix_title),
            subtitle = when {
                live != null -> "${live.outgoing.title} → ${live.incoming.title}"
                bypassed && enabled -> stringResource(R.string.bit_perfect_bypassed_footer)
                enabled -> stringResource(R.string.studio_mix_idle)
                else -> stringResource(R.string.off)
            },
            badge = if (live != null) stringResource(R.string.studio_mix_live) else null,
            subtitleMaxLines = Int.MAX_VALUE,
            onClick = onOpen,
        )
        if (live != null) {
            val progress = AppSettings.smartMixProgress.collectAsStateWithLifecycle()
            val label = stringResource(R.string.studio_mix_live)
            LinearProgressIndicator(
                progress = { progress.value.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ROW_INSET, vertical = 8.dp)
                    .height(6.dp)
                    .clip(CircleShape)
                    .semantics { contentDescription = label },
                color = exec.accent,
                trackColor = exec.trackBg,
            )
        }
    }
}
