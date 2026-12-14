// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.unified

import android.content.Context
import android.media.MediaDataSource
import android.os.PowerManager
import com.music.aurelis.data.TrackLog
import com.music.aurelis.data.lyrics.LyricsSource
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.fusion.AndroidFusionCore
import com.music.aurelis.fusion.Evidence
import com.music.aurelis.fusion.Task
import com.music.aurelis.intelligence.DecisionMode
import com.music.aurelis.intelligence.IntelligenceComputeBudget
import com.music.aurelis.intelligence.IntelligenceCore
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.model.ApprovedAcousticModel
import com.music.aurelis.intelligence.model.ApprovedRankingStore
import com.music.aurelis.streamintelligence.android.AsiExperimentalModel
import com.music.aurelis.streamintelligence.orchestration.HealthKey
import com.music.aurelis.streamintelligence.orchestration.HealthSnapshot
import com.music.aurelis.streamintelligence.orchestration.ProviderHealthMemory
import com.music.aurelis.streamintelligence.validation.FailureCode
import com.music.aurelis.playback.EqCurve
import com.music.aurelis.playback.smart.TrackAnalysis
import com.music.aurelis.playback.smart.TransitionPlan
import java.util.concurrent.ConcurrentHashMap
import com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
import com.music.aurelis.streamintelligence.routing.ProviderRouteSnapshot
import java.util.Locale
import kotlin.math.sqrt
import kotlinx.coroutines.flow.StateFlow

/**
 * Single internal facade for Aurelis Unified Intelligence 1.0.
 *
 * Unifies lifecycle startup, compute-budgeted offline inference, approved model fallbacks,
 * consumer lane telemetry, and wrapped Stream Intelligence (ASI) provider routing while
 * keeping playback protection, local-only privacy, and deterministic fallbacks intact.
 */
internal object AurelisUnifiedIntelligence {

    @Volatile
    private var appContext: Context? = null

    private val functionGemmaLock = Any()
    @Volatile
    private var functionGemmaEngine: LiteRtFunctionGemmaEngine? = null

    /** Bounded AUI 2.0 worker pool shared by all on-device specialists, backed by live RAM/thermal probes. */
    val scheduler: AurelisUnifiedIntelligenceScheduler by lazy {
        AurelisUnifiedIntelligenceScheduler(
            availableRamBytesProvider = {
                appContext?.let(AndroidSystemProbes::availableRamBytes) ?: Long.MAX_VALUE
            },
            thermalStatusProvider = {
                appContext?.let(AndroidSystemProbes::thermalStatus) ?: PowerManager.THERMAL_STATUS_NONE
            },
        ).also { instance ->
            instance.registerHeavySessionEvictor(
                AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA,
            ) {
                closeFunctionGemmaEngine()
            }
        }
    }

    /** Unified AUI 2.0 command router (FunctionGemma 270M + strict Kotlin validator + deterministic fallback). */
    val router: AurelisIntelligenceRouter by lazy {
        AurelisIntelligenceRouter(
            scheduler = scheduler,
            engineProvider = {
                if (AppSettings.intelligenceEnabled.value) {
                    appContext?.let(::getOrCreateFunctionGemmaEngine)
                } else {
                    null
                }
            },
        )
    }

    private fun getOrCreateFunctionGemmaEngine(context: Context): LiteRtFunctionGemmaEngine {
        functionGemmaEngine?.let { return it }
        return synchronized(functionGemmaLock) {
            functionGemmaEngine ?: LiteRtFunctionGemmaEngine(context.applicationContext).also {
                functionGemmaEngine = it
            }
        }
    }

    private fun closeFunctionGemmaEngine() {
        val engine = synchronized(functionGemmaLock) {
            functionGemmaEngine.also { functionGemmaEngine = null }
        }
        runCatching { engine?.close() }
    }

    fun routerMetrics(): Aui2RouterMetrics = router.metrics()

    suspend fun routeCommand(
        context: Context,
        request: Aui2RouteRequest,
    ): Aui2RouteDecision {
        appContext = context.applicationContext
        return router.route(request)
    }

