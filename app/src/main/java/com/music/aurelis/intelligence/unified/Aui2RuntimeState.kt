// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import ai.onnxruntime.OrtEnvironment
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import com.music.aurelis.BuildConfig
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.model.BalancedMusicRanker
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-wide runtime state for Aurelis Unified Intelligence 2.0.
 *
 * Replaces the legacy AIP/Fusion Core runtime bridge with direct offline verification
 * against [Aui2ModelCatalog] and lightweight ONNX Runtime readiness probes.
 */
internal object Aui2RuntimeState {
    /**
     * Aurelis Intelligence (AUI 2.0) is restricted to 64-bit (arm64-v8a) builds and devices.
     * On JVM unit tests where `Build.SUPPORTED_ABIS` is null/empty, falls back to
     * `BuildConfig.AUI2_SUPPORTED_64BIT` so existing tests remain deterministic.
     */
    val isIntelligenceSupported: Boolean
        get() {
            if (!BuildConfig.AUI2_SUPPORTED_64BIT) return false
            val abis = runCatching { Build.SUPPORTED_ABIS }.getOrNull()
            if (abis == null || abis.isEmpty()) return true
            return runCatching { Process.is64Bit() }.getOrDefault(false)
        }

    val isArm32Locked: Boolean
        get() = !isIntelligenceSupported

    data class Failure(val type: String, val detail: String)

    enum class Deferred { PACKAGE, PLAYBACK, POWER, THERMAL, WORKERS, BUSY, TIMEOUT }

    data class CatalogState(
        val checking: Boolean = false,
        val verifiedCurrent: Boolean = false,
        val failed: Boolean = false,
        val summary: Aui2CatalogSummary? = null,
        val rankerFile: File? = null,
        val encoderFile: File? = null,
        val failure: Failure? = null,
        val syncedWithVercel: Boolean = false,
        val verifiedAtMs: Long? = null,
        val verifiedReleaseTag: String? = null,
        val pendingReverification: Boolean = false,
    )

    data class OnnxState(
        val checking: Boolean = false,
        val version: String? = null,
        val sessionCreated: Boolean = false,
        val sessionReady: Boolean = false,
        val inferenceReady: Boolean = false,
        val lastInferenceMs: Long? = null,
        val deferred: Deferred? = null,
        val initializationFailure: Failure? = null,
        val inferenceFailure: Failure? = null,
    )

    private val _catalogState = MutableStateFlow(CatalogState())
    val catalogState = _catalogState.asStateFlow()

    private val _onnxState = MutableStateFlow(OnnxState())
    val onnxState = _onnxState.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing = _isProcessing.asStateFlow()

    private val _latencyMs = MutableStateFlow<Double?>(null)
    val latencyMs = _latencyMs.asStateFlow()

    private val playbackUrgent = AtomicBoolean(false)
    private val probeLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var readinessJob: Job? = null

    @Volatile
    private var pendingReverifyJob: Job? = null

    @Volatile
    private var appContext: Context? = null

    fun clearVerificationCache() {
        _catalogState.value = CatalogState()
    }

    fun onPlaybackChanged(urgent: Boolean, context: Context? = null) {
        context?.applicationContext?.let { appContext = it }
        playbackUrgent.set(urgent)
        val current = _onnxState.value
        if (urgent) {
            if (!current.sessionReady) {
                cancelReadiness()
                _onnxState.value = current.copy(deferred = Deferred.PLAYBACK)
            }
        } else if (current.deferred == Deferred.PLAYBACK) {
            _onnxState.value = current.copy(deferred = null)
            if (shouldAutoResumeReadiness(_onnxState.value)) {
                appContext?.let { requestReadiness(it) }
            }
        }
    }

    fun resumeIfDeferred(context: Context) {
        val app = context.applicationContext
        appContext = app
        val current = _onnxState.value
        if (current.deferred == null || !shouldAutoResumeReadiness(current)) return
        if (checkDeferral(app) == null) {
            _onnxState.value = current.copy(deferred = null)
            requestReadiness(app)
        }
    }

    private fun shouldAutoResumeReadiness(state: OnnxState): Boolean =
        !isArm32Locked &&
            AppSettings.intelligenceEnabled.value &&
            !state.sessionReady &&
            !state.checking &&
            state.initializationFailure == null &&
            state.inferenceFailure == null

