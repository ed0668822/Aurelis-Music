// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.music.aurelis.data.settings.AppSettings
import com.music.aurelis.data.settings.AutomixPerformanceMode

enum class IntelligencePerformanceMode { AUTO, REDUCED, BALANCED, MAXIMUM }

/** Resolved 3-to-5 thread allocation between Aurelis Intelligence and AutoMix. */
internal data class IntelligenceThreadPlan(
    val totalThreads: Int,
    val intelligenceThreads: Int,
    val automixThreads: Int,
    val dedicatedSplit: Boolean,
    val throttledByLoad: Boolean,
)

/**
 * Resolves the user's thread profile (Low 3 / Balanced Auto 3..5 / Maximum 5 with 3 AI + 2 AutoMix)
 * while stepping down gracefully if the device is under heavy thermal or memory load.
 */
internal object IntelligenceThreadPolicy {
    private const val PLENTIFUL_RAM_BYTES = 1_536L * 1024L * 1024L
    private const val COMFORTABLE_RAM_BYTES = 768L * 1024L * 1024L
    private const val TIGHT_RAM_BYTES = 512L * 1024L * 1024L

    fun resolve(
        mode: IntelligencePerformanceMode,
        availableCpus: Int = Runtime.getRuntime().availableProcessors(),
        availableRamBytes: Long = Long.MAX_VALUE,
        isLowRamDevice: Boolean = false,
        lowMemory: Boolean = false,
        powerSaveMode: Boolean = false,
        thermalStatus: Int = PowerManager.THERMAL_STATUS_NONE,
    ): IntelligenceThreadPlan {
        val cpus = availableCpus.coerceAtLeast(1)
        val severeOverload = lowMemory || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val moderateOverload = powerSaveMode ||
            thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE ||
            (availableRamBytes != Long.MAX_VALUE && availableRamBytes < TIGHT_RAM_BYTES)

        return when (mode) {
            IntelligencePerformanceMode.REDUCED -> IntelligenceThreadPlan(
                totalThreads = 3,
                intelligenceThreads = 3,
                automixThreads = if (severeOverload) 1 else 2,
                dedicatedSplit = false,
                throttledByLoad = severeOverload,
            )

            IntelligencePerformanceMode.MAXIMUM -> when {
                severeOverload -> IntelligenceThreadPlan(
                    totalThreads = 3,
                    intelligenceThreads = 2,
                    automixThreads = 1,
                    dedicatedSplit = false,
                    throttledByLoad = true,
                )
                moderateOverload -> IntelligenceThreadPlan(
                    totalThreads = 4,
                    intelligenceThreads = 2,
                    automixThreads = 2,
                    dedicatedSplit = true,
                    throttledByLoad = true,
                )
                else -> IntelligenceThreadPlan(
                    totalThreads = 5,
                    intelligenceThreads = 3,
                    automixThreads = 2,
                    dedicatedSplit = true,
                    throttledByLoad = false,
                )
            }

            IntelligencePerformanceMode.AUTO,
            IntelligencePerformanceMode.BALANCED,
            -> when {
                severeOverload || moderateOverload || isLowRamDevice || cpus <= 4 -> IntelligenceThreadPlan(
                    totalThreads = 3,
                    intelligenceThreads = 3,
                    automixThreads = if (severeOverload) 1 else 2,
                    dedicatedSplit = false,
                    throttledByLoad = severeOverload || moderateOverload,
                )
                cpus >= 8 && (availableRamBytes == Long.MAX_VALUE || availableRamBytes >= PLENTIFUL_RAM_BYTES) -> IntelligenceThreadPlan(
                    totalThreads = 5,
                    intelligenceThreads = 3,
                    automixThreads = 2,
                    dedicatedSplit = true,
                    throttledByLoad = false,
                )
                availableRamBytes == Long.MAX_VALUE || availableRamBytes >= COMFORTABLE_RAM_BYTES -> IntelligenceThreadPlan(
                    totalThreads = 4,
                    intelligenceThreads = 3,
                    automixThreads = 2,
                    dedicatedSplit = false,
                    throttledByLoad = false,
                )
                else -> IntelligenceThreadPlan(
                    totalThreads = 3,
                    intelligenceThreads = 3,
                    automixThreads = 2,
                    dedicatedSplit = false,
                    throttledByLoad = false,
                )
            }
        }
    }

    fun apply(context: Context, mode: IntelligencePerformanceMode): IntelligenceThreadPlan {
        val app = context.applicationContext
        val activity = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val power = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val memory = ActivityManager.MemoryInfo()
        activity?.getMemoryInfo(memory)
        val availRam = if (activity != null) {
            if (memory.lowMemory) 0L else memory.availMem
        } else {
            Long.MAX_VALUE
        }
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        val plan = resolve(
            mode = mode,
            availableCpus = Runtime.getRuntime().availableProcessors(),
            availableRamBytes = availRam,
            isLowRamDevice = activity?.isLowRamDevice == true,
            lowMemory = memory.lowMemory,
            powerSaveMode = power?.isPowerSaveMode == true,
            thermalStatus = thermal,
        )
        IntelligenceComputeBudget.configureProfile(
            totalWorkers = plan.totalThreads,
            intelligenceLimit = plan.intelligenceThreads,
            automixLimit = plan.automixThreads,
            dedicatedSplit = plan.dedicatedSplit,
            throttledByLoad = plan.throttledByLoad,
        )
        val automixTarget = if (plan.automixThreads <= 1) {
            AutomixPerformanceMode.EFFICIENT
        } else {
            AutomixPerformanceMode.BALANCED
        }
        runCatching {
            if (AppSettings.automixPerformanceMode.value != automixTarget) {
                AppSettings.setAutomixPerformanceMode(automixTarget)
            }
        }
        return plan
    }
}

/** Limits only ARE acoustic reuse, never the existing AutoMix engine. */
internal data class IntelligenceBudget(val candidates: Int, val examples: Int) {
    companion object {
        fun resolve(context: Context, mode: IntelligencePerformanceMode): IntelligenceBudget {
            val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val memory = ActivityManager.MemoryInfo()
            activity?.getMemoryInfo(memory)
            val thermal = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus ?: 0 else 0
            // Safety cap applies even in Maximum. No new inference is started.
            if (memory.lowMemory || power?.isPowerSaveMode == true ||
                (Build.VERSION.SDK_INT >= 29 && thermal >= PowerManager.THERMAL_STATUS_SEVERE)
            ) return IntelligenceBudget(0, 0)
            val resolved = if (mode == IntelligencePerformanceMode.AUTO) {
                if (activity?.isLowRamDevice != false) IntelligencePerformanceMode.REDUCED
                else IntelligencePerformanceMode.BALANCED
            } else mode
            return when (resolved) {
                IntelligencePerformanceMode.REDUCED -> IntelligenceBudget(0, 0)
                IntelligencePerformanceMode.MAXIMUM -> IntelligenceBudget(850, 128)
                else -> IntelligenceBudget(240, 48)
            }
        }
    }
}