    suspend fun dispatchCommand(
        context: Context,
        prompt: String,
        execContext: Aui2ExecutionContext = Aui2ExecutionContext(context = context.applicationContext),
        expectedToolHint: Aui2ToolName? = null,
        contextTrackId: String? = null,
        nextTrackId: String? = null,
    ): Aui2ExecutionResult = dispatchCommand(
        context = context,
        request = Aui2RouteRequest(
            userPrompt = prompt,
            expectedToolHint = expectedToolHint,
            contextTrackId = contextTrackId,
            nextTrackId = nextTrackId,
        ),
        execContext = execContext,
    )

    suspend fun dispatchCommand(
        context: Context,
        request: Aui2RouteRequest,
        execContext: Aui2ExecutionContext = Aui2ExecutionContext(context = context.applicationContext),
    ): Aui2ExecutionResult {
        val app = context.applicationContext
        appContext = app
        val decision = router.route(request)
        val effectiveContext = if (execContext.context == null) execContext.copy(context = app) else execContext
        return Aui2ToolExecutor.execute(decision, effectiveContext)
    }

    /** Provider manager is attached only when the host supplies approved provider backends. */
    @Volatile
    var providerManager: ProviderIntelligenceManager? = null
        private set

    fun attachProviderManager(manager: ProviderIntelligenceManager?) {
        providerManager = manager
    }

    private val sourceHealthMemory = ProviderHealthMemory()
    private val resolvedProviderByUrl = ConcurrentHashMap<String, String>()

    fun rememberResolvedProvider(url: String, providerId: String) {
        if (resolvedProviderByUrl.size >= 64) resolvedProviderByUrl.clear()
        resolvedProviderByUrl[url] = providerId
    }

    /** Phase-C confirmation from the real playback data source once bytes start streaming. */
    fun reportStreamPlaybackConfirmed(url: String, elapsedMs: Long = 100L) {
        val providerId = resolvedProviderByUrl.remove(url) ?: return
        val manager = providerManager ?: return
        manager.reportPlaybackConfirmed(providerId, elapsedMs)
        TrackLog.d("Aurelis Music", "ASI Phase-C confirmed playback for $providerId (health=${manager.healthSnapshot(providerId).state})")
    }

    /** Phase-C external refusal from the real playback data source (e.g. HTTP 403/429/504). */
    fun reportStreamPlaybackFailure(url: String, httpCode: Int) {
        val providerId = resolvedProviderByUrl.remove(url) ?: return
        val manager = providerManager ?: return
        manager.reportExternalFailure(providerId, httpCode)
        TrackLog.w(
            "Aurelis Music",
            "ASI Phase-C external HTTP $httpCode for $providerId (health=${manager.healthSnapshot(providerId).state})",
        )
    }

    /** Circuit-breaker check for external playback sources (addons / lossless providers). */
    fun tryAcquireSourceRoute(routeKey: String): Boolean =
        sourceHealthMemory.tryAcquire(HealthKey("source", routeKey, "1", "default"))

    /**
     * Classifies a real network/provider exception into a granular ASI [FailureCode]
     * so timeouts, offline states, rate limits, and auth refusals are tracked accurately.
     */
    fun classifyFailure(error: Throwable): FailureCode {
        val msg = error.message.orEmpty()
        return when {
            error is java.net.SocketTimeoutException || "timeout" in msg.lowercase() -> FailureCode.E007
            error is java.net.UnknownHostException ||
                error is java.net.ConnectException ||
                error is java.net.NoRouteToHostException -> FailureCode.E006
            "429" in msg || "rate limit" in msg.lowercase() -> FailureCode.E005
            "401" in msg || "403" in msg || "unauthorized" in msg.lowercase() -> FailureCode.E003
            else -> FailureCode.E002
        }
    }

    /** Records aggregate health and circuit-breaker outcome for an external playback source. */
    fun recordSourceRouteOutcome(
        routeKey: String,
        elapsedMs: Long,
        succeeded: Boolean,
        observedKbps: Int,
        failureCode: FailureCode = FailureCode.E002,
    ) {
        val key = HealthKey("source", routeKey, "1", "default")
        if (succeeded) {
            sourceHealthMemory.recordSuccess(key)
        } else {
            sourceHealthMemory.recordFailure(key, failureCode)
        }
        recordProviderOutcome(routeKey, elapsedMs, succeeded, observedKbps)
    }

