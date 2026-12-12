// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import java.util.Locale

/**
 * Closed catalog of 9 strictly typed Kotlin tools for Aurelis Unified Intelligence 2.0.
 *
 * FunctionGemma 270M may ONLY emit calls within this closed schema; any unknown tool name,
 * invalid enum value, or out-of-range numeric parameter is rejected by [Aui2ToolValidator]
 * and immediately falls back to the deterministic Kotlin engine.
 */
internal enum class Aui2ToolName(val wireName: String) {
    PLAYBACK_CONTROL("playback_control"),
    AUTOPLAY_SELECT_NEXT("autoplay_select_next"),
    AUTOMIX_PLAN_TRANSITION("automix_plan_transition"),
    PROVIDER_ROUTE_ACTION("provider_route_action"),
    MUSIC_SEARCH("music_search"),
    RECOMMEND_TRACKS("recommend_tracks"),
    EQ_APPLY_PRESET("eq_apply_preset"),
    LYRICS_TRANSCRIBE_OFFLINE("lyrics_transcribe_offline"),
    PREFERENCES_UPDATE("preferences_update"),
    ;

    companion object {
        private val byWire = entries.associateBy { it.wireName }
        fun fromWire(name: String?): Aui2ToolName? =
            name?.trim()?.lowercase(Locale.ROOT)?.let(byWire::get)
    }
}

internal enum class PlaybackAction { PLAY, PAUSE, RESUME, NEXT, PREVIOUS, SEEK_START, SHUFFLE_ON, SHUFFLE_OFF, REPEAT_CYCLE }
internal enum class QueueMode { REPLACE, PLAY_NEXT, APPEND, KEEP }
internal enum class ContinuityMode { HARMONIC_FLOW, ENERGY_MATCH, FAMILIAR, DISCOVERY, BALANCED }
internal enum class EnergyTarget { MAINTAIN, LIFT, COOL_DOWN, PEAK }
internal enum class AutoMixStyleHint { RHYTHMIC_CUT, HARMONIC_LONG_BLEND, SMOOTH_EQ_FILTER, SAFE_STANDARD }
internal enum class ProviderAction { SELECT_PRIMARY, FAILOVER_NEXT, RETRY_CURRENT, DEGRADE_QUALITY }
internal enum class ProviderId(val wire: String) {
    INNERTUBEX("innertubex"),
    NEWPIPE("newpipe"),
    ;

    companion object {
        fun parse(raw: String?): ProviderId? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            "innertubex" -> INNERTUBEX
            "newpipe" -> NEWPIPE
            else -> null
        }
    }
}
internal enum class QualityTier { LOW, MEDIUM, HIGH, LOSSLESS }
internal enum class SearchScope { ALL, SONGS, ALBUMS, ARTISTS, PLAYLISTS, LOCAL }
internal enum class RecommendSurface { HOME, TOP_PICKS, EXPLORE, AUTOPLAY, LIBRARY }
internal enum class SeedType { CURRENT_TRACK, RECENT_HISTORY, MOOD, GENRE, ARTIST }
internal enum class EqPresetId {
    FLAT, BASS_BOOST, VOCAL_CLARITY, ACOUSTIC, ROCK, ELECTRONIC, JAZZ, CLASSICAL, HIP_HOP, LATE_NIGHT, POP, ADAPTIVE_AUTO,
}
internal enum class PreferenceKey {
    INTELLIGENCE_ENABLED,
    AUTOPLAY_ENABLED,
    SMART_MIX_ENABLED,
    SYNCED_LYRICS_ENABLED,
    PERFORMANCE_MODE,
    EQUALIZER_ENABLED,
}

internal sealed interface Aui2ToolCall {
    val tool: Aui2ToolName

    data class PlaybackControl(
        val action: PlaybackAction,
        val targetId: String? = null,
        val queueMode: QueueMode = QueueMode.KEEP,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.PLAYBACK_CONTROL
    }

    data class AutoPlaySelectNext(
        val seedTrackId: String,
        val continuityMode: ContinuityMode = ContinuityMode.BALANCED,
        val discoveryRatio: Float = 0.25f,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.AUTOPLAY_SELECT_NEXT
    }

