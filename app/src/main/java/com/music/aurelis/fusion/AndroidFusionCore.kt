// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import ai.onnxruntime.OrtEnvironment
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.util.concurrent.TimeoutException
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligenceMemory
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import com.music.aurelis.intelligence.IntelligenceWorker
import java.io.File
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Offline installation and on-demand inference for local music. ASI has its own state and entry points. */
internal object AndroidFusionCore {
    const val ASSET = "aurelis_models/AurelisIntelligence.aip"
    const val ARCHIVE_BYTES = 152_151_410L
    const val PAYLOAD_BYTES = 232_645_151L
    const val SHA256 = "fca17685fb255607a516ba01dffcbcee278f768874ff923e13793cb73eac4979"
    private const val SUMS_SHA256 = "4478e9261ac25a9779eaf3e6977cdccde03fe81c24a44395b335f557663dc330"
    const val PARAMETERS = 55_881_316
    const val EXPERTS = 9
    internal val expectation = AipExpectation(SHA256, ARCHIVE_BYTES, PAYLOAD_BYTES, SUMS_SHA256)

    internal data class Failure(val type: String, val detail: String?) {
        constructor(error: Throwable) : this(error.javaClass.name, error.message)
    }

    internal data class State(
        val verifiedRoot: Path? = null,
        val checking: Boolean = false,
        val stage: AipInstaller.Stage? = null,
        val archiveValid: Boolean? = null,
        val failure: Failure? = null,
    ) {
        val verifiedCurrent get() = verifiedRoot?.fileName?.toString() == SHA256
        val failed get() = failure != null
    }

    internal enum class Deferred { PACKAGE, PLAYBACK, POWER, THERMAL, WORKERS, BUSY, TIMEOUT }

    internal data class OnnxState(
        val checking: Boolean = false,
        val version: String? = null,
        val sessionReady: Boolean = false,
        val initializationFailure: Failure? = null,
        val inferenceFailure: Failure? = null,
        val lastInferenceMs: Long? = null,
        val deferred: Deferred? = null,
    )

    private class Runtime(root: Path) {
        val models = ModelRuntime(root)
        val neural = NeuralCore(root, models)
        val experts = Experts(models, Features(), neural)
        val outcomes = MemoryCache<AnalysisKey, Evidence>(4L * 1024 * 1024)
    }

    private data class AnalysisKey(val audio: String, val task: Task, val language: String?)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val installation = Mutex()
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private val onnx = MutableStateFlow(OnnxState())
    val onnxState = onnx.asStateFlow()
    private val running = AtomicReference<WorkContext?>(null)
    // A process without a playback service is idle. The service supplies both
    // playback intent and its existing buffering/transition safety signal.
    private data class PlaybackActivity(val requested: Boolean, val urgent: Boolean)
    @Volatile private var playbackActivity = PlaybackActivity(false, false)
    private val readinessScheduled = AtomicBoolean(false)
    private val latestLatency = MutableStateFlow<Double?>(null)
    val latencyMs = latestLatency.asStateFlow()
    private val processing = MutableStateFlow(false)
    val isProcessing = processing.asStateFlow()
    private val successfulCalls = MutableStateFlow(0L)
    val successfulInferenceCalls = successfulCalls.asStateFlow()
    @Volatile private var runtime: Runtime? = null
    @Volatile private var retryAfter = 0L
    private var automaticRetries = 0
    @Volatile private var appContext: Context? = null
    private val lastConsult = java.util.concurrent.ConcurrentHashMap<IntelligenceWorker, Long>()
    private const val CONSULT_INTERVAL_MS = 4_000L

    fun ranker(): File? = state.value.verifiedRoot?.resolve("ranker/ranker.onnx")?.toFile()
    fun encoder(): File? = state.value.verifiedRoot?.resolve("ced/ced.onnx")?.toFile()
    fun residentParameters(): Long = runtime?.models?.residentParameters() ?: 0L

