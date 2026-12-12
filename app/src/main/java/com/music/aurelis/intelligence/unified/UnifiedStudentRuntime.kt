// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.os.Looper
import android.util.Log
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Offline ONNX host for the distilled single-brain student graph (Phase 3+).
 *
 * Strictly enforces:
 * - SHA-256 verification before session creation
 * - Shared compute budget (<= 4 threads, <= 2 during active playback)
 * - No execution on main thread
 * - READY only after a real warmup inference validates finite outputs and promoted == true
 *
 * Until a verified, promoted student model passes Phase 6 equivalence gates, this runtime
 * remains cleanly in [UnifiedStudentStage.NOT_INSTALLED] so callers use the verified approved
 * models and wrapped ASI without overhead or fabricated metrics.
 */
internal object UnifiedStudentRuntime {
    private const val TAG = "AurelisUnifiedBrain"
    private const val STORAGE_DIR = "aurelis-unified"
    private const val MANIFEST_FILE = "manifest.json"
    private const val MAX_MODEL_BYTES = 160L * 1024L * 1024L
    private const val CACHE_CAPACITY = 64

    private const val INPUT_ACOUSTIC = "acoustic_in"
    private const val INPUT_PROVIDER = "provider_in"
    private const val OUTPUT_EMBEDDING = "embedding_out"
    private const val OUTPUT_EQ = "eq_out"
    private const val OUTPUT_PROVIDER = "provider_score_out"

    internal class InferenceOutput(
        val embedding: FloatArray,
        val eqGainsDb: FloatArray,
        val providerScore: Float,
    ) {
        fun deepCopy(): InferenceOutput = InferenceOutput(
            embedding = embedding.copyOf(),
            eqGainsDb = eqGainsDb.copyOf(),
            providerScore = providerScore,
        )
    }

    private val lock = ReentrantLock()
    private val mutableState = MutableStateFlow(UnifiedStudentSnapshot())
    val state = mutableState.asStateFlow()

    private var verifiedModelFile: File? = null
    private var verifiedModelLastModified: Long = 0L
    private var activeManifest: UnifiedStudentManifest? = null
    private var activeSession: OrtSession? = null
    private var activeThreads: Int = 0
    private val cacheHits = AtomicLong(0L)
    private val cacheMisses = AtomicLong(0L)

