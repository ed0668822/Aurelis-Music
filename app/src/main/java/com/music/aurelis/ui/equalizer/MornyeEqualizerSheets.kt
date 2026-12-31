// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.equalizer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.aurelis.R
import com.music.aurelis.playback.equalizer.MornyeEqualizerCodec
import com.music.aurelis.playback.equalizer.MornyeEqualizerFilter
import com.music.aurelis.playback.equalizer.MornyeEqualizerPreset
import com.music.aurelis.playback.equalizer.MornyeFilterType
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round

private val HZ_SPAN = MornyeEqualizerFilter.MAX_FREQUENCY / MornyeEqualizerFilter.MIN_FREQUENCY
private val Q_SPAN = MornyeEqualizerFilter.MAX_Q / MornyeEqualizerFilter.MIN_Q

internal fun roundedFilterFrequency(hz: Double): Double {
    val step = when {
        hz < 100.0 -> 1.0
        hz < 1000.0 -> 5.0
        hz < 10000.0 -> 50.0
        else -> 100.0
    }
    return (round(hz / step) * step).coerceIn(
        MornyeEqualizerFilter.MIN_FREQUENCY,
        MornyeEqualizerFilter.MAX_FREQUENCY,
    )
}

internal fun roundedFilterQ(q: Double): Double {
    val step = when {
        q < 1.0 -> 0.01
        q < 5.0 -> 0.05
        else -> 0.1
    }
    return (round(q / step) * step).coerceIn(
        MornyeEqualizerFilter.MIN_Q,
        MornyeEqualizerFilter.MAX_Q,
    )
}

internal fun formatFilterHz(hz: Double): String =
    if (hz % 1.0 == 0.0) "${hz.toInt()} Hz" else String.format(Locale.US, "%.1f Hz", hz)

@Composable
internal fun filterTypeLabel(type: MornyeFilterType): String = when (type) {
    MornyeFilterType.PEAK -> stringResource(R.string.mornye_eq_filter_peak)
    MornyeFilterType.LOW_SHELF -> stringResource(R.string.mornye_eq_filter_low_shelf)
    MornyeFilterType.HIGH_SHELF -> stringResource(R.string.mornye_eq_filter_high_shelf)
}

/**
 * Modal bottom sheet listing all 10 built-in Mornye presets + user-saved custom presets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MornyePresetPickerSheet(
    savedPresets: List<MornyeEqualizerPreset>,
    selectedPreset: MornyeEqualizerPreset?,
    onSelect: (MornyeEqualizerPreset) -> Unit,
    onDeleteCustom: (MornyeEqualizerPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    var pendingDelete by remember { mutableStateOf<MornyeEqualizerPreset?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.cardSurface,
        contentColor = palette.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
        ) {
            Text(
                text = stringResource(R.string.mornye_eq_presets),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val allPresets = MornyeEqualizerPreset.builtIn + savedPresets
            allPresets.forEachIndexed { index, preset ->
                val isSelected = selectedPreset != null && selectedPreset.name == preset.name &&
                    selectedPreset.isBuiltIn == preset.isBuiltIn
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clickable {
                            onSelect(preset)
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 16.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isSelected) palette.primaryBlue else palette.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.selected),
                            tint = palette.primaryBlue,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (!preset.isBuiltIn) {
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = { pendingDelete = preset },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.mornye_eq_delete_preset),
                                tint = palette.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                if (index < allPresets.lastIndex) {
                    MornyeDivider(indent = 20.dp)
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = palette.cardSurface,
            titleContentColor = palette.onSurface,
            textContentColor = palette.onSurfaceVariant,
            title = { Text(stringResource(R.string.mornye_eq_delete_preset_title, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCustom(target)
                        pendingDelete = null
                    },
                ) {
                    Text(stringResource(R.string.delete), color = palette.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel), color = palette.primaryBlue)
                }
            },
        )
    }
}

/**
 * Dialog to save the current equalizer curve under a custom name (with overwrite confirmation).
 */
@Composable
fun MornyeSavePresetDialog(
    existingNames: Set<String>,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    var text by remember { mutableStateOf("") }
    var confirmReplaceName by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (trimmed in existingNames) {
            confirmReplaceName = trimmed
        } else {
            onSave(trimmed)
            onDismiss()
        }
    }

    if (confirmReplaceName != null) {
        val target = confirmReplaceName!!
        AlertDialog(
            onDismissRequest = { confirmReplaceName = null },
            containerColor = palette.cardSurface,
            titleContentColor = palette.onSurface,
            textContentColor = palette.onSurfaceVariant,
            title = { Text(stringResource(R.string.mornye_eq_replace_preset_title, target)) },
            text = { Text(stringResource(R.string.mornye_eq_replace_preset_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(target)
                        confirmReplaceName = null
                        onDismiss()
                    },
                ) {
                    Text(stringResource(R.string.mornye_eq_replace), color = palette.primaryBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplaceName = null }) {
                    Text(stringResource(R.string.cancel), color = palette.onSurfaceVariant)
                }
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = palette.cardSurface,
            titleContentColor = palette.onSurface,
            textContentColor = palette.onSurfaceVariant,
            title = { Text(stringResource(R.string.mornye_eq_save_preset)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= MornyeEqualizerCodec.MAX_PRESET_NAME_LENGTH) text = it },
                    label = { Text(stringResource(R.string.mornye_eq_preset_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = ::submit, enabled = text.trim().isNotEmpty()) {
                    Text(stringResource(R.string.save), color = palette.primaryBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel), color = palette.onSurfaceVariant)
                }
            },
        )
    }
}