    suspend fun refresh(context: Context, verifyAgain: Boolean = false): State = withContext(Dispatchers.IO) {
        installation.withLock {
            val before = state.value
            if (!verifyAgain && (before.verifiedCurrent || SystemClock.elapsedRealtime() < retryAfter)) {
                return@withLock before
            }
            if (verifyAgain) automaticRetries = 0
            val app = context.applicationContext
            appContext = app
            val installer = AipInstaller(app.noBackupFilesDir.resolve("aurelis-intelligence").toPath())
            val expected = expectation
            var stage = AipInstaller.Stage.PRIVATE_STORAGE
            var archiveValid = before.archiveValid
            mutable.value = before.copy(checking = true, stage = stage, failure = null)
            fun failed(error: Throwable) {
                Log.w("AurelisAip", "AIP ${stage.name.lowercase()} failed", error)
                val recovered = runCatching { installer.recoverActive(expected) }.getOrElse {
                    Log.w("AurelisAip", "AIP recovery failed", it)
                    null
                }
                if (recovered != before.verifiedRoot) onnx.value = OnnxState()
                mutable.value = State(recovered, stage = stage, archiveValid = archiveValid, failure = Failure(error))
                retryAfter = SystemClock.elapsedRealtime() + 60_000L
                if (!mutable.value.verifiedCurrent && error is IOException &&
                    stage != AipInstaller.Stage.ARCHIVE && automaticRetries < 2
                ) {
                    automaticRetries++
                    val deadline = retryAfter
                    scope.launch {
                        delay(60_000L)
                        if (retryAfter == deadline) refresh(app)
                    }
                }
            }
            try {
                val verified = installer.install(expected, verifyBundled = verifyAgain, onStage = { next ->
                    if (stage == AipInstaller.Stage.ARCHIVE) archiveValid = true
                    stage = next
                    if (stage == AipInstaller.Stage.ARCHIVE) archiveValid = null
                    mutable.value = mutable.value.copy(stage = stage, archiveValid = archiveValid)
                }) { app.assets.open(ASSET) }
                if (verified != before.verifiedRoot) onnx.value = OnnxState()
                mutable.value = State(verifiedRoot = verified, archiveValid = archiveValid)
                retryAfter = 0
                automaticRetries = 0
                if (AppSettings.intelligenceEnabled.value && !isReady()) {
                    runReadinessProbe(app)
                    if (!isReady()) requestReadiness(app)
                }
            } catch (cancelled: CancellationException) {
                mutable.value = before
                throw cancelled
            } catch (error: Exception) {
                if (stage == AipInstaller.Stage.ARCHIVE && error is IllegalStateException) archiveValid = false
                failed(error)
            } catch (error: LinkageError) {
                failed(error)
            }
            state.value
        }
    }

    suspend fun checkOnnx() = withContext(Dispatchers.IO) {
        if (!state.value.verifiedCurrent) return@withContext
        onnx.update { it.copy(checking = true, initializationFailure = null) }
        try {
            val version = OrtEnvironment.getEnvironment().version
            onnx.update { it.copy(checking = false, version = version) }
        } catch (error: Exception) {
            recordOnnxFailure(error, initializing = true)
        } catch (error: LinkageError) {
            recordOnnxFailure(error, initializing = true)
        }
    }

    private fun recordOnnxFailure(error: Throwable, initializing: Boolean) {
        Log.w("AurelisAip", if (initializing) "ONNX initialization failed" else "ONNX inference failed", error)
        onnx.update {
            if (initializing) it.copy(checking = false, sessionReady = false, initializationFailure = Failure(error))
            else it.copy(inferenceFailure = Failure(error))
        }
    }

