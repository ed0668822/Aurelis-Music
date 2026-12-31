// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.playback.AudioOutputStatus
import com.music.aurelis.playback.audio.bitperfect.BitPerfectOutput
import com.music.aurelis.playback.equalizer.MornyeAudioOutputKey
import com.music.aurelis.playback.equalizer.MornyeEqualizerCodec
import com.music.aurelis.playback.equalizer.MornyeEqualizerFilter
import com.music.aurelis.playback.equalizer.MornyeEqualizerSettings
import com.music.aurelis.playback.equalizer.MornyeEqualizerStore
import com.music.aurelis.ui.equalizer.LocalMornyeEqPalette
import com.music.aurelis.ui.equalizer.MORNYE_CARD_INSET
import com.music.aurelis.ui.equalizer.MORNYE_CARD_RADIUS
import com.music.aurelis.ui.equalizer.MORNYE_ROW_INSET
import com.music.aurelis.ui.equalizer.MornyeActionRow
import com.music.aurelis.ui.equalizer.MornyeEqualizerCurve
import com.music.aurelis.ui.equalizer.MornyeEqualizerTheme
import com.music.aurelis.ui.equalizer.MornyeFilterEditorSheet
import com.music.aurelis.ui.equalizer.MornyeFootnote
import com.music.aurelis.ui.equalizer.MornyeGroupedCard
import com.music.aurelis.ui.equalizer.MornyeLevelSlider
import com.music.aurelis.ui.equalizer.MornyePresetPickerSheet
import com.music.aurelis.ui.equalizer.MornyeSavePresetDialog
import com.music.aurelis.ui.equalizer.MornyeSectionHeader
import com.music.aurelis.ui.equalizer.MornyeSegmentedControl
import com.music.aurelis.ui.equalizer.MornyeSliderRow
import com.music.aurelis.ui.equalizer.MornyeSwitch
import com.music.aurelis.ui.equalizer.MornyeSwitchRow
import com.music.aurelis.ui.equalizer.MornyeValueRow
import com.music.aurelis.ui.equalizer.filterTypeLabel
import com.music.aurelis.ui.equalizer.formatFilterHz
import com.music.aurelis.ui.equalizer.formatFrequencyShort
import com.music.aurelis.ui.equalizer.formatSignedDb
import com.music.aurelis.ui.equalizer.snapStep
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Complete Mornye Equalizer screen migrated to Jetpack Compose with Mornye's
 * original blue visual system (Decisions D01–D07).
 *
 * Shared by both entry points: Settings and the Now Playing options menu.
 */
@Composable
fun EqualizerScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    MornyeEqualizerTheme {
        MornyeEqualizerContent(
            contentPadding = contentPadding,
            modifier = modifier,
        )
    }
}

