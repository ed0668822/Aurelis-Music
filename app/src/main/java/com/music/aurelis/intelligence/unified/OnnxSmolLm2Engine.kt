// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal enum class Aui2BrainExecutionState {
    DISABLED,
    ARM32_UNSUPPORTED,
    NOT_DOWNLOADED,
    READY_IDLE,
    LOADING,
    RUNNING,
    THROTTLED_AUTOMIX,
    ERROR,
}

internal data class Aui2BrainRuntimeStatus(
    val state: Aui2BrainExecutionState = Aui2BrainExecutionState.NOT_DOWNLOADED,
    val backend: String = "UNLOADED",
    val modelLoaded: Boolean = false,
    val tokenizerLoaded: Boolean = false,
    val activeThreads: Int = 0,
    val lastLatencyMs: Double? = null,
    val totalInferences: Long = 0L,
    val lastUpdatedMs: Long = 0L,
    val detail: String? = null,
)

/** Process-wide live execution telemetry for SmolLM2-135M-Instruct (surfaced in Intelligence Activity). */
internal object Aui2BrainRuntimeTelemetry {
    private val _status = MutableStateFlow(Aui2BrainRuntimeStatus())
    val status: StateFlow<Aui2BrainRuntimeStatus> = _status.asStateFlow()

    fun update(transform: (Aui2BrainRuntimeStatus) -> Aui2BrainRuntimeStatus) {
        _status.value = transform(_status.value).copy(lastUpdatedMs = System.currentTimeMillis())
    }

    fun reset() {
        _status.value = Aui2BrainRuntimeStatus()
    }
}

/**
 * Lightweight HuggingFace `tokenizer.json` GPT-2 byte-level BPE tokenizer for SmolLM2-135M-Instruct.
 * Parses `added_tokens`, `model.vocab`, and `model.merges` without external native dependencies.
 */
