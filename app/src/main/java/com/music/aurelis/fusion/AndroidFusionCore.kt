// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.fusion

import android.content.Context
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.intelligence.IntelligenceThreadPolicy
import com.music.aurelis.intelligence.IntelligenceWorker
import com.music.aurelis.intelligence.unified.Aui2RuntimeState
import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** Legacy task enum retained only for compatibility with existing callers. */
internal enum class Task { EQ, RHYTHM, ACOUSTIC, HARMONY, TAGS, TRANSCRIBE }

/** Legacy evidence marker retained only for compatibility with existing callers. */
internal sealed interface Evidence

/**
 * Compatibility facade forwarding all remaining callers directly to [Aui2RuntimeState].
 *
 * The legacy AurelisIntelligence.aip bundle and Fusion Core extractors have been removed;
 * all model verification, ONNX Runtime probing, and execution run on AUI 2.0.
 */
internal object AndroidFusionCore {
    val state: StateFlow<Aui2RuntimeState.CatalogState>
        get() = Aui2RuntimeState.catalogState

    val onnxState: StateFlow<Aui2RuntimeState.OnnxState>
        get() = Aui2RuntimeState.onnxState

    val isProcessing: StateFlow<Boolean>
        get() = Aui2RuntimeState.isProcessing

    val latencyMs: StateFlow<Double?>
        get() = Aui2RuntimeState.latencyMs

    fun consult(worker: IntelligenceWorker) {
        // No-op: AUI 2.0 tracks activity directly in IntelligenceCore.
    }

    fun yieldPreemptibleWork(): Boolean = false

    fun playback(context: Context, requested: Boolean, urgent: Boolean = requested) {
        Aui2RuntimeState.onPlaybackChanged(urgent, context)
    }

    fun updateResources(context: Context) {
        IntelligenceThreadPolicy.apply(context, AppSettings.intelligencePerformance.value)
        Aui2RuntimeState.resumeIfDeferred(context)
    }

    fun refresh(context: Context, verifyAgain: Boolean = false): Aui2RuntimeState.CatalogState =
        Aui2RuntimeState.refresh(context, verifyAgain)

    fun checkOnnx() = Aui2RuntimeState.checkOnnx()

    fun requestReadiness(context: Context) = Aui2RuntimeState.requestReadiness(context)

    fun cancelReadiness() = Aui2RuntimeState.cancelReadiness()

    suspend fun runReadinessProbe(context: Context): Boolean =
        Aui2RuntimeState.runReadinessProbe(context)

    suspend fun runDiagnostic(context: Context): Boolean =
        Aui2RuntimeState.runDiagnostic(context)

    fun ranker(context: Context? = null): File? = Aui2RuntimeState.ranker(context)

    fun encoder(context: Context? = null): File? = Aui2RuntimeState.encoder(context)

    fun observeApproved(context: Context, vector: FloatArray) {
        // Handled by AUI 2.0 specialists and memory.
    }

    suspend fun analyze(
        context: Context,
        pcm: FloatArray,
        sampleRate: Int,
        task: Task,
        language: String? = null,
        experimentalWhisper: Boolean = false,
    ): Evidence? = null
}