    private val cacheLock = Any()
    private val resultCache = object : LinkedHashMap<String, InferenceOutput>(CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, InferenceOutput>?): Boolean =
            size > CACHE_CAPACITY
    }

    /** Verifies and warms up a local distilled student artifact if present in app-private storage. */
    suspend fun refresh(context: Context): UnifiedStudentSnapshot = withContext(Dispatchers.IO) {
        if (!AppSettings.intelligenceEnabled.value) {
            lock.lock()
            try {
                closeLocked()
            } finally {
                lock.unlock()
            }
            mutableState.value = UnifiedStudentSnapshot(stage = UnifiedStudentStage.DEFERRED)
            return@withContext mutableState.value
        }
        val directory = File(context.applicationContext.noBackupFilesDir, STORAGE_DIR)
        val manifestFile = File(directory, MANIFEST_FILE)
        if (!manifestFile.isFile) {
            lock.lock()
            try {
                closeLocked()
            } finally {
                lock.unlock()
            }
            mutableState.value = UnifiedStudentSnapshot(stage = UnifiedStudentStage.NOT_INSTALLED)
            return@withContext mutableState.value
        }

        lock.lock()
        try {
            mutableState.value = UnifiedStudentSnapshot(stage = UnifiedStudentStage.VERIFYING)
            val manifest = parseManifest(manifestFile)
            val modelFile = File(directory, manifest.modelFile)
            require(modelFile.name == manifest.modelFile && modelFile.parentFile == directory) {
                "Unified student model path escapes private storage"
            }
            if (!modelFile.isFile || modelFile.length() !in 1L..MAX_MODEL_BYTES ||
                modelFile.length() != manifest.bytes || sha256(modelFile) != manifest.sha256
            ) {
                closeLocked()
                mutableState.value = UnifiedStudentSnapshot(
                    stage = UnifiedStudentStage.FAILED,
                    version = manifest.version,
                    precision = manifest.precision,
                    promoted = manifest.promoted,
                    failureType = "ChecksumOrSizeMismatch",
                )
                return@withContext mutableState.value
            }

            mutableState.value = UnifiedStudentSnapshot(
                stage = UnifiedStudentStage.INITIALIZING,
                version = manifest.version,
                precision = manifest.precision,
                promoted = manifest.promoted,
            )

            if (Aui2RuntimeState.isArm32Locked) {
                closeLocked()
                mutableState.value = UnifiedStudentSnapshot(stage = UnifiedStudentStage.NOT_INSTALLED)
                return@withContext mutableState.value
            }
            val threads = IntelligenceComputeBudget.workerLimit().coerceIn(1, IntelligenceComputeBudget.MAX_THREADS)
            if (!reserveBudget(threads)) {
                mutableState.value = UnifiedStudentSnapshot(
                    stage = UnifiedStudentStage.DEFERRED,
                    version = manifest.version,
                    precision = manifest.precision,
                    promoted = manifest.promoted,
                )
                return@withContext mutableState.value
            }

            var opened: OrtSession? = null
            try {
                val environment = OrtEnvironment.getEnvironment()
                val session = openOptimizedSession(environment, modelFile, threads)
                opened = session
                validateContract(session, manifest)

                mutableState.value = UnifiedStudentSnapshot(
                    stage = UnifiedStudentStage.WARMING_UP,
                    version = manifest.version,
                    precision = manifest.precision,
                    sessionCreated = true,
                    promoted = manifest.promoted,
                    activeThreads = threads,
                )

                val startedNanos = System.nanoTime()
                val warmup = runSession(
                    environment = environment,
                    session = session,
                    manifest = manifest,
                    acoustic = FloatArray(manifest.embeddingDim) { idx -> if (idx % 2 == 0) 0.0625f else -0.0625f },
                    provider = FloatArray(manifest.providerFeatures) { 0.5f },
                )
                val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
                check(warmup != null) { "Unified student warmup returned invalid tensors" }

                closeSessionOnlyLocked()
                verifiedModelFile = modelFile
                verifiedModelLastModified = modelFile.lastModified()
                activeSession = session
                activeManifest = manifest
                activeThreads = threads
                opened = null

                mutableState.value = UnifiedStudentSnapshot(
                    stage = if (manifest.promoted) UnifiedStudentStage.READY else UnifiedStudentStage.DEGRADED,
                    version = manifest.version,
                    precision = manifest.precision,
                    sessionCreated = true,
                    inferenceReady = true,
                    promoted = manifest.promoted,
                    activeThreads = threads,
                    cacheHits = cacheHits.get(),
                    cacheMisses = cacheMisses.get(),
                    lastInferenceMs = System.currentTimeMillis(),
                    lastLatencyMs = elapsedMs,
                )
            } finally {
                try {
                    opened?.close()
                } catch (_: OrtException) {
                    Log.w(TAG, "Failed closing unowned unified student session")
                } finally {
                    IntelligenceComputeBudget.release(threads)
                }
            }
        } catch (error: Exception) {
            closeLocked()
            Log.w(TAG, "Unified student refresh failed", error)
            mutableState.value = UnifiedStudentSnapshot(
                stage = UnifiedStudentStage.FAILED,
                failureType = error.javaClass.simpleName,
            )
        } catch (error: LinkageError) {
            closeLocked()
            Log.w(TAG, "Unified student native runtime unavailable", error)
            mutableState.value = UnifiedStudentSnapshot(
                stage = UnifiedStudentStage.FAILED,
                failureType = error.javaClass.simpleName,
            )
        } finally {
            lock.unlock()
        }
        mutableState.value
    }

    /** Runs offline inference on the verified, promoted student model if ready and off the main thread. */
    fun infer(
        cacheKey: String?,
        acoustic: FloatArray,
        provider: FloatArray,
    ): UnifiedDecision<InferenceOutput>? = executeInference(
        cacheKey = cacheKey,
        acoustic = acoustic,
        provider = provider,
        allowUnpromotedShadow = false,
    )

    /**
     * Runs offline shadow inference for parity verification even when promoted == false (DEGRADED).
     * Never used to override production decisions.
     */
    fun shadowInfer(
        acoustic: FloatArray,
        provider: FloatArray,
    ): UnifiedDecision<InferenceOutput>? = executeInference(
        cacheKey = null,
        acoustic = acoustic,
        provider = provider,
        allowUnpromotedShadow = true,
    )

    private fun executeInference(
        cacheKey: String?,
        acoustic: FloatArray,
        provider: FloatArray,
        allowUnpromotedShadow: Boolean,
    ): UnifiedDecision<InferenceOutput>? {
        if (!AppSettings.intelligenceEnabled.value) return null
        val snapshot = mutableState.value
        val eligible = if (allowUnpromotedShadow) snapshot.canRunShadowParity else snapshot.canServeProduction
        if (!eligible) return null

        if (cacheKey != null) {
            synchronized(cacheLock) {
                resultCache[cacheKey]?.let { cached ->
                    val hits = cacheHits.incrementAndGet()
                    mutableState.value = mutableState.value.copy(cacheHits = hits)
                    return UnifiedDecision(
                        value = cached.deepCopy(),
                        path = UnifiedExecutionPath.UNIFIED_NEURAL,
                        latencyMs = 0.0,
                        detail = "cache_hit",
                    )
                }
            }
        }

        if (Aui2RuntimeState.isArm32Locked) return null
        val mainLooper = Looper.getMainLooper()
        if (mainLooper != null && Looper.myLooper() == mainLooper) return null
        if (cacheKey != null) cacheMisses.incrementAndGet()

        if (!lock.tryLock()) return null
        try {
            val manifest = activeManifest ?: return null
            if (acoustic.size != manifest.embeddingDim || acoustic.any { !it.isFinite() }) return null
            if (provider.size != manifest.providerFeatures || provider.any { !it.isFinite() }) return null

            val targetThreads = IntelligenceComputeBudget.workerLimit().coerceIn(1, IntelligenceComputeBudget.MAX_THREADS)
            if (!reserveBudget(targetThreads)) return null
            return try {
                val environment = OrtEnvironment.getEnvironment()
                val session = ensureLazySessionLocked(environment, manifest, targetThreads) ?: return null
                val started = System.nanoTime()
                val output = runSession(environment, session, manifest, acoustic, provider) ?: return null
                val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
                if (cacheKey != null) {
                    synchronized(cacheLock) {
                        resultCache[cacheKey] = output.deepCopy()
                    }
                }
                mutableState.value = mutableState.value.copy(
                    sessionCreated = true,
                    activeThreads = activeThreads,
                    cacheHits = cacheHits.get(),
                    cacheMisses = cacheMisses.get(),
                    lastInferenceMs = System.currentTimeMillis(),
                    lastLatencyMs = elapsedMs,
                )
                UnifiedDecision(
                    value = output,
                    path = UnifiedExecutionPath.UNIFIED_NEURAL,
                    latencyMs = elapsedMs,
                )
            } finally {
                IntelligenceComputeBudget.release(targetThreads)
            }
        } catch (error: OrtException) {
            Log.w(TAG, "Unified student inference failed", error)
            return null
        } catch (error: LinkageError) {
            Log.w(TAG, "Unified student native inference failed", error)
            return null
        } catch (error: IOException) {
            Log.w(TAG, "Unified student lazy reload I/O failed", error)
            return null
        } finally {
            lock.unlock()
        }
    }

    /** Releases native ONNX sessions while idle to reclaim native RAM; verified metadata remains for lazy reload. */
    fun releaseIdle() {
        if (!lock.tryLock()) return
        try {
            closeSessionOnlyLocked()
            val current = mutableState.value
            if (current.activeThreads != 0) {
                mutableState.value = current.copy(activeThreads = 0)
            }
        } finally {
            lock.unlock()
        }
    }

    private fun openOptimizedSession(
        environment: OrtEnvironment,
        modelFile: File,
        threads: Int,
    ): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        options.setIntraOpNumThreads(threads)
        options.setInterOpNumThreads(1)
        options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        options.setCPUArenaAllocator(false)
        options.setMemoryPatternOptimization(false)
        environment.createSession(modelFile.absolutePath, options)
    }

    private fun ensureLazySessionLocked(
        environment: OrtEnvironment,
        manifest: UnifiedStudentManifest,
        targetThreads: Int,
    ): OrtSession? {
        val current = activeSession
        if (current != null && activeThreads <= targetThreads) return current
        val modelFile = verifiedModelFile?.takeIf { it.isFile && it.length() == manifest.bytes } ?: return null
        if (modelFile.lastModified() != verifiedModelLastModified && sha256(modelFile) != manifest.sha256) {
            closeLocked()
            return null
        }
        closeSessionOnlyLocked()
        val reopened = openOptimizedSession(environment, modelFile, targetThreads)
        validateContract(reopened, manifest)
        activeSession = reopened
        activeThreads = targetThreads
        verifiedModelLastModified = modelFile.lastModified()
        return reopened
    }

    private fun closeSessionOnlyLocked() {
        try {
            activeSession?.close()
        } catch (_: OrtException) {
            Log.w(TAG, "Failed closing unified student session")
        } finally {
            activeSession = null
            activeThreads = 0
        }
    }

    private fun closeLocked() {
        closeSessionOnlyLocked()
        verifiedModelFile = null
        verifiedModelLastModified = 0L
        activeManifest = null
        synchronized(cacheLock) { resultCache.clear() }
    }

    private fun reserveBudget(threads: Int): Boolean {
        if (IntelligenceComputeBudget.reserveExactly(threads)) return true
        return AndroidFusionCore.yieldPreemptibleWork() && IntelligenceComputeBudget.reserveExactly(threads)
    }

    private fun validateContract(session: OrtSession, manifest: UnifiedStudentManifest) {
        check(session.inputNames == setOf(INPUT_ACOUSTIC, INPUT_PROVIDER)) {
            "Unexpected unified student inputs"
        }
        check(session.outputNames == setOf(OUTPUT_EMBEDDING, OUTPUT_EQ, OUTPUT_PROVIDER)) {
            "Unexpected unified student outputs"
        }
        checkFloatRow(session.inputInfo[INPUT_ACOUSTIC]?.info as? TensorInfo, manifest.embeddingDim)
        checkFloatRow(session.inputInfo[INPUT_PROVIDER]?.info as? TensorInfo, manifest.providerFeatures)
        checkFloatRow(session.outputInfo[OUTPUT_EMBEDDING]?.info as? TensorInfo, manifest.embeddingDim)
        checkFloatRow(session.outputInfo[OUTPUT_EQ]?.info as? TensorInfo, manifest.eqBands)
        checkFloatRow(session.outputInfo[OUTPUT_PROVIDER]?.info as? TensorInfo, 1)
    }

    private fun checkFloatRow(info: TensorInfo?, width: Int) {
        check(info?.type == OnnxJavaType.FLOAT && info.shape.contentEquals(longArrayOf(1L, width.toLong()))) {
            "Unified student tensor shape mismatch (expected [1, $width])"
        }
    }

    private fun runSession(
        environment: OrtEnvironment,
        session: OrtSession,
        manifest: UnifiedStudentManifest,
        acoustic: FloatArray,
        provider: FloatArray,
    ): InferenceOutput? {
        return OnnxTensor.createTensor(
            environment,
            FloatBuffer.wrap(acoustic),
            longArrayOf(1L, manifest.embeddingDim.toLong()),
        ).use { acousticTensor ->
            OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(provider),
                longArrayOf(1L, manifest.providerFeatures.toLong()),
            ).use { providerTensor ->
                session.run(
                    mapOf(INPUT_ACOUSTIC to acousticTensor, INPUT_PROVIDER to providerTensor),
                ).use { result ->
                    val embedding = readFloatRow(result, OUTPUT_EMBEDDING, manifest.embeddingDim) ?: return null
                    val eq = readFloatRow(result, OUTPUT_EQ, manifest.eqBands) ?: return null
                    val scoreRow = readFloatRow(result, OUTPUT_PROVIDER, 1) ?: return null
                    InferenceOutput(
                        embedding = embedding.copyOf(),
                        eqGainsDb = FloatArray(eq.size) { idx -> eq[idx].coerceIn(-6f, 6f) },
                        providerScore = scoreRow[0],
                    )
                }
            }
        }
    }

    private fun readFloatRow(result: OrtSession.Result, name: String, width: Int): FloatArray? {
        val row = (result.get(name).orElse(null)?.value as? Array<*>)?.singleOrNull() as? FloatArray
        return row?.takeIf { it.size == width && it.all(Float::isFinite) }
    }

    private fun parseManifest(file: File): UnifiedStudentManifest {
        val json = Json.parseToJsonElement(file.readText()).jsonObject
        val precision = when (json.getValue("precision").jsonPrimitive.content.uppercase()) {
            "INT8" -> UnifiedPrecision.INT8
            "FP32" -> UnifiedPrecision.FP32
            else -> throw IllegalArgumentException("Unsupported unified student precision")
        }
        return UnifiedStudentManifest(
            version = json.getValue("version").jsonPrimitive.content,
            precision = precision,
            modelFile = json.getValue("file").jsonPrimitive.content,
            sha256 = json.getValue("sha256").jsonPrimitive.content.lowercase(),
            bytes = json.getValue("bytes").jsonPrimitive.long,
            embeddingDim = json["embedding_dim"]?.jsonPrimitive?.int ?: 256,
            eqBands = json["eq_bands"]?.jsonPrimitive?.int ?: 7,
            providerFeatures = json["provider_features"]?.jsonPrimitive?.int ?: 64,
            promoted = json["promoted"]?.jsonPrimitive?.boolean ?: false,
        )
    }

    @Throws(IOException::class)
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