internal class SmolLm2BpeTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val idToToken: Array<String>,
    private val mergeRanks: Map<Pair<String, String>, Int>,
    private val addedTokens: Map<String, Int>,
    val imStartId: Int?,
    val imEndId: Int?,
    val eosId: Int?,
) {
    private val byteToUnicode: Map<Int, Char> = buildByteToUnicodeMap()
    private val unicodeToByte: Map<Char, Int> = byteToUnicode.entries.associate { (b, c) -> c to b }

    fun encodeChatPrompt(systemPrompt: String, userPrompt: String): LongArray {
        val ids = ArrayList<Int>(160)
        fun appendSpecialOrText(token: String) {
            val special = addedTokens[token] ?: vocab[token]
            if (special != null) ids.add(special) else ids.addAll(encodePlainText(token))
        }
        appendSpecialOrText("<|im_start|>")
        ids.addAll(encodePlainText("system\n$systemPrompt"))
        appendSpecialOrText("<|im_end|>")
        ids.addAll(encodePlainText("\n"))
        appendSpecialOrText("<|im_start|>")
        ids.addAll(encodePlainText("user\n$userPrompt"))
        appendSpecialOrText("<|im_end|>")
        ids.addAll(encodePlainText("\n"))
        appendSpecialOrText("<|im_start|>")
        ids.addAll(encodePlainText("assistant\n{\"tool\":\""))
        return LongArray(ids.size) { ids[it].toLong() }
    }

    fun encodePlainText(text: String): List<Int> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<Int>(text.length)
        val chunks = TOKEN_SPLIT_REGEX.findAll(text).map { it.value }.toList()
        for (chunk in chunks) {
            val encodedChars = StringBuilder(chunk.length)
            for (b in chunk.toByteArray(Charsets.UTF_8)) {
                encodedChars.append(byteToUnicode[b.toInt() and 0xff] ?: '?')
            }
            val pieces = bpe(encodedChars.toString())
            for (piece in pieces) {
                val id = vocab[piece]
                if (id != null) out.add(id)
            }
        }
        return out
    }

    fun decode(tokenIds: List<Int>): String {
        if (tokenIds.isEmpty()) return ""
        val bytes = ByteArrayOutputStream(tokenIds.size * 4)
        for (id in tokenIds) {
            if (id == imStartId || id == imEndId || id == eosId) continue
            if (id !in idToToken.indices) continue
            val piece = idToToken[id]
            for (ch in piece) {
                val mapped = unicodeToByte[ch]
                if (mapped != null) {
                    bytes.write(mapped)
                } else {
                    for (b in ch.toString().toByteArray(Charsets.UTF_8)) {
                        bytes.write(b.toInt() and 0xff)
                    }
                }
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    fun isStopToken(tokenId: Int): Boolean =
        tokenId == imEndId || tokenId == eosId

    private fun bpe(token: String): List<String> {
        if (token.length <= 1) return listOf(token)
        var word = token.map { it.toString() }
        while (word.size > 1) {
            var bestPair: Pair<String, String>? = null
            var bestRank = Int.MAX_VALUE
            for (i in 0 until word.size - 1) {
                val pair = word[i] to word[i + 1]
                val rank = mergeRanks[pair] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            val target = bestPair ?: break
            val merged = ArrayList<String>(word.size)
            var i = 0
            while (i < word.size) {
                if (i < word.size - 1 && word[i] == target.first && word[i + 1] == target.second) {
                    merged.add(target.first + target.second)
                    i += 2
                } else {
                    merged.add(word[i])
                    i += 1
                }
            }
            word = merged
        }
        return word
    }

    companion object {
        private val TOKEN_SPLIT_REGEX = Regex("\\s+\\S+|\\S+|\\s+")

        fun fromJsonString(rawJson: String): SmolLm2BpeTokenizer? = runCatching {
            val root = JSONObject(rawJson)
            val modelObj = root.getJSONObject("model")
            val vocabObj = modelObj.getJSONObject("vocab")
            val vocab = HashMap<String, Int>(vocabObj.length())
            var maxId = 0
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = vocabObj.getInt(k)
                vocab[k] = id
                if (id > maxId) maxId = id
            }

            val addedMap = HashMap<String, Int>()
            val addedArr = root.optJSONArray("added_tokens") ?: JSONArray()
            for (i in 0 until addedArr.length()) {
                val item = addedArr.optJSONObject(i) ?: continue
                val content = item.optString("content")
                val id = item.optInt("id", -1)
                if (content.isNotEmpty() && id >= 0) {
                    addedMap[content] = id
                    if (id > maxId) maxId = id
                }
            }

            val idToToken = Array(maxId + 1) { "" }
            vocab.forEach { (tok, id) -> if (id in idToToken.indices) idToToken[id] = tok }
            addedMap.forEach { (tok, id) -> if (id in idToToken.indices) idToToken[id] = tok }

            val mergesArr = modelObj.optJSONArray("merges") ?: JSONArray()
            val merges = HashMap<Pair<String, String>, Int>(mergesArr.length())
            for (i in 0 until mergesArr.length()) {
                val entry = mergesArr.opt(i)
                when (entry) {
                    is String -> {
                        val sp = entry.indexOf(' ')
                        if (sp > 0 && sp < entry.length - 1) {
                            merges[entry.substring(0, sp) to entry.substring(sp + 1)] = i
                        }
                    }
                    is JSONArray -> {
                        if (entry.length() >= 2) {
                            merges[entry.getString(0) to entry.getString(1)] = i
                        }
                    }
                }
            }

            SmolLm2BpeTokenizer(
                vocab = vocab,
                idToToken = idToToken,
                mergeRanks = merges,
                addedTokens = addedMap,
                imStartId = addedMap["<|im_start|>"] ?: vocab["<|im_start|>"],
                imEndId = addedMap["<|im_end|>"] ?: vocab["<|im_end|>"],
                eosId = addedMap["<|endoftext|>"] ?: vocab["<|endoftext|>"],
            )
        }.getOrNull()

        fun fromFile(file: File): SmolLm2BpeTokenizer? {
            if (!file.isFile || file.length() <= 0L) return null
            return runCatching { fromJsonString(file.readText(Charsets.UTF_8)) }.getOrNull()
        }

        private fun buildByteToUnicodeMap(): Map<Int, Char> {
            val bs = ArrayList<Int>(256)
            for (b in 33..126) bs.add(b)
            for (b in 161..172) bs.add(b)
            for (b in 174..255) bs.add(b)
            val cs = ArrayList<Int>(bs)
            var n = 0
            for (b in 0..255) {
                if (b !in bs) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }
            val map = HashMap<Int, Char>(256)
            for (i in bs.indices) {
                map[bs[i]] = cs[i].toChar()
            }
            return map
        }
    }
}

/**
 * Production ONNX Runtime engine for `smollm2_135m_instruct_int8.onnx` + `smollm2_135m_tokenizer.json`.
 *
 * Designed for mobile RAM/CPU discipline:
 * - Disables ORT CPU arena allocator & memory pattern retention to keep native heap bounded.
 * - Disables intra-op thread spinning (`allow_spinning = 0`) to preserve battery and audio threads.
 * - Dynamically adapts thread count when AutoMix is active so models coexist without eviction.
 * - Reuses native KV-cache (`past_key_values.*` -> `present.*`) across decode steps and closes all
 *   intermediate `OrtSession.Result` objects deterministically.
 */
internal class OnnxSmolLm2Engine(
    private val context: Context,
    private val scheduler: AurelisUnifiedIntelligenceScheduler = AurelisUnifiedIntelligence.scheduler,
) : FunctionGemmaEngine {

    companion object {
        private const val TAG = "OnnxSmolLm2Engine"
        private const val MAX_NEW_TOKENS = 40
        private const val MAX_PROMPT_TOKENS = 192
        private const val DEFAULT_KV_HEADS = 3L
        private const val DEFAULT_HEAD_DIM = 64L
        private const val TOKENIZER_FILE = "smollm2_135m_tokenizer.json"
        private const val SYSTEM_PROMPT =
            "You are Aurelis Unified Intelligence 2.0 router. " +
                "Respond ONLY with a single JSON object {\"tool\":\"<name>\",\"args\":{...}} " +
                "from: playback_control, autoplay_select_next, automix_plan_transition, " +
                "provider_route_action, music_search, recommend_tracks, eq_apply_preset, " +
                "preferences_update."
    }

    private val lock = Any()
    @Volatile private var session: OrtSession? = null
    @Volatile private var tokenizer: SmolLm2BpeTokenizer? = null
    @Volatile private var sessionThreads: Int = 0
    @Volatile override var activeBackend: String = "UNLOADED"
        private set

    override val isLoaded: Boolean
        get() = session != null && tokenizer != null

    fun warmUp(): Boolean = ensureInitialized() != null

    private fun resolveModelFile(): File? {
        val local = Aui2ModelCatalog.localFile(context, Aui2ModelId.SMOLLM2_135M_INSTRUCT)
        if (local.isFile && local.length() > 0L) return local
        return Aui2ModelCatalog.ensureLocalFile(context, Aui2ModelId.SMOLLM2_135M_INSTRUCT)
    }

    private fun resolveTokenizerFile(): File? {
        val local = File(Aui2ModelCatalog.localStorageDir(context), TOKENIZER_FILE)
        if (local.isFile && local.length() > 0L) return local
        return null
    }

    private fun desiredThreads(): Int = when {
        scheduler.isAutoMixActive() -> 1
        scheduler.currentThermalTier() == AurelisUnifiedIntelligenceScheduler.ThermalTier.MODERATE -> 1
        else -> 2
    }

    private fun ensureInitialized(): Pair<OrtSession, SmolLm2BpeTokenizer>? {
        if (Aui2RuntimeState.isArm32Locked) {
            activeBackend = "UNAVAILABLE_32BIT"
            Aui2BrainRuntimeTelemetry.update {
                it.copy(
                    state = Aui2BrainExecutionState.ARM32_UNSUPPORTED,
                    backend = activeBackend,
                    modelLoaded = false,
                    tokenizerLoaded = false,
                    activeThreads = 0,
                )
            }
            return null
        }

        val currentSession = session
        val currentTok = tokenizer
        if (currentSession != null && currentTok != null) {
            return currentSession to currentTok
        }

        synchronized(lock) {
            val s = session
            val t = tokenizer
            if (s != null && t != null) return s to t

            val modelFile = resolveModelFile()
            val tokFile = resolveTokenizerFile()
            if (modelFile == null || !modelFile.name.endsWith(".onnx", ignoreCase = true) || tokFile == null) {
                activeBackend = "NOT_DOWNLOADED"
                Aui2BrainRuntimeTelemetry.update {
                    it.copy(
                        state = Aui2BrainExecutionState.NOT_DOWNLOADED,
                        backend = activeBackend,
                        modelLoaded = false,
                        tokenizerLoaded = tokFile != null,
                        activeThreads = 0,
                        detail = if (modelFile == null) "model_missing" else "tokenizer_missing",
                    )
                }
                return null
            }

            Aui2BrainRuntimeTelemetry.update {
                it.copy(
                    state = Aui2BrainExecutionState.LOADING,
                    backend = "ONNX_CPU",
                    detail = "initializing_session",
                )
            }

            return try {
                val loadedTok = SmolLm2BpeTokenizer.fromFile(tokFile)
                    ?: throw IllegalStateException("Failed to parse $TOKENIZER_FILE")
                val threads = desiredThreads()
                val env = OrtEnvironment.getEnvironment()
                val createdSession = OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(threads)
                    options.setInterOpNumThreads(1)
                    options.addConfigEntry("session.intra_op.allow_spinning", "0")
                    options.setCPUArenaAllocator(false)
                    options.setMemoryPatternOptimization(false)
                    options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    env.createSession(modelFile.absolutePath, options)
                }
                session = createdSession
                tokenizer = loadedTok
                sessionThreads = threads
                activeBackend = "ONNX_CPU"
                Aui2BrainRuntimeTelemetry.update {
                    it.copy(
                        state = if (scheduler.isAutoMixActive()) {
                            Aui2BrainExecutionState.THROTTLED_AUTOMIX
                        } else {
                            Aui2BrainExecutionState.READY_IDLE
                        },
                        backend = activeBackend,
                        modelLoaded = true,
                        tokenizerLoaded = true,
                        activeThreads = threads,
                        detail = "ready",
                    )
                }
                Log.i(TAG, "SmolLM2-135M ONNX session ready (threads=$threads)")
                createdSession to loadedTok
            } catch (error: Throwable) {
                Log.w(TAG, "Failed to initialize SmolLM2-135M ONNX runtime", error)
                activeBackend = "ERROR"
                Aui2BrainRuntimeTelemetry.update {
                    it.copy(
                        state = Aui2BrainExecutionState.ERROR,
                        backend = activeBackend,
                        modelLoaded = false,
                        tokenizerLoaded = false,
                        activeThreads = 0,
                        detail = error.message?.take(120) ?: error.javaClass.simpleName,
                    )
                }
                null
            }
        }
    }

    override suspend fun inferToolCall(prompt: String): RawModelToolResponse? {
        val (ortSession, tok) = ensureInitialized() ?: return null
        val startedNanos = System.nanoTime()
        val autoMixThrottled = scheduler.isAutoMixActive()
        Aui2BrainRuntimeTelemetry.update {
            it.copy(
                state = if (autoMixThrottled) Aui2BrainExecutionState.THROTTLED_AUTOMIX else Aui2BrainExecutionState.RUNNING,
                backend = activeBackend,
                activeThreads = sessionThreads,
                detail = if (autoMixThrottled) "running_automix_coexist" else "running",
            )
        }

        return try {
            val generatedJson = synchronized(lock) {
                runGreedyDecode(ortSession, tok, prompt)
            }
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
            Aui2BrainRuntimeTelemetry.update {
                it.copy(
                    state = if (scheduler.isAutoMixActive()) {
                        Aui2BrainExecutionState.THROTTLED_AUTOMIX
                    } else {
                        Aui2BrainExecutionState.READY_IDLE
                    },
                    lastLatencyMs = elapsedMs,
                    totalInferences = it.totalInferences + 1L,
                    detail = if (generatedJson != null) "ok" else "empty_output",
                )
            }
            generatedJson?.let { parseJsonToolResponse(it, activeBackend) }
        } catch (error: Throwable) {
            Log.w(TAG, "SmolLM2-135M ONNX inference failed", error)
            Aui2BrainRuntimeTelemetry.update {
                it.copy(
                    state = Aui2BrainExecutionState.ERROR,
                    detail = error.message?.take(120) ?: error.javaClass.simpleName,
                )
            }
            null
        }
    }

    private fun runGreedyDecode(
        ortSession: OrtSession,
        tok: SmolLm2BpeTokenizer,
        userPrompt: String,
    ): String? {
        val env = OrtEnvironment.getEnvironment()
        val rawPromptIds = tok.encodeChatPrompt(SYSTEM_PROMPT, userPrompt)
        if (rawPromptIds.isEmpty()) return null
        val promptIds = if (rawPromptIds.size > MAX_PROMPT_TOKENS) {
            rawPromptIds.copyOfRange(rawPromptIds.size - MAX_PROMPT_TOKENS, rawPromptIds.size)
        } else {
            rawPromptIds
        }

        val inputNames = ortSession.inputNames
        val needsPositionIds = "position_ids" in inputNames
        val pastNames = inputNames.filter { it.startsWith("past_key_values.") }.sorted()
        val hasKvCache = pastNames.isNotEmpty()

        val generatedIds = ArrayList<Int>(MAX_NEW_TOKENS)
        val decodedPrefix = "{\"tool\":\""
        var totalSeqLen = 0
        var prevResult: OrtSession.Result? = null

        try {
            var currentStepIds = promptIds
            for (step in 0 until MAX_NEW_TOKENS) {
                val stepLen = currentStepIds.size
                totalSeqLen += stepLen

                val inputs = LinkedHashMap<String, OnnxTensor>(inputNames.size)
                val stepOwnedTensors = ArrayList<OnnxTensor>(inputNames.size)

                try {
                    val inputIdsTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(currentStepIds),
                        longArrayOf(1L, stepLen.toLong()),
                    )
                    inputs["input_ids"] = inputIdsTensor
                    stepOwnedTensors.add(inputIdsTensor)

                    if ("attention_mask" in inputNames) {
                        val mask = LongArray(totalSeqLen) { 1L }
                        val maskTensor = OnnxTensor.createTensor(
                            env,
                            LongBuffer.wrap(mask),
                            longArrayOf(1L, totalSeqLen.toLong()),
                        )
                        inputs["attention_mask"] = maskTensor
                        stepOwnedTensors.add(maskTensor)
                    }

                    if (needsPositionIds) {
                        val posStart = (totalSeqLen - stepLen).toLong()
                        val pos = LongArray(stepLen) { idx -> posStart + idx.toLong() }
                        val posTensor = OnnxTensor.createTensor(
                            env,
                            LongBuffer.wrap(pos),
                            longArrayOf(1L, stepLen.toLong()),
                        )
                        inputs["position_ids"] = posTensor
                        stepOwnedTensors.add(posTensor)
                    }

                    if (hasKvCache) {
                        if (prevResult == null) {
                            for (pastName in pastNames) {
                                val info = ortSession.inputInfo[pastName]?.info as? TensorInfo
                                val kvHeads = info?.shape?.getOrNull(1)?.takeIf { it > 0L } ?: DEFAULT_KV_HEADS
                                val headDim = info?.shape?.getOrNull(3)?.takeIf { it > 0L } ?: DEFAULT_HEAD_DIM
                                val emptyTensor = OnnxTensor.createTensor(
                                    env,
                                    FloatBuffer.wrap(FloatArray(0)),
                                    longArrayOf(1L, kvHeads, 0L, headDim),
                                )
                                inputs[pastName] = emptyTensor
                                stepOwnedTensors.add(emptyTensor)
                            }
                        } else {
                            for (pastName in pastNames) {
                                val presentName = pastName.replaceFirst("past_key_values.", "present.")
                                val presentTensor = prevResult.get(presentName).orElse(null) as? OnnxTensor
                                    ?: return null
                                inputs[pastName] = presentTensor
                            }
                        }
                    }

                    val nextResult = ortSession.run(inputs)
                    val nextTokenId = argmaxLastLogit(nextResult)
                    prevResult?.close()
                    prevResult = if (hasKvCache) nextResult else {
                        nextResult.close()
                        null
                    }

                    if (nextTokenId == null || tok.isStopToken(nextTokenId)) break
                    generatedIds.add(nextTokenId)

                    val candidate = decodedPrefix + tok.decode(generatedIds)
                    if (hasBalancedJsonObject(candidate)) {
                        return candidate
                    }

                    currentStepIds = if (hasKvCache) {
                        longArrayOf(nextTokenId.toLong())
                    } else {
                        val extended = LongArray(promptIds.size + generatedIds.size)
                        System.arraycopy(promptIds, 0, extended, 0, promptIds.size)
                        for (i in generatedIds.indices) {
                            extended[promptIds.size + i] = generatedIds[i].toLong()
                        }
                        totalSeqLen = 0
                        extended
                    }
                } finally {
                    stepOwnedTensors.forEach { runCatching { it.close() } }
                }
            }
        } finally {
            runCatching { prevResult?.close() }
        }

        if (generatedIds.isEmpty()) return null
        return decodedPrefix + tok.decode(generatedIds)
    }

    private fun argmaxLastLogit(result: OrtSession.Result): Int? {
        val raw = result.get("logits").orElse(null)?.value ?: return null
        val batch = (raw as? Array<*>)?.firstOrNull() as? Array<*> ?: return null
        val lastRow = batch.lastOrNull() as? FloatArray ?: return null
        if (lastRow.isEmpty()) return null
        var bestIdx = 0
        var bestVal = Float.NEGATIVE_INFINITY
        for (i in lastRow.indices) {
            val v = lastRow[i]
            if (v > bestVal) {
                bestVal = v
                bestIdx = i
            }
        }
        return bestIdx
    }

    override fun close() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
            tokenizer = null
            sessionThreads = 0
            activeBackend = "UNLOADED"
            Aui2BrainRuntimeTelemetry.update {
                it.copy(
                    state = Aui2BrainExecutionState.READY_IDLE,
                    backend = "UNLOADED",
                    modelLoaded = false,
                    tokenizerLoaded = false,
                    activeThreads = 0,
                    detail = "closed",
                )
            }
        }
    }

    internal fun hasBalancedJsonObject(text: String): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        var started = false
        for (ch in text) {
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> {
                    depth++
                    started = true
                }
                '}' -> {
                    depth--
                    if (started && depth == 0) return true
                }
            }
        }
        return false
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
