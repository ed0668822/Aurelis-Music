// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.export

import com.music.aurelis.ui.replay.v2.render.ReplayExportAspect
import com.music.aurelis.ui.replay.v2.render.ReplayExportFormat
import com.music.aurelis.ui.replay.v2.render.ReplayRenderPlan
import kotlinx.serialization.Serializable

enum class ReplayExportErrorReason {
    INSUFFICIENT_STORAGE,
    MISSING_ASSETS,
    PERMISSION_DENIED,
    CODEC_UNSUPPORTED,
    AUDIO_UNAVAILABLE,
    TIMEOUT,
    JOB_QUOTA_EXCEEDED,
    CANCELLED,
    IO_FAILURE,
}

sealed interface ReplayExportState {
    data object Idle : ReplayExportState
    data class Queued(val requestId: String) : ReplayExportState
    data class Preparing(val requestId: String) : ReplayExportState
    data class Processing(val requestId: String, val progress: Int?) : ReplayExportState
    data class Ready(
        val requestId: String,
        val outputFilePath: String,
        val contentUri: String?,
        val format: ReplayExportFormat,
        val aspect: ReplayExportAspect,
        val width: Int,
        val height: Int,
        val usedFallback720p: Boolean,
        val durationMs: Long,
        val silentAudio: Boolean,
    ) : ReplayExportState
    data class Failed(
        val requestId: String,
        val reason: ReplayExportErrorReason,
        val message: String,
    ) : ReplayExportState
    data class Cancelled(val requestId: String) : ReplayExportState
}

data class ReplayExportRequest(
    val requestId: String,
    val plan: ReplayRenderPlan,
    val attachVerifiedAmbientAudio: Boolean = false,
    val ambientAssetPath: String? = null,
    val includeSceneAudio: Boolean = false,
)

/** Minimal durable manifest stored privately (never pushing large payloads into WorkData). */
@Serializable
data class ReplayExportManifest(
    val requestId: String,
    val plan: ReplayRenderPlan,
    val attachVerifiedAmbientAudio: Boolean = false,
    val ambientAssetPath: String? = null,
    val includeSceneAudio: Boolean = false,
    val exportedWithAudio: Boolean = false,
    val outputFilePath: String? = null,
    val status: String = STATUS_QUEUED,
    val progress: Int? = null,
    val errorReason: String? = null,
    val errorMessage: String? = null,
    val usedFallback720p: Boolean = false,
    val outputWidth: Int = plan.aspect.width,
    val outputHeight: Int = plan.aspect.height,
    val createdAtMs: Long = 0L,
) {
    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_PREPARING = "PREPARING"
        const val STATUS_PROCESSING = "PROCESSING"
        const val STATUS_READY = "READY"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"
    }
}