/**
 * Modal bottom sheet to edit a parametric filter's type, frequency (log slider + numeric input),
 * gain (centered slider + numeric input), and Q factor (log slider + numeric input).
 * Every edit applies live.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MornyeFilterEditorSheet(
    filterIndex: Int,
    filter: MornyeEqualizerFilter,
    onChange: (MornyeEqualizerFilter) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingField by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.cardSurface,
        contentColor = palette.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.mornye_eq_filter_number, filterIndex + 1),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(8.dp))

            val types = MornyeFilterType.entries
            MornyeSegmentedControl(
                labels = types.map { filterTypeLabel(it) },
                selectedIndex = types.indexOf(filter.type),
                onSelect = { onChange(filter.copy(type = types[it])) },
            )
            Spacer(Modifier.height(14.dp))

            // Logarithmic Frequency slider (20 Hz – 20 kHz)
            val freqPos = (ln(filter.frequency / MornyeEqualizerFilter.MIN_FREQUENCY) / ln(HZ_SPAN))
                .coerceIn(0.0, 1.0)
            MornyeSliderRow(
                title = stringResource(R.string.mornye_eq_filter_frequency),
                valueText = formatFilterHz(filter.frequency),
                value = freqPos,
                min = 0.0,
                max = 1.0,
                step = 0.0,
                onValueChange = { pos ->
                    val hz = roundedFilterFrequency(MornyeEqualizerFilter.MIN_FREQUENCY * HZ_SPAN.pow(pos))
                    onChange(filter.copy(frequency = hz))
                },
                trailingAction = {
                    IconButton(onClick = { editingField = "freq" }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.mornye_eq_type_value),
                            tint = palette.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )

            // Centered Gain slider (-24..+24 dB)
            MornyeSliderRow(
                title = stringResource(R.string.mornye_eq_filter_gain),
                valueText = "${formatSignedDb(filter.gain)} dB",
                value = filter.gain,
                min = -MornyeEqualizerFilter.MAX_GAIN,
                max = MornyeEqualizerFilter.MAX_GAIN,
                origin = 0.0,
                step = 0.1,
                onValueChange = { g -> onChange(filter.copy(gain = snapStep(g, 0.1))) },
                trailingAction = {
                    IconButton(onClick = { editingField = "gain" }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.mornye_eq_type_value),
                            tint = palette.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )

            // Logarithmic Q slider (0.1 – 20.0)
            val qPos = (ln(filter.q / MornyeEqualizerFilter.MIN_Q) / ln(Q_SPAN)).coerceIn(0.0, 1.0)
            MornyeSliderRow(
                title = stringResource(R.string.mornye_eq_filter_q),
                valueText = String.format(Locale.US, "%.2f", filter.q),
                value = qPos,
                min = 0.0,
                max = 1.0,
                step = 0.0,
                onValueChange = { pos ->
                    val qVal = roundedFilterQ(MornyeEqualizerFilter.MIN_Q * Q_SPAN.pow(pos))
                    onChange(filter.copy(q = qVal))
                },
                trailingAction = {
                    IconButton(onClick = { editingField = "q" }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.mornye_eq_type_value),
                            tint = palette.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        onRemove()
                        onDismiss()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = palette.destructive,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.mornye_eq_remove_filter), color = palette.destructive)
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.done), color = palette.primaryBlue)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    when (editingField) {
        "freq" -> MornyeNumberInputDialog(
            title = stringResource(R.string.mornye_eq_filter_frequency),
            unit = "Hz",
            initialValue = filter.frequency,
            min = MornyeEqualizerFilter.MIN_FREQUENCY,
            max = MornyeEqualizerFilter.MAX_FREQUENCY,
            onConfirm = { onChange(filter.copy(frequency = it)) },
            onDismiss = { editingField = null },
        )
        "gain" -> MornyeNumberInputDialog(
            title = stringResource(R.string.mornye_eq_filter_gain),
            unit = "dB",
            initialValue = filter.gain,
            min = -MornyeEqualizerFilter.MAX_GAIN,
            max = MornyeEqualizerFilter.MAX_GAIN,
            onConfirm = { onChange(filter.copy(gain = it)) },
            onDismiss = { editingField = null },
        )
        "q" -> MornyeNumberInputDialog(
            title = stringResource(R.string.mornye_eq_filter_q),
            unit = "",
            initialValue = filter.q,
            min = MornyeEqualizerFilter.MIN_Q,
            max = MornyeEqualizerFilter.MAX_Q,
            onConfirm = { onChange(filter.copy(q = it)) },
            onDismiss = { editingField = null },
        )
    }
}

@Composable
private fun MornyeNumberInputDialog(
    title: String,
    unit: String,
    initialValue: Double,
    min: Double,
    max: Double,
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMornyeEqPalette.current
    fun plain(v: Double): String =
        String.format(Locale.US, "%.2f", v).replace(Regex("\\.?0+$"), "")

    var text by remember(initialValue) { mutableStateOf(plain(initialValue)) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidMsg = stringResource(R.string.mornye_eq_value_invalid, plain(min), plain(max))

    fun submit() {
        val parsed = text.trim().replace(',', '.').toDoubleOrNull()
        if (parsed == null || !parsed.isFinite()) {
            error = invalidMsg
            return
        }
        onConfirm(parsed.coerceIn(min, max))
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        titleContentColor = palette.onSurface,
        textContentColor = palette.onSurfaceVariant,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    if (error != null) error = null
                },
                label = { Text(if (unit.isEmpty()) title else "$title ($unit)") },
                isError = error != null,
                supportingText = error?.let { msg -> { Text(msg, color = palette.destructive) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = ::submit) {
                Text(stringResource(R.string.save), color = palette.primaryBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = palette.onSurfaceVariant)
            }
        },
    )
}
