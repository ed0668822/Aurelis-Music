// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.equalizer

import android.content.SharedPreferences
import com.music.aurelis.intelligence.unified.EqPresetId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for the Mornye equalizer state, custom presets, and
 * per-device output profiles across Settings, Player Menu, PlaybackService,
 * AudioPipelineDialog, and AUI 2.0.
 *
 * Persists inside Aurelis's existing SharedPreferences file so backups carry
 * all equalizer profiles automatically.
 */
object MornyeEqualizerStore {
    const val KEY_STATE_V1 = "mornye_equalizer_v1"
    const val KEY_OUTPUTS_V1 = "mornye_equalizer_outputs_v1"

    private const val LEGACY_KEY_ENABLED = "equalizer_enabled"
    private const val LEGACY_KEY_MODE = "equalizer_mode"
    private const val LEGACY_KEY_TONE_X = "equalizer_tone_x"
    private const val LEGACY_KEY_TONE_Y = "equalizer_tone_y"
    private const val LEGACY_KEY_FOCUSED = "equalizer_focused"
    private const val LEGACY_KEY_BALANCE = "equalizer_balance"
    private const val LEGACY_KEY_BANDS = "equalizer_bands"

    sealed interface ImportOutcome {
        data class PresetImported(val name: String) : ImportOutcome
        data class FiltersImported(val count: Int, val skipped: Int) : ImportOutcome
    }

    private val lock = Any()
    private var prefs: SharedPreferences? = null
    private var onEnabledChanged: ((Boolean) -> Unit)? = null

    private val _state = MutableStateFlow(MornyeEqualizerState())
    val state: StateFlow<MornyeEqualizerState> = _state.asStateFlow()

    /**
     * Loads persisted Mornye equalizer state from [sharedPreferences].
     * If no Mornye state exists yet, performs a one-time idempotent migration
     * from legacy Aurelis equalizer keys while leaving legacy keys untouched.
     */
    fun init(
        sharedPreferences: SharedPreferences,
        onEnabledSynced: ((Boolean) -> Unit)? = null,
    ) {
        synchronized(lock) {
            prefs = sharedPreferences
            onEnabledChanged = onEnabledSynced

            val rawState = sharedPreferences.getString(KEY_STATE_V1, null)
            val outputs = MornyeEqualizerCodec.decodeOutputs(
                sharedPreferences.getString(KEY_OUTPUTS_V1, null),
            )

            val loadedSnapshot = if (rawState != null) {
                runCatching { MornyeEqualizerCodec.decodeSnapshot(rawState) }
                    .getOrElse { MornyeEqualizerCodec.StoredSnapshot(MornyeEqualizerSettings(), emptyList()) }
            } else {
                val hasLegacy = sharedPreferences.contains(LEGACY_KEY_ENABLED) ||
                    sharedPreferences.contains(LEGACY_KEY_BANDS) ||
                    sharedPreferences.contains(LEGACY_KEY_BALANCE) ||
                    sharedPreferences.contains(LEGACY_KEY_TONE_X) ||
                    sharedPreferences.contains(LEGACY_KEY_TONE_Y)
                val migrated = if (hasLegacy) {
                    val bands = sharedPreferences.getString(LEGACY_KEY_BANDS, null)
                        ?.split(",")
                        ?.mapNotNull { it.trim().toFloatOrNull() }
                        .orEmpty()
                    MornyeEqualizerCodec.migrateLegacyEqualizer(
                        enabled = sharedPreferences.getBoolean(LEGACY_KEY_ENABLED, false),
                        modeName = sharedPreferences.getString(LEGACY_KEY_MODE, null),
                        toneX = sharedPreferences.getInt(LEGACY_KEY_TONE_X, 0),
                        toneY = sharedPreferences.getInt(LEGACY_KEY_TONE_Y, 0),
                        focused = sharedPreferences.getBoolean(LEGACY_KEY_FOCUSED, false),
                        balance = sharedPreferences.getFloat(LEGACY_KEY_BALANCE, 0f),
                        legacyBands7 = bands,
                    )
                } else {
                    MornyeEqualizerSettings()
                }
                val snap = MornyeEqualizerCodec.StoredSnapshot(migrated, emptyList())
                if (hasLegacy) {
                    sharedPreferences.edit()
                        .putString(KEY_STATE_V1, MornyeEqualizerCodec.encodeSnapshot(snap.general, snap.presets))
                        .apply()
                }
                snap
            }

            val next = MornyeEqualizerState(
                general = loadedSnapshot.general,
                presets = loadedSnapshot.presets,
                outputs = outputs,
                activeOutput = _state.value.activeOutput,
                comparing = false,
            )
            _state.value = next
            onEnabledChanged?.invoke(next.settings.enabled)
        }
    }