    data class AutoMixPlanTransition(
        val currentTrackId: String,
        val nextTrackId: String,
        val energyTarget: EnergyTarget = EnergyTarget.MAINTAIN,
        val styleHint: AutoMixStyleHint = AutoMixStyleHint.SAFE_STANDARD,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.AUTOMIX_PLAN_TRANSITION
    }

    data class ProviderRouteAction(
        val action: ProviderAction,
        val preferredProvider: ProviderId = ProviderId.INNERTUBEX,
        val qualityTier: QualityTier = QualityTier.HIGH,
        val failureCode: Int = 0,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.PROVIDER_ROUTE_ACTION
    }

    data class MusicSearch(
        val query: String,
        val scope: SearchScope = SearchScope.ALL,
        val filters: Map<String, String> = emptyMap(),
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.MUSIC_SEARCH
    }

    data class RecommendTracks(
        val surface: RecommendSurface,
        val seedType: SeedType = SeedType.RECENT_HISTORY,
        val moodOrGenre: String? = null,
        val limit: Int = 20,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.RECOMMEND_TRACKS
    }

    data class EqApplyPreset(
        val presetId: EqPresetId,
        val acousticProfile: String? = null,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.EQ_APPLY_PRESET
    }

    data class LyricsTranscribeOffline(
        val trackId: String,
        val languageHint: String? = null,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.LYRICS_TRANSCRIBE_OFFLINE
    }

    data class PreferencesUpdate(
        val settingKey: PreferenceKey,
        val value: String,
    ) : Aui2ToolCall {
        override val tool = Aui2ToolName.PREFERENCES_UPDATE
    }
}

internal sealed interface Aui2ValidationResult {
    data class Valid(val call: Aui2ToolCall) : Aui2ValidationResult
    data class Invalid(val reason: String) : Aui2ValidationResult
}

/**
 * Strict Kotlin validator for FunctionGemma 270M tool calls.
 * Rejects any hallucinated tool, unknown enum, blank required ID, or out-of-range numeric value.
 */
internal object Aui2ToolValidator {
    private val ALLOWED_LANG_HINTS = setOf("es", "en", "fr", "de", "pt", "it", "ja", "ko", "zh", "auto")
    private val ALLOWED_FILTER_KEYS = setOf("genre", "mood", "year", "explicit", "offline_only")

