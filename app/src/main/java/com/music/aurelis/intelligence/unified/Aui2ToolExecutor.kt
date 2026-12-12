// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import com.music.aurelis.data.model.Song
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceAutoMixProfile
import com.music.aurelis.intelligence.IntelligenceBudget
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.playback.EqCurve
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import java.util.Locale

/**
 * Host callbacks registered by live Android components (`PlaybackService`, `MainViewModel`)
 * so [Aui2ToolExecutor] can dispatch validated tool calls directly to playback, search, and DSP.
 */
internal data class Aui2HostBindings(
    val onPlaybackControl: ((Aui2ToolCall.PlaybackControl) -> Boolean)? = null,
    val onSearchQuery: ((Aui2ToolCall.MusicSearch) -> Boolean)? = null,
    val onApplyEqCurve: ((EqPresetId, EqCurve) -> Boolean)? = null,
    val onAutoPlayRefresh: ((Aui2ToolCall.AutoPlaySelectNext) -> Boolean)? = null,
)

internal data class Aui2ExecutionContext(
    val context: Context? = null,
    val currentTrackAnalysis: TrackAnalysis? = null,
    val nextTrackAnalysis: TrackAnalysis? = null,
    val transitionPlan: TransitionPlan? = null,
    val autoMixProfile: IntelligenceAutoMixProfile? = null,
    val candidateSongs: List<Song> = emptyList(),
    val musicnnTags: List<String> = emptyList(),
    val pcm16kForLyrics: FloatArray = FloatArray(0),
)

internal data class Aui2ExecutionResult(
    val decision: Aui2RouteDecision,
    val executed: Boolean,
    val detail: String,
    val appliedEqCurve: EqCurve? = null,
    val autoMixRecommendation: Aui2AutoMixRecommendation? = null,
    val rankedSongs: List<Song>? = null,
    val preferredProviderId: String? = null,
    val transcriptResult: WhisperTranscriptResult? = null,
)

/**
 * Executes every validated [Aui2ToolCall] from the closed 9-tool catalog against real Aurelis
 * subsystems: PlaybackService, AutoPlay, Aui2AutoMixAdvisor, ProviderIntelligenceManager,
 * MainViewModel search, MusicPreferenceEngine, Aui2EqEngine -> EqualizerProcessor,
 * WhisperOfflineLyricsSpecialist, and AppSettings.
 */
internal object Aui2ToolExecutor {
    @Volatile
    private var bindings: Aui2HostBindings = Aui2HostBindings()

    fun updateBindings(transform: (Aui2HostBindings) -> Aui2HostBindings) {
        bindings = transform(bindings)
    }

