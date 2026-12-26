// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.motion

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.music.aurelis.BuildConfig

/** Adaptive performance profile governing target cadence, orbital layers, and art cache cap. */
enum class ReplayMotionProfile(
    val targetFps: Int,
    val maxOrbitalLayers: Int,
    val artCacheBudgetMiB: Int,
    val allowsBackgroundDrift: Boolean,
) {
    ULTRA(targetFps = 120, maxOrbitalLayers = 2, artCacheBudgetMiB = 24, allowsBackgroundDrift = true),
    BALANCED(targetFps = 60, maxOrbitalLayers = 2, artCacheBudgetMiB = 16, allowsBackgroundDrift = true),
    LITE(targetFps = 30, maxOrbitalLayers = 1, artCacheBudgetMiB = 8, allowsBackgroundDrift = false),
}

/** Normalized thermal severity mapped safely from Android PowerManager across API levels. */
enum class ReplayThermalLevel(val severity: Int) {
    NONE(0),
    LIGHT(1),
    MODERATE(2),
    SEVERE(3),
    CRITICAL(4),
}

data class ReplayDeviceCapabilities(
    val apiLevel: Int,
    val totalRamMb: Long,
    val refreshRateHz: Float,
    val isLowRam: Boolean,
    val isPowerSave: Boolean,
    val thermalLevel: ReplayThermalLevel,
    val is32Bit: Boolean,
    val animatorDurationScale: Float,
    val userReducedMotion: Boolean = false,
) {
    val effectiveReducedMotion: Boolean
        get() = userReducedMotion || animatorDurationScale <= 0.01f
}

@Immutable
data class ReplayPerformanceState(
    val profile: ReplayMotionProfile,
    val reducedMotion: Boolean,
    val targetFps: Int,
    val thermalLevel: ReplayThermalLevel,
    val isPowerSave: Boolean,
)

/** Pure resolver matching the Replay v2 performance matrix. */
fun resolveMotionProfile(caps: ReplayDeviceCapabilities): ReplayMotionProfile = when {
    caps.isLowRam ||
        caps.isPowerSave ||
        caps.thermalLevel.severity >= ReplayThermalLevel.MODERATE.severity ||
        caps.totalRamMb < 3_072L ||
        (caps.is32Bit && caps.totalRamMb < 4_096L) -> ReplayMotionProfile.LITE

    caps.apiLevel >= 33 &&
        caps.totalRamMb >= 6_144L &&
        caps.refreshRateHz >= 90f &&
        !caps.is32Bit &&
        caps.thermalLevel.severity <= ReplayThermalLevel.LIGHT.severity -> ReplayMotionProfile.ULTRA

    else -> ReplayMotionProfile.BALANCED
}

/**
 * Hysteresis controller: degrades immediately on pressure, recovers only after [RECOVERY_STABLE_MS]
 * stable, and never upgrades mid-export.
 */
class ReplayProfileHysteresis(
    initialProfile: ReplayMotionProfile = ReplayMotionProfile.BALANCED,
    private val recoveryStableMs: Long = RECOVERY_STABLE_MS,
) {
    var currentProfile: ReplayMotionProfile = initialProfile
        private set
    private var pendingUpgradeProfile: ReplayMotionProfile? = null
    private var pendingUpgradeSinceMs: Long? = null

    fun update(
        candidate: ReplayMotionProfile,
        nowMs: Long,
        exporting: Boolean = false,
    ): ReplayMotionProfile {
        if (candidate.ordinal > currentProfile.ordinal) {
            // Immediate degradation (ULTRA=0, BALANCED=1, LITE=2).
            currentProfile = candidate
            pendingUpgradeProfile = null
            pendingUpgradeSinceMs = null
            return currentProfile
        }
        if (candidate == currentProfile || exporting) {
            pendingUpgradeProfile = null
            pendingUpgradeSinceMs = null
            return currentProfile
        }
        // Upgrade requested: enforce 30s stability window.
        val pending = pendingUpgradeProfile
        val since = pendingUpgradeSinceMs
        if (pending != candidate || since == null) {
            pendingUpgradeProfile = candidate
            pendingUpgradeSinceMs = nowMs
            return currentProfile
        }
        if (nowMs - since >= recoveryStableMs) {
            currentProfile = candidate
            pendingUpgradeProfile = null
            pendingUpgradeSinceMs = null
        }
        return currentProfile
    }

    companion object {
        const val RECOVERY_STABLE_MS: Long = 30_000L
    }
}

