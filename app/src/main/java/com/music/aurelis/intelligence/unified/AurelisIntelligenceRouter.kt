// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import java.io.Closeable
import java.util.Locale
import kotlinx.coroutines.withTimeoutOrNull

/** Preferred execution backend for the autonomous brain router (CPU primary, GPU/NPU optional with CPU fallback). */
internal enum class FunctionGemmaBackendPreference {
    CPU,
    GPU_WITH_CPU_FALLBACK,
    NPU_WITH_CPU_FALLBACK,
}

internal data class RawModelToolResponse(
    val toolName: String?,
    val arguments: Map<String, Any?>,
    val backendUsed: String = "CPU",
)

/** Abstraction over the neural brain engine so production and unit tests share one router. */
internal interface FunctionGemmaEngine : Closeable {
    val isLoaded: Boolean
    val activeBackend: String
    suspend fun inferToolCall(prompt: String): RawModelToolResponse?
}

internal data class Aui2RouteRequest(
    val userPrompt: String,
    val expectedToolHint: Aui2ToolName? = null,
    val contextTrackId: String? = null,
    val nextTrackId: String? = null,
    val providerFailureCode: Int = 0,
    val preferredProvider: ProviderId = ProviderId.INNERTUBEX,
)

internal data class Aui2RouteDecision(
    val call: Aui2ToolCall,
    val path: UnifiedExecutionPath,
    val latencyMs: Double,
    val fromCache: Boolean = false,
    val fallbackReason: String? = null,
    val backend: String = "DETERMINISTIC_KOTLIN",
)

internal data class Aui2RouterMetrics(
    val totalRequests: Long = 0L,
    val neuralHits: Long = 0L,
    val deterministicFallbacks: Long = 0L,
    val validationRejections: Long = 0L,
    val timeouts: Long = 0L,
    val cacheHits: Long = 0L,
)

internal class AurelisIntelligenceRouter(
    private val scheduler: AurelisUnifiedIntelligenceScheduler,
    private val engineProvider: () -> FunctionGemmaEngine?,
    private val timeoutMs: Long = INTERACTIVE_TIMEOUT_MS,
    private val coldStartTimeoutMs: Long = COLD_START_TIMEOUT_MS,
    private val maxCacheEntries: Int = 128,
) {
    companion object {
        const val INTERACTIVE_TIMEOUT_MS = 2_500L
        const val COLD_START_TIMEOUT_MS = 6_000L
    }

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, Aui2ToolCall>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Aui2ToolCall>?): Boolean =
            size > maxCacheEntries
    }

    private val metricsLock = Any()
    private var totalRequests = 0L
    private var neuralHits = 0L
    private var deterministicFallbacks = 0L
    private var validationRejections = 0L
    private var timeouts = 0L
    private var cacheHits = 0L

    fun metrics(): Aui2RouterMetrics = synchronized(metricsLock) {
        Aui2RouterMetrics(
            totalRequests = totalRequests,
            neuralHits = neuralHits,
            deterministicFallbacks = deterministicFallbacks,
            validationRejections = validationRejections,
            timeouts = timeouts,
            cacheHits = cacheHits,
        )
    }

    fun clearCache() {
        synchronized(cacheLock) { lruCache.clear() }
    }

    suspend fun route(request: Aui2RouteRequest): Aui2RouteDecision {
        val startedNanos = System.nanoTime()
        synchronized(metricsLock) { totalRequests++ }

        val cacheKey = buildCacheKey(request)
        synchronized(cacheLock) { lruCache[cacheKey] }?.let { cached ->
            synchronized(metricsLock) { cacheHits++ }
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
            return Aui2RouteDecision(
                call = cached,
                path = UnifiedExecutionPath.UNIFIED_NEURAL,
                latencyMs = elapsedMs,
                fromCache = true,
                backend = "LRU_CACHE",
            )
        }

        val engine = engineProvider()
        if (engine == null || !scheduler.isNeuralInferenceAllowed(AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE)) {
            return fallback(
                request = request,
                startedNanos = startedNanos,
                reason = if (engine == null) "model_not_loaded" else "thermal_or_budget_gate",
            )
        }

        if (!scheduler.acquireHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA)) {
            return fallback(request, startedNanos, "heavy_session_denied")
        }

        val effectiveTimeoutMs = if (engine.isLoaded) timeoutMs else maxOf(timeoutMs, coldStartTimeoutMs)
        var timedOut = false
        val rawResponse = scheduler.submit(
            lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.INTERACTIVE_ROUTER,
            priority = AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE,
            requiresNeural = true,
        ) {
            val result = withTimeoutOrNull(effectiveTimeoutMs) {
                engine.inferToolCall(request.userPrompt)
            }
            if (result == null) timedOut = true
            result
        }

        scheduler.releaseHeavySession(
            AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA,
            immediate = false,
        )

        if (rawResponse == null) {
            if (timedOut) synchronized(metricsLock) { timeouts++ }
            return fallback(
                request = request,
                startedNanos = startedNanos,
                reason = if (timedOut) "timeout_${effectiveTimeoutMs}ms" else "engine_returned_null",
            )
        }

        return when (val validation = Aui2ToolValidator.validate(rawResponse.toolName, rawResponse.arguments)) {
            is Aui2ValidationResult.Valid -> {
                synchronized(cacheLock) { lruCache[cacheKey] = validation.call }
                synchronized(metricsLock) { neuralHits++ }
                val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
                Aui2RouteDecision(
                    call = validation.call,
                    path = UnifiedExecutionPath.UNIFIED_NEURAL,
                    latencyMs = elapsedMs,
                    backend = rawResponse.backendUsed,
                )
            }
            is Aui2ValidationResult.Invalid -> {
                synchronized(metricsLock) { validationRejections++ }
                fallback(request, startedNanos, "validation_rejected:${validation.reason}")
            }
        }
    }

    private fun fallback(
        request: Aui2RouteRequest,
        startedNanos: Long,
        reason: String,
    ): Aui2RouteDecision {
        synchronized(metricsLock) { deterministicFallbacks++ }
        val call = deterministicRoute(request)
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
        return Aui2RouteDecision(
            call = call,
            path = UnifiedExecutionPath.DETERMINISTIC_RULES,
            latencyMs = elapsedMs,
            fallbackReason = reason,
            backend = "LIGHTWEIGHT_KOTLIN",
        )
    }

    internal fun deterministicRoute(request: Aui2RouteRequest): Aui2ToolCall =
        LightweightIntelligenceEngine.classifyIntent(request)

    private fun buildCacheKey(request: Aui2RouteRequest): String =
        "${request.expectedToolHint?.wireName ?: "any"}|${request.userPrompt.trim().lowercase(Locale.ROOT)}|" +
            "${request.contextTrackId.orEmpty()}|${request.nextTrackId.orEmpty()}|${request.providerFailureCode}"
}
