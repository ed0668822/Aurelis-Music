// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.streamintelligence.android.AsiDiagnostics
import com.music.aurelis.streamintelligence.android.AsiExperimentalModel
import com.music.aurelis.streamintelligence.diagnostics.PlaybackDiagnosticsSnapshot
import com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
import com.music.aurelis.streamintelligence.routing.ProviderRouteSnapshot
import kotlin.math.roundToInt

/**
 * Wraps Stream Intelligence (ASI) and aggregate provider routing behind the unified facade.
 *
 * Preserves existing routing behavior and local-only privacy (aggregate health stats only,
 * zero track IDs, cookies, or tokens). When on-device AI is disabled, routes strictly through
 * the 0 MB lightweight EWMA selector ([PlaybackRouteIntelligence]). Delegates to
 * [UnifiedStudentRuntime] only when AI is enabled and a verified, promoted single-brain
 * student passes Phase 6 equivalence gates.
 */
internal object UnifiedProviderAdapter {
    internal const val PROVIDER_FEATURE_DIM = 64
    private val NEUTRAL_ACOUSTIC = FloatArray(256)

    fun scoreRoute(routeKey: String): UnifiedDecision<Double> {
        val fallbackScore = PlaybackRouteIntelligence.score(routeKey)
        if (!AppSettings.intelligenceEnabled.value) {
            return UnifiedDecision(
                value = fallbackScore,
                path = UnifiedExecutionPath.DETERMINISTIC_RULES,
                detail = "lightweight_ewma_route_score",
            )
        }
        val canServe = UnifiedStudentRuntime.state.value.canServeProduction
        if (!canServe) {
            return UnifiedDecision(
                value = fallbackScore,
                path = UnifiedExecutionPath.ASI_WRAPPED,
                detail = "asi_route_score",
            )
        }
        val stats = PlaybackRouteIntelligence.detailedSnapshot()[routeKey]
        val diagnostics = AsiDiagnostics.state.value
        return scoreRouteWith(
            routeKey = routeKey,
            snapshot = stats,
            diagnostics = diagnostics,
            fallbackScore = fallbackScore,
            canServeProduction = true,
            inferFn = UnifiedStudentRuntime::infer,
        )
    }

    internal fun scoreRouteWith(
        routeKey: String,
        snapshot: ProviderRouteSnapshot?,
        diagnostics: PlaybackDiagnosticsSnapshot,
        fallbackScore: Double,
        canServeProduction: Boolean,
        inferFn: (String?, FloatArray, FloatArray) -> UnifiedDecision<UnifiedStudentRuntime.InferenceOutput>?,
    ): UnifiedDecision<Double> {
        if (!canServeProduction) {
            return UnifiedDecision(
                value = fallbackScore,
                path = UnifiedExecutionPath.ASI_WRAPPED,
                detail = "asi_route_score",
            )
        }
        val features = encodeAggregateRouteFeatures(routeKey, snapshot, diagnostics)
        val cacheKey = buildRouteCacheKey(routeKey, snapshot, diagnostics)
        val decision = inferFn(cacheKey, NEUTRAL_ACOUSTIC, features)
        val studentScore = decision?.value?.providerScore?.toDouble()
        if (studentScore != null && studentScore.isFinite()) {
            return UnifiedDecision(
                value = studentScore.coerceIn(0.0, 1.0),
                path = UnifiedExecutionPath.UNIFIED_NEURAL,
                latencyMs = decision.latencyMs,
                detail = decision.detail ?: "unified_student_route_score",
            )
        }
        return UnifiedDecision(
            value = fallbackScore,
            path = UnifiedExecutionPath.ASI_WRAPPED,
            detail = "asi_route_fallback",
        )
    }

    /** Returns aggregate route context (cacheKey, 64-d features) for joint acoustic+route student calls. */
    internal fun bestMusicContextFeatures(
        snapshots: Map<String, ProviderRouteSnapshot> = PlaybackRouteIntelligence.detailedSnapshot(),
        diagnostics: PlaybackDiagnosticsSnapshot = AsiDiagnostics.state.value,
    ): Pair<String, FloatArray> {
        val active = snapshots.entries
            .asSequence()
            .filter { (key, stats) ->
                stats.attempts > 0 && (key == "innertubex" || key == "newpipe" || key.startsWith("source_"))
            }
            .maxByOrNull { (key, _) -> PlaybackRouteIntelligence.score(key) }
        val routeKey = active?.key ?: "innertubex"
        val stats = active?.value
        return buildRouteCacheKey(routeKey, stats, diagnostics) to
            encodeAggregateRouteFeatures(routeKey, stats, diagnostics)
    }

    fun recordRouteOutcome(
        routeKey: String,
        elapsedMs: Long,
        succeeded: Boolean,
        observedKbps: Int,
    ) {
        PlaybackRouteIntelligence.record(routeKey, elapsedMs, succeeded, observedKbps)
    }

