// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import android.util.Log
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.unified.Aui2ModelCatalog
import com.music.aurelis.intelligence.unified.Aui2ModelId
import com.music.aurelis.intelligence.unified.Aui2RemoteModelDownloader
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import com.music.aurelis.intelligence.unified.StartupSequenceStep
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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

/** Process-wide owner for AUI 2.0 model verification and on-demand download lifecycle. */
internal object ApprovedRankingStore {
    const val VERSION = 1
    const val PARAMETERS = 156_770
    const val MAX_BYTES = 1_000_000L
    private const val TAG = "AurelisStartup"
    private val installed = MutableStateFlow(false)
    val verifiedInstallation = installed.asStateFlow()
    private val installLock = Mutex()
    private val monitorStarted = AtomicBoolean(false)
    private val activeGeneration = AtomicLong(0L)
    private val applicationStarted = AtomicBoolean(false)
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val monitorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val startup = IntelligenceStartupState()
    val startupState = startup.state
    private val sequence = MutableStateFlow(StartupSequenceStep.APPLICATION_START)
    val startupSequenceStep = sequence.asStateFlow()

    /** One process-wide owner for the verified startup and enable/disable lifecycle. */
    fun startApplication(context: Context) {
        val app = context.applicationContext
        if (!applicationStarted.compareAndSet(false, true)) return
        applicationScope.launch {
            AppSettings.intelligenceEnabled.collect { enabled ->
                if (enabled) {
                    refresh(app)
                } else {
                    val generation = startup.begin(enabled = false)
                    activeGeneration.set(generation)
                    sequence.value = StartupSequenceStep.APPLICATION_START
                    monitorCore(generation)
                    Aui2RuntimeState.cancelReadiness()
                    ModelDownloadWorker.cancel(app)
                    log("state_transition", "stage=DISABLED")
                }
            }
        }
    }

    fun file(context: Context): File =
        Aui2RuntimeState.ranker(context) ?: Aui2ModelCatalog.localFile(context, Aui2ModelId.BALANCED_MUSIC_RANKER)