    suspend fun execute(
        decision: Aui2RouteDecision,
        execContext: Aui2ExecutionContext = Aui2ExecutionContext(),
    ): Aui2ExecutionResult {
        val mode = if (decision.path == UnifiedExecutionPath.UNIFIED_NEURAL) {
            DecisionMode.NEURAL
        } else {
            DecisionMode.RULES
        }

        return when (val call = decision.call) {
            is Aui2ToolCall.PlaybackControl -> {
                val handled = bindings.onPlaybackControl?.invoke(call) ?: false
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.CORE, mode)
                if (handled) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.CORE)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = handled,
                    detail = if (handled) "playback_${call.action.name.lowercase(Locale.ROOT)}" else "playback_binding_unbound",
                )
            }

            is Aui2ToolCall.AutoPlaySelectNext -> {
                val ranked = if (execContext.candidateSongs.size >= 2) {
                    val snapshot = IntelligenceMemory.snapshot.value
                    val budget = execContext.context?.let {
                        IntelligenceBudget.resolve(it, AppSettings.intelligencePerformance.value)
                    } ?: IntelligenceBudget(64, 64)
                    MusicPreferenceEngine.rankAutoPlayCandidates(
                        currentTrack = execContext.currentTrackAnalysis,
                        currentMeta = AurelisUnifiedIntelligence.metadataForTrack(call.seedTrackId),
                        candidates = execContext.candidateSongs,
                        snapshot = snapshot,
                        budget = budget,
                        nowMs = System.currentTimeMillis(),
                    )
                } else null
                val handled = if (ranked == null) {
                    bindings.onAutoPlayRefresh?.invoke(call) ?: false
                } else {
                    false
                }
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.AUTOPLAY, mode)
                if (handled || ranked != null) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.AUTOPLAY)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = handled || ranked != null,
                    detail = "autoplay_${call.continuityMode.name.lowercase(Locale.ROOT)}",
                    rankedSongs = ranked,
                )
            }

            is Aui2ToolCall.AutoMixPlanTransition -> {
                val plan = execContext.transitionPlan
                val outTrack = execContext.currentTrackAnalysis
                val inTrack = execContext.nextTrackAnalysis
                val recommendation = if (plan != null && outTrack != null && inTrack != null) {
                    AurelisUnifiedIntelligence.adviseAutoMixTransition(
                        plan = plan,
                        outgoing = outTrack,
                        incoming = inTrack,
                        outgoingMeta = AurelisUnifiedIntelligence.metadataForTrack(call.currentTrackId),
                        incomingMeta = AurelisUnifiedIntelligence.metadataForTrack(call.nextTrackId),
                        profile = execContext.autoMixProfile,
                        revision = IntelligenceMemory.snapshot.value.revision,
                        routerStyleHint = call.styleHint,
                    )
                } else null
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.AUTOMIX, mode)
                if (recommendation != null) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.AUTOMIX)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = recommendation != null,
                    detail = "automix_${(recommendation?.recommendedStyleHint ?: call.styleHint).name.lowercase(Locale.ROOT)}",
                    autoMixRecommendation = recommendation,
                )
            }

            is Aui2ToolCall.ProviderRouteAction -> {
                val manager = AurelisUnifiedIntelligence.providerManager
                if (call.action == ProviderAction.FAILOVER_NEXT && call.failureCode > 0) {
                    val failingProvider = if (call.preferredProvider == ProviderId.NEWPIPE) {
                        ProviderId.INNERTUBEX.wire
                    } else {
                        ProviderId.NEWPIPE.wire
                    }
                    manager?.reportExternalFailure(failingProvider, call.failureCode)
                }
                // Until the host registers approved live backends, preserve deterministic
                // provider order rather than fabricating a successful provider health score.
                val ordered = manager?.orderProvidersByHealth(
                    listOf(ProviderId.INNERTUBEX.wire, ProviderId.NEWPIPE.wire),
                ) ?: listOf(ProviderId.INNERTUBEX.wire, ProviderId.NEWPIPE.wire)
                val chosen = if (call.action == ProviderAction.SELECT_PRIMARY) {
                    call.preferredProvider.wire
                } else {
                    ordered.firstOrNull() ?: call.preferredProvider.wire
                }
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.CORE, mode)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = true,
                    detail = "provider_${call.action.name.lowercase(Locale.ROOT)}:$chosen",
                    preferredProviderId = chosen,
                )
            }

            is Aui2ToolCall.MusicSearch -> {
                val handled = bindings.onSearchQuery?.invoke(call) ?: false
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.SEARCH, mode)
                if (handled) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.SEARCH)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = handled,
                    detail = "search_${call.scope.name.lowercase(Locale.ROOT)}",
                )
            }

            is Aui2ToolCall.RecommendTracks -> {
                val ranked = if (execContext.candidateSongs.size >= 2) {
                    val snapshot = IntelligenceMemory.snapshot.value
                    val budget = execContext.context?.let {
                        IntelligenceBudget.resolve(it, AppSettings.intelligencePerformance.value)
                    } ?: IntelligenceBudget(64, 64)
                    MusicPreferenceEngine.rankForSurface(
                        surface = call.surface,
                        candidates = execContext.candidateSongs,
                        snapshot = snapshot,
                        budget = budget,
                        nowMs = System.currentTimeMillis(),
                    ).take(call.limit)
                } else null
                Aui2ExecutionResult(
                    decision = decision,
                    executed = ranked != null,
                    detail = "recommend_${call.surface.name.lowercase(Locale.ROOT)}",
                    rankedSongs = ranked,
                )
            }

            is Aui2ToolCall.EqApplyPreset -> {
                val tags = execContext.musicnnTags.ifEmpty {
                    listOfNotNull(call.acousticProfile)
                }
                val (effectivePreset, curve) = AurelisUnifiedIntelligence.resolveEqCurve(call.presetId, tags)
                AurelisUnifiedIntelligence.publishAdaptiveEqCurve(effectivePreset, curve)
                val dspApplied = bindings.onApplyEqCurve?.invoke(effectivePreset, curve) ?: false
                Aui2ExecutionResult(
                    decision = decision,
                    executed = true,
                    detail = "eq_${effectivePreset.name.lowercase(Locale.ROOT)}_dsp=$dspApplied",
                    appliedEqCurve = curve,
                )
            }

            is Aui2ToolCall.LyricsTranscribeOffline -> {
                val ctx = execContext.context
                val transcript = if (ctx != null) {
                    Aui2Specialists.transcribeOfflineLyrics(
                        context = ctx,
                        trackId = call.trackId,
                        languageHint = call.languageHint,
                        pcm16k = execContext.pcm16kForLyrics,
                    )
                } else null
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.LYRICS, mode)
                if (transcript?.fromOnnx == true) AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.LYRICS)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = transcript != null,
                    detail = "lyrics_offline_${call.languageHint ?: "auto"}",
                    transcriptResult = transcript,
                )
            }

            is Aui2ToolCall.PreferencesUpdate -> {
                val applied = applyPreference(call)
                AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.CORE, mode)
                Aui2ExecutionResult(
                    decision = decision,
                    executed = applied,
                    detail = "pref_${call.settingKey.name.lowercase(Locale.ROOT)}=${call.value}",
                )
            }
        }
    }

    private fun applyPreference(call: Aui2ToolCall.PreferencesUpdate): Boolean = runCatching {
        val boolVal = call.value.equals("true", ignoreCase = true)
        when (call.settingKey) {
            PreferenceKey.INTELLIGENCE_ENABLED -> AppSettings.setIntelligenceEnabled(boolVal)
            PreferenceKey.AUTOPLAY_ENABLED -> AppSettings.setAutoplay(boolVal)
            PreferenceKey.SMART_MIX_ENABLED -> AppSettings.setSmartFadeEnabled(boolVal)
            PreferenceKey.SYNCED_LYRICS_ENABLED -> AppSettings.setSyncedLyrics(boolVal)
            PreferenceKey.EQUALIZER_ENABLED -> AppSettings.setEqualizerEnabled(boolVal)
            PreferenceKey.PERFORMANCE_MODE -> {
                val parsed = when (call.value.uppercase(Locale.ROOT)) {
                    "REDUCED" -> IntelligencePerformanceMode.REDUCED
                    "BALANCED", "STANDARD" -> IntelligencePerformanceMode.BALANCED
                    "MAXIMUM" -> IntelligencePerformanceMode.MAXIMUM
                    else -> IntelligencePerformanceMode.AUTO
                }
                AppSettings.setIntelligencePerformance(parsed)
            }
        }
        true
    }.getOrDefault(false)
}
