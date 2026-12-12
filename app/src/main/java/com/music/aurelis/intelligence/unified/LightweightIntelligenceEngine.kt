// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * Ultra-lightweight heuristic & fuzzy-matching intelligence engine (0 MB models, < 1 ms).
 *
 * Powers users who keep on-device AI disabled (or while remote AI models are downloading)
 * with diacritic-insensitive, typo-tolerant ES/EN command routing across all 9 closed AUI 2.0
 * tools and multi-signal local music scoring without loading any ONNX/LiteRT runtime.
 */
internal object LightweightIntelligenceEngine {

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val TOKEN_SPLIT = Regex("[^a-z0-9]+")
    private val LEADING_SEARCH_VERBS =
        Regex("^(busca|buscar|encuentra|search|find|pon|ponme|reproduce|play)\\s+", RegexOption.IGNORE_CASE)

    /** Lightweight heuristic signals for local recommendation / autoplay scoring without ML weights. */
    data class TrackSignals(
        val sameArtistAsSeed: Boolean = false,
        val sameAlbumAsSeed: Boolean = false,
        val isLiked: Boolean = false,
        val playCount: Int = 0,
        val fastSkipCount: Int = 0,
        val hoursSinceLastPlay: Double = 72.0,
        val energyLevel: Float? = null,
        val localHourOfDay: Int = 14,
    )

    /**
     * Multi-signal pure-Kotlin track score inspired by collaborative/contextual rankers:
     * combines artist/album affinity, log-scaled play frequency, recency cooldown,
     * fast-skip penalty, and circadian (time-of-day) energy alignment.
     */
    fun scoreTrack(signals: TrackSignals): Double {
        var score = 0.0
        if (signals.isLiked) score += 18.0
        if (signals.sameArtistAsSeed) score += 12.0
        if (signals.sameAlbumAsSeed) score += 5.0

        val plays = signals.playCount.coerceAtLeast(0)
        score += ln(1.0 + plays) * 4.5

        val skips = signals.fastSkipCount.coerceAtLeast(0)
        if (skips > 0) {
            score -= min(28.0, skips * 6.5)
        }

        // Mild recency cooldown so just-played tracks don't immediately repeat, while recent favorites stay warm.
        val hours = signals.hoursSinceLastPlay.coerceAtLeast(0.0)
        if (hours < 2.0) {
            score -= 14.0 * exp(-hours)
        } else if (hours in 12.0..168.0) {
            score += 3.5
        }

        // Circadian energy alignment (calm late night, energetic midday/evening).
        val energy = signals.energyLevel?.coerceIn(0f, 1f)
        if (energy != null) {
            val targetEnergy = when (signals.localHourOfDay.coerceIn(0, 23)) {
                in 0..5, 23 -> 0.30f
                in 6..10 -> 0.55f
                in 11..19 -> 0.72f
                else -> 0.48f
            }
            score += (1.0 - abs(energy - targetEnergy)) * 6.0
        }

        return score
    }

