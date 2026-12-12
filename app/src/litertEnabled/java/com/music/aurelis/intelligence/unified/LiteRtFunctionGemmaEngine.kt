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
import org.json.JSONObject

/**
 * LiteRT-LM backed runtime (legacy fallback when a `.litertlm` artifact is present),
 * delegating first to [OnnxSmolLm2Engine] when the SmolLM2-135M ONNX model is available.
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
