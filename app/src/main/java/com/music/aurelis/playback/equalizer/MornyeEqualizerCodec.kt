// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-FileCopyrightText: Adapted from mornyeapp/Mornye (commit 9a11d22)
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.playback.equalizer

import com.music.aurelis.playback.EqLayout
import com.music.aurelis.playback.toneCurve
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.ln

/**
 * Pure-Kotlin, reflection-free & R8-safe JSON codec (using `kotlinx.serialization.json`
 * DOM builders) for Mornye equalizer state, per-output profiles, shareable `.json`
 * preset files, and idempotent migration from legacy Aurelis preferences.
 */
object MornyeEqualizerCodec {
    const val MAX_PRESETS = 100
    const val MAX_PRESET_NAME_LENGTH = 80
    const val MAX_IMPORT_CHARS = 65536

    private val prettyJson = Json { prettyPrint = true }

    data class StoredSnapshot(
        val general: MornyeEqualizerSettings,
        val presets: List<MornyeEqualizerPreset>,
    )

    private fun JsonObject.optDouble(key: String, fallback: Double = Double.NaN): Double =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: fallback

    private fun JsonObject.optBoolean(key: String, fallback: Boolean): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: fallback

    private fun JsonObject.optString(key: String, fallback: String = ""): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: fallback

    private fun JsonObject.optInt(key: String, fallback: Int = -1): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: fallback

    private fun JsonObject.optJsonObject(key: String): JsonObject? =
        this[key] as? JsonObject

    private fun JsonObject.optJsonArray(key: String): JsonArray? =
        this[key] as? JsonArray

    fun encodeFilter(filter: MornyeEqualizerFilter): JsonObject = buildJsonObject {
        put("type", filter.type.nativeName)
        put("frequency", filter.frequency)
        put("gain", filter.gain)
        put("q", filter.q)
        put("enabled", filter.enabled)
    }

    fun decodeFilter(obj: JsonObject?): MornyeEqualizerFilter? {
        if (obj == null) return null
        val freq = obj.optDouble("frequency")
        val gain = obj.optDouble("gain")
        val q = obj.optDouble("q")
        if (!freq.isFinite() || !gain.isFinite() || !q.isFinite()) return null
        return MornyeEqualizerFilter(
            type = MornyeFilterType.fromNativeName(obj.optString("type", "peak")),
            frequency = freq.coerceIn(MornyeEqualizerFilter.MIN_FREQUENCY, MornyeEqualizerFilter.MAX_FREQUENCY),
            gain = gain.coerceIn(-MornyeEqualizerFilter.MAX_GAIN, MornyeEqualizerFilter.MAX_GAIN),
            q = q.coerceIn(MornyeEqualizerFilter.MIN_Q, MornyeEqualizerFilter.MAX_Q),
            enabled = obj.optBoolean("enabled", true),
        )
    }

    fun encodeSettings(settings: MornyeEqualizerSettings): JsonObject = buildJsonObject {
        put("enabled", settings.enabled)
        put("parametric", settings.parametric)
        put("filters", buildJsonArray { settings.filters.forEach { add(encodeFilter(it)) } })
        put("gains", buildJsonArray { settings.gains.forEach { add(JsonPrimitive(it)) } })
        put("preamp", settings.preamp)
        put("bass", settings.bass)
        put("treble", settings.treble)
        put("balance", settings.balance)
        put("autoHeadroom", settings.autoHeadroom)
        put("limiter", settings.limiter)
        put("compressor", settings.compressor)
        put("threshold", settings.threshold)
        put("ratio", settings.ratio)
        put("attack", settings.attack)
        put("release", settings.release)
    }