    fun routeSnapshots(): Map<String, ProviderRouteSnapshot> =
        PlaybackRouteIntelligence.detailedSnapshot()

    suspend fun runAsiSelfTest(
        context: Context,
        throwOnFailure: Boolean = false,
    ): AsiExperimentalModel.Result = AsiExperimentalModel.selfTest(context, throwOnFailure)

    internal fun routeCategoryIndex(routeKey: String): Int = when {
        routeKey == "innertubex" -> 0
        routeKey == "newpipe" -> 1
        routeKey.startsWith("source_") -> 2
        routeKey.startsWith("lyrics_") -> 3
        else -> 4
    }

    internal fun buildRouteCacheKey(
        routeKey: String,
        snapshot: ProviderRouteSnapshot?,
        diagnostics: PlaybackDiagnosticsSnapshot = PlaybackDiagnosticsSnapshot(),
    ): String {
        val category = routeCategoryIndex(routeKey)
        val diagEvents = if (diagnostics.enabled) {
            diagnostics.audioAdvances + diagnostics.bufferingEntries + diagnostics.playbackErrors
        } else 0L
        val stabilityBucket = if (diagEvents <= 0L) 20 else {
            val denom = (diagnostics.audioAdvances + diagnostics.bufferingEntries + diagnostics.playbackErrors * 2L)
                .coerceAtLeast(1L).toDouble()
            ((diagnostics.audioAdvances.toDouble() / denom).coerceIn(0.0, 1.0) * 20.0).roundToInt()
        }
        val errorBucket = if (diagEvents <= 0L) 0 else {
            ((diagnostics.playbackErrors.toDouble() / diagEvents.toDouble()).coerceIn(0.0, 1.0) * 20.0).roundToInt()
        }
        if (snapshot == null || snapshot.attempts <= 0) {
            return "route:c=$category:cold:st=$stabilityBucket:er=$errorBucket"
        }
        val successBucket = ((snapshot.successes.toDouble() / snapshot.attempts.toDouble())
            .coerceIn(0.0, 1.0) * 50.0).roundToInt()
        val latencyBucket = (snapshot.latencyEwmaMs.coerceIn(0.0, 5_000.0) / 50.0).roundToInt()
        val qualityBucket = (snapshot.qualityEwmaKbps.coerceIn(0.0, 1_000.0) / 16.0).roundToInt()
        val confBucket = snapshot.attempts.coerceIn(0, 25)
        return "route:c=$category:s=$successBucket:l=$latencyBucket:q=$qualityBucket:n=$confBucket:st=$stabilityBucket:er=$errorBucket"
    }

    internal fun encodeAggregateRouteFeatures(
        routeKey: String,
        snapshot: ProviderRouteSnapshot?,
        diagnostics: PlaybackDiagnosticsSnapshot = PlaybackDiagnosticsSnapshot(),
    ): FloatArray {
        val vector = FloatArray(PROVIDER_FEATURE_DIM)
        val category = routeCategoryIndex(routeKey)
        vector[8 + category] = 1f

        val diagEvents = if (diagnostics.enabled) {
            diagnostics.audioAdvances + diagnostics.bufferingEntries + diagnostics.playbackErrors
        } else 0L
        if (diagEvents > 0L) {
            val weightedDenom = (diagnostics.audioAdvances + diagnostics.bufferingEntries + diagnostics.playbackErrors * 2L)
                .coerceAtLeast(1L).toDouble()
            vector[6] = (diagnostics.audioAdvances.toDouble() / weightedDenom).coerceIn(0.0, 1.0).toFloat()
            vector[7] = (diagnostics.playbackErrors.toDouble() / diagEvents.toDouble()).coerceIn(0.0, 1.0).toFloat()
        } else {
            vector[6] = 1f
            vector[7] = 0f
        }

        if (snapshot == null || snapshot.attempts <= 0) {
            vector[13] = 1f // coldStartFlag
            return vector
        }

        val successRate = (snapshot.successes.toDouble() / snapshot.attempts.toDouble())
            .coerceIn(0.0, 1.0).toFloat()
        val normalizedLatency = (snapshot.latencyEwmaMs / 5_000.0).coerceIn(0.0, 1.0).toFloat()
        val fastBonus = (1.0 - (snapshot.latencyEwmaMs / 1_200.0).coerceIn(0.0, 1.0))
            .coerceIn(0.0, 1.0).toFloat()
        val normalizedQuality = (snapshot.qualityEwmaKbps / 1_000.0).coerceIn(0.0, 1.0).toFloat()
        val sampleConfidence = (snapshot.attempts / 20.0).coerceIn(0.0, 1.0).toFloat()

        vector[0] = successRate
        vector[1] = 1f - normalizedLatency
        vector[2] = normalizedQuality
        vector[3] = sampleConfidence
        vector[4] = (1f - successRate).coerceIn(0f, 1f)
        vector[5] = fastBonus
        vector[13] = 0f
        return vector
    }
}
