// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.ui.replay

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class ReplayBackgroundExportState(
    val running: Boolean = false,
    val progress: Int = 0,
    val savedToGallery: Boolean = false,
    val failed: Boolean = false,
    val shareIntent: Intent? = null,
    val partialCoverage: Pair<Int, Int>? = null,
    val silentVideoNotice: Boolean = false,
)

/**
 * Runs Replay 30 FPS video encoding on an application-scoped background coroutine
 * with progress notifications so dismissing the share sheet or leaving Replay
 * never cancels an in-flight export unless explicitly cancelled by the user.
 */
internal object ReplayBackgroundExporter {
    private const val CHANNEL_ID = "aurelis_replay_export"
    private const val NOTIFICATION_ID = 49_301

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(ReplayBackgroundExportState())
    val state: StateFlow<ReplayBackgroundExportState> = _state.asStateFlow()

    fun consumeShareIntent() {
        _state.value = _state.value.copy(shareIntent = null, partialCoverage = null)
    }

    fun resetSavedState() {
        val current = _state.value
        if (!current.running && (current.savedToGallery || current.failed || current.silentVideoNotice)) {
            _state.value = current.copy(savedToGallery = false, failed = false, silentVideoNotice = false)
        }
    }

    fun cancelExport(context: Context) {
        activeJob?.cancel()
        activeJob = null
        _state.value = ReplayBackgroundExportState()
        val manager = context.applicationContext.getSystemService(NotificationManager::class.java)
        runCatching { manager?.cancel(NOTIFICATION_ID) }
    }

    fun startSaveToGallery(
        context: Context,
        summary: ReplaySummary,
        holder: String,
        summaryTheme: ReplaySummaryTheme,
        includeAudio: Boolean,
        quality: ReplayExportQuality = ReplayExportQuality.STANDARD_720P,
        mode: ReplayExportMode = ReplayExportMode.REEL_45S,
    ) {
        val app = context.applicationContext
        if (_state.value.running) return
        ensureChannel(app)
        _state.value = ReplayBackgroundExportState(running = true, progress = 0)
        notifyProgress(app, 0)

        activeJob = scope.launch {
            try {
                val result = exportReplayVideo(
                    context = app,
                    summary = summary,
                    includeAuthorizedLocalAudio = includeAudio,
                    holder = holder,
                    summaryTheme = summaryTheme,
                    quality = quality,
                    mode = mode,
                    onProgress = { pct ->
                        _state.value = _state.value.copy(progress = pct)
                        notifyProgress(app, pct)
                    },
                )
                val saved = saveVideoToGallery(app, result.uri, summary.label)
                if (saved) {
                    _state.value = ReplayBackgroundExportState(
                        running = false,
                        progress = 100,
                        savedToGallery = true,
                        silentVideoNotice = shouldShowSilentVideoNotice(includeAudio, result.audibleSections),
                    )
                    notifyFinished(app, app.getString(R.string.replay_export_notification_done))
                } else {
                    _state.value = ReplayBackgroundExportState(running = false, failed = true)
                    notifyFinished(app, app.getString(R.string.replay_export_notification_failed))
                }
            } catch (_: CancellationException) {
                _state.value = ReplayBackgroundExportState()
                val manager = app.getSystemService(NotificationManager::class.java)
                runCatching { manager?.cancel(NOTIFICATION_ID) }
            } catch (_: Exception) {
                _state.value = ReplayBackgroundExportState(running = false, failed = true)
                notifyFinished(app, app.getString(R.string.replay_export_notification_failed))
            }
        }
    }

    fun startShareVideo(
        context: Context,
        summary: ReplaySummary,
        holder: String,
        memberSince: String?,
        summaryTheme: ReplaySummaryTheme,
        includeAudio: Boolean,
        withSummary: Boolean,
        quality: ReplayExportQuality = ReplayExportQuality.STANDARD_720P,
        mode: ReplayExportMode = ReplayExportMode.REEL_45S,
    ) {
        val app = context.applicationContext
        if (_state.value.running) return
        ensureChannel(app)
        _state.value = ReplayBackgroundExportState(running = true, progress = 0)
        notifyProgress(app, 0)

        activeJob = scope.launch {
            try {
                val result = exportReplayVideo(
                    context = app,
                    summary = summary,
                    includeAuthorizedLocalAudio = includeAudio,
                    holder = holder,
                    summaryTheme = summaryTheme,
                    quality = quality,
                    mode = mode,
                    onProgress = { pct ->
                        _state.value = _state.value.copy(progress = pct)
                        notifyProgress(app, pct)
                    },
                )
                val intent = if (withSummary) {
                    val finalPoster = renderReplayPoster(
                        context = app,
                        summary = summary,
                        holder = holder,
                        memberSince = memberSince,
                        page = ReplayStoryPage.SUMMARY,
                        summaryTheme = summaryTheme,
                    )
                    val imageUri: Uri = cacheForSharing(app, finalPoster) ?: error("Replay PNG not available")
                    val uris = arrayListOf(result.uri, imageUri)
                    Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                        .apply {
                            clipData = ClipData.newUri(app.contentResolver, "Aurelis Replay", uris[0]).apply {
                                addItem(ClipData.Item(uris[1]))
                            }
                        }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } else {
                    Intent(Intent.ACTION_SEND).setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, result.uri)
                        .apply { clipData = ClipData.newUri(app.contentResolver, "Aurelis Replay", result.uri) }
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val silentNotice = shouldShowSilentVideoNotice(includeAudio, result.audibleSections)
                val partial = if (includeAudio && result.audibleSections < result.totalSections) {
                    result.audibleSections to result.totalSections
                } else {
                    null
                }
                _state.value = ReplayBackgroundExportState(
                    running = false,
                    progress = 100,
                    shareIntent = intent,
                    partialCoverage = partial,
                    silentVideoNotice = silentNotice,
                )
                notifyFinished(app, app.getString(R.string.replay_export_notification_ready))
            } catch (_: CancellationException) {
                _state.value = ReplayBackgroundExportState()
                val manager = app.getSystemService(NotificationManager::class.java)
                runCatching { manager?.cancel(NOTIFICATION_ID) }
            } catch (_: Exception) {
                _state.value = ReplayBackgroundExportState(running = false, failed = true)
                notifyFinished(app, app.getString(R.string.replay_export_notification_failed))
            }
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.replay_export_notification_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
        }
    }

    private fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun notifyProgress(context: Context, progress: Int) {
        if (!canPostNotifications(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(context.getString(R.string.replay_export_notification_running))
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .setOngoing(true)
            .setSilent(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private fun notifyFinished(context: Context, title: String) {
        if (!canPostNotifications(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(title)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }
}
