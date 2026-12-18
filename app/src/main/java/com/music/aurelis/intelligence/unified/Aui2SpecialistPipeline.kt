// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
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
 * Unified coordinator connecting active AUI 2.0 audio specialists (CED-Tiny acoustic embeddings/tags,
 * AutoMix Advisor, and deterministic Adaptive EQ) to [AurelisUnifiedIntelligence].
 *
 * Retired specialists (MusiCNN, Basic Pitch, Whisper Tiny) were removed so RAM/CPU stay focused on
 * AutoMix (`beat_this_final0_q8.onnx` + `vocals_umxhq_int8.onnx`) and `ced_tiny_int8.onnx`.
 */
internal object Aui2SpecialistPipeline {

    /**
     * Worker 3 (ACOUSTIC_PREFERENCES): Persists CED-Tiny acoustic embeddings and tags into the
     * shared [Aui2EnrichedTrackMetadata] cache and updates the deterministic Adaptive EQ curve
     * when [EqPresetId.ADAPTIVE_AUTO] is active.
     */
    suspend fun enrichTrackMetadata(
        @Suppress("UNUSED_PARAMETER") context: Context,
        trackId: String,
        cedEmbedding: FloatArray? = null,
        existingTags: List<String> = emptyList(),
        @Suppress("UNUSED_PARAMETER") scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
    ): Aui2TrackEnrichmentResult {
        val mergedTags = existingTags
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)

        val hasCedEmbedding = cedEmbedding != null && cedEmbedding.isNotEmpty()
        val metadata = Aui2EnrichedTrackMetadata(
            trackId = trackId,
            cedEmbedding = cedEmbedding,
            musicnnTags = mergedTags,
        )
        AurelisUnifiedIntelligence.rememberTrackMetadata(metadata)

        AurelisUnifiedIntelligence.recordDecision(
            IntelligenceWorker.AUDIO,
            if (hasCedEmbedding) DecisionMode.NEURAL else DecisionMode.RULES,
        )
        if (hasCedEmbedding || mergedTags.isNotEmpty()) {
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
            fromOnnxSpecialists = hasCedEmbedding,
            adaptiveEqPreset = resolvedPreset,
            adaptiveEqCurve = resolvedCurve,
        )
    }

    /**
     * Worker 2 (AUTOMIX_RHYTHM): Advises a bounded AutoMix transition using cached acoustic
     * metadata (CED-Tiny embeddings/tags) for both outgoing and incoming tracks.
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

}
