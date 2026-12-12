// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import java.io.Closeable
import java.util.Locale
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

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

/**
 * LiteRT-LM backed runtime (legacy fallback when a `.litertlm` artifact is present).
 */
internal class LiteRtFunctionGemmaEngine(
    private val context: Context,
    private val backendPreference: FunctionGemmaBackendPreference = FunctionGemmaBackendPreference.CPU,
) : FunctionGemmaEngine {
    companion object {
        private const val TAG = "Aui2BrainEngine"
        private const val SYSTEM_DEVELOPER_PROMPT =
            "You are Aurelis Unified Intelligence 2.0 router. " +
                "Respond ONLY with a single JSON object {\"tool\":\"<name>\",\"args\":{...}} " +
                "from the 9 allowed tools: playback_control, autoplay_select_next, " +
                "automix_plan_transition, provider_route_action, music_search, " +
                "recommend_tracks, eq_apply_preset, lyrics_transcribe_offline, preferences_update."
    }

    private val lock = Any()
    private val onnxEngine = OnnxSmolLm2Engine(context.applicationContext)
    @Volatile private var engine: Engine? = null
    @Volatile override var activeBackend: String = "UNLOADED"
        private set

    override val isLoaded: Boolean
        get() = onnxEngine.isLoaded || engine != null

    fun warmUp(): Boolean {
        if (onnxEngine.warmUp()) {
            activeBackend = onnxEngine.activeBackend
            return true
        }
        return ensureInitialized() != null
    }

    private fun ensureInitialized(): Engine? {
        if (Aui2RuntimeState.isArm32Locked) {
            activeBackend = "UNAVAILABLE_32BIT"
            return null
        }
        engine?.let { return it }
        synchronized(lock) {
            engine?.let { return it }
            val modelFile = Aui2ModelCatalog.ensureLocalFile(context, Aui2ModelId.SMOLLM2_135M_INSTRUCT)
                ?.takeIf { it.name.endsWith(".litertlm", ignoreCase = true) }
                ?: return null
            val candidates = when (backendPreference) {
                FunctionGemmaBackendPreference.CPU -> listOf("CPU" to Backend.CPU())
                FunctionGemmaBackendPreference.GPU_WITH_CPU_FALLBACK ->
                    listOf("GPU" to Backend.GPU(), "CPU" to Backend.CPU())
                FunctionGemmaBackendPreference.NPU_WITH_CPU_FALLBACK ->
                    listOf("NPU" to Backend.NPU(), "CPU" to Backend.CPU())
            }
            for ((label, backend) in candidates) {
                try {
                    val config = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = backend,
                    )
                    val instance = Engine(config)
                    instance.initialize()
                    engine = instance
                    activeBackend = label
                    Log.i(TAG, "Brain engine initialized on backend=$label")
                    return instance
                } catch (error: Throwable) {
                    Log.w(TAG, "Brain engine backend=$label unavailable, trying fallback", error)
                }
            }
            activeBackend = "UNAVAILABLE"
            return null
        }
    }

    override suspend fun inferToolCall(prompt: String): RawModelToolResponse? {
        val onnxResult = onnxEngine.inferToolCall(prompt)
        if (onnxResult != null) {
            activeBackend = onnxEngine.activeBackend
            return onnxResult
        }
        if (onnxEngine.isLoaded) {
            activeBackend = onnxEngine.activeBackend
            return null
        }
        val instance = ensureInitialized() ?: return null
        val conversationConfig = ConversationConfig(
            systemInstruction = com.google.ai.edge.litertlm.Contents.of(SYSTEM_DEVELOPER_PROMPT),
            automaticToolCalling = false,
        )
        return try {
            instance.createConversation(conversationConfig).use { conversation ->
                val reply = conversation.sendMessage(Message.of(prompt))
                val text = reply.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString("") { it.text }
                    .trim()
                parseJsonToolResponse(text, activeBackend)
            }
        } catch (error: Throwable) {
            Log.w(TAG, "Brain engine inference failed; router will use deterministic fallback", error)
            null
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { onnxEngine.close() }
            runCatching { engine?.close() }
            engine = null
            activeBackend = "UNLOADED"
        }
    }

    internal fun parseJsonToolResponse(rawText: String, backend: String): RawModelToolResponse? {
        val start = rawText.indexOf('{')
        val end = rawText.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val json = runCatching { JSONObject(rawText.substring(start, end + 1)) }.getOrNull() ?: return null
        val tool = json.optString("tool").takeIf { it.isNotBlank() } ?: return null
        val argsObj = json.optJSONObject("args") ?: JSONObject()
        val argsMap = linkedMapOf<String, Any?>()
        val keys = argsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = argsObj.opt(k)
            argsMap[k] = when (v) {
                JSONObject.NULL -> null
                is JSONObject -> {
                    val nested = linkedMapOf<String, String>()
                    val nk = v.keys()
                    while (nk.hasNext()) {
                        val innerKey = nk.next()
                        nested[innerKey] = v.optString(innerKey)
                    }
                    nested
                }
                else -> v
            }
        }
        return RawModelToolResponse(tool, argsMap, backend)
    }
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
    private val maxCacheEntries: Int = 128,
) {
    companion object {
        const val INTERACTIVE_TIMEOUT_MS = 800L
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

        var timedOut = false
        val rawResponse = scheduler.submit(
            lane = AurelisUnifiedIntelligenceScheduler.WorkerLane.INTERACTIVE_ROUTER,
            priority = AurelisUnifiedIntelligenceScheduler.Priority.P1_INTERACTIVE,
            requiresNeural = true,
        ) {
            val result = withTimeoutOrNull(timeoutMs) {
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
                reason = if (timedOut) "timeout_${timeoutMs}ms" else "engine_returned_null",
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