    /**
     * Records a clean catalogue miss (provider answered normally, track simply not in its
     * catalogue) without tripping the circuit breaker on healthy providers.
     */
    fun recordSourceCatalogueMiss(routeKey: String, elapsedMs: Long) {
        TrackLog.d("Aurelis Music", "ASI catalogue miss for $routeKey (${elapsedMs}ms, circuit intact)")
    }

    /**
     * Converts a resolved stream's audio properties into an equivalent kbps tier for ASI learning:
     * - Dolby Atmos / Hi-Res Lossless (24-bit or >= 88.2 kHz): 2400
     * - CD-quality Lossless (FLAC/ALAC/WAV): 1411
     * - Lossy: codec-adjusted effective bitrate (Opus +15%, AAC/M4A +5%, capped at 320 so lossy
     *   never outranks lossless).
     */
    fun observedQualityKbps(
        isDolbyAtmos: Boolean,
        isLossless: Boolean?,
        bitDepth: Int?,
        sampleRateHz: Int?,
        kbps: Int?,
        codec: String?,
    ): Int {
        if (isDolbyAtmos) return 2_400
        if (isLossless == true) {
            val isHiRes = (bitDepth ?: 0) >= 24 || (sampleRateHz ?: 0) >= 88_200
            return if (isHiRes) 2_400 else 1_411
        }
        val raw = (kbps ?: 0).coerceAtLeast(0)
        if (raw == 0) return 0
        val factor = when (codec?.lowercase(Locale.ROOT)) {
            "opus" -> 1.15
            "aac", "m4a", "mp4a", "eac3", "ec-3" -> 1.05
            else -> 1.0
        }
        return (raw * factor).toInt().coerceAtMost(320)
    }

    /** Returns ASI's learned EWMA audio quality (kbps-equivalent) for [routeKey]. */
    fun expectedSourceQualityKbps(routeKey: String): Double =
        com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence.qualityEwmaKbps(routeKey)

    /**
     * Composite ASI routing score combining neural/EWMA quality-first score, lossless
     * capability boost, and live circuit-breaker health state so healthy higher-quality
     * providers consistently win over fast low-bitrate or degraded ones.
     */
    fun effectiveSourceScore(
        routeKey: String,
        preferLossless: Boolean = false,
        maxKbps: Int? = null,
        canServeLossless: Boolean = false,
    ): Double {
        val neuralOrBase = scoreProviderRoute(routeKey).value
        val qualityFocused = com.music.aurelis.streamintelligence.routing.PlaybackRouteIntelligence
            .scoreForQuality(routeKey, preferLossless = preferLossless, maxKbps = maxKbps)
        val blended = 0.35 * neuralOrBase + 0.65 * qualityFocused
        val losslessCapabilityBoost = if (preferLossless && canServeLossless) 0.12 else 0.0
        val statePenalty = when (sourceRouteHealth(routeKey).state) {
            com.music.aurelis.streamintelligence.orchestration.OperationalState.HEALTHY,
            com.music.aurelis.streamintelligence.orchestration.OperationalState.INITIALIZING -> 0.0
            com.music.aurelis.streamintelligence.orchestration.OperationalState.DEGRADED -> -0.25
            com.music.aurelis.streamintelligence.orchestration.OperationalState.RECOVERING -> -0.40
            com.music.aurelis.streamintelligence.orchestration.OperationalState.SUSPENDED,
            com.music.aurelis.streamintelligence.orchestration.OperationalState.DISABLED -> -0.90
        }
        return blended + losslessCapabilityBoost + statePenalty
    }

    fun sourceRouteHealth(routeKey: String): HealthSnapshot =
        sourceHealthMemory.snapshot(HealthKey("source", routeKey, "1", "default"))

    private val enrichedTrackMetadata = ConcurrentHashMap<String, Aui2EnrichedTrackMetadata>()

    fun metadataForTrack(trackId: String): Aui2EnrichedTrackMetadata? =
        enrichedTrackMetadata[trackId]

    fun rememberTrackMetadata(metadata: Aui2EnrichedTrackMetadata) {
        if (enrichedTrackMetadata.size >= 256) enrichedTrackMetadata.clear()
        enrichedTrackMetadata[metadata.trackId] = metadata
    }

