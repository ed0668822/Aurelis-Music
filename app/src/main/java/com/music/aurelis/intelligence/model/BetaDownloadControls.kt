// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence.model

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.await
import com.music.aurelis.data.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal sealed interface BetaDownloadStatus {
    data object Idle : BetaDownloadStatus
    data object Starting : BetaDownloadStatus
    data object Queued : BetaDownloadStatus
    data class Running(val percent: Int) : BetaDownloadStatus
    data class Failed(val reason: Int) : BetaDownloadStatus
}

/**
 * Opening Settings only reads a process-owned state. WorkManager is touched
 * after an explicit action, off the UI thread, so scheduler or database errors
 * cannot prevent the Music Intelligence page from opening.
 */
internal object BetaDownloadControls {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val current = MutableStateFlow<BetaDownloadStatus>(BetaDownloadStatus.Idle)
    val status = current.asStateFlow()
    private val lock = Any()
    private var monitor: Job? = null

    fun download(context: Context, allowMetered: Boolean = false) = synchronized(lock) {
        if (monitor?.isActive == true) return@synchronized
        current.value = BetaDownloadStatus.Starting
        val app = context.applicationContext
        monitor = scope.launch {
            try {
                ModelDownloadWorker.download(app, allowMetered).await()
                // KEEP can join an already queued request from a previous process.
                ModelDownloadWorker.workInfos(app).first { all ->
                    val active = all.filterNot { it.state.isFinished }.maxByOrNull { ModelDownloadWorker.order(it) }
                    val work = active ?: all.maxByOrNull { ModelDownloadWorker.order(it) }
                    current.value = when (work?.state) {
                        WorkInfo.State.RUNNING -> BetaDownloadStatus.Running(
                            work.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, -1),
                        )
                        WorkInfo.State.BLOCKED, WorkInfo.State.ENQUEUED -> BetaDownloadStatus.Queued
                        WorkInfo.State.FAILED -> BetaDownloadStatus.Failed(
                            work.outputData.getInt(ModelDownloadWorker.KEY_ERROR, 0),
                        )
                        else -> BetaDownloadStatus.Idle
                    }
                    active == null
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DebugLog.w("AurelisModel", "Download scheduler unavailable: ${error.javaClass.simpleName}")
                current.value = BetaDownloadStatus.Failed(0)
            }
        }
    }

    fun cancel(context: Context) = synchronized(lock) {
        if (current.value == BetaDownloadStatus.Starting) return@synchronized
        val app = context.applicationContext
        scope.launch {
            try {
                ModelDownloadWorker.cancel(app).await()
                // Keep the monitor until it observes the terminal state.
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DebugLog.w("AurelisModel", "Could not cancel download: ${error.javaClass.simpleName}")
                // Don't lose the active observer if cancellation itself fails.
            }
        }
        Unit
    }
}