    /**
     * Classifies a natural-language ES/EN command into one of the 9 closed AUI 2.0 tools
     * using diacritic normalization, synonym matching, and bounded Levenshtein fuzzy tolerance.
     */
    fun classifyIntent(request: Aui2RouteRequest): Aui2ToolCall {
        val normalized = normalize(request.userPrompt)
        val tokens = normalized.split(TOKEN_SPLIT).filter { it.isNotEmpty() }

        when (request.expectedToolHint) {
            Aui2ToolName.AUTOMIX_PLAN_TRANSITION -> return Aui2ToolCall.AutoMixPlanTransition(
                currentTrackId = request.contextTrackId ?: "current",
                nextTrackId = request.nextTrackId ?: "next",
                energyTarget = when {
                    hasAny(tokens, normalized, "lift", "sube", "energia", "arriba", "boost") -> EnergyTarget.LIFT
                    hasAny(tokens, normalized, "cool", "baja", "suave", "chill", "relaj") -> EnergyTarget.COOL_DOWN
                    else -> EnergyTarget.MAINTAIN
                },
                styleHint = when {
                    hasAny(tokens, normalized, "cut", "corte", "rapido") -> AutoMixStyleHint.RHYTHMIC_CUT
                    hasAny(tokens, normalized, "filter", "filtro") -> AutoMixStyleHint.SMOOTH_EQ_FILTER
                    hasAny(tokens, normalized, "blend", "largo", "armonic", "harmonic") -> AutoMixStyleHint.HARMONIC_LONG_BLEND
                    else -> AutoMixStyleHint.SAFE_STANDARD
                },
            )
            Aui2ToolName.PROVIDER_ROUTE_ACTION -> return Aui2ToolCall.ProviderRouteAction(
                action = if (request.providerFailureCode > 0) ProviderAction.FAILOVER_NEXT else ProviderAction.SELECT_PRIMARY,
                preferredProvider = if (request.providerFailureCode > 0) {
                    if (request.preferredProvider == ProviderId.INNERTUBEX) ProviderId.NEWPIPE else ProviderId.INNERTUBEX
                } else {
                    request.preferredProvider
                },
                qualityTier = if (request.providerFailureCode == 403 || request.providerFailureCode == 408) {
                    QualityTier.MEDIUM
                } else {
                    QualityTier.HIGH
                },
                failureCode = request.providerFailureCode,
            )
            Aui2ToolName.AUTOPLAY_SELECT_NEXT -> return Aui2ToolCall.AutoPlaySelectNext(
                seedTrackId = request.contextTrackId ?: "current",
                continuityMode = if (hasAny(tokens, normalized, "descubr", "discover", "nuevo", "nueva")) {
                    ContinuityMode.DISCOVERY
                } else {
                    ContinuityMode.HARMONIC_FLOW
                },
                discoveryRatio = if (hasAny(tokens, normalized, "descubr", "discover")) 0.5f else 0.25f,
            )
            else -> Unit
        }

        // 1. Provider failover / routing
        if (hasAny(tokens, normalized, "403", "failover", "proveedor", "newpipe", "innertubex", "servidor")) {
            val targetProvider = if (hasAny(tokens, normalized, "newpipe")) ProviderId.NEWPIPE else ProviderId.INNERTUBEX
            val action = if (hasAny(tokens, normalized, "403", "timeout", "failover", "fallo", "error")) {
                ProviderAction.FAILOVER_NEXT
            } else {
                ProviderAction.SELECT_PRIMARY
            }
            val code = when {
                "403" in normalized -> 403
                "timeout" in normalized -> 408
                else -> request.providerFailureCode
            }
            return Aui2ToolCall.ProviderRouteAction(
                action = action,
                preferredProvider = targetProvider,
                qualityTier = QualityTier.HIGH,
                failureCode = code,
            )
        }

        // 2. Toggleable preferences (excluding shuffle which belongs to playback control)
        val wantsEnable = hasAny(tokens, normalized, "activa", "activar", "enciende", "encender", "enable", "prende")
        val wantsDisable = hasAny(tokens, normalized, "desactiva", "desactivar", "apaga", "apagar", "disable")
        if ((wantsEnable || wantsDisable) && !hasAny(tokens, normalized, "aleatorio", "shuffle")) {
            val enabled = wantsEnable && !wantsDisable
            val key = when {
                hasAny(tokens, normalized, "automix", "mezcla", "crossfade") -> PreferenceKey.SMART_MIX_ENABLED
                hasAny(tokens, normalized, "autoplay") -> PreferenceKey.AUTOPLAY_ENABLED
                hasAny(tokens, normalized, "letra", "letras", "lyrics") -> PreferenceKey.SYNCED_LYRICS_ENABLED
                hasAny(tokens, normalized, "eq", "ecualizador", "equalizer") -> PreferenceKey.EQUALIZER_ENABLED
                else -> PreferenceKey.INTELLIGENCE_ENABLED
            }
            return Aui2ToolCall.PreferencesUpdate(key, enabled.toString())
        }

        // 3. Equalizer presets
        if (hasAny(tokens, normalized, "ecualizador", "equalizer", "graves", "bass", "bajos") ||
            tokens.any { it == "eq" }
        ) {
            val preset = when {
                hasAny(tokens, normalized, "bass", "graves", "bajos") -> EqPresetId.BASS_BOOST
                hasAny(tokens, normalized, "vocal", "voz", "voces") -> EqPresetId.VOCAL_CLARITY
                hasAny(tokens, normalized, "rock") -> EqPresetId.ROCK
                hasAny(tokens, normalized, "jazz") -> EqPresetId.JAZZ
                hasAny(tokens, normalized, "clasic", "classic") -> EqPresetId.CLASSICAL
                hasAny(tokens, normalized, "electron", "electronic", "edm") -> EqPresetId.ELECTRONIC
                hasAny(tokens, normalized, "noche", "night", "suave") -> EqPresetId.LATE_NIGHT
                hasAny(tokens, normalized, "plano", "flat", "normal") -> EqPresetId.FLAT
                else -> EqPresetId.ADAPTIVE_AUTO
            }
            return Aui2ToolCall.EqApplyPreset(preset)
        }

        // 4. Lyrics / transcription
        if (hasAny(tokens, normalized, "letra", "letras", "lyrics", "transcrib")) {
            val lang = when {
                hasAny(tokens, normalized, "espanol", "spanish") -> "es"
                hasAny(tokens, normalized, "ingles", "english") -> "en"
                else -> "auto"
            }
            return Aui2ToolCall.LyricsTranscribeOffline(
                trackId = request.contextTrackId ?: "current",
                languageHint = lang,
            )
        }

        // 5. AutoMix transitions
        if (hasAny(tokens, normalized, "automix", "mezcla", "transicion", "crossfade")) {
            return Aui2ToolCall.AutoMixPlanTransition(
                currentTrackId = request.contextTrackId ?: "current",
                nextTrackId = request.nextTrackId ?: "next",
                energyTarget = EnergyTarget.MAINTAIN,
                styleHint = AutoMixStyleHint.HARMONIC_LONG_BLEND,
            )
        }

        // 6. Autoplay next track
        if (hasAny(tokens, normalized, "autoplay") || "siguiente parecid" in normalized || "up next" in normalized) {
            return Aui2ToolCall.AutoPlaySelectNext(
                seedTrackId = request.contextTrackId ?: "current",
                continuityMode = ContinuityMode.HARMONIC_FLOW,
                discoveryRatio = 0.25f,
            )
        }

        // 7. Recommendations
        if (hasAny(tokens, normalized, "recomienda", "recomiendame", "recommend", "explorar", "sugiere") ||
            "top picks" in normalized
        ) {
            val surface = when {
                "top" in tokens -> RecommendSurface.TOP_PICKS
                hasAny(tokens, normalized, "explorar", "explore") -> RecommendSurface.EXPLORE
                hasAny(tokens, normalized, "biblioteca", "library") -> RecommendSurface.LIBRARY
                else -> RecommendSurface.HOME
            }
            return Aui2ToolCall.RecommendTracks(surface = surface, seedType = SeedType.RECENT_HISTORY, limit = 20)
        }

        // 8. Playback controls
        if (hasAny(tokens, normalized, "pausa", "pausar", "pause", "deten")) {
            return Aui2ToolCall.PlaybackControl(PlaybackAction.PAUSE)
        }
        if (hasAny(tokens, normalized, "reanuda", "reanudar", "resume", "continua")) {
            return Aui2ToolCall.PlaybackControl(PlaybackAction.RESUME)
        }
        if (hasAny(tokens, normalized, "siguiente", "next", "salta", "saltar", "skip", "proxima")) {
            return Aui2ToolCall.PlaybackControl(PlaybackAction.NEXT)
        }
        if (hasAny(tokens, normalized, "anterior", "previous", "atras")) {
            return Aui2ToolCall.PlaybackControl(PlaybackAction.PREVIOUS)
        }
        if (hasAny(tokens, normalized, "aleatorio", "shuffle")) {
            val turnOff = hasAny(tokens, normalized, "off", "desactiva", "apaga", "quitar")
            return Aui2ToolCall.PlaybackControl(if (turnOff) PlaybackAction.SHUFFLE_OFF else PlaybackAction.SHUFFLE_ON)
        }

        // 9. Default fallback: clean music search
        val cleaned = request.userPrompt
            .trim()
            .replace(LEADING_SEARCH_VERBS, "")
            .trim()
            .ifEmpty { "music" }
            .take(200)
        return Aui2ToolCall.MusicSearch(query = cleaned, scope = SearchScope.ALL)
    }

    internal fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return DIACRITICS.replace(decomposed, "")
    }

    private fun hasAny(tokens: List<String>, fullText: String, vararg keywords: String): Boolean {
        for (kw in keywords) {
            if (kw in fullText) return true
            if (kw.length >= 4) {
                val maxDist = if (kw.length >= 7) 2 else 1
                if (tokens.any { token ->
                        abs(token.length - kw.length) <= maxDist &&
                            boundedLevenshtein(token, kw, maxDist) <= maxDist
                    }
                ) {
                    return true
                }
            }
        }
        return false
    }

    internal fun boundedLevenshtein(a: String, b: String, maxDistance: Int): Int {
        if (a == b) return 0
        if (abs(a.length - b.length) > maxDistance) return maxDistance + 1
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxDistance) return maxDistance + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