    fun adviseAutoMixTransition(
        plan: TransitionPlan,
        outgoing: TrackAnalysis,
        incoming: TrackAnalysis,
        outgoingMeta: Aui2EnrichedTrackMetadata? = null,
        incomingMeta: Aui2EnrichedTrackMetadata? = null,
        profile: com.music.aurelis.intelligence.IntelligenceAutoMixProfile? = null,
        revision: Long = 0L,
        routerStyleHint: AutoMixStyleHint? = null,
    ): Aui2AutoMixRecommendation = Aui2AutoMixAdvisor.adviseTransition(
        plan = plan,
        outgoing = outgoing,
        incoming = incoming,
        outgoingMeta = outgoingMeta,
        incomingMeta = incomingMeta,
        profile = profile,
        revision = revision,
        routerStyleHint = routerStyleHint,
    )

    fun resolveEqCurve(
        preset: EqPresetId,
        tags: Collection<String> = emptyList(),
    ): Pair<EqPresetId, EqCurve> = Aui2EqEngine.resolveCurve(preset, tags)

    @Volatile
    var adaptiveEqPreset: EqPresetId = EqPresetId.FLAT
        private set

    @Volatile
    var adaptiveEqCurve: EqCurve? = null
        private set

    fun publishAdaptiveEqCurve(preset: EqPresetId, curve: EqCurve) {
        adaptiveEqPreset = preset
        adaptiveEqCurve = curve
    }

    /** Process-wide intelligence startup owner (delegates to [ApprovedRankingStore] and binds AUI 2.0 probes). */
    fun startApplication(context: Context) {
        appContext = context.applicationContext
        scheduler.publishState()
        ApprovedRankingStore.startApplication(context)
    }

    /** Refreshes verified approved package state and checks for any local distilled student model. */
    suspend fun refresh(context: Context): UnifiedBrainSnapshot {
        appContext = context.applicationContext
        scheduler.updateSystemMetrics(context.applicationContext)
        ApprovedRankingStore.refresh(context)
        UnifiedStudentRuntime.refresh(context)
        return snapshot()
    }

    fun onPlaybackChanged(context: Context, requested: Boolean, urgent: Boolean = requested) {
        appContext = context.applicationContext
        scheduler.onPlaybackUrgent(urgent)
        if (urgent) UnifiedStudentRuntime.releaseIdle()
        AndroidFusionCore.playback(context, requested, urgent)
    }

    fun updateResources(context: Context) {
        val app = context.applicationContext
        appContext = app
        scheduler.updateSystemMetrics(app)
        AndroidFusionCore.updateResources(app)
    }

    suspend fun runReadinessProbe(context: Context): Boolean =
        AndroidFusionCore.runReadinessProbe(context)

    suspend fun runDiagnostic(context: Context): Boolean =
        AndroidFusionCore.runDiagnostic(context)

    /** Produces a live, local-only status snapshot of the unified brain and fallback layers. */
    fun snapshot(): UnifiedBrainSnapshot {
        val enabled = AppSettings.intelligenceEnabled.value
        val startup = ApprovedRankingStore.startupState.value
        val sequence = ApprovedRankingStore.startupSequenceStep.value
        val aip = AndroidFusionCore.state.value
        val onnx = AndroidFusionCore.onnxState.value
        val student = UnifiedStudentRuntime.state.value
        val runtimeHealthy = onnx.initializationFailure == null && onnx.inferenceFailure == null
        val approvedReady = runtimeHealthy && (
            (onnx.sessionCreated && onnx.inferenceReady && onnx.lastInferenceMs != null) ||
                aip.verifiedCurrent
            )
        val activePath = when {
            !enabled -> UnifiedExecutionPath.DEFERRED
            student.canServeProduction -> UnifiedExecutionPath.UNIFIED_NEURAL
            approvedReady -> UnifiedExecutionPath.APPROVED_FALLBACK
            onnx.deferred != null -> UnifiedExecutionPath.DEFERRED
            else -> UnifiedExecutionPath.DETERMINISTIC_RULES
        }
        return UnifiedBrainSnapshot(
            enabled = enabled,
            startupStage = startup.stage,
            sequenceStep = sequence,
            approvedPackageReady = aip.verifiedCurrent,
            approvedInferenceReady = approvedReady,
            student = student,
            activePath = activePath,
            computeLimit = IntelligenceComputeBudget.workerLimit(),
            computeReserved = IntelligenceComputeBudget.reservedSlots(),
        )
    }

