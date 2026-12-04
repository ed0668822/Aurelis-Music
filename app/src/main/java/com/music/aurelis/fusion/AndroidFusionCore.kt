// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.fusion

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligencePerformanceMode
import java.io.File
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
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
    const val PARAMETERS = 55_881_316
    const val EXPERTS = 9

    internal data class State(
        val verifiedRoot: Path? = null,
        val checking: Boolean = false,
        val failed: Boolean = false,
    ) {
        val verifiedCurrent get() = verifiedRoot != null && !failed
    }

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
    private val running = AtomicReference<WorkContext?>(null)
    @Volatile private var playing = true
    private val latestLatency = MutableStateFlow<Double?>(null)
    val latencyMs = latestLatency.asStateFlow()
    private val processing = MutableStateFlow(false)
    val isProcessing = processing.asStateFlow()
    @Volatile private var runtime: Runtime? = null
    private var retryAfter = 0L

    fun ranker(): File? = state.value.verifiedRoot?.resolve("ranker/ranker.onnx")?.toFile()
    fun encoder(): File? = state.value.verifiedRoot?.resolve("ced/ced.onnx")?.toFile()
    fun residentParameters(): Long = runtime?.models?.residentParameters() ?: 0L

    suspend fun refresh(context: Context, verifyAgain: Boolean = false): State = withContext(Dispatchers.IO) {
        installation.withLock {
            val before = state.value
            if (!verifyAgain && (before.verifiedCurrent || SystemClock.elapsedRealtime() < retryAfter)) {
                return@withLock before
            }
            mutable.value = before.copy(checking = true)
            val directory = context.noBackupFilesDir.resolve("aurelis-intelligence").toPath()
            val installer = AipInstaller(directory)
            try {
                val expected = AipExpectation(SHA256, ARCHIVE_BYTES, PAYLOAD_BYTES)
                val verified = installer.install(expected) { context.assets.open(ASSET) }
                mutable.value = State(verifiedRoot = verified)
            } catch (cancelled: CancellationException) {
                mutable.value = before
                throw cancelled
            } catch (error: Exception) {
                Log.w("AurelisAip", "Local package installation failed", error)
                retryAfter = SystemClock.elapsedRealtime() + 60_000L
                mutable.value = State(verifiedRoot = runCatching { installer.recoverActive() }.getOrNull(), failed = true)
            } catch (error: LinkageError) {
                Log.w("AurelisAip", "Local package runtime unavailable", error)
                retryAfter = SystemClock.elapsedRealtime() + 60_000L
                mutable.value = State(verifiedRoot = runCatching { installer.recoverActive() }.getOrNull(), failed = true)
            }
            state.value
        }
    }

    fun playback(context: Context, requested: Boolean) {
        if (playing == requested) return
        playing = requested
        if (requested) {
            IntelligenceComputeBudget.configure(2)
            running.get()?.let { job -> scope.launch { job.cancel() } }
        } else {
            val application = context.applicationContext
            scope.launch { updateResources(application) }
        }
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
        IntelligenceComputeBudget.configure(if (constrained || playing) minOf(requested, 2) else requested)
    }

    private fun activeRuntime(root: Path): Runtime = synchronized(this) {
        runtime ?: Runtime(root).also { runtime = it }
    }

    private fun <T> run(
        context: Context, deadlineMs: Long, choice: (Runtime, WorkContext) -> T,
    ): T? {
        val root = state.value.takeIf { it.verifiedCurrent }?.verifiedRoot ?: return null
        val power = context.getSystemService(PowerManager::class.java)
        if (playing || power?.isPowerSaveMode == true ||
            Build.VERSION.SDK_INT >= 29 && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
        ) return null
        if (IntelligenceComputeBudget.reserveUpTo(1) == 0) return null
        val work = WorkContext(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(deadlineMs))
        if (!running.compareAndSet(null, work)) {
            IntelligenceComputeBudget.release(1)
            return null
        }
        try {
            if (playing || state.value.verifiedRoot != root) return null
            val started = SystemClock.elapsedRealtimeNanos()
            processing.value = true
            return choice(activeRuntime(root), work).also {
                latestLatency.value = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
            }
        } catch (_: Exception) {
            return null
        } catch (_: LinkageError) {
            return null
        } finally {
            processing.value = false
            running.compareAndSet(work, null)
            IntelligenceComputeBudget.release(1)
        }
    }

    /** Preserve the approved ranking vector and surface the new engine's assessment separately. */
    fun observeApproved(context: Context, vector: FloatArray) {
        if (playing || running.get() != null || !AppSettings.intelligenceEnabled.value || vector.size != 256) return
        val app = context.applicationContext
        scope.launch {
            run(app, 2_000) { engine, work ->
                val result = Result(Evidence.Vector(vector))
                engine.neural.observe(Task.SIMILARITY, ExpertId.RANKER, result, FloatArray(8), work)
            }
        }
    }

    /** Requests are proposals. Production callers continue to own their prior fallback. */
    suspend fun analyze(
        context: Context, pcm: FloatArray, sampleRate: Int, task: Task, language: String? = null,
        experimentalWhisper: Boolean = false,
    ): Evidence? = withContext(Dispatchers.Default) {
        if (playing || sampleRate !in 8000..192000 || pcm.isEmpty() || pcm.size > sampleRate * 30 ||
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