    /** Resets in-memory state (for unit tests). */
    internal fun resetForTest(initial: MornyeEqualizerState = MornyeEqualizerState()) {
        synchronized(lock) {
            prefs = null
            onEnabledChanged = null
            _state.value = initial
        }
    }

    /**
     * Updates the currently active audio output route so per-device profiles
     * switch automatically (even in the background).
     */
    fun updateActiveOutput(output: MornyeAudioOutputKey?) {
        synchronized(lock) {
            val current = _state.value
            if (current.activeOutput == output) return
            val next = current.copy(activeOutput = output, comparing = false)
            _state.value = next
            onEnabledChanged?.invoke(next.settings.enabled)
        }
    }

    fun setEnabled(enabled: Boolean) {
        update(_state.value.settings.copy(enabled = enabled))
    }

    fun update(settings: MornyeEqualizerSettings) {
        synchronized(lock) {
            val current = _state.value
            val own = current.own
            val next = if (own == null) {
                current.copy(general = settings)
            } else {
                val updatedOutputs = LinkedHashMap(current.outputs)
                updatedOutputs[own.output.key] = MornyeEqualizerOutputProfile(own.output, settings)
                current.copy(outputs = updatedOutputs)
            }
            commitLocked(next, persistOutputs = own != null)
        }
    }

    /**
     * Binds the active output device to its own profile, starting from the
     * currently playing settings.
     */
    fun bindCurrentOutput() {
        synchronized(lock) {
            val current = _state.value
            val output = current.activeOutput ?: return
            if (current.outputs.containsKey(output.key)) return
            val updated = LinkedHashMap(current.outputs)
            updated[output.key] = MornyeEqualizerOutputProfile(output, current.settings)
            while (updated.size > MornyeEqualizerOutputProfile.MAX_OUTPUTS) {
                val oldestKey = updated.keys.firstOrNull() ?: break
                updated.remove(oldestKey)
            }
            commitLocked(current.copy(outputs = updated), persistOutputs = true)
        }
    }

    /**
     * Removes the bound profile for [outputKey] so that device falls back to the general profile.
     */
    fun forgetOutput(outputKey: String) {
        synchronized(lock) {
            val current = _state.value
            if (!current.outputs.containsKey(outputKey)) return
            val updated = LinkedHashMap(current.outputs)
            updated.remove(outputKey)
            commitLocked(current.copy(outputs = updated), persistOutputs = true)
        }
    }

    fun applyPreset(preset: MornyeEqualizerPreset) {
        update(_state.value.settings.withToneOf(preset.settings))
    }