    /** Runs offline acoustic embedding + ranking through the verified approved pipeline (or promoted student). */
    fun analyzeAcoustic(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int = ApprovedAcousticModel.selectedThreads(context, 2),
        onFallback: (ApprovedAcousticModel.FallbackReason) -> Unit = {},
    ): UnifiedDecision<List<Float>> {
        val detailed = analyzeAcousticDetailed(
            context = context,
            openSource = openSource,
            abort = abort,
            threads = threads,
            onFallback = onFallback,
        )
        return UnifiedDecision(
            value = detailed.value?.vector.orEmpty(),
            path = detailed.path,
            latencyMs = detailed.latencyMs,
        )
    }

    private const val MIN_STUDENT_PARITY_COSINE = 0.85f
    private const val FNV_OFFSET_BASIS = -3750763034362895579L
    private const val FNV_PRIME = 1099511628211L

    /** Runs offline acoustic embedding + 98-tag extraction with proportional windowing and promoted student refinement. */
    fun analyzeAcousticDetailed(
        context: Context,
        openSource: () -> MediaDataSource?,
        abort: () -> Boolean,
        threads: Int = ApprovedAcousticModel.selectedThreads(context, 2),
        durationSeconds: Double = 0.0,
        energyCurve: List<com.music.aurelis.playback.smart.EnergySample> = emptyList(),
        onFallback: (ApprovedAcousticModel.FallbackReason) -> Unit = {},
    ): UnifiedDecision<ApprovedAcousticModel.AnalysisOutput?> {
        val startedNanos = System.nanoTime()
        val output = ApprovedAcousticModel.analyzeDetailed(
            context = context,
            openSource = openSource,
            abort = abort,
            threads = threads,
            durationSeconds = durationSeconds,
            energyCurve = energyCurve,
            onFallback = onFallback,
        )
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
        val canServe = UnifiedStudentRuntime.state.value.canServeProduction
        val (routeKey, routeFeatures) = if (canServe && output != null) {
            UnifiedProviderAdapter.bestMusicContextFeatures()
        } else {
            "" to FloatArray(0)
        }
        return refineAcousticOutput(
            output = output,
            baseLatencyMs = elapsedMs,
            abort = abort,
            canServeProduction = canServe,
            routeCacheKey = routeKey,
            routeFeatures = routeFeatures,
            inferFn = UnifiedStudentRuntime::infer,
        )
    }

    internal fun refineAcousticOutput(
        output: ApprovedAcousticModel.AnalysisOutput?,
        baseLatencyMs: Double,
        abort: () -> Boolean,
        canServeProduction: Boolean,
        routeCacheKey: String,
        routeFeatures: FloatArray,
        inferFn: (String?, FloatArray, FloatArray) -> UnifiedDecision<UnifiedStudentRuntime.InferenceOutput>?,
    ): UnifiedDecision<ApprovedAcousticModel.AnalysisOutput?> {
        if (output == null || output.vector.isEmpty()) {
            return UnifiedDecision(
                value = output,
                path = UnifiedExecutionPath.DEFERRED,
                latencyMs = baseLatencyMs,
            )
        }
        if (!canServeProduction || abort() || output.vector.size != 256 || routeFeatures.size != 64) {
            return UnifiedDecision(
                value = output,
                path = UnifiedExecutionPath.APPROVED_FALLBACK,
                latencyMs = baseLatencyMs,
            )
        }
        val baseArray = FloatArray(256) { idx -> output.vector[idx] }
        if (baseArray.any { !it.isFinite() }) {
            return UnifiedDecision(
                value = output,
                path = UnifiedExecutionPath.APPROVED_FALLBACK,
                latencyMs = baseLatencyMs,
            )
        }
        val cacheKey = buildAcousticCacheKey(baseArray, routeCacheKey)
        val studentDecision = inferFn(cacheKey, baseArray, routeFeatures)
            ?: return UnifiedDecision(
                value = output,
                path = UnifiedExecutionPath.APPROVED_FALLBACK,
                latencyMs = baseLatencyMs,
                detail = "student_unavailable_fallback",
            )
        val normalizedStudent = normalizeVector(studentDecision.value.embedding)
        val cosine = if (normalizedStudent != null) cosineSimilarity(baseArray, normalizedStudent) else null
        if (normalizedStudent == null || cosine == null || cosine < MIN_STUDENT_PARITY_COSINE) {
            return UnifiedDecision(
                value = output,
                path = UnifiedExecutionPath.APPROVED_FALLBACK,
                latencyMs = baseLatencyMs + (studentDecision.latencyMs ?: 0.0),
                detail = "student_parity_guard_fallback",
            )
        }
        val boundedEq = studentDecision.value.eqGainsDb
            .takeIf { it.size == 7 && it.all(Float::isFinite) }
            ?.map { it.coerceIn(-6f, 6f) }
            .orEmpty()
        return UnifiedDecision(
            value = output.copy(
                vector = normalizedStudent.toList(),
                eqGainsDb = boundedEq,
            ),
            path = UnifiedExecutionPath.UNIFIED_NEURAL,
            confidence = cosine,
            latencyMs = baseLatencyMs + (studentDecision.latencyMs ?: 0.0),
            detail = studentDecision.detail ?: "unified_student_acoustic",
        )
    }