    fun validate(toolName: String?, args: Map<String, Any?>): Aui2ValidationResult {
        val tool = Aui2ToolName.fromWire(toolName)
            ?: return Aui2ValidationResult.Invalid("unknown_tool:${toolName ?: "null"}")

        return when (tool) {
            Aui2ToolName.PLAYBACK_CONTROL -> {
                val action = parseEnum<PlaybackAction>(args["action"])
                    ?: return Aui2ValidationResult.Invalid("invalid_playback_action")
                val queueMode = if (args.containsKey("queue_mode") && args["queue_mode"] != null) {
                    parseEnum<QueueMode>(args["queue_mode"])
                        ?: return Aui2ValidationResult.Invalid("invalid_queue_mode")
                } else QueueMode.KEEP
                val targetId = args["target_id"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                if (targetId != null && targetId.length > 128) {
                    return Aui2ValidationResult.Invalid("target_id_too_long")
                }
                Aui2ValidationResult.Valid(Aui2ToolCall.PlaybackControl(action, targetId, queueMode))
            }

            Aui2ToolName.AUTOPLAY_SELECT_NEXT -> {
                val seedId = args["seed_track_id"]?.toString()?.trim().orEmpty()
                if (seedId.isEmpty() || seedId.length > 128) {
                    return Aui2ValidationResult.Invalid("invalid_seed_track_id")
                }
                val mode = if (args["continuity_mode"] != null) {
                    parseEnum<ContinuityMode>(args["continuity_mode"])
                        ?: return Aui2ValidationResult.Invalid("invalid_continuity_mode")
                } else ContinuityMode.BALANCED
                val ratio = parseFloat(args["discovery_ratio"], 0.25f)
                    ?: return Aui2ValidationResult.Invalid("invalid_discovery_ratio")
                if (!ratio.isFinite() || ratio !in 0f..1f) {
                    return Aui2ValidationResult.Invalid("discovery_ratio_out_of_range")
                }
                Aui2ValidationResult.Valid(Aui2ToolCall.AutoPlaySelectNext(seedId, mode, ratio))
            }

            Aui2ToolName.AUTOMIX_PLAN_TRANSITION -> {
                val currentId = args["current_track_id"]?.toString()?.trim().orEmpty()
                val nextId = args["next_track_id"]?.toString()?.trim().orEmpty()
                if (currentId.isEmpty() || nextId.isEmpty() || currentId.length > 128 || nextId.length > 128) {
                    return Aui2ValidationResult.Invalid("invalid_automix_track_ids")
                }
                val energy = if (args["energy_target"] != null) {
                    parseEnum<EnergyTarget>(args["energy_target"])
                        ?: return Aui2ValidationResult.Invalid("invalid_energy_target")
                } else EnergyTarget.MAINTAIN
                val style = if (args["style_hint"] != null) {
                    parseEnum<AutoMixStyleHint>(args["style_hint"])
                        ?: return Aui2ValidationResult.Invalid("invalid_style_hint")
                } else AutoMixStyleHint.SAFE_STANDARD
                Aui2ValidationResult.Valid(Aui2ToolCall.AutoMixPlanTransition(currentId, nextId, energy, style))
            }

            Aui2ToolName.PROVIDER_ROUTE_ACTION -> {
                val action = parseEnum<ProviderAction>(args["action"])
                    ?: return Aui2ValidationResult.Invalid("invalid_provider_action")
                val preferred = if (args["preferred_provider"] != null) {
                    ProviderId.parse(args["preferred_provider"]?.toString())
                        ?: return Aui2ValidationResult.Invalid("invalid_preferred_provider")
                } else ProviderId.INNERTUBEX
                val tier = if (args["quality_tier"] != null) {
                    parseEnum<QualityTier>(args["quality_tier"])
                        ?: return Aui2ValidationResult.Invalid("invalid_quality_tier")
                } else QualityTier.HIGH
                val code = parseInt(args["failure_code"], 0)
                    ?: return Aui2ValidationResult.Invalid("invalid_failure_code")
                if (code !in 0..999) return Aui2ValidationResult.Invalid("failure_code_out_of_range")
                Aui2ValidationResult.Valid(Aui2ToolCall.ProviderRouteAction(action, preferred, tier, code))
            }

            Aui2ToolName.MUSIC_SEARCH -> {
                val query = args["query"]?.toString()?.trim().orEmpty()
                if (query.isEmpty() || query.length > 200) {
                    return Aui2ValidationResult.Invalid("invalid_search_query")
                }
                val scope = if (args["scope"] != null) {
                    parseEnum<SearchScope>(args["scope"])
                        ?: return Aui2ValidationResult.Invalid("invalid_search_scope")
                } else SearchScope.ALL
                val rawFilters = args["filters"]
                val filters = when (rawFilters) {
                    null -> emptyMap()
                    is Map<*, *> -> {
                        val map = linkedMapOf<String, String>()
                        for ((k, v) in rawFilters) {
                            val key = k?.toString()?.trim()?.lowercase(Locale.ROOT) ?: continue
                            if (key !in ALLOWED_FILTER_KEYS) {
                                return Aui2ValidationResult.Invalid("invalid_filter_key:$key")
                            }
                            val value = v?.toString()?.trim().orEmpty()
                            if (value.isNotEmpty() && value.length <= 64) map[key] = value
                        }
                        map
                    }
                    else -> return Aui2ValidationResult.Invalid("invalid_filters_type")
                }
                Aui2ValidationResult.Valid(Aui2ToolCall.MusicSearch(query, scope, filters))
            }

            Aui2ToolName.RECOMMEND_TRACKS -> {
                val surface = parseEnum<RecommendSurface>(args["surface"])
                    ?: return Aui2ValidationResult.Invalid("invalid_recommend_surface")
                val seedType = if (args["seed_type"] != null) {
                    parseEnum<SeedType>(args["seed_type"])
                        ?: return Aui2ValidationResult.Invalid("invalid_seed_type")
                } else SeedType.RECENT_HISTORY
                val moodOrGenre = args["mood_or_genre"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                if (moodOrGenre != null && moodOrGenre.length > 64) {
                    return Aui2ValidationResult.Invalid("mood_or_genre_too_long")
                }
                val limit = parseInt(args["limit"], 20)
                    ?: return Aui2ValidationResult.Invalid("invalid_limit")
                if (limit !in 1..100) return Aui2ValidationResult.Invalid("limit_out_of_range")
                Aui2ValidationResult.Valid(Aui2ToolCall.RecommendTracks(surface, seedType, moodOrGenre, limit))
            }

            Aui2ToolName.EQ_APPLY_PRESET -> {
                val preset = parseEnum<EqPresetId>(args["preset_id"])
                    ?: return Aui2ValidationResult.Invalid("invalid_eq_preset")
                val profile = args["acoustic_profile"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                if (profile != null && profile.length > 64) {
                    return Aui2ValidationResult.Invalid("acoustic_profile_too_long")
                }
                Aui2ValidationResult.Valid(Aui2ToolCall.EqApplyPreset(preset, profile))
            }

            Aui2ToolName.LYRICS_TRANSCRIBE_OFFLINE -> {
                val trackId = args["track_id"]?.toString()?.trim().orEmpty()
                if (trackId.isEmpty() || trackId.length > 128) {
                    return Aui2ValidationResult.Invalid("invalid_track_id")
                }
                val lang = args["language_hint"]?.toString()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
                if (lang != null && lang !in ALLOWED_LANG_HINTS) {
                    return Aui2ValidationResult.Invalid("invalid_language_hint:$lang")
                }
                Aui2ValidationResult.Valid(Aui2ToolCall.LyricsTranscribeOffline(trackId, lang))
            }

            Aui2ToolName.PREFERENCES_UPDATE -> {
                val key = parseEnum<PreferenceKey>(args["setting_key"])
                    ?: return Aui2ValidationResult.Invalid("invalid_setting_key")
                val value = args["value"]?.toString()?.trim().orEmpty()
                if (value.isEmpty() || value.length > 32) {
                    return Aui2ValidationResult.Invalid("invalid_setting_value")
                }
                val validValue = when (key) {
                    PreferenceKey.PERFORMANCE_MODE -> value.uppercase(Locale.ROOT) in setOf("AUTO", "REDUCED", "BALANCED", "MAXIMUM", "STANDARD")
                    else -> value.lowercase(Locale.ROOT) in setOf("true", "false")
                }
                if (!validValue) return Aui2ValidationResult.Invalid("setting_value_not_allowed")
                Aui2ValidationResult.Valid(Aui2ToolCall.PreferencesUpdate(key, value))
            }
        }
    }

    private inline fun <reified E : Enum<E>> parseEnum(raw: Any?): E? {
        val normalized = raw?.toString()?.trim()?.uppercase(Locale.ROOT)?.replace('-', '_')?.replace(' ', '_')
            ?: return null
        return enumValues<E>().firstOrNull { it.name == normalized }
    }

    private fun parseFloat(raw: Any?, default: Float): Float? = when (raw) {
        null -> default
        is Number -> raw.toFloat()
        is String -> raw.trim().toFloatOrNull()
        else -> null
    }

    private fun parseInt(raw: Any?, default: Int): Int? = when (raw) {
        null -> default
        is Int -> raw
        is Long -> raw.toInt()
        is Double -> if (raw.isFinite() && raw == raw.toInt().toDouble()) raw.toInt() else null
        is Float -> if (raw.isFinite() && raw == raw.toInt().toFloat()) raw.toInt() else null
        is String -> raw.trim().toIntOrNull()
        else -> null
    }
}