    fun playback(context: Context, requested: Boolean, urgent: Boolean = requested) {
        val previous = playbackActivity
        val next = PlaybackActivity(requested, urgent)
        if (previous == next) return
        playbackActivity = next
        val application = context.applicationContext
        if (requested || urgent) IntelligenceComputeBudget.configure(2)
        else scope.launch { updateResources(application) }
        if (urgent || (requested && !previous.requested)) {
            running.get()?.let { job -> scope.launch { job.cancel() } }
        }
        if (!urgent) requestReadiness(application)
    }

    private fun isReady(): Boolean {
        val current = onnx.value
        return current.sessionReady && current.lastInferenceMs != null &&
            current.initializationFailure == null && current.inferenceFailure == null
    }

    /** Bounded recovery on enable, successful installation, or a safe playback transition. */
    fun requestReadiness(context: Context) {
        if (!AppSettings.intelligenceEnabled.value || !state.value.verifiedCurrent ||
            playbackActivity.urgent || isReady() || !readinessScheduled.compareAndSet(false, true)
        ) return
        val app = context.applicationContext
        scope.launch {
            try {
                for (backoff in listOf(1_500L, 3_000L, 8_000L)) {
                    delay(backoff)
                    if (!AppSettings.intelligenceEnabled.value || !state.value.verifiedCurrent ||
                        playbackActivity.urgent || isReady()
                    ) break
                    if (runReadinessProbe(app)) break
                }
            } finally {
                readinessScheduled.set(false)
            }
        }
    }

    /** Actual small central-network inference, not a fabricated usage or learning event. */
    suspend fun runReadinessProbe(context: Context): Boolean = withContext(Dispatchers.Default) {
        if (!AppSettings.intelligenceEnabled.value) return@withContext false
        run(context, 5_000L, allowStablePlayback = true, countUsage = false) { engine, work ->
            val reference = FloatArray(256) { index -> if (index % 2 == 0) 0.0625f else -0.0625f }
            val assessment = engine.neural.observe(
                Task.SIMILARITY, ExpertId.RANKER, Result(Evidence.Vector(reference)), FloatArray(8), work,
            )
            check(assessment.confidence.isFinite() && assessment.attention.all { it.isFinite() } &&
                assessment.recalled.all { it.isFinite() }) { "Invalid Fusion readiness inference" }
            true
        } == true
    }

    fun updateResources(context: Context) {
        val power = context.getSystemService(PowerManager::class.java)
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        val hot = Build.VERSION.SDK_INT >= 29 && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
        val constrained = hot || power?.isPowerSaveMode == true || memory.lowMemory || manager?.isLowRamDevice == true
        val requested = when (AppSettings.intelligencePerformance.value) {
            IntelligencePerformanceMode.REDUCED -> 2
            IntelligencePerformanceMode.BALANCED -> 4
            IntelligencePerformanceMode.MAXIMUM -> 6
            IntelligencePerformanceMode.AUTO -> DeviceCapacity(
                processors = RuntimeProcessors.count(),
                heapMiB = memory.availMem / (1024 * 1024),
                hot = constrained,
            ).workers(Mode.AUTOMATIC)
        }
        IntelligenceComputeBudget.configure(if (constrained || playbackActivity.requested || playbackActivity.urgent) minOf(requested, 2) else requested)
    }

    private fun activeRuntime(root: Path): Runtime = synchronized(this) {
        runtime ?: Runtime(root).also { runtime = it }
    }

