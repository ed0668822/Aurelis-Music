// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.playback.EqCurve
import com.music.aurelis.playback.EqLayout
import com.music.aurelis.playback.manualCurve
import java.util.Locale

/**
 * Deterministic 10-band EQ Engine for AUI 2.0.
 *
 * Uses ZERO machine learning models: translates typed [EqPresetId] choices or MusiCNN
 * genre/mood tags into bounded [EqCurve] presets applied exclusively to [EqualizerProcessor]
 * (10-band Float32 SVF DSP chain).
 */
internal object Aui2EqEngine {
    const val MAX_ADAPTIVE_GAIN_DB = 6.0f

    /** Seven manual bands (60 Hz, 150 Hz, 400 Hz, 1 kHz, 2.5 kHz, 6 kHz, 14 kHz) in dB. */
    private val PRESET_BANDS: Map<EqPresetId, List<Float>> = mapOf(
        EqPresetId.FLAT to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f),
        EqPresetId.BASS_BOOST to listOf(4.5f, 3.0f, 0.5f, 0f, 0f, 0.5f, 1.0f),
        EqPresetId.VOCAL_CLARITY to listOf(-1.5f, -0.5f, 1.5f, 3.0f, 2.5f, 1.0f, 0f),
        EqPresetId.ACOUSTIC to listOf(1.5f, 1.0f, 0.5f, 1.0f, 2.0f, 1.5f, 1.0f),
        EqPresetId.ROCK to listOf(3.0f, 1.5f, -1.0f, 0.5f, 2.5f, 3.0f, 2.0f),
        EqPresetId.ELECTRONIC to listOf(4.0f, 2.5f, 0f, -0.5f, 1.5f, 2.5f, 3.0f),
        EqPresetId.JAZZ to listOf(1.5f, 1.0f, 0.5f, 1.5f, 1.0f, 1.5f, 2.0f),
        EqPresetId.CLASSICAL to listOf(1.0f, 0.5f, 0f, 0f, 1.0f, 2.0f, 2.5f),
        EqPresetId.HIP_HOP to listOf(4.5f, 3.0f, 0f, -0.5f, 1.0f, 1.5f, 2.0f),
        EqPresetId.LATE_NIGHT to listOf(-2.0f, -1.0f, 0.5f, 2.0f, 1.5f, -0.5f, -1.5f),
        EqPresetId.POP to listOf(1.5f, 1.0f, 0f, 1.5f, 2.0f, 1.5f, 1.0f),
        EqPresetId.ADAPTIVE_AUTO to listOf(0.5f, 0.5f, 0f, 0.5f, 0.5f, 0.5f, 0.5f),
    )

    fun presetBandsDb(preset: EqPresetId): List<Float> =
        (PRESET_BANDS[preset] ?: PRESET_BANDS.getValue(EqPresetId.FLAT))
            .map { it.coerceIn(-MAX_ADAPTIVE_GAIN_DB, MAX_ADAPTIVE_GAIN_DB) }

    fun curveForPreset(preset: EqPresetId): EqCurve =
        manualCurve(presetBandsDb(preset))

    /**
     * Deterministically selects an [EqPresetId] from MusiCNN genre/mood tags or an acoustic
     * profile hint (e.g. from FunctionGemma's `eq_apply_preset`).
     */
    fun suggestPresetForTags(tags: Collection<String>): EqPresetId {
        val normalized = tags.map { it.trim().lowercase(Locale.ROOT) }
        return when {
            normalized.any { "vocal" in it || "singer" in it || "podcast" in it || "acapella" in it } ->
                EqPresetId.VOCAL_CLARITY
            normalized.any { "electronic" in it || "edm" in it || "techno" in it || "house" in it || "synth" in it || "dance" in it } ->
                EqPresetId.ELECTRONIC
            normalized.any { "hip hop" in it || "hip-hop" in it || "rap" in it || "trap" in it || "reggaeton" in it } ->
                EqPresetId.HIP_HOP
            normalized.any { "rock" in it || "metal" in it || "punk" in it || "grunge" in it || "alternative" in it } ->
                EqPresetId.ROCK
            normalized.any { "classical" in it || "orchestra" in it || "piano" in it || "violin" in it || "strings" in it } ->
                EqPresetId.CLASSICAL
            normalized.any { "jazz" in it || "blues" in it || "soul" in it || "funk" in it } ->
                EqPresetId.JAZZ
            normalized.any { "acoustic" in it || "folk" in it || "guitar" in it || "country" in it } ->
                EqPresetId.ACOUSTIC
            normalized.any { "ambient" in it || "chill" in it || "sleep" in it || "calm" in it || "lofi" in it } ->
                EqPresetId.LATE_NIGHT
            normalized.any { "pop" in it || "indie" in it || "latin" in it } ->
                EqPresetId.POP
            else -> EqPresetId.FLAT
        }
    }

    /**
     * Resolves a full 10-band [EqCurve] for [EqualizerProcessor.setTuning] from a preset and
     * optional MusiCNN tag list.
     */
    fun resolveCurve(
        preset: EqPresetId,
        tags: Collection<String> = emptyList(),
    ): Pair<EqPresetId, EqCurve> {
        val effective = if (preset == EqPresetId.ADAPTIVE_AUTO && tags.isNotEmpty()) {
            suggestPresetForTags(tags)
        } else {
            preset
        }
        val curve = curveForPreset(effective)
        check(curve.gainsDb.size == EqLayout.SLOTS)
        return effective to curve
    }
}
