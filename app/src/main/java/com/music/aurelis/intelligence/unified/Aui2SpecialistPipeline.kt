// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceAutoMixProfile
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.playback.EqCurve
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan

internal data class Aui2TrackEnrichmentResult(
    val metadata: Aui2EnrichedTrackMetadata,
    val fromOnnxSpecialists: Boolean,
    val adaptiveEqPreset: EqPresetId? = null,
    val adaptiveEqCurve: EqCurve? = null,
)

/**
 * Phase 4: Unified coordinator connecting AUI 2.0 Workers 2, 3, and 4
 * (AutoMix Advisor, MusiCNN + Basic Pitch + Adaptive EQ, and Whisper Offline Lyrics)
 * to [AurelisUnifiedIntelligence] while enforcing P0 playback protection and thermal/RAM gates.
 */
internal object Aui2SpecialistPipeline {

    /**
     * Worker 3 (ACOUSTIC_PREFERENCES): Enriches a track with CED embedding, MusiCNN tags,
     * and Basic Pitch Camelot key, persists [Aui2EnrichedTrackMetadata] in the shared cache,
     * and optionally updates the adaptive EQ curve when [EqPresetId.ADAPTIVE_AUTO] is active.
     */
    suspend fun enrichTrackMetadata(
        context: Context,
        trackId: String,
        cedEmbedding: FloatArray? = null,
        existingTags: List<String> = emptyList(),
        melFeaturesForMusiCnn: FloatArray = FloatArray(0),
        audioWindowForBasicPitch: FloatArray = FloatArray(0),
        scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): Aui2TrackEnrichmentResult {
        val neuralEnabled = AppSettings.intelligenceEnabled.value &&
            !scheduler.shouldYieldForPlayback() &&
            scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P2_BACKGROUND)

        val tagResult = if (neuralEnabled && melFeaturesForMusiCnn.isNotEmpty()) {
            Aui2Specialists.extractMusiCnnTags(
                context = context.applicationContext,
                trackId = trackId,
                melOrWaveFeatures = melFeaturesForMusiCnn,
                scheduler = scheduler,
            )
        } else {
            MusiCnnTagResult(emptyList(), fromOnnx = false)
        }

        val keyResult = if (neuralEnabled && audioWindowForBasicPitch.isNotEmpty()) {
            Aui2Specialists.detectBasicPitchKey(
                context = context.applicationContext,
                trackId = trackId,
                audioWindow = audioWindowForBasicPitch,
                scheduler = scheduler,
            )
        } else {
            BasicPitchKeyResult(null, 0.0, fromOnnx = false)
        }

        val mergedTags = (tagResult.tags + existingTags)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)

        val metadata = Aui2EnrichedTrackMetadata(
            trackId = trackId,
            cedEmbedding = cedEmbedding,
            musicnnTags = mergedTags,
            basicPitchKey = keyResult.camelotKey,
            basicPitchKeyConfidence = keyResult.confidence,
        )
        AurelisUnifiedIntelligence.rememberTrackMetadata(metadata)

        val fromOnnx = tagResult.fromOnnx || keyResult.fromOnnx
        AurelisUnifiedIntelligence.recordDecision(
            IntelligenceWorker.AUDIO,
            if (fromOnnx) DecisionMode.NEURAL else DecisionMode.RULES,
        )
        if (fromOnnx || mergedTags.isNotEmpty() || cedEmbedding != null) {
            AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.AUDIO)
        }

        var resolvedPreset: EqPresetId? = null
        var resolvedCurve: EqCurve? = null
        if (mergedTags.isNotEmpty() && AurelisUnifiedIntelligence.adaptiveEqPreset == EqPresetId.ADAPTIVE_AUTO) {
            val (preset, curve) = AurelisUnifiedIntelligence.resolveEqCurve(EqPresetId.ADAPTIVE_AUTO, mergedTags)
            AurelisUnifiedIntelligence.publishAdaptiveEqCurve(preset, curve)
            resolvedPreset = preset
            resolvedCurve = curve
        }

        return Aui2TrackEnrichmentResult(
            metadata = metadata,
            fromOnnxSpecialists = fromOnnx,
            adaptiveEqPreset = resolvedPreset,
            adaptiveEqCurve = resolvedCurve,
        )
    }

    /**
     * Worker 2 (AUTOMIX_RHYTHM): Advises a bounded AutoMix transition using cached specialist
     * metadata for both outgoing and incoming tracks.
     */
    fun adviseTransitionWithCachedMetadata(
        plan: TransitionPlan,
        outgoingTrackId: String,
        incomingTrackId: String,
        outgoing: TrackAnalysis,
        incoming: TrackAnalysis,
        profile: IntelligenceAutoMixProfile? = null,
        revision: Long = 0L,
        routerStyleHint: AutoMixStyleHint? = null,
    ): Aui2AutoMixRecommendation {
        val outgoingMeta = AurelisUnifiedIntelligence.metadataForTrack(outgoingTrackId)
        val incomingMeta = AurelisUnifiedIntelligence.metadataForTrack(incomingTrackId)
        val recommendation = AurelisUnifiedIntelligence.adviseAutoMixTransition(
            plan = plan,
            outgoing = outgoing,
            incoming = incoming,
            outgoingMeta = outgoingMeta,
            incomingMeta = incomingMeta,
            profile = profile,
            revision = revision,
            routerStyleHint = routerStyleHint,
        )
        val hasSpecialistMeta = outgoingMeta != null || incomingMeta != null
        AurelisUnifiedIntelligence.recordDecision(
            IntelligenceWorker.AUTOMIX,
            if (hasSpecialistMeta) DecisionMode.NEURAL else DecisionMode.RULES,
        )
        AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.AUTOMIX)
        return recommendation
    }

    /**
     * Worker 4 (LYRICS_LEARNING): Runs on-demand offline Whisper Tiny transcription only when
     * intelligence is enabled, playback is not in P0 urgency, and PCM audio is supplied.
     */
    suspend fun transcribeOfflineIfAllowed(
        context: Context,
        trackId: String,
        pcm16k: FloatArray,
        languageHint: String? = null,
        scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): WhisperTranscriptResult {
        val normalizedLang = languageHint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "auto"
        if (!AppSettings.intelligenceEnabled.value || pcm16k.isEmpty() || scheduler.shouldYieldForPlayback()) {
            AurelisUnifiedIntelligence.recordDecision(IntelligenceWorker.LYRICS, DecisionMode.FALLBACK)
            return WhisperTranscriptResult(text = null, language = normalizedLang, fromOnnx = false)
        }
        val result = Aui2Specialists.transcribeOfflineLyrics(
            context = context.applicationContext,
            trackId = trackId,
            languageHint = languageHint,
            pcm16k = pcm16k,
            scheduler = scheduler,
        )
        AurelisUnifiedIntelligence.recordDecision(
            IntelligenceWorker.LYRICS,
            if (result.fromOnnx) DecisionMode.NEURAL else DecisionMode.FALLBACK,
        )
        if (result.fromOnnx && !result.text.isNullOrBlank()) {
            AurelisUnifiedIntelligence.recordActivity(IntelligenceWorker.LYRICS)
        }
        return result
    }
}
