// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.intelligence

import com.music.aurelis.BuildConfig
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.unified.AurelisUnifiedIntelligence
import com.music.aurelis.intelligence.unified.UnifiedExecutionPath
import com.music.aurelis.ui.replay.v2.data.PersonalityTraitKind
import com.music.aurelis.ui.replay.v2.data.ReplaySnapshot

/** Editorial archetype labels chosen deterministically from verified Replay facts. */
enum class ReplayArchetypeKey {
    NOCTURNAL_CURATOR,
    MORNING_LISTENER,
    FOCUSED_REPEATER,
    WIDE_EXPLORER,
    DEVOTED_FAN,
    STEADY_RITUAL,
    DISCOVERY_SEEKER,
    LOCAL_ARCHIVIST,
    STREAMING_VOYAGER,
    HYBRID_COLLECTOR,
    ALBUM_DEVOTEE,
    BALANCED_LISTENER,
}

enum class ReplayAccentMood {
    NEUTRAL,
    WARM,
    COOL,
    DEEP,
    CRISP,
}

/**
 * Validated, strictly read-only editorial insight derived from [ReplaySnapshot.factCatalog].
 *
 * Guarantees zero fabricated BPMs, zero invented counts, zero network calls, and zero mutations
 * to [IntelligenceMemory] or [AurelisUnifiedIntelligence].
 */
data class ReplayEditorialInsight(
    val archetypeKey: ReplayArchetypeKey,
    val accentMood: ReplayAccentMood,
    val verifiedFactIds: List<String>,
    val isLocalRuleFallback: Boolean,
    val neuralRuntimeActive: Boolean,
)

/** Injectable read-only status probe so JVM tests never touch Android singletons. */
interface ReplayAiRuntimeProbe {
    fun readOnlyIsNeuralReady(): Boolean
    fun is64BitSupported(): Boolean
}

object DefaultReplayAiRuntimeProbe : ReplayAiRuntimeProbe {
    override fun readOnlyIsNeuralReady(): Boolean {
        if (!BuildConfig.AUI2_SUPPORTED_64BIT) return false
        val brain = runCatching { AurelisUnifiedIntelligence.snapshot() }.getOrNull() ?: return false
        val mem = runCatching { IntelligenceMemory.snapshot.value }.getOrNull()
        val hasLocalMemory = mem != null && mem.tracks.isNotEmpty()
        return brain.enabled &&
            hasLocalMemory &&
            (brain.activePath == UnifiedExecutionPath.UNIFIED_NEURAL ||
                brain.activePath == UnifiedExecutionPath.APPROVED_FALLBACK)
    }

    override fun is64BitSupported(): Boolean = BuildConfig.AUI2_SUPPORTED_64BIT
}

/**
 * Strictly read-only bridge pairing deterministic Replay v2 rules with optional local AUI status.
 *
 * Never invokes `recordDecision`, `recordActivity`, `remember`, or any model download/write API.
 */
class ReplayAIIntegration(
    private val runtimeProbe: ReplayAiRuntimeProbe = DefaultReplayAiRuntimeProbe,
) {
    /**
     * Validates candidate fact IDs against [snapshot.factCatalog] and returns an editorial insight.
     * Any unknown fact ID is rejected so unverified numbers or claims can never surface.
     */
    fun resolve(
        snapshot: ReplaySnapshot,
        candidateFactIds: List<String>? = null,
    ): ReplayEditorialInsight {
        val neuralActive = try {
            runtimeProbe.is64BitSupported() && runtimeProbe.readOnlyIsNeuralReady()
        } catch (_: Throwable) {
            false
        }

        val primarySignal = snapshot.personalitySignals.firstOrNull()
        val archetype = when (primarySignal?.kind) {
            PersonalityTraitKind.NIGHT_OWL -> ReplayArchetypeKey.NOCTURNAL_CURATOR
            PersonalityTraitKind.EARLY_LISTENER -> ReplayArchetypeKey.MORNING_LISTENER
            PersonalityTraitKind.PEAK_CONCENTRATED -> ReplayArchetypeKey.FOCUSED_REPEATER
            PersonalityTraitKind.DEEP_REPEATER -> ReplayArchetypeKey.FOCUSED_REPEATER
            PersonalityTraitKind.WIDE_EXPLORER -> ReplayArchetypeKey.WIDE_EXPLORER
            PersonalityTraitKind.LOYAL_FOLLOWER -> ReplayArchetypeKey.DEVOTED_FAN
            PersonalityTraitKind.CONSISTENT_STREAKER -> ReplayArchetypeKey.STEADY_RITUAL
            PersonalityTraitKind.DISCOVERY_DRIVEN -> ReplayArchetypeKey.DISCOVERY_SEEKER
            PersonalityTraitKind.LOCAL_CURATOR -> ReplayArchetypeKey.LOCAL_ARCHIVIST
            PersonalityTraitKind.STREAMING_NATIVE -> ReplayArchetypeKey.STREAMING_VOYAGER
            PersonalityTraitKind.HYBRID_COLLECTOR -> ReplayArchetypeKey.HYBRID_COLLECTOR
            PersonalityTraitKind.ALBUM_LISTENER -> ReplayArchetypeKey.ALBUM_DEVOTEE
            null -> ReplayArchetypeKey.BALANCED_LISTENER
        }

        val accentMood = when (archetype) {
            ReplayArchetypeKey.NOCTURNAL_CURATOR -> ReplayAccentMood.DEEP
            ReplayArchetypeKey.MORNING_LISTENER -> ReplayAccentMood.WARM
            ReplayArchetypeKey.WIDE_EXPLORER,
            ReplayArchetypeKey.DISCOVERY_SEEKER,
            -> ReplayAccentMood.CRISP
            ReplayArchetypeKey.STREAMING_VOYAGER,
            ReplayArchetypeKey.LOCAL_ARCHIVIST,
            -> ReplayAccentMood.COOL
            else -> ReplayAccentMood.NEUTRAL
        }

        val rawFacts = candidateFactIds
            ?: snapshot.personalitySignals.take(4).map { "signal:${it.id}" }.ifEmpty {
                listOfNotNull(snapshot.hero?.factId, "metric:total_ms")
            }
        val verified = rawFacts
            .distinct()
            .filter { it in snapshot.factCatalog }

        return ReplayEditorialInsight(
            archetypeKey = archetype,
            accentMood = accentMood,
            verifiedFactIds = verified,
            isLocalRuleFallback = !neuralActive,
            neuralRuntimeActive = neuralActive,
        )
    }
}