    fun savePreset(rawName: String) {
        val trimmed = rawName.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= MornyeEqualizerCodec.MAX_PRESET_NAME_LENGTH) {
            "Preset name must contain 1–80 characters."
        }
        synchronized(lock) {
            val current = _state.value
            val others = current.presets.filterNot { it.name == trimmed }
            if (others.size >= MornyeEqualizerCodec.MAX_PRESETS) {
                throw IllegalStateException("Maximum ${MornyeEqualizerCodec.MAX_PRESETS} custom presets.")
            }
            val nextPresets = others + MornyeEqualizerPreset(trimmed, current.settings, isBuiltIn = false)
            commitLocked(current.copy(presets = nextPresets), persistOutputs = false)
        }
    }

    fun deletePreset(name: String) {
        synchronized(lock) {
            val current = _state.value
            val nextPresets = current.presets.filterNot { it.name == name }
            if (nextPresets.size == current.presets.size) return
            commitLocked(current.copy(presets = nextPresets), persistOutputs = false)
        }
    }

    fun exportPresetJson(name: String? = null): String {
        val current = _state.value
        val presetName = name?.takeIf { it.isNotBlank() }
            ?: current.matchedPreset?.name
            ?: "Custom"
        return MornyeEqualizerCodec.exportPresetFile(presetName, current.settings)
    }

    fun exportFiltersText(): String =
        MornyeEqualizerFilterText.format(_state.value.settings)

    fun importFile(source: String): ImportOutcome {
        if (MornyeEqualizerCodec.isPresetJson(source)) {
            val preset = MornyeEqualizerCodec.importPresetFile(source)
            synchronized(lock) {
                val current = _state.value
                val others = current.presets.filterNot { it.name == preset.name }
                if (others.size >= MornyeEqualizerCodec.MAX_PRESETS) {
                    throw IllegalStateException("Maximum ${MornyeEqualizerCodec.MAX_PRESETS} custom presets.")
                }
                val applied = preset.settings.copy(enabled = current.settings.enabled)
                val own = current.own
                val next = if (own == null) {
                    current.copy(general = applied, presets = others + preset)
                } else {
                    val updatedOutputs = LinkedHashMap(current.outputs)
                    updatedOutputs[own.output.key] = MornyeEqualizerOutputProfile(own.output, applied)
                    current.copy(outputs = updatedOutputs, presets = others + preset)
                }
                commitLocked(next, persistOutputs = own != null)
            }
            return ImportOutcome.PresetImported(preset.name)
        }

        val parsed = MornyeEqualizerFilterText.parse(source)
        val currentSettings = _state.value.settings
        val nextSettings = currentSettings.copy(
            parametric = true,
            filters = parsed.filters,
            preamp = parsed.preamp?.coerceIn(
                MornyeEqualizerSettings.MIN_PREAMP,
                MornyeEqualizerSettings.MAX_PREAMP,
            ) ?: currentSettings.preamp,
            autoHeadroom = if (parsed.preamp != null) false else currentSettings.autoHeadroom,
        )
        update(nextSettings)
        return ImportOutcome.FiltersImported(count = parsed.filters.size, skipped = parsed.skipped)
    }

    fun setComparing(comparing: Boolean) {
        synchronized(lock) {
            val current = _state.value
            if (current.comparing == comparing) return
            _state.value = current.copy(comparing = comparing)
        }
    }

    fun resetCurrent() {
        val current = _state.value.settings
        update(
            MornyeEqualizerSettings(
                enabled = current.enabled,
                parametric = current.parametric,
                gains = List(current.gains.size) { 0.0 },
            ),
        )
    }

    /**
     * Bridges AUI 2.0 `eq_apply_preset` requests onto the unified Mornye engine
     * without introducing a second equalizer.
     */
    internal fun applyAui2Preset(preset: EqPresetId) {
        val targetName = when (preset) {
            EqPresetId.FLAT, EqPresetId.ADAPTIVE_AUTO -> "Flat"
            EqPresetId.BASS_BOOST -> "Bass boost"
            EqPresetId.VOCAL_CLARITY -> "Vocal"
            EqPresetId.ACOUSTIC -> "Acoustic"
            EqPresetId.ROCK -> "Rock"
            EqPresetId.ELECTRONIC -> "Electronic"
            EqPresetId.JAZZ -> "Jazz"
            EqPresetId.CLASSICAL -> "Classical"
            EqPresetId.POP -> "Pop"
            EqPresetId.HIP_HOP -> "Bass boost"
            EqPresetId.LATE_NIGHT -> "Vocal"
        }
        val builtIn = MornyeEqualizerPreset.builtIn.firstOrNull { it.name == targetName }
            ?: MornyeEqualizerPreset.builtIn.first()
        val next = _state.value.settings
            .withToneOf(builtIn.settings)
            .copy(enabled = true)
        update(next)
    }

    private fun commitLocked(next: MornyeEqualizerState, persistOutputs: Boolean) {
        _state.value = next
        onEnabledChanged?.invoke(next.settings.enabled)
        val p = prefs ?: return
        val editor = p.edit()
            .putString(KEY_STATE_V1, MornyeEqualizerCodec.encodeSnapshot(next.general, next.presets))
        if (persistOutputs) {
            if (next.outputs.isEmpty()) {
                editor.remove(KEY_OUTPUTS_V1)
            } else {
                editor.putString(KEY_OUTPUTS_V1, MornyeEqualizerCodec.encodeOutputs(next.outputs))
            }
        }
        editor.apply()
    }
}