    /**
     * Suggests a bounded 7-band perceptual EQ curve in [-6.0, +6.0] dB from an analyzed
     * 256-d acoustic vector when the promoted Unified Student runtime is active.
     */
    fun suggestAcousticEq(
        acousticVector: List<Float>,
    ): UnifiedDecision<List<Float>> {
        val canServe = UnifiedStudentRuntime.state.value.canServeProduction
        val (routeKey, routeFeatures) = if (canServe) {
            UnifiedProviderAdapter.bestMusicContextFeatures()
        } else {
            "" to FloatArray(0)
        }
        return suggestAcousticEqWith(
            acousticVector = acousticVector,
            canServeProduction = canServe,
            routeCacheKey = routeKey,
            routeFeatures = routeFeatures,
            inferFn = UnifiedStudentRuntime::infer,
        )
    }

    internal fun suggestAcousticEqWith(
        acousticVector: List<Float>,
        canServeProduction: Boolean,
        routeCacheKey: String,
        routeFeatures: FloatArray,
        inferFn: (String?, FloatArray, FloatArray) -> UnifiedDecision<UnifiedStudentRuntime.InferenceOutput>?,
    ): UnifiedDecision<List<Float>> {
        if (!canServeProduction || acousticVector.size != 256 || routeFeatures.size != 64) {
            return UnifiedDecision(
                value = emptyList(),
                path = UnifiedExecutionPath.DEFERRED,
                detail = "student_not_promoted",
            )
        }
        val baseArray = FloatArray(256) { idx -> acousticVector[idx] }
        if (baseArray.any { !it.isFinite() }) {
            return UnifiedDecision(
                value = emptyList(),
                path = UnifiedExecutionPath.DEFERRED,
                detail = "invalid_acoustic_vector",
            )
        }
        val cacheKey = buildAcousticCacheKey(baseArray, routeCacheKey)
        val decision = inferFn(cacheKey, baseArray, routeFeatures)
            ?: return UnifiedDecision(
                value = emptyList(),
                path = UnifiedExecutionPath.DEFERRED,
                detail = "student_unavailable",
            )
        val eq = decision.value.eqGainsDb
        if (eq.size != 7 || eq.any { !it.isFinite() }) {
            return UnifiedDecision(
                value = emptyList(),
                path = UnifiedExecutionPath.DEFERRED,
                detail = "invalid_eq_output",
            )
        }
        return UnifiedDecision(
            value = eq.map { it.coerceIn(-6f, 6f) },
            path = UnifiedExecutionPath.UNIFIED_NEURAL,
            latencyMs = decision.latencyMs,
            detail = decision.detail ?: "unified_student_eq",
        )
    }

    internal fun buildAcousticCacheKey(vector: FloatArray, routeCacheKey: String): String {
        var hash = FNV_OFFSET_BASIS
        for (value in vector) {
            val quantized = (value.coerceIn(-4f, 4f) * 1024f).toInt()
            hash = (hash xor quantized.toLong()) * FNV_PRIME
        }
        return "ac:${java.lang.Long.toUnsignedString(hash, 16)}:$routeCacheKey"
    }