    fun ranker(context: Context? = null): File? {
        if (isArm32Locked) return null
        _catalogState.value.rankerFile?.takeIf { it.isFile }?.let { return it }
        val app = context?.applicationContext ?: return null
        return Aui2ModelCatalog.ensureLocalFile(app, Aui2ModelId.BALANCED_MUSIC_RANKER)?.also { file ->
            _catalogState.value = _catalogState.value.copy(rankerFile = file)
        }
    }

    fun encoder(context: Context? = null): File? {
        if (isArm32Locked) return null
        _catalogState.value.encoderFile?.takeIf { it.isFile }?.let { return it }
        val app = context?.applicationContext ?: return null
        return Aui2ModelCatalog.ensureLocalFile(app, Aui2ModelId.CED_TINY)?.also { file ->
            _catalogState.value = _catalogState.value.copy(encoderFile = file)
        }
    }

    fun refresh(context: Context, verifyAgain: Boolean = false): CatalogState {
        if (isArm32Locked) {
            return CatalogState(
                checking = false,
                verifiedCurrent = false,
                failed = false,
                failure = Failure("Arm32Unsupported", "Aurelis Intelligence requires 64-bit (arm64-v8a)"),
            ).also { _catalogState.value = it }
        }
        val app = context.applicationContext
        appContext = app
        val current = _catalogState.value

        // Zero remote verification when Aurelis Intelligence is disabled; AutoMix operates
        // directly on its two bundled ONNX assets without contacting Vercel.
        if (!verifyAgain && !AppSettings.intelligenceEnabled.value) {
            return current.copy(checking = false, failed = false, failure = null).also {
                _catalogState.value = it
            }
        }

        if (!verifyAgain && current.verifiedCurrent && current.summary != null &&
            current.summary.verifiedCount == Aui2ModelCatalog.specs.size
        ) {
            if (current.pendingReverification) {
                schedulePendingUpdateReverify(app)
            }
            return current
        }

        // Fast-path: trust the non-expiring persistent verification seal without network I/O
        // or re-hashing ~180 MB of local ONNX files, keeping AI verified offline and during playback.
        if (!verifyAgain) {
            when (val eval = Aui2VerificationSealStore.evaluate(app)) {
                is Aui2SealEvaluation.Valid -> {
                    return applySealedState(app, eval.seal, pendingUpdate = false)
                }
                is Aui2SealEvaluation.ValidUpdatePending -> {
                    val state = applySealedState(app, eval.seal, pendingUpdate = true)
                    schedulePendingUpdateReverify(app)
                    return state
                }
                Aui2SealEvaluation.MissingOrStale -> Unit
            }
        }

        val previousSeal = Aui2VerificationSealStore.read(app)
        _catalogState.value = current.copy(checking = true, failed = false, failure = null)
        return try {
            val manifest = Aui2RemoteModelDownloader.syncManifestBestEffort(app, forceNetwork = verifyAgain)
            Aui2RemoteModelDownloader.pruneRetiredModels(app, manifest?.retiredFiles.orEmpty())
            val statuses = Aui2ModelCatalog.verifyAllOffline(app, manifest?.entriesByFile.orEmpty())
            val summary = Aui2ModelCatalog.summarize(statuses)
            val rankerFile = Aui2ModelCatalog.localFile(app, Aui2ModelId.BALANCED_MUSIC_RANKER).takeIf {
                statuses[Aui2ModelId.BALANCED_MUSIC_RANKER]?.isReady == true && it.isFile
            } ?: Aui2ModelCatalog.ensureLocalFile(app, Aui2ModelId.BALANCED_MUSIC_RANKER)
            val encoderFile = Aui2ModelCatalog.localFile(app, Aui2ModelId.CED_TINY).takeIf {
                statuses[Aui2ModelId.CED_TINY]?.isReady == true && it.isFile
            } ?: Aui2ModelCatalog.ensureLocalFile(app, Aui2ModelId.CED_TINY)
            val tokenizerReady = Aui2RemoteModelDownloader.isBrainTokenizerReady(app)
            val corrupted = statuses.values.filter {
                it.state == Aui2ArtifactState.CHECKSUM_MISMATCH || it.state == Aui2ArtifactState.IO_ERROR
            }
            val allFiveAndTokenizerReady = corrupted.isEmpty() &&
                summary.verifiedCount == Aui2ModelCatalog.specs.size &&
                summary.missingModelIds.isEmpty() &&
                summary.brainModelReady &&
                summary.allSpecialistsReady &&
                tokenizerReady

            val updated = when {
                corrupted.isNotEmpty() -> {
                    Aui2VerificationSealStore.clear(app)
                    CatalogState(
                        checking = false,
                        verifiedCurrent = false,
                        failed = true,
                        summary = summary,
                        rankerFile = rankerFile,
                        encoderFile = encoderFile,
                        failure = Failure(
                            type = "Aui2ChecksumMismatch",
                            detail = corrupted.joinToString(",") { it.spec.fileName },
                        ),
                        syncedWithVercel = manifest?.fromNetwork == true,
                    )
                }
                allFiveAndTokenizerReady -> {
                    val syncedNow = manifest?.fromNetwork == true
                    val previouslyVerifiedWithVercel = previousSeal?.verifiedWithVercel == true
                    val releaseTag = manifest?.releaseTag ?: previousSeal?.releaseTag ?: "v2.0.0"
                    val versionChanged = previousSeal != null && (
                        previousSeal.appVersionCode != BuildConfig.VERSION_CODE ||
                            previousSeal.catalogVersion != Aui2ModelCatalog.CATALOG_VERSION
                        )
                    val pendingUpdate = !syncedNow && (!previouslyVerifiedWithVercel || versionChanged)
                    val verifiedAtMs = if (syncedNow || previousSeal == null) {
                        System.currentTimeMillis()
                    } else {
                        previousSeal.verifiedAtMs
                    }
                    val sealedFiles = buildSealedFiles(app, statuses)
                    val seal = Aui2VerificationSeal(
                        appVersionCode = if (syncedNow) BuildConfig.VERSION_CODE else (previousSeal?.appVersionCode ?: BuildConfig.VERSION_CODE),
                        catalogVersion = if (syncedNow) Aui2ModelCatalog.CATALOG_VERSION else (previousSeal?.catalogVersion ?: Aui2ModelCatalog.CATALOG_VERSION),
                        releaseTag = releaseTag,
                        verifiedAtMs = verifiedAtMs,
                        verifiedWithVercel = syncedNow || previouslyVerifiedWithVercel,
                        pendingReverification = pendingUpdate,
                        verifiedModelCount = summary.verifiedCount,
                        totalModelCount = summary.totalCount,
                        verifiedBytes = summary.verifiedBytes,
                        files = sealedFiles,
                    )
                    Aui2VerificationSealStore.write(app, seal)
                    CatalogState(
                        checking = false,
                        verifiedCurrent = true,
                        failed = false,
                        summary = summary,
                        rankerFile = rankerFile,
                        encoderFile = encoderFile,
                        failure = null,
                        syncedWithVercel = seal.verifiedWithVercel,
                        verifiedAtMs = seal.verifiedAtMs,
                        verifiedReleaseTag = seal.releaseTag,
                        pendingReverification = seal.pendingReverification,
                    )
                }
                else -> {
                    Aui2VerificationSealStore.clear(app)
                    val missingParts = buildList {
                        summary.missingModelIds.forEach { add(it.name) }
                        if (!tokenizerReady) add(Aui2VerificationSealStore.TOKENIZER_FILE_NAME)
                    }
                    CatalogState(
                        checking = false,
                        verifiedCurrent = false,
                        failed = false,
                        summary = summary,
                        rankerFile = rankerFile,
                        encoderFile = encoderFile,
                        failure = Failure(
                            type = "Aui2CatalogIncomplete",
                            detail = "missing=${missingParts.joinToString(",")}",
                        ),
                        syncedWithVercel = manifest?.fromNetwork == true,
                    )
                }
            }
            _catalogState.value = updated
            updateBrainStandbyTelemetry(app, summary)
            updated
        } catch (error: Exception) {
            CatalogState(
                checking = false,
                verifiedCurrent = false,
                failed = true,
                failure = Failure(error.javaClass.simpleName, error.message ?: "Catalog verification failed"),
            ).also { _catalogState.value = it }
        }
    }