@Composable
private fun MornyeEqualizerContent(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = LocalMornyeEqPalette.current
    val state by MornyeEqualizerStore.state.collectAsStateWithLifecycle()
    val outputStatus by AudioOutputStatus.current.collectAsStateWithLifecycle()
    val bitPerfectStatus by BitPerfectOutput.status.collectAsStateWithLifecycle()

    val settings = state.settings
    val matchedPreset = state.matchedPreset
    val activeOutput = state.activeOutput
        ?: MornyeAudioOutputKey.fromRoute(outputStatus.routeKind, outputStatus.deviceName)
    val isExclusiveBypass = bitPerfectStatus.active || !outputStatus.dspAvailable

    var showPresetSheet by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var editingFilterIndex by remember { mutableStateOf<Int?>(null) }
    var forgetTarget by remember { mutableStateOf<MornyeAudioOutputKey?>(null) }

    // Ensure A/B compare bypass never sticks if the user navigates away while holding.
    DisposableEffect(Unit) {
        onDispose { MornyeEqualizerStore.setComparing(false) }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytes()
                if (bytes.size > MornyeEqualizerCodec.MAX_IMPORT_CHARS) {
                    throw IllegalArgumentException("File too large")
                }
                bytes.toString(Charsets.UTF_8)
            } ?: throw IllegalArgumentException("Unreadable file")
        }.mapCatching { source ->
            MornyeEqualizerStore.importFile(source)
        }.onSuccess { outcome ->
            val msg = when (outcome) {
                is MornyeEqualizerStore.ImportOutcome.PresetImported ->
                    resources.getString(R.string.mornye_eq_saved)
                is MornyeEqualizerStore.ImportOutcome.FiltersImported ->
                    if (outcome.skipped > 0) {
                        resources.getString(R.string.mornye_eq_import_skipped, outcome.skipped)
                    } else {
                        resources.getString(R.string.mornye_eq_filters_imported)
                    }
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, R.string.mornye_eq_import_invalid, Toast.LENGTH_LONG).show()
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val payload = MornyeEqualizerStore.exportPresetJson(matchedPreset?.name)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
            }
        }.onSuccess {
            Toast.makeText(context, R.string.mornye_eq_exported, Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, R.string.mornye_eq_export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    val exportFiltersLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val payload = MornyeEqualizerStore.exportFiltersText()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
            }
        }.onSuccess {
            Toast.makeText(context, R.string.mornye_eq_exported, Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, R.string.mornye_eq_export_failed, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.pageBackground)
            .verticalScroll(rememberScrollState())
            .padding(
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 36.dp,
            ),
    ) {
        // 1. Master Switch Card + Exclusive Bypass Footnote
        MornyeGroupedCard {
            MornyeSwitchRow(
                title = stringResource(R.string.mornye_eq_enable),
                leadingIcon = Icons.Rounded.GraphicEq,
                checked = settings.enabled,
                onCheckedChange = { MornyeEqualizerStore.setEnabled(it) },
            )
        }
        MornyeFootnote(stringResource(R.string.mornye_eq_bypass_footnote))

        // Live exclusive / bitstream notice (never alters saved user preferences)
        if (isExclusiveBypass) {
            Spacer(Modifier.height(10.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MORNYE_CARD_INSET),
                shape = RoundedCornerShape(MORNYE_CARD_RADIUS),
                color = palette.warningContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = if (bitPerfectStatus.active) Icons.Rounded.Info else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = palette.warningContent,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (bitPerfectStatus.active) {
                            stringResource(R.string.mornye_eq_exclusive_active_notice)
                        } else {
                            stringResource(R.string.equalizer_bitstream_footer)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = palette.warningContent,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 2. Frequency Response Overview Card + Hold-to-Compare A/B Bypass
        MornyeGroupedCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MORNYE_ROW_INSET, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.comparing) {
                                stringResource(R.string.mornye_eq_without)
                            } else {
                                matchedPreset?.name ?: stringResource(R.string.mornye_eq_custom)
                            },
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 21.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (settings.enabled && !state.comparing) {
                                palette.onSurface
                            } else {
                                palette.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        val countLabel = if (settings.parametric) {
                            stringResource(R.string.mornye_eq_filter_count, settings.filters.size)
                        } else {
                            stringResource(R.string.mornye_eq_band_count, settings.gains.size)
                        }
                        Text(
                            text = "$countLabel · ${stringResource(R.string.mornye_eq_preamp)} ${formatSignedDb(settings.inputGain)} dB",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = palette.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (settings.enabled) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (state.comparing) {
                                        palette.primaryBlue
                                    } else {
                                        palette.primaryBlue.copy(alpha = 0.14f)
                                    },
                                )
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        MornyeEqualizerStore.setComparing(true)
                                        try {
                                            waitForUpOrCancellation()
                                        } finally {
                                            MornyeEqualizerStore.setComparing(false)
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.mornye_eq_hold_compare),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (state.comparing) palette.onPrimary else palette.primaryBlue,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                MornyeEqualizerCurve(
                    settings = if (state.comparing) settings.bypassed else settings,
                    active = settings.enabled && !state.comparing && !isExclusiveBypass,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.mornye_eq_curve_caption),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = palette.onSurfaceVariant,
                )
            }
        }

        // 3. Per-Device Output Scope Card
        val outputLabel = formatOutputLabel(activeOutput)
        val hasOwnProfile = state.own != null
        Spacer(Modifier.height(18.dp))
        MornyeGroupedCard {
            if (hasOwnProfile) {
                MornyeValueRow(
                    title = stringResource(R.string.mornye_eq_output_only, outputLabel),
                    value = "",
                    showChevron = false,
                )
            } else {
                MornyeActionRow(
                    label = stringResource(R.string.mornye_eq_output_use, outputLabel),
                    onClick = {
                        MornyeEqualizerStore.updateActiveOutput(activeOutput)
                        MornyeEqualizerStore.bindCurrentOutput()
                    },
                )
            }
        }
        MornyeFootnote(
            if (hasOwnProfile) {
                stringResource(R.string.mornye_eq_output_only_hint)
            } else {
                stringResource(R.string.mornye_eq_output_use_hint, outputLabel)
            },
        )

        // 4. Presets & Import / Export Card
        Spacer(Modifier.height(18.dp))
        MornyeGroupedCard {
            MornyeValueRow(
                title = stringResource(R.string.mornye_eq_presets),
                value = matchedPreset?.name ?: stringResource(R.string.mornye_eq_custom),
                onClick = { showPresetSheet = true },
                showDivider = true,
            )
            MornyeActionRow(
                label = stringResource(R.string.mornye_eq_save_preset),
                onClick = { showSaveDialog = true },
                showDivider = true,
            )
            MornyeActionRow(
                label = stringResource(R.string.mornye_eq_import),
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                showDivider = true,
            )
            MornyeActionRow(
                label = stringResource(R.string.mornye_eq_export),
                onClick = { exportJsonLauncher.launch("mornye-equalizer.json") },
                showDivider = settings.parametric,
            )
            if (settings.parametric) {
                MornyeActionRow(
                    label = stringResource(R.string.mornye_eq_export_filters),
                    onClick = { exportFiltersLauncher.launch("mornye-filters.txt") },
                )
            }
        }

        // 5. Bands / Parametric Filters Section
        MornyeSectionHeader(
            title = stringResource(
                if (settings.parametric) R.string.mornye_eq_filters else R.string.mornye_eq_bands,
            ),
        )
        MornyeGroupedCard {
            Column(modifier = Modifier.fillMaxWidth()) {
                MornyeSegmentedControl(
                    labels = listOf(
                        stringResource(R.string.mornye_eq_mode_graphic),
                        stringResource(R.string.mornye_eq_mode_parametric),
                    ),
                    selectedIndex = if (settings.parametric) 1 else 0,
                    onSelect = { idx ->
                        MornyeEqualizerStore.update(settings.copy(parametric = idx == 1))
                    },
                    modifier = Modifier.padding(horizontal = MORNYE_ROW_INSET, vertical = 14.dp),
                )

                if (settings.parametric) {
                    ParametricFilterList(
                        filters = settings.filters,
                        onToggleFilter = { index, enabled ->
                            val updated = settings.filters.mapIndexed { i, f ->
                                if (i == index) f.copy(enabled = enabled) else f
                            }
                            MornyeEqualizerStore.update(settings.copy(filters = updated))
                        },
                        onEditFilter = { editingFilterIndex = it },
                        onAddFilter = {
                            if (settings.filters.size < MornyeEqualizerSettings.MAX_FILTERS) {
                                val nextIndex = settings.filters.size
                                MornyeEqualizerStore.update(
                                    settings.copy(filters = settings.filters + MornyeEqualizerFilter()),
                                )
                                editingFilterIndex = nextIndex
                            }
                        },
                    )
                } else {
                    GraphicBandEditor(
                        settings = settings,
                        onBandCountChange = { count ->
                            MornyeEqualizerStore.update(settings.withBandCount(count))
                        },
                        onBandGainChange = { index, value ->
                            if (index in settings.gains.indices) {
                                val updated = settings.gains.toMutableList()
                                updated[index] = value
                                MornyeEqualizerStore.update(settings.copy(gains = updated))
                            }
                        },
                    )
                }
            }
        }

        // 6. Tone & Stereo Section
        MornyeSectionHeader(title = stringResource(R.string.mornye_eq_tone))
        MornyeGroupedCard {
            MornyeSliderRow(
                title = stringResource(R.string.mornye_eq_preamp),
                subtitle = "${stringResource(R.string.mornye_eq_effective_preamp)}: ${formatSignedDb(settings.inputGain)} dB",
                valueText = "${formatSignedDb(settings.preamp)} dB",
                value = settings.preamp,
                min = MornyeEqualizerSettings.MIN_PREAMP,
                max = MornyeEqualizerSettings.MAX_PREAMP,
                origin = 0.0,
                step = 0.5,
                showDivider = true,
                onValueChange = { MornyeEqualizerStore.update(settings.copy(preamp = it)) },
            )
            if (!settings.parametric) {
                MornyeSliderRow(
                    title = stringResource(R.string.mornye_eq_bass),
                    valueText = "${formatSignedDb(settings.bass)} dB",
                    value = settings.bass,
                    min = -MornyeEqualizerSettings.MAX_TONE,
                    max = MornyeEqualizerSettings.MAX_TONE,
                    origin = 0.0,
                    step = 0.5,
                    showDivider = true,
                    onValueChange = { MornyeEqualizerStore.update(settings.copy(bass = it)) },
                )
                MornyeSliderRow(
                    title = stringResource(R.string.mornye_eq_treble),
                    valueText = "${formatSignedDb(settings.treble)} dB",
                    value = settings.treble,
                    min = -MornyeEqualizerSettings.MAX_TONE,
                    max = MornyeEqualizerSettings.MAX_TONE,
                    origin = 0.0,
                    step = 0.5,
                    showDivider = true,
                    onValueChange = { MornyeEqualizerStore.update(settings.copy(treble = it)) },
                )
            }
            val balancePercent = (settings.balance * 100.0).roundToInt()
            val balanceText = when {
                balancePercent == 0 -> stringResource(R.string.mornye_eq_balance_center)
                balancePercent < 0 -> stringResource(R.string.mornye_eq_balance_left_pct, abs(balancePercent))
                else -> stringResource(R.string.mornye_eq_balance_right_pct, balancePercent)
            }
            MornyeSliderRow(
                title = stringResource(R.string.mornye_eq_balance),
                valueText = balanceText,
                value = settings.balance * 100.0,
                min = -100.0,
                max = 100.0,
                origin = 0.0,
                step = 1.0,
                onValueChange = { pct ->
                    MornyeEqualizerStore.update(settings.copy(balance = (pct / 100.0).coerceIn(-1.0, 1.0)))
                },
            )
        }

        // 7. Dynamics Section (Auto Headroom, Peak Limiter, Compressor)
        MornyeSectionHeader(title = stringResource(R.string.mornye_eq_dynamics))
        MornyeGroupedCard {
            MornyeSwitchRow(
                title = stringResource(R.string.mornye_eq_headroom),
                subtitle = stringResource(R.string.mornye_eq_headroom_desc),
                checked = settings.autoHeadroom,
                showDivider = true,
                onCheckedChange = { MornyeEqualizerStore.update(settings.copy(autoHeadroom = it)) },
            )
            MornyeSwitchRow(
                title = stringResource(R.string.mornye_eq_limiter),
                subtitle = stringResource(R.string.mornye_eq_limiter_desc),
                checked = settings.limiter,
                showDivider = true,
                onCheckedChange = { MornyeEqualizerStore.update(settings.copy(limiter = it)) },
            )
            MornyeSwitchRow(
                title = stringResource(R.string.mornye_eq_compressor),
                subtitle = stringResource(R.string.mornye_eq_compressor_desc),
                checked = settings.compressor,
                showDivider = settings.compressor,
                onCheckedChange = { MornyeEqualizerStore.update(settings.copy(compressor = it)) },
            )
            if (settings.compressor) {
                MornyeSliderRow(
                    title = stringResource(R.string.mornye_eq_threshold),
                    valueText = "${formatSignedDb(settings.threshold)} dB",
                    value = settings.threshold,
                    min = -60.0,
                    max = 0.0,
                    step = 0.5,
                    showDivider = true,
                    onValueChange = { MornyeEqualizerStore.update(settings.copy(threshold = it)) },
                )
                MornyeSliderRow(
                    title = stringResource(R.string.mornye_eq_ratio),
                    valueText = String.format(Locale.US, "%.1f:1", settings.ratio),
                    value = settings.ratio,
                    min = 1.0,
                    max = 20.0,
                    step = 0.5,
                    showDivider = true,
                    onValueChange = { MornyeEqualizerStore.update(settings.copy(ratio = it)) },
                )
                MornyeSliderRow(
                    title = stringResource(R.string.mornye_eq_attack),
                    valueText = "${settings.attack.roundToInt()} ms",
                    value = settings.attack,
                    min = 1.0,
                    max = 100.0,
                    step = 1.0,
                    showDivider = true,
                    onValueChange = { MornyeEqualizerStore.update(settings.copy(attack = it)) },
                )
                MornyeSliderRow(
                    title = stringResource(R.string.mornye_eq_release),
                    valueText = "${settings.release.roundToInt()} ms",
                    value = settings.release,
                    min = 20.0,
                    max = 1000.0,
                    step = 10.0,
                    onValueChange = { MornyeEqualizerStore.update(settings.copy(release = it)) },
                )
            }
        }

        // 8. Saved Per-Output Profiles Section
        val savedOutputs = state.outputs.values.toList().reversed()
        if (savedOutputs.isNotEmpty()) {
            MornyeSectionHeader(title = stringResource(R.string.mornye_eq_outputs_header))
            MornyeGroupedCard {
                savedOutputs.forEachIndexed { index, profile ->
                    val summary = if (profile.settings.enabled) {
                        com.music.aurelis.playback.equalizer.MornyeEqualizerPreset
                            .matching(profile.settings, state.presets)?.name
                            ?: stringResource(R.string.mornye_eq_custom)
                    } else {
                        stringResource(R.string.off)
                    }
                    MornyeValueRow(
                        title = formatOutputLabel(profile.output),
                        subtitle = summary,
                        value = "",
                        showChevron = false,
                        showDivider = index < savedOutputs.lastIndex,
                        trailing = {
                            IconButton(
                                onClick = { forgetTarget = profile.output },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.remove),
                                    tint = palette.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                    )
                }
            }
        }

        // 9. Destructive Reset Group (iOS/Mornye style at the foot of the page)
        Spacer(Modifier.height(22.dp))
        MornyeGroupedCard {
            MornyeActionRow(
                label = stringResource(R.string.mornye_eq_reset),
                destructive = true,
                onClick = { showResetDialog = true },
            )
        }
    }

    // ---- Sheets & Dialogs ----
    if (showPresetSheet) {
        MornyePresetPickerSheet(
            savedPresets = state.presets,
            selectedPreset = matchedPreset,
            onSelect = { MornyeEqualizerStore.applyPreset(it) },
            onDeleteCustom = { MornyeEqualizerStore.deletePreset(it.name) },
            onDismiss = { showPresetSheet = false },
        )
    }

    if (showSaveDialog) {
        MornyeSavePresetDialog(
            existingNames = state.presets.map { it.name }.toSet(),
            onSave = { name ->
                runCatching { MornyeEqualizerStore.savePreset(name) }
                    .onSuccess {
                        Toast.makeText(context, R.string.mornye_eq_saved, Toast.LENGTH_SHORT).show()
                    }
                    .onFailure {
                        Toast.makeText(
                            context,
                            resources.getString(R.string.mornye_eq_preset_limit, MornyeEqualizerCodec.MAX_PRESETS),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
            },
            onDismiss = { showSaveDialog = false },
        )
    }

    editingFilterIndex?.let { idx ->
        val filter = settings.filters.getOrNull(idx)
        if (filter != null) {
            MornyeFilterEditorSheet(
                filterIndex = idx,
                filter = filter,
                onChange = { updated ->
                    val list = settings.filters.mapIndexed { i, f -> if (i == idx) updated else f }
                    MornyeEqualizerStore.update(settings.copy(filters = list))
                },
                onRemove = {
                    val list = settings.filters.toMutableList().apply { removeAt(idx) }
                    MornyeEqualizerStore.update(settings.copy(filters = list))
                },
                onDismiss = { editingFilterIndex = null },
            )
        } else {
            editingFilterIndex = null
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = palette.cardSurface,
            titleContentColor = palette.onSurface,
            textContentColor = palette.onSurfaceVariant,
            title = { Text(stringResource(R.string.mornye_eq_reset_title)) },
            text = { Text(stringResource(R.string.mornye_eq_reset_description)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        MornyeEqualizerStore.resetCurrent()
                        showResetDialog = false
                    },
                ) {
                    Text(stringResource(R.string.mornye_eq_reset), color = palette.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.cancel), color = palette.primaryBlue)
                }
            },
        )
    }

    forgetTarget?.let { target ->
        val name = formatOutputLabel(target)
        AlertDialog(
            onDismissRequest = { forgetTarget = null },
            containerColor = palette.cardSurface,
            titleContentColor = palette.onSurface,
            textContentColor = palette.onSurfaceVariant,
            title = { Text(stringResource(R.string.mornye_eq_output_forget_title, name)) },
            text = { Text(stringResource(R.string.mornye_eq_output_forget_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        MornyeEqualizerStore.forgetOutput(target.key)
                        forgetTarget = null
                    },
                ) {
                    Text(stringResource(R.string.remove), color = palette.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { forgetTarget = null }) {
                    Text(stringResource(R.string.cancel), color = palette.primaryBlue)
                }
            },
        )
    }
}

@Composable
private fun GraphicBandEditor(
    settings: MornyeEqualizerSettings,
    onBandCountChange: (Int) -> Unit,
    onBandGainChange: (Int, Double) -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    val counts = MornyeEqualizerSettings.BAND_COUNTS
    val frequencies = settings.frequencies
    val gains = settings.gains

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
    ) {
        MornyeSegmentedControl(
            labels = counts.map { it.toString() },
            selectedIndex = counts.indexOf(gains.size).coerceAtLeast(0),
            onSelect = { onBandCountChange(counts[it]) },
            modifier = Modifier.padding(horizontal = MORNYE_ROW_INSET),
        )
        Spacer(Modifier.height(14.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val horizontalInset = 8.dp
            val available = maxWidth - horizontalInset * 2
            val minColumnWidth = 38.dp
            val columnWidth = max(minColumnWidth.value, available.value / gains.size).dp
            val scrolls = columnWidth * gains.size > available + 1.dp
            val faderHeight = 200.dp

            Box(modifier = Modifier.fillMaxWidth()) {
                // 0 dB hairline across every fader center
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalInset)
                        .padding(top = 32.dp + faderHeight / 2),
                    thickness = 0.75.dp,
                    color = palette.divider.copy(alpha = 0.65f),
                )

                val rowModifier = if (scrolls) {
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = horizontalInset)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalInset)
                }

                Row(modifier = rowModifier) {
                    gains.forEachIndexed { index, gain ->
                        val hz = frequencies[index]
                        val active = abs(gain) >= 0.05
                        val knobRadius = ((columnWidth.value - 10f) / 2f).coerceIn(9f, 13f).dp
                        Column(
                            modifier = Modifier.width(columnWidth),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = active) { onBandGainChange(index, 0.0) }
                                    .padding(horizontal = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = formatSignedDb(gain),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (active) palette.primaryBlue else palette.onSurfaceVariant,
                                    maxLines = 1,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            MornyeLevelSlider(
                                value = gain,
                                min = -MornyeEqualizerSettings.MAX_GRAPHIC_GAIN,
                                max = MornyeEqualizerSettings.MAX_GRAPHIC_GAIN,
                                origin = 0.0,
                                vertical = true,
                                step = 0.5,
                                knobRadius = knobRadius,
                                semanticLabel = "${formatFrequencyShort(hz)} Hz",
                                semanticValue = "${formatSignedDb(gain)} dB",
                                onValueChange = { v -> onBandGainChange(index, snapStep(v, 0.5)) },
                                modifier = Modifier
                                    .width(columnWidth)
                                    .height(faderHeight),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = formatFrequencyShort(hz),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = palette.onSurfaceVariant,
                                maxLines = 1,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParametricFilterList(
    filters: List<MornyeEqualizerFilter>,
    onToggleFilter: (Int, Boolean) -> Unit,
    onEditFilter: (Int) -> Unit,
    onAddFilter: () -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    val full = filters.size >= MornyeEqualizerSettings.MAX_FILTERS

    Column(modifier = Modifier.fillMaxWidth()) {
        if (filters.isEmpty()) {
            Text(
                text = stringResource(R.string.mornye_eq_filters_empty),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = palette.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MORNYE_ROW_INSET, vertical = 10.dp),
            )
        }
        filters.forEachIndexed { index, filter ->
            val subtitle = "${filterTypeLabel(filter.type)} · ${formatSignedDb(filter.gain)} dB · " +
                "${stringResource(R.string.mornye_eq_filter_q)} ${String.format(Locale.US, "%.2f", filter.q)}"
            MornyeValueRow(
                title = formatFilterHz(filter.frequency),
                subtitle = subtitle,
                value = "",
                onClick = { onEditFilter(index) },
                showChevron = false,
                showDivider = true,
                trailing = {
                    MornyeSwitch(
                        checked = filter.enabled,
                        onCheckedChange = { onToggleFilter(index, it) },
                    )
                },
            )
        }
        if (full) {
            Text(
                text = stringResource(R.string.mornye_eq_filters_full, MornyeEqualizerSettings.MAX_FILTERS),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                color = palette.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = MORNYE_ROW_INSET, vertical = 8.dp),
            )
        }
        MornyeActionRow(
            label = stringResource(R.string.mornye_eq_add_filter),
            enabled = !full,
            onClick = onAddFilter,
        )
    }
}

@Composable
private fun formatOutputLabel(output: MornyeAudioOutputKey): String {
    if (output.name.isNotBlank()) return output.name
    return when (output.type) {
        MornyeAudioOutputKey.TYPE_SPEAKER -> stringResource(R.string.mornye_eq_output_speaker)
        MornyeAudioOutputKey.TYPE_WIRED -> stringResource(R.string.mornye_eq_output_wired)
        MornyeAudioOutputKey.TYPE_USB -> stringResource(R.string.mornye_eq_output_usb)
        MornyeAudioOutputKey.TYPE_BLUETOOTH -> stringResource(R.string.mornye_eq_output_bluetooth)
        MornyeAudioOutputKey.TYPE_HDMI -> stringResource(R.string.mornye_eq_output_hdmi)
        else -> stringResource(R.string.mornye_eq_output_other)
    }
}