    private fun valid(file: File): Boolean {
        if (!file.isFile || file.length() !in 1..MAX_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) } == BalancedMusicRanker.SHA256
    }

    private fun log(event: String, detail: String = "") {
        Log.i(TAG, "event=$event${if (detail.isBlank()) "" else " $detail"}")
    }

    private fun monitorCore(generation: Long) {
        activeGeneration.set(generation)
        if (!monitorStarted.compareAndSet(false, true)) return
        monitorScope.launch {
            try {
                Aui2RuntimeState.onnxState.collect { runtime ->
                    val currentGeneration = activeGeneration.get()
                    val enabled = AppSettings.intelligenceEnabled.value
                    val failure = runtime.initializationFailure ?: runtime.inferenceFailure
                    val status = when {
                        !enabled -> IntelligenceStartupState.Stage.DISABLED
                        failure != null -> IntelligenceStartupState.Stage.FAILED
                        runtime.inferenceReady && runtime.lastInferenceMs != null -> IntelligenceStartupState.Stage.READY
                        runtime.deferred != null -> IntelligenceStartupState.Stage.DEFERRED
                        runtime.sessionCreated -> IntelligenceStartupState.Stage.WARMING_UP
                        runtime.checking -> IntelligenceStartupState.Stage.INITIALIZING
                        else -> null
                    }
                    if (status != null) {
                        if (enabled && runtime.sessionCreated && failure == null &&
                            !startup.state.value.sessionCreated
                        ) {
                            startup.sessionCreated(currentGeneration)
                            sequence.value = StartupSequenceStep.SESSION_CREATION
                            log("startup_sequence", "step=SESSION_CREATION")
                        }
                        when {
                            !enabled -> {
                                sequence.value = StartupSequenceStep.APPLICATION_START
                                startup.transition(currentGeneration, IntelligenceStartupState.Stage.DISABLED)
                            }
                            failure != null -> startup.failed(currentGeneration, IllegalStateException(failure.type))
                            runtime.inferenceReady && runtime.lastInferenceMs != null -> {
                                startup.inferenceSucceeded(currentGeneration)
                                sequence.value = StartupSequenceStep.READY
                                log("startup_sequence", "step=READY")
                                log("inference_result", "result=success stage=READY")
                            }
                            else -> startup.transition(currentGeneration, status)
                        }
                    }
                }
            } finally {
                monitorStarted.set(false)
            }
        }
    }

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        installLock.withLock {
            val enabled = AppSettings.intelligenceEnabled.value
            val generation = startup.begin(enabled)
            activeGeneration.set(generation)
            sequence.value = StartupSequenceStep.APPLICATION_START
            log("application_start", "intelligence_enabled=$enabled")
            log("startup_sequence", "step=APPLICATION_START")
            monitorCore(generation)
            if (!enabled) {
                Aui2RuntimeState.cancelReadiness()
                ModelDownloadWorker.cancel(context.applicationContext)
                log("state_transition", "stage=DISABLED")
                return@withLock
            }
            sequence.value = StartupSequenceStep.MODEL_VERIFICATION
            log("startup_sequence", "step=MODEL_VERIFICATION")
            log("approved_ranking_refresh", "result=started")
            log("aui2_verification", "result=started")
            try {
                val catalogState = Aui2RuntimeState.refresh(context)
                log("aui2_verification", "result=${if (catalogState.verifiedCurrent) "verified" else "unavailable"}")
                installed.value = if (catalogState.verifiedCurrent) {
                    true
                } else {
                    runCatching { valid(file(context)) }.getOrDefault(false)
                }
                val missingModels = catalogState.summary?.missingModelIds.orEmpty()
                val missingTokenizer = if (catalogState.verifiedCurrent) {
                    false
                } else {
                    !Aui2RemoteModelDownloader.isBrainTokenizerReady(context.applicationContext)
                }
                if (!catalogState.verifiedCurrent) {
                    startup.transition(generation, IntelligenceStartupState.Stage.NOT_INSTALLED)
                    ModelDownloadWorker.enqueue(context.applicationContext)
                    log("state_transition", "stage=NOT_INSTALLED download=enqueued")
                } else {
                    if (missingModels.isNotEmpty() || missingTokenizer) {
                        ModelDownloadWorker.enqueue(context.applicationContext)
                        log(
                            "aui2_remote_download",
                            "result=enqueued missing=${missingModels.joinToString(",")} tokenizerMissing=$missingTokenizer",
                        )
                    }
                    startup.transition(generation, IntelligenceStartupState.Stage.INITIALIZING)
                    sequence.value = StartupSequenceStep.RUNTIME_INITIALIZATION
                    log("startup_sequence", "step=RUNTIME_INITIALIZATION")
                    log("approved_ranking_refresh", "result=${if (installed.value) "verified" else "unavailable"}")
                    log("onnx_runtime_initialization", "result=started")
                    Aui2RuntimeState.checkOnnx()
                    val runtime = Aui2RuntimeState.onnxState.value
                    if (runtime.initializationFailure != null) {
                        startup.failed(generation, IllegalStateException(runtime.initializationFailure.type))
                        log("onnx_runtime_initialization", "result=failed cause=${runtime.initializationFailure.type}")
                    } else {
                        log("onnx_runtime_initialization", "result=${runtime.version?.let { "success version=$it" } ?: "deferred"}")
                        if (sequence.value.ordinal < StartupSequenceStep.WARMUP_INFERENCE.ordinal) {
                            sequence.value = StartupSequenceStep.WARMUP_INFERENCE
                            log("startup_sequence", "step=WARMUP_INFERENCE")
                        }
                        Aui2RuntimeState.requestReadiness(context.applicationContext)
                        log("warmup", "result=scheduled")
                    }
                }
            } catch (cancelled: CancellationException) {
                startup.cancel(generation)
                log("startup_cancelled", "stage=${startup.state.value.stage}")
                throw cancelled
            } catch (error: Exception) {
                startup.failed(generation, error)
                log("startup_failure", "cause=${error.javaClass.name} stage=${startup.state.value.stage}")
            } catch (error: LinkageError) {
                startup.failed(generation, error)
                log("startup_failure", "cause=${error.javaClass.name} stage=${startup.state.value.stage}")
            }
        }
    }
}