    suspend fun reverifyWithVercel(context: Context): CatalogState {
        val app = context.applicationContext
        val state = kotlinx.coroutines.withContext(Dispatchers.IO) {
            refresh(app, verifyAgain = true)
        }
        if (state.verifiedCurrent) {
            checkOnnx()
        }
        return state
    }

    private fun applySealedState(
        app: Context,
        seal: Aui2VerificationSeal,
        pendingUpdate: Boolean,
    ): CatalogState {
        val summary = Aui2VerificationSealStore.buildSummaryFromSeal(seal)
        val rankerFile = Aui2ModelCatalog.localFile(app, Aui2ModelId.BALANCED_MUSIC_RANKER).takeIf { it.isFile }
        val encoderFile = Aui2ModelCatalog.localFile(app, Aui2ModelId.CED_TINY).takeIf { it.isFile }
        val updated = CatalogState(
            checking = false,
            verifiedCurrent = true,
            failed = false,
            summary = summary,
            rankerFile = rankerFile,
            encoderFile = encoderFile,
            failure = null,
            syncedWithVercel = seal.verifiedWithVercel,
            verifiedAtMs = seal.verifiedAtMs,
            verifiedReleaseTag = seal.releaseTag,
            pendingReverification = pendingUpdate,
        )
        _catalogState.value = updated
        updateBrainStandbyTelemetry(app, summary, tokenizerVerified = true)
        return updated
    }

