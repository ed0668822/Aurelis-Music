// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.intelligence

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import android.os.Build

enum class IntelligencePerformanceMode { AUTO, REDUCED, BALANCED, MAXIMUM }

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