    fun decodeSettings(obj: JsonObject): MornyeEqualizerSettings {
        fun num(key: String, fallback: Double, min: Double, max: Double): Double {
            val v = obj.optDouble(key)
            return if (v.isFinite()) v.coerceIn(min, max) else fallback
        }

        val rawGains = obj.optJsonArray("gains")
            ?: throw IllegalArgumentException("Invalid equalizer bands")
        if (rawGains.size !in MornyeEqualizerSettings.BAND_COUNTS) {
            throw IllegalArgumentException("Invalid equalizer band count: ${rawGains.size}")
        }
        val gains = List(rawGains.size) { i ->
            val v = (rawGains[i] as? JsonPrimitive)?.doubleOrNull ?: Double.NaN
            if (!v.isFinite()) throw IllegalArgumentException("Invalid gain at $i")
            v.coerceIn(-MornyeEqualizerSettings.MAX_GRAPHIC_GAIN, MornyeEqualizerSettings.MAX_GRAPHIC_GAIN)
        }

        val rawFilters = obj.optJsonArray("filters")
        val filters = buildList {
            if (rawFilters != null) {
                for (element in rawFilters) {
                    if (size >= MornyeEqualizerSettings.MAX_FILTERS) break
                    decodeFilter(element as? JsonObject)?.let(::add)
                }
            }
        }

        return MornyeEqualizerSettings(
            enabled = obj.optBoolean("enabled", false),
            parametric = obj.optBoolean("parametric", false),
            filters = filters,
            gains = gains,
            preamp = num("preamp", 0.0, MornyeEqualizerSettings.MIN_PREAMP, MornyeEqualizerSettings.MAX_PREAMP),
            bass = num("bass", 0.0, -MornyeEqualizerSettings.MAX_TONE, MornyeEqualizerSettings.MAX_TONE),
            treble = num("treble", 0.0, -MornyeEqualizerSettings.MAX_TONE, MornyeEqualizerSettings.MAX_TONE),
            balance = num("balance", 0.0, -1.0, 1.0),
            autoHeadroom = obj.optBoolean("autoHeadroom", true),
            limiter = obj.optBoolean("limiter", true),
            compressor = obj.optBoolean("compressor", false),
            threshold = num("threshold", -18.0, -60.0, 0.0),
            ratio = num("ratio", 3.0, 1.0, 20.0),
            attack = num("attack", 10.0, 1.0, 100.0),
            release = num("release", 150.0, 20.0, 1000.0),
        )
    }

    fun encodePreset(preset: MornyeEqualizerPreset): JsonObject = buildJsonObject {
        put("name", preset.name)
        put("settings", encodeSettings(preset.settings))
    }

    fun decodePreset(obj: JsonObject): MornyeEqualizerPreset {
        val name = obj.optString("name").trim()
        require(name.isNotEmpty() && name.length <= MAX_PRESET_NAME_LENGTH) { "Invalid preset name" }
        val settingsObj = obj.optJsonObject("settings")
            ?: throw IllegalArgumentException("Missing preset settings")
        return MornyeEqualizerPreset(
            name = name,
            settings = decodeSettings(settingsObj),
            isBuiltIn = false,
        )
    }

    fun encodeSnapshot(general: MornyeEqualizerSettings, presets: List<MornyeEqualizerPreset>): String =
        buildJsonObject {
            put("settings", encodeSettings(general))
            put("presets", buildJsonArray { presets.take(MAX_PRESETS).forEach { add(encodePreset(it)) } })
        }.toString()

    fun decodeSnapshot(raw: String): StoredSnapshot {
        val root = Json.parseToJsonElement(raw).jsonObject
        val settingsObj = root.optJsonObject("settings")
            ?: throw IllegalArgumentException("Missing equalizer settings")
        val general = decodeSettings(settingsObj)
        val presetsArr = root.optJsonArray("presets")
        val presets = buildList {
            if (presetsArr != null) {
                for (element in presetsArr) {
                    if (size >= MAX_PRESETS) break
                    val item = element as? JsonObject ?: continue
                    runCatching { decodePreset(item) }.getOrNull()?.let(::add)
                }
            }
        }
        return StoredSnapshot(general = general, presets = presets)
    }

    fun encodeOutputs(outputs: Map<String, MornyeEqualizerOutputProfile>): String =
        buildJsonObject {
            for ((key, profile) in outputs) {
                put(
                    key,
                    buildJsonObject {
                        put("type", profile.output.type)
                        put("name", profile.output.name)
                        put("settings", encodeSettings(profile.settings))
                    },
                )
            }
        }.toString()

    fun decodeOutputs(raw: String?): LinkedHashMap<String, MornyeEqualizerOutputProfile> {
        val result = LinkedHashMap<String, MornyeEqualizerOutputProfile>()
        if (raw.isNullOrBlank()) return result
        val root = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return result
        for ((key, value) in root) {
            if (result.size >= MornyeEqualizerOutputProfile.MAX_OUTPUTS) break
            val entry = value as? JsonObject ?: continue
            val type = entry.optString("type")
            val name = entry.optString("name")
            val settingsObj = entry.optJsonObject("settings") ?: continue
            if (type.isBlank()) continue
            val output = MornyeAudioOutputKey(type = type, name = MornyeAudioOutputKey.sanitizeDeviceName(name))
            if (output.key != key) continue
            val settings = runCatching { decodeSettings(settingsObj) }.getOrNull() ?: continue
            result[output.key] = MornyeEqualizerOutputProfile(output, settings)
        }
        return result
    }