    private fun schedulePendingUpdateReverify(app: Context) {
        if (!AppSettings.intelligenceEnabled.value) return
        if (pendingReverifyJob?.isActive == true) return
        pendingReverifyJob = scope.launch {
            try {
                // Only attempt network re-verification when online; never degrade if offline.
                val manifest = Aui2RemoteModelDownloader.syncManifestBestEffort(app, forceNetwork = true)
                if (manifest?.fromNetwork == true) {
                    refresh(app, verifyAgain = true)
                }
            } finally {
                pendingReverifyJob = null
            }
        }
    }

    private fun buildSealedFiles(
        app: Context,
        statuses: Map<Aui2ModelId, Aui2ModelStatus>,
    ): List<Aui2SealedFile> {
        val dir = Aui2ModelCatalog.localStorageDir(app)
        val list = mutableListOf<Aui2SealedFile>()
        for (spec in Aui2ModelCatalog.specs) {
            val status = statuses[spec.id] ?: continue
            val isAsset = status.resolvedPath?.startsWith("asset://") == true
            val localFile = File(dir, spec.fileName)
            list += Aui2SealedFile(
                fileName = spec.fileName,
                bytes = status.actualBytes ?: spec.exactBytes ?: localFile.length(),
                lastModifiedMs = if (isAsset) 0L else localFile.lastModified(),
                sha256 = status.actualSha256 ?: spec.pinnedSha256.orEmpty(),
                isBundledAsset = isAsset,
            )
        }
        val localTokenizer = File(dir, Aui2VerificationSealStore.TOKENIZER_FILE_NAME)
        val tokenizerIsLocal = localTokenizer.isFile && localTokenizer.length() == Aui2ModelCatalog.SMOLLM2_TOKENIZER_BYTES
        list += Aui2SealedFile(
            fileName = Aui2VerificationSealStore.TOKENIZER_FILE_NAME,
            bytes = if (tokenizerIsLocal) localTokenizer.length() else Aui2ModelCatalog.SMOLLM2_TOKENIZER_BYTES,
            lastModifiedMs = if (tokenizerIsLocal) localTokenizer.lastModified() else 0L,
            sha256 = Aui2ModelCatalog.SMOLLM2_TOKENIZER_SHA256,
            isBundledAsset = !tokenizerIsLocal,
        )
        return list
    }

    private fun updateBrainStandbyTelemetry(
        app: Context,
        summary: Aui2CatalogSummary,
        tokenizerVerified: Boolean? = null,
    ) {
        val brainReady = summary.brainModelReady &&
            (tokenizerVerified ?: Aui2RemoteModelDownloader.isBrainTokenizerReady(app))
        Aui2BrainRuntimeTelemetry.update { currentBrain ->
            when {
                brainReady && currentBrain.state == Aui2BrainExecutionState.NOT_DOWNLOADED ->
                    currentBrain.copy(
                        state = Aui2BrainExecutionState.READY_IDLE,
                        detail = "downloaded_standby",
                    )
                !brainReady && !currentBrain.modelLoaded &&
                    currentBrain.state == Aui2BrainExecutionState.READY_IDLE ->
                    currentBrain.copy(
                        state = Aui2BrainExecutionState.NOT_DOWNLOADED,
                        detail = if (summary.brainModelReady) "tokenizer_missing" else "model_missing",
                    )
                else -> currentBrain
            }
        }
    }

    fun checkOnnx() {
        val current = _onnxState.value
        if (isArm32Locked) {
            _onnxState.value = current.copy(checking = false, deferred = Deferred.PACKAGE, initializationFailure = null)
            return
        }
        if (current.version != null && current.initializationFailure == null) return
        _onnxState.value = current.copy(checking = true, initializationFailure = null)
        try {
            val version = OrtEnvironment.getEnvironment().version
            _onnxState.value = _onnxState.value.copy(
                checking = false,
                version = version,
                initializationFailure = null,
            )
        } catch (error: Throwable) {
            _onnxState.value = _onnxState.value.copy(
                checking = false,
                initializationFailure = Failure(error.javaClass.simpleName, error.message ?: "ONNX Runtime unavailable"),
            )
        }
    }

