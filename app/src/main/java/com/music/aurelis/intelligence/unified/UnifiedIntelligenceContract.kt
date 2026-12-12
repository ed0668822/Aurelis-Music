// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import com.music.aurelis.intelligence.model.IntelligenceStartupState

/** Canonical startup progression for Aurelis Unified Intelligence 1.0. */
internal enum class StartupSequenceStep {
    APPLICATION_START,
    MODEL_VERIFICATION,
    RUNTIME_INITIALIZATION,
    SESSION_CREATION,
    WARMUP_INFERENCE,
    READY,
}

/** All local consumer domains served by the unified intelligence facade. */
internal enum class UnifiedDomain {
    ACOUSTIC,
    EQUALIZER,
    RANKING,
    AUTOMIX,
    AUTOPLAY,
    HOME,
    SEARCH,
    LIBRARY,
    DISCOVERY,
    LYRICS,
    PROVIDER_ROUTING,
}

/** Actual execution path taken for a decision; never fabricated. */
internal enum class UnifiedExecutionPath {
    UNIFIED_NEURAL,
    APPROVED_FALLBACK,
    ASI_WRAPPED,
    DETERMINISTIC_RULES,
    DEFERRED,
}

/** Uniform decision envelope returned by the unified facade. */
internal data class UnifiedDecision<T>(
    val value: T,
    val path: UnifiedExecutionPath,
    val confidence: Float = 1f,
    val latencyMs: Double? = null,
    val detail: String? = null,
)

internal enum class UnifiedPrecision { FP32, INT8 }

/** Pinned metadata for a distilled single-graph offline student model. */
internal data class UnifiedStudentManifest(
    val version: String,
    val precision: UnifiedPrecision,
    val modelFile: String,
    val sha256: String,
    val bytes: Long,
    val embeddingDim: Int = 256,
    val eqBands: Int = 7,
    val providerFeatures: Int = 64,
    val promoted: Boolean = false,
)

/** Lifecycle of the distilled offline student runtime; READY requires real finite inference. */
internal enum class UnifiedStudentStage {
    NOT_INSTALLED,
    VERIFYING,
    INITIALIZING,
    WARMING_UP,
    READY,
    DEGRADED,
    FAILED,
    DEFERRED,
}

internal data class UnifiedStudentSnapshot(
    val stage: UnifiedStudentStage = UnifiedStudentStage.NOT_INSTALLED,
    val version: String? = null,
    val precision: UnifiedPrecision? = null,
    val sessionCreated: Boolean = false,
    val inferenceReady: Boolean = false,
    val promoted: Boolean = false,
    val activeThreads: Int = 0,
    val cacheHits: Long = 0L,
    val cacheMisses: Long = 0L,
    val lastInferenceMs: Long? = null,
    val lastLatencyMs: Double? = null,
    val failureType: String? = null,
) {
    val canServeProduction: Boolean
        get() = stage == UnifiedStudentStage.READY && sessionCreated && inferenceReady && promoted

    val canRunShadowParity: Boolean
        get() = (stage == UnifiedStudentStage.READY || stage == UnifiedStudentStage.DEGRADED) && inferenceReady
}

/** Real on-device parity measurement between an approved model output and a candidate student. */
internal data class UnifiedParityReport(
    val cosineSimilarity: Float,
    val latencyMs: Double,
    val precision: UnifiedPrecision,
    val promoted: Boolean,
)

/** Combined local telemetry snapshot for diagnostics and UI panels (no personal history). */
internal data class UnifiedBrainSnapshot(
    val enabled: Boolean,
    val startupStage: IntelligenceStartupState.Stage,
    val sequenceStep: StartupSequenceStep,
    val approvedPackageReady: Boolean,
    val approvedInferenceReady: Boolean,
    val student: UnifiedStudentSnapshot,
    val activePath: UnifiedExecutionPath,
    val computeLimit: Int,
    val computeReserved: Int,
)