    private fun normalizeVector(values: FloatArray): FloatArray? {
        if (values.size != 256) return null
        var sumSq = 0.0
        for (v in values) {
            if (!v.isFinite()) return null
            val d = v.toDouble()
            sumSq += d * d
        }
        val norm = sqrt(sumSq)
        if (!norm.isFinite() || norm <= 1e-6) return null
        return FloatArray(256) { idx -> (values[idx].toDouble() / norm).toFloat() }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float? {
        if (a.size != b.size || a.isEmpty()) return null
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            normA += x * x
            normB += y * y
        }
        val denom = sqrt(normA * normB)
        if (!denom.isFinite() || denom <= 1e-12) return null
        return (dot / denom).coerceIn(-1.0, 1.0).toFloat()
    }

    /** Runs on-demand audio analysis (EQ, rhythm, acoustic, harmony, tags) with playback gates intact. */
    suspend fun analyzeAudioTask(
        context: Context,
        pcm: FloatArray,
        sampleRate: Int,
        task: Task,
        language: String? = null,
        experimentalWhisper: Boolean = false,
    ): UnifiedDecision<Evidence?> {
        val startedNanos = System.nanoTime()
        val evidence = AndroidFusionCore.analyze(
            context = context,
            pcm = pcm,
            sampleRate = sampleRate,
            task = task,
            language = language,
            experimentalWhisper = experimentalWhisper,
        )
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
        return UnifiedDecision(
            value = evidence,
            path = if (evidence != null) UnifiedExecutionPath.APPROVED_FALLBACK else UnifiedExecutionPath.DEFERRED,
            latencyMs = elapsedMs,
        )
    }

    /** Wrapped ASI provider route scoring. */
    fun scoreProviderRoute(routeKey: String): UnifiedDecision<Double> =
        UnifiedProviderAdapter.scoreRoute(routeKey)

    /** Wrapped ASI provider route outcome recording (aggregate health only, no personal data). */
    fun recordProviderOutcome(
        routeKey: String,
        elapsedMs: Long,
        succeeded: Boolean,
        observedKbps: Int,
    ) {
        UnifiedProviderAdapter.recordRouteOutcome(routeKey, elapsedMs, succeeded, observedKbps)
    }

    fun providerRouteSnapshots(): Map<String, ProviderRouteSnapshot> =
        UnifiedProviderAdapter.routeSnapshots()

    fun addProviderRouteObserver(observer: (Map<String, ProviderRouteSnapshot>) -> Unit) {
        PlaybackRouteIntelligence.addObserver(observer)
    }

    fun removeProviderRouteObserver(observer: (Map<String, ProviderRouteSnapshot>) -> Unit) {
        PlaybackRouteIntelligence.removeObserver(observer)
    }

    /** Key format for aggregate lyrics provider route health (zero track IDs or PII). */
    fun lyricsRouteKey(source: LyricsSource): String =
        "lyrics_${source.name.lowercase(Locale.ROOT)}"

    /**
     * Dynamically orders lyrics providers using learned latency + synced-match reliability.
     * Works in both AI mode (neural/ASI route score) and lightweight mode (0 MB EWMA route score)
     * while always keeping the user's [preferred] provider first.
     */
    fun rankLyricsSources(
        order: List<LyricsSource>,
        preferred: LyricsSource? = null,
    ): List<LyricsSource> {
        if (order.size < 2) return order
        val indexBySource = order.withIndex().associate { it.value to it.index }
        return order.sortedWith(
            compareByDescending<LyricsSource> { it == preferred }
                .thenByDescending { scoreProviderRoute(lyricsRouteKey(it)).value }
                .thenBy { indexBySource[it] ?: Int.MAX_VALUE },
        )
    }

    /** Records aggregate lyrics provider timing and sync quality (no track titles or user history). */
    fun recordLyricsOutcome(
        source: LyricsSource,
        elapsedMs: Long,
        succeeded: Boolean,
        synced: Boolean,
    ) {
        val qualityProxy = when {
            !succeeded -> 0
            synced -> 320
            else -> 128
        }
        recordProviderOutcome(
            routeKey = lyricsRouteKey(source),
            elapsedMs = elapsedMs.coerceAtLeast(1L),
            succeeded = succeeded,
            observedKbps = qualityProxy,
        )
    }