    private fun <T> run(
        context: Context, deadlineMs: Long, allowStablePlayback: Boolean = false,
        countUsage: Boolean = true, choice: (Runtime, WorkContext) -> T,
    ): T? {
        fun playbackBlocked(): Boolean {
            val current = playbackActivity
            return current.urgent || (current.requested && !allowStablePlayback)
        }
        fun defer(reason: Deferred): T? {
            onnx.update { it.copy(deferred = reason) }
            return null
        }
        val root = state.value.takeIf { it.verifiedCurrent }?.verifiedRoot ?: return defer(Deferred.PACKAGE)
        val power = context.getSystemService(PowerManager::class.java)
        if (playbackBlocked()) return defer(Deferred.PLAYBACK)
        if (allowStablePlayback && !AppSettings.intelligenceEnabled.value) return null
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
        if (memory.lowMemory) return defer(Deferred.WORKERS)
        if (power?.isPowerSaveMode == true) return defer(Deferred.POWER)
        if (Build.VERSION.SDK_INT >= 29 &&
            (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
        ) return defer(Deferred.THERMAL)
        if (IntelligenceComputeBudget.reserveUpTo(1) == 0) return defer(Deferred.WORKERS)
        var sessionOpened = false
        val work = WorkContext(
            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(deadlineMs),
            onSession = {
                sessionOpened = true
                if (state.value.verifiedRoot == root) {
                    val version = OrtEnvironment.getEnvironment().version
                    onnx.update { it.copy(version = version, sessionReady = true, initializationFailure = null) }
                }
            },
            onInference = {
                if (state.value.verifiedRoot == root) {
                    onnx.update { it.copy(lastInferenceMs = System.currentTimeMillis(), inferenceFailure = null) }
                    if (countUsage) successfulCalls.update { if (it == Long.MAX_VALUE) it else it + 1L }
                }
            },
        )
        if (!running.compareAndSet(null, work)) {
            IntelligenceComputeBudget.release(1)
            return defer(Deferred.BUSY)
        }
        try {
            if (playbackBlocked()) return defer(Deferred.PLAYBACK)
            if (allowStablePlayback && !AppSettings.intelligenceEnabled.value) return null
            if (state.value.verifiedRoot != root) return defer(Deferred.PACKAGE)
            onnx.update { it.copy(deferred = null) }
            val started = SystemClock.elapsedRealtimeNanos()
            processing.value = true
            return choice(activeRuntime(root), work).also {
                latestLatency.value = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
            }
        } catch (_: CancellationException) {
            return null
        } catch (_: TimeoutException) {
            return defer(Deferred.TIMEOUT)
        } catch (error: Exception) {
            // ONNX may surface a cancellation as an OrtException. Do not report
            // a deliberate playback interruption as a broken model.
            if (playbackBlocked()) return defer(Deferred.PLAYBACK)
            if (state.value.verifiedRoot == root) recordOnnxFailure(error, initializing = !sessionOpened)
            return null
        } catch (error: LinkageError) {
            if (state.value.verifiedRoot == root) recordOnnxFailure(error, initializing = !sessionOpened)
            return null
        } finally {
            processing.value = false
            running.compareAndSet(work, null)
            IntelligenceComputeBudget.release(1)
        }
    }

    /** Explicit offline check using the packaged graphs, with the usual playback and compute gates. */
    suspend fun runDiagnostic(context: Context): Boolean = withContext(Dispatchers.Default) {
        run(context, 15_000) { engine, work ->
            val waveform = FloatArray(160_000) { i ->
                (0.2 * kotlin.math.sin(2.0 * kotlin.math.PI * 440 * i / 16_000)).toFloat()
            }
            val embedding = engine.models.using(ExpertId.CED, work) { _, graph ->
                graph.run(0, Tensor.Floats(waveform, longArrayOf(1, 160_000))).single().data
            }
            check(embedding.size == 256)
            check(engine.experts.rank(embedding, work).size == 256)
            engine.models.using(ExpertId.EQ, work) { _, graph ->
                val gains = graph.run(0, Tensor.Floats(FloatArray(14), longArrayOf(1, 14))).single().data
                check(gains.size == 7)
            }
            true
        } == true
    }

    /** Preserve the approved ranking vector and surface the new engine's assessment separately. */
    fun observeApproved(context: Context, vector: FloatArray) {
        if (playbackActivity.urgent || !AppSettings.intelligenceEnabled.value ||
            vector.size != 256 || vector.any { !it.isFinite() }
        ) return
        val app = context.applicationContext
        val snapshot = vector.copyOf()
        scope.launch {
            run(app, 2_000L, allowStablePlayback = true) { engine, work ->
                val result = Result(Evidence.Vector(snapshot))
                engine.neural.observe(Task.SIMILARITY, ExpertId.RANKER, result, FloatArray(8), work)
            }
        }
    }

    /**
     * Called by every decision lane (Home, Search, AutoPlay, AutoMix, Lyrics, Discovery, Library).
     * Feeds Fusion Core the approved acoustic vector of the track the listener most recently
     * played. That is real on-device evidence, so a use is counted only when inference succeeds.
     * Lanes keep their own fallback; nothing happens without a vector, a ready package or while
     * playback needs the CPU. Throttled per lane so a busy lane cannot flood the runtime.
     */
    internal fun consult(worker: IntelligenceWorker) {
        val app = appContext ?: return
        if (worker == IntelligenceWorker.CORE || worker == IntelligenceWorker.AUDIO ||
            worker == IntelligenceWorker.LEARNING || playbackActivity.urgent ||
            !AppSettings.intelligenceEnabled.value || !state.value.verifiedCurrent
        ) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastConsult[worker]
        if (previous != null && now - previous < CONSULT_INTERVAL_MS) return
        lastConsult[worker] = now
        val vector = IntelligenceMemory.snapshot.value.tracks.values.asSequence()
            .filter { it.acoustic?.approvedVector?.size == 256 }
            .maxByOrNull { it.last }?.acoustic?.approvedVector?.toFloatArray() ?: return
        observeApproved(app, vector)
    }

    /** Requests are proposals. Production callers continue to own their prior fallback. */
    suspend fun analyze(
        context: Context, pcm: FloatArray, sampleRate: Int, task: Task, language: String? = null,
        experimentalWhisper: Boolean = false,
    ): Evidence? = withContext(Dispatchers.Default) {
        if (playbackActivity.requested || playbackActivity.urgent || sampleRate !in 8000..192000 || pcm.isEmpty() || pcm.size > sampleRate * 30 ||
            pcm.any { !it.isFinite() } || task == Task.SIMILARITY ||
            task == Task.TRANSCRIPTION && !experimentalWhisper
        ) return@withContext null
        val expert = when (task) {
            Task.RHYTHM -> ExpertId.BEAT
            Task.ACOUSTIC -> ExpertId.YAMNET
            Task.HARMONY -> ExpertId.PITCH
            Task.TAGS -> ExpertId.MUSICNN
            Task.EQ -> ExpertId.EQ
            Task.TRANSCRIPTION -> ExpertId.WHISPER
            Task.SIMILARITY -> return@withContext null
        }
        run(context, if (experimentalWhisper) 45_000 else 15_000) { engine, work ->
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val block = java.nio.ByteBuffer.allocate(16 * 1024)
            block.putInt(sampleRate)
            for (index in pcm.indices) {
                if (!block.hasRemaining()) {
                    work.check()
                    digest.update(block.array(), 0, block.position())
                    block.clear()
                }
                block.putFloat(pcm[index])
            }
            digest.update(block.array(), 0, block.position())
            val id = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val key = AnalysisKey(id, task, language)
            val evidence = engine.outcomes.get(key) ?: kotlin.run {
                val selected = engine.neural.route(task, expert, work)
                engine.experts.run(selected, Audio(pcm, sampleRate, id), language, work).evidence.also {
                    work.check()
                    val bytes = when (it) {
                        is Evidence.Harmony -> 1024L + it.notes.size * 64L
                        is Evidence.Transcript -> 1024L + it.text.length * 2L
                        is Evidence.Acoustic -> 2048L + it.embedding.size * 4L
                        else -> 16L * 1024
                    }
                    engine.outcomes.put(key, it, bytes)
                }
            }
            if (evidence is Evidence.Acoustic) evidence.copy(embedding = evidence.embedding.copyOf()) else evidence
        }
    }

    private object RuntimeProcessors { fun count() = java.lang.Runtime.getRuntime().availableProcessors() }
}