    fun exportPresetFile(name: String, settings: MornyeEqualizerSettings): String {
        val payload = buildJsonObject {
            put("format", "mornye-equalizer")
            put("version", 1)
            put("name", name.trim().ifEmpty { "Custom" }.take(MAX_PRESET_NAME_LENGTH))
            put("settings", encodeSettings(settings))
        }
        return prettyJson.encodeToString(JsonObject.serializer(), payload)
    }

    fun importPresetFile(source: String): MornyeEqualizerPreset {
        require(source.length <= MAX_IMPORT_CHARS) { "Preset file is too large." }
        val root = Json.parseToJsonElement(source).jsonObject
        val format = root.optString("format")
        val version = root.optInt("version")
        require((format == "mornye-equalizer" || format == "spotiflac-equalizer") && version == 1) {
            "Unsupported equalizer preset."
        }
        return decodePreset(root)
    }

    fun isPresetJson(source: String): Boolean = source.trimStart().startsWith("{")

    /**
     * Reversible & idempotent migration from legacy Aurelis 7-band / TonePad settings
     * into a 10-band Mornye graphic profile. Legacy keys are never deleted so rollback
     * remains safe.
     */
    fun migrateLegacyEqualizer(
        enabled: Boolean,
        modeName: String?,
        toneX: Int,
        toneY: Int,
        focused: Boolean,
        balance: Float,
        legacyBands7: List<Float>,
    ): MornyeEqualizerSettings {
        val targetFreqs = MornyeEqualizerSettings.frequenciesOf(10)
        val migratedGains = if (modeName.equals("DYNAMIC", ignoreCase = true) && (toneX != 0 || toneY != 0)) {
            val curve = toneCurve(toneX, toneY, focused)
            val lowFilter = MornyeEqualizerFilter(
                type = MornyeFilterType.LOW_SHELF,
                frequency = 250.0,
                gain = curve.gainsDb[EqLayout.TONE_LOW].toDouble(),
                q = curve.qs[EqLayout.TONE_LOW].toDouble(),
            )
            val midFilter = MornyeEqualizerFilter(
                type = MornyeFilterType.PEAK,
                frequency = 1000.0,
                gain = curve.gainsDb[EqLayout.TONE_MID].toDouble(),
                q = curve.qs[EqLayout.TONE_MID].toDouble(),
            )
            val highFilter = MornyeEqualizerFilter(
                type = MornyeFilterType.HIGH_SHELF,
                frequency = 4000.0,
                gain = curve.gainsDb[EqLayout.TONE_HIGH].toDouble(),
                q = curve.qs[EqLayout.TONE_HIGH].toDouble(),
            )
            targetFreqs.map { hz ->
                (lowFilter.responseAt(hz) + midFilter.responseAt(hz) + highFilter.responseAt(hz))
                    .coerceIn(-MornyeEqualizerSettings.MAX_GRAPHIC_GAIN, MornyeEqualizerSettings.MAX_GRAPHIC_GAIN)
            }
        } else {
            val srcFreqs = EqLayout.MANUAL_BANDS_HZ
            val srcGains = List(EqLayout.MANUAL_COUNT) { i ->
                legacyBands7.getOrElse(i) { 0f }.toDouble().coerceIn(-12.0, 12.0)
            }
            targetFreqs.map { hz ->
                interpolateLog(srcFreqs, srcGains, hz)
                    .coerceIn(-MornyeEqualizerSettings.MAX_GRAPHIC_GAIN, MornyeEqualizerSettings.MAX_GRAPHIC_GAIN)
            }
        }
        return MornyeEqualizerSettings(
            enabled = enabled,
            parametric = false,
            gains = migratedGains,
            balance = balance.toDouble().coerceIn(-1.0, 1.0),
            autoHeadroom = true,
            limiter = true,
            compressor = false,
        )
    }

    private fun interpolateLog(centers: FloatArray, values: List<Double>, hz: Double): Double {
        if (hz <= centers.first()) return values.first()
        for (i in 1 until centers.size) {
            val right = centers[i].toDouble()
            if (hz <= right) {
                val left = centers[i - 1].toDouble()
                val frac = ln(hz / left) / ln(right / left)
                return values[i - 1] + (values[i] - values[i - 1]) * frac
            }
        }
        return values.last()
    }
}