    /** Returns the highest-scoring active music provider route with at least one real sample. */
    fun bestMusicProvider(
        snapshots: Map<String, ProviderRouteSnapshot> = providerRouteSnapshots(),
    ): Pair<String, ProviderRouteSnapshot>? = snapshots.entries
        .asSequence()
        .filter { (key, stats) ->
            stats.attempts > 0 && (key == "innertubex" || key == "newpipe" || key.startsWith("source_"))
        }
        .maxByOrNull { (key, _) -> scoreProviderRoute(key).value }
        ?.toPair()

    /** Returns the highest-scoring lyrics provider route with at least one real sample. */
    fun bestLyricsProvider(
        snapshots: Map<String, ProviderRouteSnapshot> = providerRouteSnapshots(),
    ): Pair<String, ProviderRouteSnapshot>? = snapshots.entries
        .asSequence()
        .filter { (key, stats) -> stats.attempts > 0 && key.startsWith("lyrics_") }
        .maxByOrNull { (key, _) -> scoreProviderRoute(key).value }
        ?.toPair()

    suspend fun runAsiSelfTest(
        context: Context,
        throwOnFailure: Boolean = false,
    ): AsiExperimentalModel.Result = UnifiedProviderAdapter.runAsiSelfTest(context, throwOnFailure)

    val workerActivity: StateFlow<Map<IntelligenceWorker, Long>>
        get() = IntelligenceCore.activity

    val decisionActivity: StateFlow<Map<IntelligenceWorker, Map<DecisionMode, Long>>>
        get() = IntelligenceCore.decisionActivity

    fun isRankingArtifactReady(context: Context): Boolean =
        ApprovedRankingStore.file(context).isFile

    fun selectedAcousticThreads(context: Context, preferred: Int): Int =
        ApprovedAcousticModel.selectedThreads(context, preferred)

    fun hasAcousticCalibration(context: Context): Boolean =
        ApprovedAcousticModel.hasCalibration(context)

    fun calibrateAcoustic(context: Context, abort: () -> Boolean) {
        ApprovedAcousticModel.calibrate(context, abort)
    }

    fun observeApprovedVector(context: Context, vector: FloatArray) {
        AndroidFusionCore.observeApproved(context, vector)
    }

    fun recordDecision(worker: IntelligenceWorker, mode: DecisionMode) {
        IntelligenceCore.decided(worker, mode)
    }

    fun recordActivity(worker: IntelligenceWorker) {
        IntelligenceCore.record(worker)
    }

    /**
     * Runs an offline shadow parity check comparing an approved 256-d embedding against the
     * local candidate student without ever altering production results.
     */
    fun shadowCompareEmbedding(
        approvedEmbedding: FloatArray,
        providerFeatures: FloatArray = FloatArray(64),
    ): UnifiedParityReport? {
        val snapshot = UnifiedStudentRuntime.state.value
        val precision = snapshot.precision ?: return null
        if (!snapshot.canRunShadowParity || approvedEmbedding.size != 256) return null
        val decision = UnifiedStudentRuntime.shadowInfer(approvedEmbedding, providerFeatures) ?: return null
        val studentEmb = decision.value.embedding
        if (studentEmb.size != approvedEmbedding.size) return null
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in approvedEmbedding.indices) {
            val a = approvedEmbedding[i].toDouble()
            val b = studentEmb[i].toDouble()
            dot += a * b
            normA += a * a
            normB += b * b
        }
        val denom = sqrt(normA * normB)
        if (!denom.isFinite() || denom <= 1e-12) return null
        val cosine = (dot / denom).coerceIn(-1.0, 1.0).toFloat()
        return UnifiedParityReport(
            cosineSimilarity = cosine,
            latencyMs = decision.latencyMs ?: 0.0,
            precision = precision,
            promoted = snapshot.promoted,
        )
    }

    /** Releases native ONNX/LiteRT allocators across AUI 2.0, approved, and student runtimes when idle. */
    fun releaseIdle() {
        scheduler.evictHeavySession(AurelisUnifiedIntelligenceScheduler.HeavySessionKind.FUNCTION_GEMMA)
        closeFunctionGemmaEngine()
        ApprovedAcousticModel.releaseIdle()
        UnifiedStudentRuntime.releaseIdle()
    }
}