    /**
     * Starts at most one readiness request at a time. Concurrent callers join the in-flight
     * operation instead of cancelling/restarting it and creating duplicate native sessions.
     */
    @Synchronized
    fun requestReadiness(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (readinessJob?.isActive == true) return
        readinessJob = scope.launch {
            try {
                runReadinessProbe(app)
            } finally {
                synchronized(this@Aui2RuntimeState) {
                    if (readinessJob === coroutineContext[Job]) readinessJob = null
                }
            }
        }
    }

    @Synchronized
    fun cancelReadiness() {
        readinessJob?.cancel()
        readinessJob = null
    }

    suspend fun runReadinessProbe(context: Context): Boolean = probeLock.withLock {
        if (isArm32Locked) {
            _onnxState.value = _onnxState.value.copy(checking = false, deferred = Deferred.PACKAGE)
            return@withLock false
        }
        val app = context.applicationContext
        val deferral = checkDeferral(app)
        if (deferral != null) {
            _onnxState.value = _onnxState.value.copy(checking = false, deferred = deferral)
            return@withLock false
        }
        val state = refresh(app)
        val rankerFile = state.rankerFile
        if (!state.verifiedCurrent || rankerFile == null) {
            _onnxState.value = _onnxState.value.copy(checking = false, deferred = Deferred.PACKAGE)
            return@withLock false
        }
        checkOnnx()
        if (_onnxState.value.initializationFailure != null) return@withLock false

        _isProcessing.value = true
        _onnxState.value = _onnxState.value.copy(checking = true, deferred = null, inferenceFailure = null)
        val startedNanos = System.nanoTime()
        return@withLock try {
            val openResult = BalancedMusicRanker.openDetailed(rankerFile, threads = 1, useArena = false)
            val ranker = openResult.ranker
            if (ranker == null) {
                if (openResult.status == BalancedMusicRanker.OpenStatus.RESOURCES_BUSY) {
                    _onnxState.value = _onnxState.value.copy(checking = false, deferred = Deferred.WORKERS)
                } else {
                    _onnxState.value = _onnxState.value.copy(
                        checking = false,
                        inferenceFailure = Failure(openResult.status.name, openResult.detail),
                    )
                }
                false
            } else {
                ranker.use { session ->
                    _onnxState.value = _onnxState.value.copy(sessionCreated = true)
                    val probe = FloatArray(256) { 0.0625f }
                    val prediction = session.infer(probe)
                    val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
                    if (prediction != null) {
                        _latencyMs.value = elapsedMs
                        _onnxState.value = _onnxState.value.copy(
                            checking = false,
                            sessionCreated = true,
                            sessionReady = true,
                            inferenceReady = true,
                            lastInferenceMs = System.currentTimeMillis(),
                            deferred = null,
                            inferenceFailure = null,
                        )
                        true
                    } else {
                        _onnxState.value = _onnxState.value.copy(
                            checking = false,
                            inferenceFailure = Failure(session.lastInferenceStatus.name, "Ranker probe returned null"),
                        )
                        false
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            _onnxState.value = _onnxState.value.copy(
                checking = false,
                deferred = if (playbackUrgent.get()) Deferred.PLAYBACK else _onnxState.value.deferred,
            )
            throw cancelled
        } catch (error: Throwable) {
            _onnxState.value = _onnxState.value.copy(
                checking = false,
                inferenceFailure = Failure(error.javaClass.simpleName, error.message ?: "Readiness probe failed"),
            )
            false
        } finally {
            _isProcessing.value = false
        }
    }

    suspend fun runDiagnostic(context: Context): Boolean {
        val app = context.applicationContext
        val state = refresh(app, verifyAgain = true)
        checkOnnx()
        if (!state.verifiedCurrent || _onnxState.value.initializationFailure != null) return false
        return runReadinessProbe(app)
    }

    private fun checkDeferral(context: Context): Deferred? {
        if (playbackUrgent.get()) return Deferred.PLAYBACK
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (power?.isPowerSaveMode == true) return Deferred.POWER
        if (Build.VERSION.SDK_INT >= 29 &&
            (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
        ) {
            return Deferred.THERMAL
        }
        if (IntelligenceComputeBudget.workerLimit() <= 0) return Deferred.WORKERS
        return null
    }
}