fun readDeviceCapabilities(
    context: Context,
    userReducedMotion: Boolean = false,
): ReplayDeviceCapabilities {
    val appContext = context.applicationContext
    val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(memInfo)
    val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
    val isLowRam = am?.isLowRamDevice == true

    val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val isPowerSave = pm?.isPowerSaveMode == true
    val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
        mapThermalStatus(pm.currentThermalStatus)
    } else {
        ReplayThermalLevel.NONE
    }

    val refreshRate = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.display?.refreshRate
        } else {
            @Suppress("DEPRECATION")
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.refreshRate
        }
    }.getOrNull() ?: Display.DEFAULT_DISPLAY.let { 60f }

    val animScale = runCatching {
        Settings.Global.getFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }.getOrDefault(1f)

    return ReplayDeviceCapabilities(
        apiLevel = Build.VERSION.SDK_INT,
        totalRamMb = totalRamMb,
        refreshRateHz = refreshRate,
        isLowRam = isLowRam,
        isPowerSave = isPowerSave,
        thermalLevel = thermal,
        is32Bit = !BuildConfig.AUI2_SUPPORTED_64BIT,
        animatorDurationScale = animScale,
        userReducedMotion = userReducedMotion,
    )
}

private fun mapThermalStatus(status: Int): ReplayThermalLevel = when {
    status >= PowerManager.THERMAL_STATUS_CRITICAL -> ReplayThermalLevel.CRITICAL
    status >= PowerManager.THERMAL_STATUS_SEVERE -> ReplayThermalLevel.SEVERE
    status >= PowerManager.THERMAL_STATUS_MODERATE -> ReplayThermalLevel.MODERATE
    status >= PowerManager.THERMAL_STATUS_LIGHT -> ReplayThermalLevel.LIGHT
    else -> ReplayThermalLevel.NONE
}

@Composable
fun rememberReplayPerformanceState(
    userReducedMotion: Boolean = false,
    exporting: Boolean = false,
): ReplayPerformanceState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hysteresis = remember { ReplayProfileHysteresis() }
    var perfState by remember(userReducedMotion) {
        val caps = readDeviceCapabilities(context, userReducedMotion)
        val profile = resolveMotionProfile(caps)
        hysteresis.update(profile, System.currentTimeMillis(), exporting)
        mutableStateOf(
            ReplayPerformanceState(
                profile = profile,
                reducedMotion = caps.effectiveReducedMotion,
                targetFps = if (caps.effectiveReducedMotion) 30 else profile.targetFps,
                thermalLevel = caps.thermalLevel,
                isPowerSave = caps.isPowerSave,
            ),
        )
    }

    DisposableEffect(lifecycleOwner, context, userReducedMotion, exporting) {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        fun refresh() {
            val caps = readDeviceCapabilities(context, userReducedMotion)
            val resolved = hysteresis.update(
                candidate = resolveMotionProfile(caps),
                nowMs = System.currentTimeMillis(),
                exporting = exporting,
            )
            perfState = ReplayPerformanceState(
                profile = resolved,
                reducedMotion = caps.effectiveReducedMotion,
                targetFps = if (caps.effectiveReducedMotion) 30 else resolved.targetFps,
                thermalLevel = caps.thermalLevel,
                isPowerSave = caps.isPowerSave,
            )
        }

        val thermalListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            PowerManager.OnThermalStatusChangedListener { refresh() }.also {
                pm.addThermalStatusListener(it)
            }
        } else {
            null
        }

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null && thermalListener != null) {
                pm.removeThermalStatusListener(thermalListener)
            }
        }
    }

    return perfState
}
